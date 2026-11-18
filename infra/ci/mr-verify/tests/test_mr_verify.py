"""mr_verify.py: which MR is verified next, how the status is recorded, and that the token is never printed."""
import importlib.util
import io
import json
import urllib.error
import urllib.parse
from datetime import datetime, timedelta, timezone
from pathlib import Path

import pytest

SCRIPT = Path(__file__).resolve().parents[1] / 'mr_verify.py'
TOKEN = 'glpat-FAKE-status-token-0123456789'
NOW = datetime(2026, 11, 2, 6, 0, tzinfo=timezone.utc)


@pytest.fixture
def mv(monkeypatch):
    monkeypatch.setenv('GITLAB_STATUS_TOKEN', TOKEN)
    monkeypatch.setenv('GITLAB_API', 'https://gitlab.example/api/v4')
    spec = importlib.util.spec_from_file_location('mr_verify_under_test', SCRIPT)
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def mr(iid, head, updated, **extra):
    base = {'iid': iid, 'sha': head, 'source_branch': f'feature/x-{iid}', 'target_branch': 'develop',
            'source_project_id': 1456075, 'target_project_id': 1456075, 'draft': False, 'updated_at': updated}
    base.update(extra)
    return base


def status(sid, state, minutes_ago, name='f104-mr-verify'):
    started = (NOW - timedelta(minutes=minutes_ago)).isoformat().replace('+00:00', 'Z')
    return {'id': sid, 'name': name, 'status': state, 'started_at': started, 'created_at': started}


def test_picks_the_longest_waiting_mr_without_a_status(mv):
    mrs = [mr(2, 'b' * 40, '2026-11-02T05:00:00Z'), mr(1, 'a' * 40, '2026-11-02T04:00:00Z')]
    picked, reason = mv.pick(mrs, lambda m: [], NOW)
    assert (picked['iid'], reason) == (1, 'NEW')


@pytest.mark.parametrize('extra', [
    {'target_branch': 'master'},
    {'draft': True},
    {'work_in_progress': True},
    {'source_project_id': 999},   # fork
    {'sha': None},
])
def test_skips_mrs_that_are_not_ours_to_build(mv, extra):
    assert mv.pick([mr(1, 'a' * 40, '2026-11-02T04:00:00Z', **extra)], lambda m: [], NOW) is None


@pytest.mark.parametrize('history, expected', [
    ([status(1, 'success', 5)], None),
    ([status(1, 'failed', 5)], None),
    ([status(1, 'running', 10)], None),
    ([status(1, 'running', 61)], 'STALE'),
    ([status(1, 'pending', 90)], 'STALE'),
    ([status(1, 'canceled', 5)], 'RETRY'),
    ([status(1, 'canceled', 50), status(2, 'canceled', 30), status(3, 'canceled', 5)], None),  # 3 attempts used
    ([status(1, 'success', 5, name='other-ci')], 'NEW'),
])
def test_existing_status_decides_whether_to_run_again(mv, history, expected):
    found = mv.pick([mr(1, 'a' * 40, '2026-11-02T04:00:00Z')], lambda m: history, NOW)
    assert (found[1] if found else None) == expected


class FakeGitLab:
    def __init__(self, responses):
        self.responses = responses  # path -> (code, body)
        self.requests = []

    def __call__(self, req, timeout=None):
        url = urllib.parse.urlsplit(req.full_url)
        self.requests.append({'method': req.get_method(), 'path': url.path, 'query': urllib.parse.parse_qs(url.query),
                              'token': req.get_header('Private-token'),
                              'form': urllib.parse.parse_qs(req.data.decode()) if req.data else None})
        code, body = self.responses.get(url.path, (404, {}))
        if code >= 400:
            raise urllib.error.HTTPError(req.full_url, code, 'err', {}, io.BytesIO(b'{"message":"denied"}'))
        return FakeResponse(body)


class FakeResponse(io.BytesIO):
    def __init__(self, body):
        super().__init__(json.dumps(body).encode())
        self.headers = {}


P = '/api/v4/projects/1456075'


