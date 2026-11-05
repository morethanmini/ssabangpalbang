#!/usr/bin/env python3
"""Read-only Flyway pre-merge guard. No SQL execution, migration repair or network mutation.

Use --base origin/develop --head HEAD. Git blobs, not worktree files, are checked.
An optional local review copy is advisory; CI must use --strict-reviews with a
protected root-owned record and an independently trusted installation of this code.
"""
import argparse
from dataclasses import asdict, dataclass
import hashlib
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import sys

from migration_sql_policy import inspect_sql

MIGRATIONS = "backend/src/main/resources/db/migration"
NAME = re.compile(r"V([0-9]+(?:[._][0-9]+)*)__([A-Za-z0-9][A-Za-z0-9_]*)\.sql\Z")
SHA = re.compile(r"[0-9a-f]{40}\Z")
DIGEST = re.compile(r"[0-9a-f]{64}\Z")
MAX_FILES, MAX_FILE_BYTES, MAX_TOTAL_BYTES = 1000, 2 * 1024 * 1024, 20 * 1024 * 1024


class GuardError(ValueError):
    """Sanitized code, never a Git/API/SQL response body."""


@dataclass(frozen=True)
class Finding:
    code: str
    path: str
    sha256: str = ""


def version_key(version: str) -> tuple[int, ...]:
    parts = [int(p) for p in re.split(r"[._]", version)]
    while len(parts) > 1 and parts[-1] == 0:
        parts.pop()
    return tuple(parts)


def check_snapshots(base: dict[str, bytes], head: dict[str, bytes], reviewed: set[str]) -> list[Finding]:
    findings: list[Finding] = []
    for path, data in sorted(base.items()):
        if path not in head or head[path] != data:
            findings.append(Finding("IMMUTABLE_MIGRATION_CHANGED", path, hashlib.sha256(data).hexdigest()))
    versions: dict[tuple[int, ...], str] = {}
    base_versions = [version_key(m.group(1)) for p in base if (m := NAME.fullmatch(p))]
    top = max(base_versions, default=())
    old_bodies = {hashlib.sha256(data).hexdigest() for data in base.values()}
    for path, data in sorted(head.items()):
        digest = hashlib.sha256(data).hexdigest()
        match = NAME.fullmatch(path)
        if not match:
            findings.append(Finding("UNSUPPORTED_MIGRATION_FILE", path, digest))
            continue
        key = version_key(match.group(1))
        if key in versions:
            findings.append(Finding("DUPLICATE_VERSION", path, digest))
        else:
            versions[key] = path
        if path in base:
            continue
        if key <= top:
            findings.append(Finding("OUT_OF_ORDER_VERSION", path, digest))
        if digest in old_bodies:
            findings.append(Finding("DUPLICATE_SCRIPT_BODY", path, digest))
        try:
            sql = data.decode("utf-8-sig")
        except UnicodeDecodeError:
            findings.append(Finding("INVALID_UTF8", path, digest))
            continue
        for code in inspect_sql(sql, reviewed=digest in reviewed):
            findings.append(Finding(code, path, digest))
    return findings


def _git(repo: Path, *args: str, data: bytes | None = None) -> bytes:
    try:
        result = subprocess.run(["git", "-C", str(repo), *args], input=data, capture_output=True, timeout=30)
    except (OSError, subprocess.TimeoutExpired) as exc:
        raise GuardError("GIT_READ_UNAVAILABLE") from exc
    if result.returncode:
        raise GuardError("GIT_REF_OR_OBJECT_UNAVAILABLE")
    return result.stdout


