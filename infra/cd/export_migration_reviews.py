#!/usr/bin/env python3
"""Root-only publisher of public review hashes; no GitLab token, SQL or DB access.

This separate oneshot leaves the existing Jenkins CI/CD workers untouched. The
destination is a root-owned artifact, never an MR-controlled workspace file.
"""
import base64
import datetime as dt
import hashlib
import json
import subprocess
import sys

from migration_guard import GuardError, parse_review_data, read_protected_bytes
from pathlib import Path

REVIEW_FILE = Path("/etc/f104-reviewed-migrations.sha256")
JENKINS = "f104-jenkins-v2"
# Only this fixed program and public JSON are sent to the Jenkins container.
PUBLISH = """import os, pathlib, stat, sys, tempfile
root=pathlib.Path('/opt/f104-migration-guard')
if not root.is_dir() or root.is_symlink() or root.stat().st_uid!=0 or root.stat().st_mode & 0o022:
    raise SystemExit(2)
data=sys.stdin.buffer.read(2*1024*1024+1)
if len(data)>2*1024*1024: raise SystemExit(2)
fd,name=tempfile.mkstemp(prefix='.review-export-',dir=root)
try:
    with os.fdopen(fd,'wb') as out:
        out.write(data); out.flush(); os.fsync(out.fileno()); os.fchmod(out.fileno(),0o644)
    os.replace(name,root/'review-snapshot.json')
finally:
    if os.path.exists(name): os.unlink(name)
"""


def export_payload(records: bytes, now: dt.datetime | None = None) -> bytes:
    parse_review_data(records)
    value = {"schema": 1, "status": "ok", "generated_at": (now or dt.datetime.now(dt.timezone.utc)).isoformat(),
             "source_sha256": hashlib.sha256(records).hexdigest(), "records_b64": base64.b64encode(records).decode("ascii")}
    return json.dumps(value, sort_keys=True).encode()


def main() -> int:
    failed = False
    try:
        payload = export_payload(read_protected_bytes(REVIEW_FILE, strict=True))
    except GuardError:
        failed = True
        payload = json.dumps({"schema": 1, "status": "error", "generated_at": dt.datetime.now(dt.timezone.utc).isoformat()}).encode()
    try:
        result = subprocess.run(["docker", "exec", "-i", "--user", "0", JENKINS, "python3", "-c", PUBLISH],
                                input=payload, capture_output=True, timeout=10)
    except (OSError, subprocess.TimeoutExpired):
        print("REVIEW_EXPORT=DELIVERY_UNAVAILABLE")
        return 2
    if result.returncode:
        print("REVIEW_EXPORT=DELIVERY_UNAVAILABLE")
        return 2
    print("REVIEW_EXPORT=" + ("AUTHORITY_UNAVAILABLE" if failed else "PASS"))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