def test_select_prints_one_line_and_sends_the_token_only_as_a_header(mv, monkeypatch, capsys):
    fake = FakeGitLab({f'{P}/merge_requests': (200, [mr(7, 'c' * 40, '2026-11-02T04:00:00Z')]),
                       f'{P}/repository/commits/{"c" * 40}/statuses': (200, [])})
    monkeypatch.setattr(mv, '_open', fake)
    assert mv.main(['select']) == 0
    out, err = capsys.readouterr()
    assert out.strip() == f'7 {"c" * 40} feature/x-7 NEW'
    assert all(r['token'] == TOKEN for r in fake.requests)
    assert fake.requests[0]['query']['target_branch'] == ['develop']
    assert fake.requests[1]['query']['name'] == ['f104-mr-verify']
    assert fake.requests[1]['query']['ref'] == ['feature/x-7']  # per-branch: a shared head commit gets its own status
    assert all(TOKEN not in r['path'] and TOKEN not in str(r['query']) for r in fake.requests)
    assert TOKEN not in out + err


def test_status_posts_name_ref_and_state(mv, monkeypatch, capsys):
    fake = FakeGitLab({f'{P}/statuses/{"d" * 40}': (201, {'id': 1})})
    monkeypatch.setattr(mv, '_open', fake)
    assert mv.main(['status', 'd' * 40, 'feature/x-7', 'failed', '검사 실패']) == 0
    form = fake.requests[0]['form']
    assert form == {'state': ['failed'], 'ref': ['feature/x-7'], 'name': ['f104-mr-verify'], 'description': ['검사 실패']}
    assert TOKEN not in ''.join(capsys.readouterr())


def test_http_errors_report_code_and_path_only(mv, monkeypatch, capsys):
    monkeypatch.setattr(mv, '_open', FakeGitLab({}))
    assert mv.main(['status', 'e' * 40, 'feature/x', 'running']) == 1
    out, err = capsys.readouterr()
    assert err.strip() == f'GITLAB_HTTP_404 POST /statuses/{"e" * 40}'
    assert TOKEN not in out + err and 'gitlab.example' not in err


def test_missing_token_and_bad_state_fail_without_a_request(mv, monkeypatch, capsys):
    fake = FakeGitLab({})
    monkeypatch.setattr(mv, '_open', fake)
    assert mv.main(['status', 'f' * 40, 'x', 'merged']) == 1
    monkeypatch.delenv('GITLAB_STATUS_TOKEN')
    assert mv.main(['select']) == 1
    assert fake.requests == []
    assert 'GITLAB_STATUS_TOKEN is not set' in capsys.readouterr().err


def test_usage_errors_exit_2(mv, capsys):
    assert mv.main([]) == 2
    assert mv.main(['status', 'x']) == 2
    assert mv.main(['select', '--force', '7; rm']) == 2
    assert mv.main(['status', 'a' * 40, 'x', 'success']) == 2  # success only through the flyway-guard check ("pass")


def test_force_reverifies_one_develop_mr_whatever_its_status(mv):
    mrs = [mr(1, 'a' * 40, '2026-11-02T04:00:00Z'), mr(2, 'b' * 40, '2026-11-02T05:00:00Z')]
    done = lambda m: [status(1, 'failed', 5)]
    assert mv.pick(mrs, done, NOW) is None
    assert mv.pick(mrs, done, NOW, force_iid='2')[0]['iid'] == 2
    assert mv.pick(mrs, done, NOW, force_iid='2')[1] == 'FORCED'
    assert mv.pick([mr(3, 'c' * 40, 'x', target_branch='master')], done, NOW, force_iid='3') is None


def test_mark_others_gives_non_develop_mrs_a_not_verified_success_once(mv, monkeypatch, capsys):
    other = mr(9, '9' * 40, 'x', target_branch='master')
    marked = mr(8, '8' * 40, 'x', target_branch='master')
    fake = FakeGitLab({
        f'{P}/merge_requests': (200, [mr(7, '7' * 40, 'x'), other, marked, mr(6, '6' * 40, 'x', target_branch='master', draft=True)]),
        f'{P}/repository/commits/{"9" * 40}/statuses': (200, []),
        f'{P}/repository/commits/{"8" * 40}/statuses': (200, [status(1, 'success', 5)]),
        f'{P}/statuses/{"9" * 40}': (201, {'id': 2}),
    })
    monkeypatch.setattr(mv, '_open', fake)
    assert mv.main(['mark-others']) == 0
    posts = [r for r in fake.requests if r['method'] == 'POST']
    assert [r['path'] for r in posts] == [f'{P}/statuses/{"9" * 40}']
    assert posts[0]['form']['state'] == ['success'] and posts[0]['form']['ref'] == ['feature/x-9']
    assert 'MARKED_OTHERS=1' in capsys.readouterr().out


