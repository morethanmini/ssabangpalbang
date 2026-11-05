"""Protocol-level API fixtures: only public test values, no live GitLab writes."""
import copy
import importlib
import io
import json
import urllib.error
import urllib.parse

import pytest

from test_migration_guard import MIGRATIONS, V2, git, repo  # noqa: F401


def gate():
    try:
        return importlib.import_module("migration_mr_gate")
    except ModuleNotFoundError:
        pytest.fail("trusted MR migration adapter is not implemented")


class Reply(io.BytesIO):
    def __init__(self, value, status=200, headers=None):
        super().__init__(json.dumps(value).encode())
        self.status, self.headers = status, headers or {}


class Protocol:
    def __init__(self, mr, target):
        self.mr, self.target = mr, target
        self.posts, self.calls = [], []
        self.mr_reads, self.target_reads = 0, 0
        self.new_source = self.new_target = self.new_pipeline = None
        self.statuses = []

    def open(self, request, timeout):
        url = urllib.parse.urlsplit(request.full_url)
        assert url.scheme == "https" and url.netloc == "lab.ssafy.com"
        assert url.path.startswith("/api/v4/projects/1456075/") or url.path == "/api/v4/user"
        assert timeout <= 30
        method = request.get_method()
        self.calls.append((method, url.path))
        if url.path == "/api/v4/user":
            return Reply({"id": 321})
        if method == "POST" and "/statuses/" in url.path:
            body = json.loads(request.data)
            self.posts.append((url.path.rsplit("/", 1)[1], body))
            return Reply({"id": len(self.posts), "status": body["state"], "name": body["name"], "ref": body["ref"]}, 201)
        if url.path.endswith("/merge_requests/7"):
            self.mr_reads += 1
            value = copy.deepcopy(self.mr)
            if self.new_source and self.mr_reads > 1:
                value["sha"] = self.new_source
            if self.new_pipeline and self.mr_reads > 1:
                value["head_pipeline"] = {"id": self.new_pipeline, "sha": value["sha"]}
            return Reply(value)
        if url.path.endswith("/repository/branches/develop"):
            self.target_reads += 1
            return Reply({"commit": {"id": self.new_target if self.new_target and self.target_reads > 1 else self.target}})
        if url.path.endswith("/statuses"):
            wanted = urllib.parse.parse_qs(url.query).get("pipeline_id", [None])[0]
            return Reply([s for s in self.statuses if wanted is None or str(s.get("pipeline_id")) == wanted])
        raise AssertionError("unexpected API route: " + url.path)


@pytest.fixture()
def context(repo):
    git(repo, "remote", "add", "origin", "https://lab.ssafy.com/s15-final/S15P31F104.git")
    base = git(repo, "rev-parse", "HEAD")
    (repo / MIGRATIONS / "V2__b.sql").write_bytes(V2)
    git(repo, "add", ".")
    git(repo, "commit", "-qm", "new migration")
    head = git(repo, "rev-parse", "HEAD")
    mr = {"iid": 7, "state": "opened", "sha": head, "source_project_id": 1456075,
          "target_project_id": 1456075, "target_branch": "develop", "source_branch": "feature/fixture",
          "head_pipeline": {"id": 10, "sha": head}}
    return repo, Protocol(mr, base)


def run(context, source=None, publish=True):
    path, protocol = context
    m = gate()
    client = m.GitLabClient("fixture-not-a-real-token", opener=protocol)
    source = source or (lambda: m.ReviewSnapshot(frozenset(), "c" * 64))
    return m.evaluate_mr(client, path, 7, source, publish=publish), protocol


def test_valid_diff_publishes_pending_then_success_on_exact_source_ref(context):
    result, protocol = run(context)
    assert result.status == "success" and result.codes == []
    assert [p[1]["state"] for p in protocol.posts] == ["pending", "success"]
    for sha, body in protocol.posts:
        assert sha == protocol.mr["sha"]
        assert body["name"] == "flyway-guard" and body["ref"] == "feature/fixture"
        assert len(body["description"]) <= 255


