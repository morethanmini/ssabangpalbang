#!/usr/bin/env python3
"""F104 CD controller fixes (S15P31F104-228), applied in place on the production host as root.

Only the exact files reviewed on 2026-10-27 are patched (sha256 must match), with exact
replacements that must each occur once. Every patched file is syntax-checked (and the controller
self-tested) before an atomic replace; the original is kept next to it as <file>.before-228.
Running again after a successful patch reports ALREADY_PATCHED. Nothing else is touched.

Fixes
  f104-auto-deploy        1. The newest successful CI sha was skipped whenever the Jenkins
                             workspace HEAD had moved on (a newer running or failed build), so CD
                             stalled until another build succeeded. The sha only has to exist in
                             the Jenkins clone and be on develop (git archive works for any commit).
                          1b. The SQL policy rejected every CASCADE, including a new table's
                             FOREIGN KEY ... ON DELETE CASCADE (V68), which changes no data while
                             migrating. Only FK actions are exempted; DROP ... CASCADE stays blocked.
                          2. A failed release was retried every minute (timer OnUnitActiveSec=1min):
                             deploy, fail, roll back, again. A sha whose release failed after
                             staging is now skipped until a new CI success or --retry-failed.
                          5. A newer CI success during a release cancelled it (after the image
                             builds, and again before migrating), so with frequent develop merges
                             no release ever finished. The pinned sha is kept while it is still a
                             SUCCESS build with its .ready file; the next timer run moves on to the
                             newer success. Running or failed builds are still never selected.
  f104-deploy-app         3. 150 s health wait was shorter than a cold Spring start with
                             migrations; now 360 s.
  f104-cd-services-worker 4. "CI busy" matched the idle Gradle daemon (its command line contains
                             org.gradle.launcher), which lives for hours after a build and blocked
                             AI image staging. Busy now means a running wrapper or test executor.
"""
import argparse
import ast
import hashlib
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

AUTO_DEPLOY = '/usr/local/sbin/f104-auto-deploy'
DEPLOY_APP = '/usr/local/sbin/f104-deploy-app'
SERVICES_WORKER = '/usr/local/sbin/f104-cd-services-worker'

