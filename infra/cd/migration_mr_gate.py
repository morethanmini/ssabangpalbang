#!/usr/bin/env python3
"""F104-only trusted MR adapter. Never executes a file from the source branch.

Install this and its imported modules outside the MR workspace. API credentials
come only from the intended Jenkins secret binding, never command-line arguments.
"""
import argparse
import base64
from dataclasses import asdict, dataclass
import datetime as dt
import hashlib
import json
import os
from pathlib import Path
import re
import socket
import subprocess
import sys
import time
from typing import Callable
import urllib.error
import urllib.parse
import urllib.request

from migration_guard import DIGEST, SHA, GuardError, _git, check_snapshots, load_git_snapshot, parse_review_data, read_protected_bytes

PROJECT = 1456075
API = "https://lab.ssafy.com/api/v4/projects/1456075"
REMOTE = "https://lab.ssafy.com/s15-final/S15P31F104.git"
CONTEXT = "flyway-guard"
REVIEW_FILE = Path("/etc/f104-reviewed-migrations.sha256")
MAX_RESPONSE = 2 * 1024 * 1024


class ApiError(GuardError):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


class GitLabClient:
    def __init__(self, token: str, opener=None):
        if not token or any(c.isspace() for c in token):
            raise ApiError("GITLAB_AUTH_REQUIRED")
        self._token = token
        self._opener = opener or urllib.request.build_opener(NoRedirect())

    def _request(self, method: str, path: str, body=None):
        if not path.startswith("/") or "\r" in path or "\n" in path or path.startswith("//"):
            raise ApiError("INVALID_API_PATH")
        payload = None if body is None else json.dumps(body).encode()
        url = "https://lab.ssafy.com/api/v4/user" if method == "GET" and path == "/user" else API + path
        request = urllib.request.Request(url, data=payload, method=method,
            headers={"PRIVATE-TOKEN": self._token, "Content-Type": "application/json", "Accept": "application/json"})
        for attempt in range(3):
            try:
                with self._opener.open(request, timeout=15) as response:
                    if response.status not in (200, 201):
                        raise ApiError("GITLAB_HTTP_" + str(response.status))
                    raw = response.read(MAX_RESPONSE + 1)
                    headers = response.headers
                if len(raw) > MAX_RESPONSE:
                    raise ApiError("GITLAB_RESPONSE_LIMIT")
                try:
                    return json.loads(raw), headers
                except (ValueError, UnicodeDecodeError) as exc:
                    raise ApiError("GITLAB_INVALID_JSON") from exc
            except urllib.error.HTTPError as exc:
                if exc.code == 409 and method == "POST" and attempt < 2:
                    time.sleep(0.2)
                    continue
                raise ApiError("GITLAB_HTTP_" + str(exc.code)) from None
            except (urllib.error.URLError, TimeoutError, socket.timeout, OSError):
                raise ApiError("GITLAB_NETWORK_UNAVAILABLE") from None
        raise ApiError("GITLAB_STATUS_CONFLICT")

    def mr(self, iid: int) -> dict:
        if type(iid) is not int or iid <= 0:
            raise GuardError("INVALID_MR_ID")
        value, _ = self._request("GET", "/merge_requests/" + str(iid))
        if not isinstance(value, dict):
            raise ApiError("GITLAB_INVALID_MR")
        return value

    def target(self) -> str:
        value, _ = self._request("GET", "/repository/branches/develop")
        sha = value.get("commit", {}).get("id", "") if isinstance(value, dict) else ""
        if not isinstance(sha, str) or not SHA.fullmatch(sha):
            raise ApiError("GITLAB_INVALID_TARGET_SHA")
        return sha

    def open_mrs(self) -> list[dict]:
        result, page = [], 1
        while page <= 100:
            query = urllib.parse.urlencode({"state": "opened", "target_branch": "develop", "per_page": 100, "page": page})
            values, headers = self._request("GET", "/merge_requests?" + query)
            if not isinstance(values, list) or any(not isinstance(x, dict) for x in values):
                raise ApiError("GITLAB_INVALID_MR_LIST")
            result.extend(values)
            following = headers.get("X-Next-Page", "")
            if not following:
                return result
            if not str(following).isdigit() or int(following) != page + 1:
                raise ApiError("GITLAB_PAGINATION_INVALID")
            page += 1
        raise ApiError("GITLAB_PAGINATION_LIMIT")

    def user_id(self) -> int:
        value, _ = self._request("GET", "/user")
        ident = value.get("id") if isinstance(value, dict) else None
        if type(ident) is not int or ident <= 0:
            raise ApiError("GITLAB_INVALID_IDENTITY")
        return ident

    def statuses(self, sha: str, branch: str, pipeline: int) -> list[dict]:
        if not SHA.fullmatch(sha) or type(pipeline) is not int or pipeline <= 0:
            raise GuardError("INVALID_SOURCE_SHA")
        query = urllib.parse.urlencode({"name": CONTEXT, "ref": branch, "pipeline_id": pipeline,
                                        "sort": "desc", "order_by": "id", "per_page": 100})
        values, _ = self._request("GET", "/repository/commits/" + sha + "/statuses?" + query)
        if not isinstance(values, list):
            raise ApiError("GITLAB_INVALID_STATUS_LIST")
        return [x for x in values if isinstance(x, dict) and x.get("name") == CONTEXT and x.get("ref") == branch]

    def status(self, sha: str, branch: str, state: str, description: str, pipeline_id=None):
        if not SHA.fullmatch(sha) or state not in {"pending", "success", "failed"}:
            raise GuardError("INVALID_STATUS_REQUEST")
        body = {"state": state, "name": CONTEXT, "ref": branch, "description": description[:255]}
        if pipeline_id is not None:
            if type(pipeline_id) is not int or pipeline_id <= 0:
                raise GuardError("INVALID_PIPELINE_ID")
            body["pipeline_id"] = pipeline_id
        self._request("POST", "/statuses/" + sha, body)