def test_unsafe_source_is_failed_not_success(context):
    path, protocol = context
    (path / MIGRATIONS / "V1__a.sql").write_bytes(b"DROP TABLE a;")
    git(path, "add", ".")
    git(path, "commit", "-qm", "bad edit")
    protocol.mr["sha"] = git(path, "rev-parse", "HEAD")
    result, protocol = run(context)
    assert result.status == "failed" and "IMMUTABLE_MIGRATION_CHANGED" in result.codes
    assert protocol.posts[-1][1]["state"] == "failed"


@pytest.mark.parametrize("field,value", [("source_project_id", 9), ("target_project_id", 9),
    ("target_branch", "main"), ("state", "merged"), ("iid", 8), ("sha", "--upload-pack=bad")])
def test_wrong_project_fork_target_state_or_sha_never_receives_success(context, field, value):
    context[1].mr[field] = value
    with pytest.raises(gate().GuardError):
        run(context)
    assert context[1].posts == []


def test_source_change_during_check_fails_only_old_commit(context):
    context[1].new_source = "a" * 40
    result, protocol = run(context)
    assert result.status == "failed" and "STALE_SOURCE" in result.codes
    assert all(sha == protocol.mr["sha"] for sha, _ in protocol.posts)


def test_target_change_during_check_is_not_a_pass(context):
    context[1].new_target = "b" * 40
    result, _ = run(context)
    assert result.status == "failed" and "STALE_TARGET" in result.codes


def test_review_input_change_during_check_is_not_a_pass(context):
    import itertools
    m = gate()
    snapshots = itertools.chain([m.ReviewSnapshot(frozenset(), "c" * 64)],
        itertools.repeat(m.ReviewSnapshot(frozenset(), "d" * 64)))
    result, _ = run(context, source=lambda: next(snapshots))
    assert result.status == "failed" and "STALE_REVIEWS" in result.codes


def test_missing_protected_review_input_is_failed_after_pending(context):
    def unavailable():
        raise gate().GuardError("REVIEW_FILE_UNAVAILABLE")
    result, protocol = run(context, source=unavailable)
    assert result.status == "failed" and "REVIEW_FILE_UNAVAILABLE" in result.codes
    assert [p[1]["state"] for p in protocol.posts] == ["pending", "failed"]


def test_read_only_evaluation_never_posts_statuses(context):
    result, protocol = run(context, publish=False)
    assert result.status == "success" and protocol.posts == []


def test_unchanged_verified_inputs_do_not_create_new_status_jobs_every_poll(context):
    _, protocol = run(context)
    protocol.statuses = [{**protocol.posts[-1][1], "status": "success", "pipeline_id": 10, "author": {"id": 321}}]
    count = len(protocol.posts)
    result, protocol = run(context)
    assert result.status == "success" and len(protocol.posts) == count


@pytest.fixture()
def failed_context(context):
    path, protocol = context
    (path / MIGRATIONS / "V1__a.sql").write_bytes(b"CREATE TABLE a(id BIGINT PRIMARY KEY); -- changed\n")
    git(path, "add", ".")
    git(path, "commit", "-qm", "immutable history changed")
    protocol.mr["sha"] = git(path, "rev-parse", "HEAD")
    protocol.mr["head_pipeline"]["sha"] = protocol.mr["sha"]
    return context


def remember_failed_status(protocol, *, author=321, pipeline=10):
    protocol.statuses = [{**protocol.posts[-1][1], "status": "failed", "pipeline_id": pipeline, "author": {"id": author}}]


def test_identical_failed_verdict_is_reinspected_without_reposting(failed_context, monkeypatch):
    m = gate()
    actual_load = m.load_git_snapshot
    snapshots = []
    def observed_load(*args):
        snapshots.append(args[1])
        return actual_load(*args)
    monkeypatch.setattr(m, "load_git_snapshot", observed_load)
    first, protocol = run(failed_context)
    assert first.codes == ["IMMUTABLE_MIGRATION_CHANGED"]
    remember_failed_status(protocol)
    count, reads = len(protocol.posts), len(snapshots)
    second, protocol = run(failed_context)
    assert second.status == "failed" and second.codes == first.codes
    assert len(snapshots) == reads + 2
    assert len(protocol.posts) == count


