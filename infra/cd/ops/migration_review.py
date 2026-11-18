#!/usr/bin/env python3
"""Operator-only exact MR-blob review registration. Never called by the CI worker.

An operator must read the SQL first and explicitly supply --confirm-reviewed.
No SQL is executed; the existing root-owned CD approval list is appended only.
"""
import argparse
import datetime
import hashlib
import os
from pathlib import Path
import re
import stat
import sys

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
from migration_guard import DIGEST, NAME, SHA, GuardError, load_git_snapshot, load_reviews  # noqa: E402
from migration_mr_gate import REVIEW_FILE, ensure_origin  # noqa: E402
from migration_sql_policy import inspect_sql  # noqa: E402


def validate_candidate(repo: Path, base_ref: str, head_ref: str, filename: str, expected: str) -> str:
    ensure_origin(repo)
    if not NAME.fullmatch(filename) or not DIGEST.fullmatch(expected):
        raise GuardError("INVALID_REVIEW_REQUEST")
    _, base = load_git_snapshot(repo, base_ref)
    _, head = load_git_snapshot(repo, head_ref)
    if filename not in head or filename in base:
        raise GuardError("REVIEW_REQUIRES_NEW_MR_FILE")
    data = head[filename]
    digest = hashlib.sha256(data).hexdigest()
    if digest != expected:
        raise GuardError("REVIEW_HASH_MISMATCH")
    try:
        sql = data.decode("utf-8-sig")
    except UnicodeDecodeError:
        raise GuardError("INVALID_UTF8") from None
    if inspect_sql(sql, reviewed=True):
        raise GuardError("REVIEW_POLICY_REJECTED")
    return digest


def append_review(path: Path, digest: str, filename: str, iid: int, source_sha: str, reviewer: str) -> bool:
    if os.name != "posix":
        raise GuardError("REVIEW_TRUST_REQUIRES_POSIX")
    if not DIGEST.fullmatch(digest) or not NAME.fullmatch(filename) or type(iid) is not int or iid <= 0 \
            or not SHA.fullmatch(source_sha) or not re.fullmatch(r"[A-Za-z0-9._-]{1,80}", reviewer):
        raise GuardError("INVALID_REVIEW_REQUEST")
    import fcntl
    try:
        if path.is_symlink():
            raise GuardError("UNTRUSTED_REVIEW_FILE")
        fd = os.open(path, os.O_RDWR | os.O_APPEND | getattr(os, "O_NOFOLLOW", 0))
        with os.fdopen(fd, "r+b") as stream:
            fcntl.flock(stream.fileno(), fcntl.LOCK_EX)
            info = os.fstat(stream.fileno())
            if not stat.S_ISREG(info.st_mode) or info.st_uid != 0 or info.st_mode & 0o022 or info.st_size > 1024 * 1024:
                raise GuardError("UNTRUSTED_REVIEW_FILE")
            if digest in load_reviews(path, strict=True):
                return False
            previous = stream.read()
            stamp = datetime.datetime.now(datetime.timezone.utc).isoformat()
            line = f"{digest}  {filename}  reviewed={stamp} mr={iid} source={source_sha} by={reviewer}\n"
            stream.write((b"\n" if previous and not previous.endswith(b"\n") else b"") + line.encode())
            stream.flush()
            os.fsync(stream.fileno())
        return True
    except OSError:
        raise GuardError("REVIEW_FILE_WRITE_UNAVAILABLE") from None


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, required=True)
    parser.add_argument("--mr", type=int, required=True)
    parser.add_argument("--source-sha", required=True)
    parser.add_argument("--filename", required=True)
    parser.add_argument("--sha256", required=True)
    parser.add_argument("--reviewed-by", required=True)
    parser.add_argument("--confirm-reviewed", action="store_true")
    args = parser.parse_args(argv)
    try:
        if not args.confirm_reviewed or not SHA.fullmatch(args.source_sha) or args.mr <= 0:
            raise GuardError("EXPLICIT_REVIEW_CONFIRMATION_REQUIRED")
        ref = "refs/remotes/origin/mr/" + str(args.mr)
        current, _ = load_git_snapshot(args.repo, ref)
        if current != args.source_sha:
            raise GuardError("REVIEW_SOURCE_CHANGED")
        digest = validate_candidate(args.repo, "origin/develop", current, args.filename, args.sha256)
        added = append_review(REVIEW_FILE, digest, args.filename, args.mr, current, args.reviewed_by)
        print("REVIEW_RECORD=" + ("ADDED" if added else "ALREADY_PRESENT"))
        print("REVIEW_SHA256=" + digest)
        return 0
    except GuardError as exc:
        print("REVIEW_RECORD=BLOCKED CODE=" + str(exc))
        return 1


if __name__ == "__main__":
    sys.exit(main())