TARGETS = {
    AUTO_DEPLOY: {
        'original': 'e6c2c4853b2fca1d41477e3a06273bdb107e7f405bb82fbdbb05f612392aa0db',
        'kind': 'python',
        'edits': [
            ("AUTO_SAFE_MIGRATIONS = Path('/etc/f104-auto-additive-migrations.enabled')\n",
             "AUTO_SAFE_MIGRATIONS = Path('/etc/f104-auto-additive-migrations.enabled')\n"
             "# S15P31F104-228: set once AI/admin staging passed, i.e. a later failure is a release failure.\n"
             "STATE = {'staged': False}\n"),
            ("    # Recheck source object in the currently checked-out Jenkins repository.\n"
             "    x = out(['docker', 'exec', J, 'git', '-C', W, 'rev-parse', 'HEAD'], timeout=20)\n"
             "    if x != sha:\n"
             "        say('NEW_JENKINS_BUILD_OR_WORKSPACE_REVISION=' + x[:12])\n"
             "        say('AUTO_RELEASE_WILL_RETRY_AT_NEXT_TIMER')\n"
             "        return None\n",
             "    # S15P31F104-228: the tested commit must exist in the Jenkins clone and be on develop.\n"
             "    # The workspace HEAD may already be a newer running or failed build; that must not\n"
             "    # block the newest successful release (git archive below works for any commit).\n"
             "    if cmd(['docker', 'exec', J, 'git', '-C', W, 'cat-file', '-e', sha + '^{commit}'],\n"
             "           check=False, timeout=20).returncode:\n"
             "        fail('CI_SHA_NOT_IN_JENKINS_CLONE_' + sha[:12])\n"
             "    if cmd(['docker', 'exec', J, 'git', '-C', W, 'merge-base', '--is-ancestor', sha,\n"
             "            'refs/remotes/origin/develop'], check=False, timeout=20).returncode:\n"
             "        fail('CI_SHA_NOT_ON_DEVELOP_' + sha[:12])\n"),
            ("        if any(re.search(p, norm, re.I | re.S) for p in prohibited):\n",
             "        # S15P31F104-228: a foreign key's ON DELETE/UPDATE CASCADE changes no data while migrating\n"
             "        # (V68 apartment_review_pending); DROP ... CASCADE and TRUNCATE stay blocked.\n"
             "        checked = re.sub(r'\\bON\\s+(?:DELETE|UPDATE)\\s+CASCADE\\b', ' ', norm, flags=re.I)\n"
             "        if any(re.search(p, checked, re.I | re.S) for p in prohibited):\n"),
            ("def migration_source(sha, dest):\n",
             "def ci_sha_still_valid(volume, sha):\n"
             "    # S15P31F104-228: a release pinned to sha stays valid while sha is still a SUCCESS build with\n"
             "    # its .ready file. A newer success does not cancel it; the next timer run deploys the newer one.\n"
             "    ready = volume / 'f104-cd' / 'requests' / (sha + '.ready')\n"
             "    if not ready.is_file() or ready.is_symlink() or ready.read_text().strip() != sha:\n"
             "        return False\n"
             "    for p in (volume / 'jobs' / 'F104-backend-ci' / 'builds').glob('*/archive/.f104-ci-sha'):\n"
             "        if p.is_file() and not p.is_symlink() and p.read_text().strip() == sha:\n"
             "            bx = p.parents[1] / 'build.xml'\n"
             "            if bx.is_file() and '<result>SUCCESS</result>' in bx.read_text(errors='replace'):\n"
             "                return True\n"
             "    return False\n"
             "\n"
             "\n"
             "def migration_source(sha, dest):\n", 'v2'),
            ("        if ci_sha(volume) != sha:\n"
             "            fail('CI_REVISION_MOVED_DURING_BOOTSTRAP')\n",
             "        if not ci_sha_still_valid(volume, sha):\n"
             "            fail('CI_RELEASE_NO_LONGER_VALID_' + sha[:12])\n", 'v2'),
            ("        if db_version(PG, user, database) != curr_v or ci_sha(volume) != sha:\n",
             "        if db_version(PG, user, database) != curr_v or not ci_sha_still_valid(volume, sha):\n", 'v2'),
            ("    # Recheck selected successful SHA after long image builds.\n"
             "    selected = ci_sha(volume)\n"
             "    if selected != sha:\n"
             "        say('NEW_SUCCESSFUL_CI_DETECTED_DEPLOY_RETRY_NEXT_TIMER')\n"
             "        return 0\n",
             "    # S15P31F104-228: keep the pinned release after long image builds unless it stopped being valid.\n"
             "    if not ci_sha_still_valid(volume, sha):\n"
             "        fail('CI_RELEASE_NO_LONGER_VALID_' + sha[:12])\n", 'v2'),
            ("    say('AI_IMAGE_STAGING=PASS')\n",
             "    STATE['staged'] = True\n"
             "    say('AI_IMAGE_STAGING=PASS')\n"),
            ("    if mode not in ('--once', '--bootstrap-db', '--check'):\n",
             "    if mode not in ('--once', '--retry-failed', '--bootstrap-db', '--check'):\n"),
            ("        release(sha, volume)\n",
             "        # S15P31F104-228: no minute-by-minute deploy/rollback loop for a failed sha.\n"
             "        marker = STATUS / (sha + '.auto.release.failed')\n"
             "        if mode == '--retry-failed':\n"
             "            marker.unlink(missing_ok=True)\n"
             "        elif marker.exists():\n"
             "            say('AUTO_RELEASE_SKIPPED_FAILED_SHA=' + sha)\n"
             "            say('RETRY_AFTER_FIX=sudo /usr/local/sbin/f104-auto-deploy --retry-failed')\n"
             "            return\n"
             "        try:\n"
             "            release(sha, volume)\n"
             "        except SystemExit as e:\n"
             "            if e.code and STATE['staged']:\n"
             "                marker.write_text('SHA=' + sha + '\\nUTC='\n"
             "                                  + datetime.datetime.now(datetime.timezone.utc).isoformat() + '\\n')\n"
             "                os.chmod(marker, 0o600)\n"
             "                say('AUTO_RELEASE_FAILED_MARKER=' + str(marker))\n"
             "            raise\n"),
        ],
    },
    DEPLOY_APP: {
        'original': '57220aae87c43a65bcc794059bdbacdb9e20c0cf8de346b6b0564547a81c0e51',
        'kind': 'bash',
        'edits': [
            ("for i in $(seq 1 30); do\n",
             "for i in $(seq 1 72); do  # S15P31F104-228: up to 360 s for a cold start with migrations\n"),
        ],
    },
    SERVICES_WORKER: {
        'original': '3f235f09129de820d6ad7dc98eecc2fb9a4c84c0b989c4238a77d7e7ac273d5b',
        'kind': 'bash',
        'edits': [
            ("grep -Eiq 'GradleDaemon|org.gradle.launcher|npm (ci|test)|vitest'",
             "grep -Eiq 'GradleWrapperMain|Gradle Test Executor|npm (ci|test)|vitest'"),
        ],
    },
}


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def apply(text: str, edits):
    for old, new, *_ in edits:
        count = text.count(old)
        if count != 1:
            raise ValueError(f'expected exactly one occurrence, found {count}: {old.splitlines()[0][:70]!r}')
        text = text.replace(old, new)
    return text