def load_git_snapshot(repo: Path, ref: str) -> tuple[str, dict[str, bytes]]:
    sha = _git(repo, "rev-parse", "--verify", "--end-of-options", ref + "^{commit}").decode().strip()
    if not SHA.fullmatch(sha):
        raise GuardError("INVALID_COMMIT_SHA")
    tree = _git(repo, "ls-tree", "-rz", sha, "--", MIGRATIONS + "/")
    entries = []
    for raw in tree.split(b"\0"):
        if not raw:
            continue
        try:
            metadata, raw_path = raw.split(b"\t", 1)
            mode, kind, oid = metadata.decode("ascii").split()
            path = raw_path.decode("utf-8")
        except (ValueError, UnicodeDecodeError) as exc:
            raise GuardError("INVALID_GIT_TREE") from exc
        if mode != "100644" or kind != "blob":
            raise GuardError("UNSUPPORTED_FILE_MODE")
        if not path.startswith(MIGRATIONS + "/"):
            raise GuardError("INVALID_MIGRATION_PATH")
        if path.lower().endswith(".sql"):
            entries.append((path[len(MIGRATIONS) + 1:], oid))
    if len(entries) > MAX_FILES:
        raise GuardError("MIGRATION_FILE_LIMIT")
    if not entries:
        return sha, {}
    query = ("\n".join(oid for _, oid in entries) + "\n").encode("ascii")
    sizes = _git(repo, "cat-file", "--batch-check=%(objectname) %(objecttype) %(objectsize)", data=query).splitlines()
    if len(sizes) != len(entries):
        raise GuardError("INVALID_GIT_OBJECTS")
    total = 0
    for (_, oid), line in zip(entries, sizes):
        try:
            actual_oid, kind, count = line.decode("ascii").split()
            size = int(count)
        except (ValueError, UnicodeDecodeError) as exc:
            raise GuardError("INVALID_GIT_OBJECTS") from exc
        if actual_oid != oid or kind != "blob" or size < 0 or size > MAX_FILE_BYTES:
            raise GuardError("MIGRATION_SIZE_LIMIT")
        total += size
    if total > MAX_TOTAL_BYTES:
        raise GuardError("MIGRATION_SIZE_LIMIT")
    body = _git(repo, "cat-file", "--batch", data=query)
    offset, files = 0, {}
    for (path, oid), expected in zip(entries, sizes):
        end = body.find(b"\n", offset)
        if end < 0 or body[offset:end] != expected:
            raise GuardError("INVALID_GIT_OBJECTS")
        size = int(expected.rsplit(b" ", 1)[1])
        offset = end + 1
        files[path] = body[offset:offset + size]
        offset += size
        if body[offset:offset + 1] != b"\n":
            raise GuardError("INVALID_GIT_OBJECTS")
        offset += 1
    if offset != len(body):
        raise GuardError("INVALID_GIT_OBJECTS")
    return sha, files


def read_protected_bytes(path: Path, strict: bool = False, limit: int = 1024 * 1024) -> bytes:
    if strict and os.name != "posix":
        raise GuardError("REVIEW_TRUST_REQUIRES_POSIX")
    try:
        if path.is_symlink():
            raise GuardError("UNTRUSTED_REVIEW_FILE")
        fd = os.open(path, os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) | getattr(os, "O_NONBLOCK", 0))
        with os.fdopen(fd, "rb") as stream:
            info = os.fstat(stream.fileno())
            if not stat.S_ISREG(info.st_mode) or info.st_size > limit:
                raise GuardError("UNTRUSTED_REVIEW_FILE")
            if strict and (info.st_uid != 0 or info.st_mode & 0o022):
                raise GuardError("UNTRUSTED_REVIEW_FILE")
            data = stream.read(limit + 1)
            if len(data) > limit:
                raise GuardError("UNTRUSTED_REVIEW_FILE")
            return data
    except OSError as exc:
        raise GuardError("REVIEW_FILE_UNAVAILABLE") from exc


def parse_review_data(data: bytes) -> set[str]:
    try:
        text = data.decode("utf-8")
    except UnicodeDecodeError as exc:
        raise GuardError("INVALID_REVIEW_RECORD") from exc
    reviews = set()
    for raw in text.splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split()
        if len(parts) < 2 or not DIGEST.fullmatch(parts[0]) or not NAME.fullmatch(parts[1]):
            raise GuardError("INVALID_REVIEW_RECORD")
        reviews.add(parts[0])
    return reviews


def load_reviews(path: Path, strict: bool = False) -> set[str]:
    return parse_review_data(read_protected_bytes(path, strict))


def render_findings(findings: list[Finding]) -> str:
    return "\n".join(json.dumps(asdict(f), ensure_ascii=True, sort_keys=True) for f in findings)


def main(argv=None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--repo", type=Path, default=Path.cwd())
    parser.add_argument("--base", default="origin/develop")
    parser.add_argument("--head", default="HEAD")
    parser.add_argument("--reviews", type=Path)
    parser.add_argument("--strict-reviews", action="store_true")
    args = parser.parse_args(argv)
    try:
        if args.strict_reviews and args.reviews is None:
            raise GuardError("PROTECTED_REVIEW_FILE_REQUIRED")
        reviews = load_reviews(args.reviews, args.strict_reviews) if args.reviews else set()
        base_sha, base = load_git_snapshot(args.repo, args.base)
        head_sha, head = load_git_snapshot(args.repo, args.head)
        findings = check_snapshots(base, head, reviews)
    except GuardError as exc:
        print(json.dumps({"error": str(exc)}, ensure_ascii=True))
        print("MIGRATION_GUARD=ERROR")
        return 2
    print("BASE_SHA=" + base_sha)
    print("HEAD_SHA=" + head_sha)
    if args.reviews and not args.strict_reviews:
        print("REVIEW_AUTHORITY=LOCAL_ADVISORY_ONLY")
    if findings:
        print(render_findings(findings))
        print("NEXT_STEP=Restore existing files; use a new version; redesign unsupported SQL. Human hashes do not bypass the automatic trigger grammar. Never repair/rename applied migrations.")
    print("MIGRATION_GUARD=" + ("BLOCKED" if findings else "PASS"))
    return 1 if findings else 0


if __name__ == "__main__":
    sys.exit(main())