@pytest.mark.parametrize("author,pipeline", [(999, 10), (321, 9)])
def test_failed_verdict_from_other_author_or_pipeline_is_not_reused(failed_context, author, pipeline):
    _, protocol = run(failed_context)
    remember_failed_status(protocol, author=author, pipeline=pipeline)
    count = len(protocol.posts)
    result, protocol = run(failed_context)
    assert result.status == "failed" and len(protocol.posts) == count + 2


def test_changed_failed_reason_is_published_again(failed_context):
    _, protocol = run(failed_context)
    remember_failed_status(protocol)
    protocol.statuses[0]["description"] = protocol.statuses[0]["description"].replace("IMMUTABLE_MIGRATION_CHANGED", "REVIEW_REQUIRED")
    count = len(protocol.posts)
    result, protocol = run(failed_context)
    assert result.codes == ["IMMUTABLE_MIGRATION_CHANGED"] and len(protocol.posts) == count + 2


def test_failed_verdict_with_new_review_digest_is_published_again(failed_context):
    _, protocol = run(failed_context)
    remember_failed_status(protocol)
    count = len(protocol.posts)
    m = gate()
    result, protocol = run(failed_context, source=lambda: m.ReviewSnapshot(frozenset(), "d" * 64))
    assert result.status == "failed" and len(protocol.posts) == count + 2


def test_target_change_prevents_failed_status_reuse(failed_context):
    _, protocol = run(failed_context)
    remember_failed_status(protocol)
    protocol.target_reads, protocol.new_target = 0, "b" * 40
    count = len(protocol.posts)
    result, protocol = run(failed_context)
    assert "STALE_TARGET" in result.codes and len(protocol.posts) == count + 2


@pytest.mark.parametrize("change,code", [("network", "GITLAB_NETWORK_UNAVAILABLE"),
    ("source", "STALE_SOURCE"), ("target", "STALE_TARGET"),
    ("pipeline", "STALE_PIPELINE"), ("reviews", "STALE_REVIEWS")])
def test_transient_input_error_or_change_cannot_reuse_a_failed_status(failed_context, change, code):
    _, protocol = run(failed_context)
    remember_failed_status(protocol)
    count = len(protocol.posts)
    original_open, seen = protocol.open, {}

    def flicker(request, timeout):
        path = urllib.parse.urlsplit(request.full_url).path
        seen[path] = seen.get(path, 0) + 1
        mr = path.endswith("/merge_requests/7") and seen[path] == 2
        target = path.endswith("/repository/branches/develop") and seen[path] == 2
        if mr and change == "network":
            raise urllib.error.URLError("transient fixture connection failure")
        response = original_open(request, timeout)
        if mr and change in {"source", "pipeline"}:
            value = json.loads(response.getvalue())
            if change == "source":
                value["sha"] = value["head_pipeline"]["sha"] = "b" * 40
            else:
                value["head_pipeline"]["id"] = 20
            return Reply(value)
        if target and change == "target":
            return Reply({"commit": {"id": "b" * 40}})
        return response

    protocol.open = flicker
    review_reads = 0
    def source():
        nonlocal review_reads
        review_reads += 1
        digest = "d" * 64 if change == "reviews" and review_reads == 2 else "c" * 64
        return gate().ReviewSnapshot(frozenset(), digest)

    result, protocol = run(failed_context, source=source)
    assert result.status == "failed" and code in result.codes
    assert len(protocol.posts) == count + 2


def test_forged_status_never_skips_blob_validation(context):
    path, protocol = context
    (path / MIGRATIONS / "V2__b.sql").write_bytes(b"DROP TABLE a;")
    git(path, "add", ".")
    git(path, "commit", "-qm", "unsafe source")
    protocol.mr["sha"] = git(path, "rev-parse", "HEAD")
    protocol.mr["head_pipeline"]["sha"] = protocol.mr["sha"]
    m = gate()
    protocol.statuses = [{"status": "success", "name": m.CONTEXT, "ref": protocol.mr["source_branch"],
        "description": "base=" + protocol.target + " reviews=" + "c" * 64 + " guard=" + m._guard_digest() + " PASS",
        "pipeline_id": 10, "author": {"id": 999}}]
    result, protocol = run(context)
    assert result.status == "failed" and "UNSUPPORTED_SQL" in result.codes
    assert protocol.posts[-1][1]["state"] == "failed"