# H1 (!206): success needs the latest flyway-guard PASS of exactly the MR head commit and its head pipeline.
HEAD, NEW_HEAD = 'a1' * 20, 'c3' * 20
PIPE, OTHER_PIPE = 270458, 270001
BOT, SOMEONE = 33948, 12345


def guard(sid, state, sha=HEAD, pipeline=PIPE, author=BOT):
    return {'id': sid, 'name': 'flyway-guard', 'status': state, 'sha': sha, 'ref': 'feature/x-206',
            'pipeline_id': pipeline, 'author': {'id': author}}


def run_pass(mv, monkeypatch, guard_rows, mr_sha=HEAD, mr_pipeline=PIPE):
    current = mr(206, mr_sha, 'x', head_pipeline={'id': mr_pipeline, 'sha': mr_sha})
    fake = FakeGitLab({f'{P}/merge_requests/206': (200, current),
                       f'{P}/repository/commits/{HEAD}/statuses': (200, guard_rows),
                       f'{P}/statuses/{HEAD}': (201, {'id': 1})})
    monkeypatch.setattr(mv, '_open', fake)
    rc = mv.main(['pass', '206', HEAD, 'feature/x-206', '검사 통과'])
    return rc, [r['form'] for r in fake.requests if r['method'] == 'POST']


def test_pass_posts_success_into_the_head_pipeline_when_its_latest_guard_run_passed(mv, monkeypatch):
    rc, posts = run_pass(mv, monkeypatch, [guard(1, 'success')])
    assert rc == 0
    assert posts == [{'state': ['success'], 'ref': ['feature/x-206'], 'name': ['f104-mr-verify'],
                      'description': ['검사 통과'], 'pipeline_id': [str(PIPE)]}]


def assert_blocked(rc, posts, reason):
    assert rc == 1
    assert [p['state'] for p in posts] == [['canceled']]  # never success
    assert reason in posts[0]['description'][0]


@pytest.mark.parametrize('rows, reason', [
    ([], 'GUARD_MISSING'),
    ([guard(1, 'failed')], 'GUARD_FAILED'),
    ([guard(1, 'pending')], 'GUARD_PENDING'),
    ([guard(1, 'running')], 'GUARD_RUNNING'),
    ([guard(1, 'canceled')], 'GUARD_CANCELED'),
    ([guard(1, 'skipped')], 'GUARD_SKIPPED'),
    ([guard(1, 'success', author=SOMEONE)], 'GUARD_UNTRUSTED_AUTHOR'),  # anyone with api scope can post the name
])
def test_pass_blocks_unless_the_guard_result_is_success(mv, monkeypatch, rows, reason):
    assert_blocked(*run_pass(mv, monkeypatch, rows), reason)


@pytest.mark.parametrize('mr_sha, mr_pipeline, reason', [
    (NEW_HEAD, PIPE, 'MR_HEAD_MOVED'),         # pushed during verification: the old commit's PASS is not reused
    (HEAD, OTHER_PIPE, 'GUARD_MISSING'),        # same commit, new head pipeline: the PASS in the old one is not reused
])
def test_pass_blocks_when_the_commit_or_pipeline_changed(mv, monkeypatch, mr_sha, mr_pipeline, reason):
    assert_blocked(*run_pass(mv, monkeypatch, [guard(1, 'success')], mr_sha, mr_pipeline), reason)


@pytest.mark.parametrize('rows, reason', [
    ([guard(1, 'success', pipeline=OTHER_PIPE), guard(2, 'running')], 'GUARD_RUNNING'),   # PASS of an earlier pipeline
    ([guard(7, 'failed'), guard(3, 'success')], 'GUARD_FAILED'),                         # PASS before a retry
])
def test_pass_counts_only_the_latest_guard_run_of_this_pipeline(mv, monkeypatch, rows, reason):
    assert_blocked(*run_pass(mv, monkeypatch, rows), reason)


def test_redirects_are_refused_so_the_token_is_never_resent(mv):
    handler = mv._NoRedirect()
    req = mv.urllib.request.Request('https://gitlab.example/api/v4/x', headers={'PRIVATE-TOKEN': TOKEN})
    assert handler.redirect_request(req, None, 302, 'Found', {}, 'https://elsewhere.example/') is None