def check(path: Path, kind: str):
    if kind == 'python':
        ast.parse(path.read_text(encoding='utf-8'), filename=str(path))
        r = subprocess.run([sys.executable, str(path), '--self-test'], capture_output=True, text=True, timeout=60)
        if r.returncode or 'SELF_TEST=PASS' not in r.stdout:
            raise ValueError('self-test failed: ' + (r.stdout + r.stderr).strip()[-200:])
    else:
        r = subprocess.run(['bash', '-n', str(path)], capture_output=True, text=True, timeout=30)
        if r.returncode:
            raise ValueError('bash -n failed: ' + r.stderr.strip()[-200:])


def patch(path_str: str, spec, dry_run: bool):
    path = Path(path_str)
    backup = Path(path_str + '.before-228')
    current = path.read_bytes()
    current_sha = sha256(current)
    if current_sha == spec['original']:
        patched = apply(current.decode('utf-8'), spec['edits']).encode('utf-8')
    else:
        # Already patched by this or the first release (edits without the 'v2' tag): recompute from
        # the reviewed original kept in the backup, never from bytes we did not write.
        if not (backup.is_file() and sha256(backup.read_bytes()) == spec['original']):
            raise ValueError(f'{path} changed since review (sha256 {current_sha}); not patched')
        original = backup.read_text(encoding='utf-8')
        patched = apply(original, spec['edits']).encode('utf-8')
        if patched == current:
            print(f'CONTROLLER_FILE={path} ALREADY_PATCHED SHA256={current_sha}')
            return current_sha
        first_release = [e for e in spec['edits'] if len(e) == 2]
        if apply(original, first_release).encode('utf-8') != current:
            raise ValueError(f'{path} changed since review (sha256 {current_sha}); not patched')
        print(f'CONTROLLER_FILE={path} UPGRADING_FROM_FIRST_PATCH SHA256={current_sha}')
    st = path.stat()
    fd, tmp_name = tempfile.mkstemp(prefix='.' + path.name + '.', dir=str(path.parent))
    tmp = Path(tmp_name)
    try:
        with os.fdopen(fd, 'wb') as handle:
            handle.write(patched)
        os.chmod(tmp, st.st_mode & 0o7777)
        if hasattr(os, 'chown'):  # always on the Linux host; absent where the unit tests run on Windows
            os.chown(tmp, st.st_uid, st.st_gid)
        check(tmp, spec['kind'])
        if dry_run:
            print(f'CONTROLLER_FILE={path} DRY_RUN_OK SHA256={sha256(patched)}')
            return sha256(patched)
        if not backup.exists():
            shutil.copy2(path, backup)
        os.replace(tmp, path)
    finally:
        tmp.unlink(missing_ok=True)
    print(f'CONTROLLER_FILE={path} PATCHED SHA256={sha256(patched)} BACKUP={backup}')
    return sha256(patched)


def main(argv=None):
    parser = argparse.ArgumentParser(description='F104 CD controller fixes (S15P31F104-228)')
    parser.add_argument('--dry-run', action='store_true', help='patch and check temp copies only')
    parser.add_argument('--reviewed-hash-file', help='where to record the patched f104-auto-deploy sha256')
    args = parser.parse_args(argv)
    if os.geteuid() != 0:
        print('CONTROLLER_PATCH=FAIL REASON=MUST_RUN_AS_ROOT')
        return 1
    hashes = {}
    try:
        for path, spec in TARGETS.items():
            hashes[path] = patch(path, spec, args.dry_run)
    except (OSError, ValueError, subprocess.SubprocessError) as exc:
        print(f'CONTROLLER_PATCH=FAIL REASON={type(exc).__name__}: {exc}')
        return 1
    if args.reviewed_hash_file and not args.dry_run:
        Path(args.reviewed_hash_file).write_text(hashes[AUTO_DEPLOY] + '\n')
    print('CONTROLLER_REVIEWED_SHA256=' + hashes[AUTO_DEPLOY])
    print('CONTROLLER_PATCH=PASS')
    return 0


if __name__ == '__main__':
    sys.exit(main())