@dataclass(frozen=True)
class ReviewSnapshot:
    hashes: frozenset[str]
    digest: str


@dataclass
class GateResult:
    iid: int
    sha: str
    base_sha: str
    status: str
    codes: list[str]


def ensure_origin(repo: Path):
    remote = _git(repo, "remote", "get-url", "origin").decode().strip()
    if remote not in (REMOTE, REMOTE.removesuffix(".git")):
        raise GuardError("UNTRUSTED_REMOTE")


def validate_mr(value: dict, iid: int) -> tuple[str, str]:
    if value.get("iid") != iid or value.get("state") != "opened" or value.get("source_project_id") != PROJECT \
            or value.get("target_project_id") != PROJECT or value.get("target_branch") != "develop":
        raise GuardError("INELIGIBLE_F104_MR")
    sha, branch = value.get("sha"), value.get("source_branch")
    if not isinstance(sha, str) or not SHA.fullmatch(sha):
        raise GuardError("INVALID_SOURCE_SHA")
    if not isinstance(branch, str) or not branch or len(branch) > 255 or branch == "develop" or any(ord(c) < 32 for c in branch):
        raise GuardError("INVALID_SOURCE_BRANCH")
    return sha, branch


def _pipeline_id(mr: dict, sha: str):
    pipeline = mr.get("head_pipeline")
    if isinstance(pipeline, dict) and pipeline.get("sha") == sha and type(pipeline.get("id")) is int and pipeline["id"] > 0:
        return pipeline["id"]
    return None


def _guard_digest() -> str:
    root = Path(__file__).resolve().parent
    return hashlib.sha256(b"".join((root / name).read_bytes() for name in
        ("migration_guard.py", "migration_sql_policy.py", "flyway_history_gate.py", "migration_mr_gate.py", "trigger_sql_policy.py"))).hexdigest()


def file_review_source(path: Path = REVIEW_FILE) -> ReviewSnapshot:
    data = read_protected_bytes(path, strict=True)
    return ReviewSnapshot(frozenset(parse_review_data(data)), hashlib.sha256(data).hexdigest())


def parse_review_export(data: bytes, now: dt.datetime | None = None) -> ReviewSnapshot:
    if len(data) > MAX_RESPONSE:
        raise GuardError("REVIEW_EXPORT_LIMIT")
    try:
        value = json.loads(data)
        if not isinstance(value, dict) or type(value.get("schema")) is not int or value["schema"] != 1 or value.get("status") != "ok":
            raise GuardError("REVIEW_AUTHORITY_UNAVAILABLE")
        stamp = dt.datetime.fromisoformat(value["generated_at"])
        if stamp.tzinfo is None:
            raise GuardError("INVALID_REVIEW_EXPORT_TIME")
        age = ((now or dt.datetime.now(dt.timezone.utc)) - stamp).total_seconds()
        if age > 90 or age < -5:
            raise GuardError("STALE_REVIEW_EXPORT")
        records = base64.b64decode(value["records_b64"], validate=True)
        if len(records) > 1024 * 1024 or hashlib.sha256(records).hexdigest() != value.get("source_sha256"):
            raise GuardError("INVALID_REVIEW_EXPORT_DIGEST")
        return ReviewSnapshot(frozenset(parse_review_data(records)), value["source_sha256"])
    except (ValueError, TypeError, KeyError) as exc:
        if isinstance(exc, GuardError):
            raise
        raise GuardError("INVALID_REVIEW_EXPORT") from None


def exported_review_source(path: Path) -> ReviewSnapshot:
    return parse_review_export(read_protected_bytes(path, strict=True, limit=MAX_RESPONSE))


def _freshness(client, iid, sha, target, review_source, reviews, pipeline=None) -> list[str]:
    fresh = client.mr(iid)
    fresh_sha, _ = validate_mr(fresh, iid)
    codes = []
    if fresh_sha != sha:
        codes.append("STALE_SOURCE")
    if pipeline is not None and _pipeline_id(fresh, sha) != pipeline:
        codes.append("STALE_PIPELINE")
    if client.target() != target:
        codes.append("STALE_TARGET")
    if review_source().digest != reviews.digest:
        codes.append("STALE_REVIEWS")
    return codes