@pytest.mark.parametrize("author,pipeline", [(999, 10), (321, 9)])
def test_other_author_or_old_pipeline_status_is_not_reused(context, author, pipeline):
    _, protocol = run(context)
    protocol.statuses = [{**protocol.posts[-1][1], "status": "success", "pipeline_id": pipeline, "author": {"id": author}}]
    count = len(protocol.posts)
    result, protocol = run(context)
    assert result.status == "success" and len(protocol.posts) > count
    assert protocol.posts[-1][1]["pipeline_id"] == 10


def test_pipeline_replacement_during_check_is_not_a_pass(context):
    context[1].new_pipeline = 20
    result, protocol = run(context)
    assert result.status == "failed" and "STALE_PIPELINE" in result.codes
    assert protocol.posts[-1][1]["state"] == "failed"


@pytest.mark.parametrize("first_error", ["INELIGIBLE_F104_MR", "GITLAB_HTTP_404"])
def test_one_bad_mr_does_not_prevent_following_mr_evaluation(monkeypatch, capsys, first_error):
    m = gate()
    class Client:
        def __init__(self, token): pass
        def open_mrs(self): return [{"iid": 1}, {"iid": 2}]
    seen = []
    def evaluate(client, repo, iid, source, **kwargs):
        seen.append(iid)
        if iid == 1:
            raise m.GuardError(first_error)
        return m.GateResult(iid, "a" * 40, "b" * 40, "success", [])
    monkeypatch.setattr(m, "GitLabClient", Client)
    monkeypatch.setattr(m, "evaluate_mr", evaluate)
    assert m.main(["--repo", ".", "--no-fetch"]) != 0
    assert seen == [1, 2]
    assert first_error in capsys.readouterr().out


def test_network_error_text_never_exposes_authentication():
    class Denied:
        def open(self, request, timeout):
            raise urllib.error.HTTPError(request.full_url, 403, "fixture-not-a-real-token", {}, io.BytesIO(b"private-body"))
    client = gate().GitLabClient("fixture-not-a-real-token", opener=Denied())
    with pytest.raises(gate().ApiError) as failure:
        client.mr(7)
    assert "403" in str(failure.value)
    assert "fixture-not-a-real-token" not in str(failure.value) and "private-body" not in str(failure.value)


def test_redirect_is_refused_instead_of_sending_token_elsewhere():
    class Redirect:
        def open(self, request, timeout):
            return Reply({}, 302, {"Location": "https://elsewhere.invalid/collect"})
    with pytest.raises(gate().ApiError, match="302"):
        gate().GitLabClient("fixture-not-a-real-token", opener=Redirect()).mr(7)
    assert gate().NoRedirect().redirect_request(None, None, 302, "moved", {}, "https://elsewhere.invalid/") is None


def test_api_payload_size_and_broken_json_are_rejected():
    class BadBody:
        def open(self, request, timeout):
            response = Reply({})
            response = io.BytesIO(b"not json")
            response.status, response.headers = 200, {}
            return response
    with pytest.raises(gate().ApiError, match="INVALID_JSON"):
        gate().GitLabClient("fixture-not-a-real-token", opener=BadBody()).mr(7)


def test_mr_pagination_is_bounded_and_ignores_external_link_headers():
    class Pages:
        def __init__(self): self.calls = []
        def open(self, request, timeout):
            self.calls.append(request.full_url)
            page = urllib.parse.parse_qs(urllib.parse.urlsplit(request.full_url).query)["page"][0]
            return Reply([{"iid": int(page)}], headers={"X-Next-Page": "2" if page == "1" else "",
                "Link": '<https://elsewhere.invalid/collect>; rel="next"'})
    pages = Pages()
    assert gate().GitLabClient("fixture-not-a-real-token", opener=pages).open_mrs() == [{"iid": 1}, {"iid": 2}]
    assert len(pages.calls) == 2 and all(u.startswith("https://lab.ssafy.com/") for u in pages.calls)