def evaluate_mr(client: GitLabClient, repo: Path, iid: int, review_source: Callable[[], ReviewSnapshot],
                *, publish: bool = True, fetch: bool = False) -> GateResult:
    ensure_origin(repo)
    initial = client.mr(iid)
    sha, branch = validate_mr(initial, iid)
    target = client.target()
    pipeline = _pipeline_id(initial, sha)
    codes, reviews, inspected = [], None, False
    try:
        reviews = review_source()
        if not DIGEST.fullmatch(reviews.digest):
            raise GuardError("INVALID_REVIEW_SNAPSHOT")
    except GuardError as exc:
        codes.append(str(exc))
    fingerprint = "base=" + target + " reviews=" + (reviews.digest if reviews else "unavailable") + " guard=" + _guard_digest()
    try:
        if fetch and not codes:
            _git(repo, "fetch", "--no-tags", "origin", "refs/heads/develop:refs/remotes/origin/develop",
                "refs/merge-requests/" + str(iid) + "/head:refs/remotes/origin/mr/" + str(iid))
        if not codes:
            _, base = load_git_snapshot(repo, target)
            _, head = load_git_snapshot(repo, sha)
            if not base:
                raise GuardError("EMPTY_BASELINE")
            codes = sorted({f.code for f in check_snapshots(base, head, set(reviews.hashes))})
            changed = _freshness(client, iid, sha, target, review_source, reviews, pipeline)
            codes.extend(changed)
            # Even a transient input/API failure must publish a new failed result.
            # A later recovery in the final recheck cannot erase this poll's error.
            inspected = not changed
    except GuardError as exc:
        codes.append(str(exc))
    if publish:
        # Always inspect blobs first: public status metadata is never verification authority.
        if inspected and pipeline is not None:
            try:
                author = client.user_id()
                previous = client.statuses(sha, branch, pipeline)
                verdict = "failed" if codes else "success"
                description = fingerprint + " " + (codes[0] if codes else "PASS")
                if previous and previous[0].get("author", {}).get("id") == author \
                        and previous[0].get("status") == verdict \
                        and previous[0].get("description") == description:
                    changed = _freshness(client, iid, sha, target, review_source, reviews, pipeline)
                    if not changed:
                        return GateResult(iid, sha, target, verdict, sorted(set(codes)))
                    codes.extend(changed)
            except GuardError as exc:
                codes.append(str(exc))
        client.status(sha, branch, "pending", "Checking immutable migration history and protected review hashes", pipeline)
        try:
            if pipeline is None:
                # The first pending POST can create the external pipeline. Pin that new ID.
                current = client.mr(iid)
                current_sha, _ = validate_mr(current, iid)
                if current_sha != sha:
                    codes.append("STALE_SOURCE")
                else:
                    pipeline = _pipeline_id(current, sha)
            if reviews is not None:
                codes.extend(_freshness(client, iid, sha, target, review_source, reviews, pipeline))
        except GuardError as exc:
            codes.append(str(exc))
        status = "failed" if codes else "success"
        client.status(sha, branch, status, fingerprint + " " + ("PASS" if not codes else codes[0]), pipeline)
    status = "failed" if codes else "success"
    return GateResult(iid, sha, target, status, sorted(set(codes)))


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, required=True)
    parser.add_argument("--iid", type=int)
    parser.add_argument("--reviews", type=Path, default=REVIEW_FILE)
    parser.add_argument("--review-export", type=Path, help="Fresh root-published public approval artifact (Jenkins)")
    parser.add_argument("--read-only", action="store_true", help="Do not create/update any GitLab status")
    parser.add_argument("--no-fetch", action="store_true")
    args = parser.parse_args(argv)
    try:
        client = GitLabClient(os.environ.get("F104_GITLAB_STATUS_TOKEN", ""))
        candidates = [{"iid": args.iid}] if args.iid is not None else client.open_mrs()
        failed = False
        for item in candidates:
            iid = item.get("iid")
            try:
                if type(iid) is not int or iid <= 0:
                    raise GuardError("INVALID_MR_ID")
                source = (lambda: exported_review_source(args.review_export)) if args.review_export else (lambda: file_review_source(args.reviews))
                result = evaluate_mr(client, args.repo, iid, source,
                    publish=not args.read_only, fetch=not args.no_fetch)
                print(json.dumps(asdict(result), sort_keys=True))
                failed = failed or result.status != "success"
            except (GuardError, OSError) as exc:
                print(json.dumps({"iid": iid if type(iid) is int else None,
                    "error": str(exc) if isinstance(exc, GuardError) else "LOCAL_READ_UNAVAILABLE"}))
                failed = True
        return 1 if failed else 0
    except (GuardError, OSError) as exc:
        # OSError messages/paths and external error bodies are never copied to logs.
        print(json.dumps({"error": str(exc) if isinstance(exc, GuardError) else "LOCAL_READ_UNAVAILABLE"}))
        return 2


if __name__ == "__main__":
    sys.exit(main())
