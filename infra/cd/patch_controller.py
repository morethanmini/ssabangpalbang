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
                          6. (v3) A failed health/image wait now says which condition failed
                             (HEALTH_CHECK_FAILED=<container> REASON=IMAGE_MISMATCH|CONTAINER_EXITED|
                             UNHEALTHY|NOT_HEALTHY_IN_210S|GMS_KEY_MISMATCH, with image ids, exit
                             code, OOM flag and the last probe). The failed app/AI container log is
                             kept (status/<sha>.auto-{app,ai}-container.log, mode 600) before the
                             rollback recreates the container, and a backend tag rebuilt during the
                             release is reported (APP_TAG_REBUILT_DURING_DEPLOY).
  f104-deploy-app         3. 150 s health wait was shorter than a cold Spring start with
                             migrations; now 360 s.
                          7. (v3) Cause of APP_AUTO_RELEASE_IMAGE_OR_HEALTH_FAILED on 2026-10-27
                             (#48 d234e94, #49 ad67eb5): f104-auto-deploy builds
                             ssabangpalbang-backend:f104-<sha12> and records its image id, then this
                             script built the same tag again. With BuildKit provenance attestations
                             (containerd image store) every build gets a new image id even when fully
                             cached, so the healthy container ran an id other than the recorded one
                             and the controller's image check failed. The image already built for
                             this exact sha (revision label) is reused; the build runs only when no
                             such image exists. A failed health wait keeps the container state and
                             log before the rollback.
                          8. (v4) The account-deletion public URL check accepted only
                             https://k15f104.p.ssafy.io. INF-003 (S15P31F104-130) moves it to
                             https://ssabangpalbang.kr, which would fail every later release
                             (CD_BLOCKED_ACCOUNT_DELETION_ENV). Exactly these two URLs pass.
  f104-auto-deploy (v4)   9. Any dollar-quoted SQL stopped every later release for good
                             (DOLLAR_QUOTED_SQL_REQUIRES_REVIEW; V76 trigger function, 2026-10-27) with no
                             way to record the review it asks for. A file whose exact sha256 is in the
                             root-owned /etc/f104-reviewed-migrations.sha256 may contain body-only
                             CREATE FUNCTION f() RETURNS TRIGGER LANGUAGE plpgsql and plain CREATE TRIGGER
                             ... EXECUTE FUNCTION f() statements; the rest of the file meets every
                             existing rule, and the isolated restore/Flyway/row-count rehearsal still runs.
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
            ('def try_health(name, expected_imgid, *, key=None):\n'
             '    for _ in range(42):\n'
             '        x = inspect(name)\n'
             "        curhealth = (x['State'].get('Health') or {}).get('Status', '')\n"
             "        if x['Image'] == expected_imgid and x['State']['Status'] == 'running' and curhealth == 'healthy':\n"
             "            if key is None or envmap(x['Config'].get('Env')).get('GMS_KEY') == key:\n"
             '                return True\n'
             "        if x['State']['Status'] in ('dead', 'exited') or curhealth == 'unhealthy':\n"
             '            return False\n'
             '        time.sleep(5)\n'
             '    return False\n',
             'def try_health(name, expected_imgid, *, key=None):\n'
             '    x = {}\n'
             '    for _ in range(42):\n'
             '        x = inspect(name)\n'
             "        curhealth = (x['State'].get('Health') or {}).get('Status', '')\n"
             "        if x['Image'] == expected_imgid and x['State']['Status'] == 'running' and curhealth == 'healthy':\n"
             "            if key is None or envmap(x['Config'].get('Env')).get('GMS_KEY') == key:\n"
             '                return True\n'
             "        if x['State']['Status'] in ('dead', 'exited') or curhealth == 'unhealthy':\n"
             '            break\n'
             '        time.sleep(5)\n'
             '    health_failure(name, expected_imgid, x)\n'
             '    return False\n'
             '\n'
             '\n'
             'def health_failure(name, expected_imgid, x):\n'
             '    # S15P31F104-228: name the condition that failed instead of one generic STOP code.\n'
             "    state = x.get('State') or {}\n"
             "    health = state.get('Health') or {}\n"
             "    if x.get('Image') != expected_imgid:\n"
             "        reason = 'IMAGE_MISMATCH'\n"
             "    elif state.get('Status') in ('dead', 'exited'):\n"
             "        reason = 'CONTAINER_EXITED'\n"
             "    elif health.get('Status') == 'unhealthy':\n"
             "        reason = 'UNHEALTHY'\n"
             "    elif state.get('Status') != 'running' or health.get('Status') != 'healthy':\n"
             "        reason = 'NOT_HEALTHY_IN_210S'\n"
             '    else:\n'
             "        reason = 'GMS_KEY_MISMATCH'\n"
             "    say('HEALTH_CHECK_FAILED=' + name + ' REASON=' + reason\n"
             "        + ' EXPECTED_IMAGE=' + expected_imgid[7:19] + ' ACTUAL_IMAGE=' + str(x.get('Image') or '')[7:19]\n"
             "        + ' CONFIG_IMAGE=' + str((x.get('Config') or {}).get('Image'))\n"
             "        + ' STATUS=' + str(state.get('Status')) + ' HEALTH=' + str(health.get('Status'))\n"
             "        + ' EXIT_CODE=' + str(state.get('ExitCode')) + ' OOM_KILLED=' + str(state.get('OOMKilled'))\n"
             "        + ' RESTARTS=' + str(x.get('RestartCount')))\n"
             "    probe = (health.get('Log') or [{}])[-1]\n"
             '    if probe:\n'
             "        say('LAST_HEALTH_PROBE=' + name + ' EXIT=' + str(probe.get('ExitCode'))\n"
             "            + ' OUTPUT=' + ' '.join(str(probe.get('Output') or '').split())[:200])\n"
             '\n'
             '\n'
             'def keep_container_log(name, filename):\n'
             '    # S15P31F104-228: the rollback recreates the container and drops its log; keep it (mode 600).\n'
             '    try:\n'
             '        p = tempfile_log(STATUS / filename)\n'
             "        with open(p, 'ab') as f:\n"
             "            subprocess.run(['docker', 'logs', '--tail', '400', '--timestamps', name],\n"
             '                           stdout=f, stderr=subprocess.STDOUT, timeout=30)\n'
             "        say('FAILED_CONTAINER_LOG=' + str(p))\n"
             '    except (OSError, subprocess.SubprocessError):\n'
             "        say('FAILED_CONTAINER_LOG=UNAVAILABLE')\n", 'v3'),
            ("    log = tempfile_log(STATUS / (sha + '.auto-app.log'))\n"
             '    try:\n'
             '        cmd([APP_DEPLOY, sha], timeout=2100, log=log)\n'
             '        if not try_health(APP, target_id):\n'
             "            fail('APP_AUTO_RELEASE_IMAGE_OR_HEALTH_FAILED')\n"
             '    except (Exception, SystemExit):\n'
             "        say('APP_AUTO_RELEASE_FAILED_ROLLBACK_START')\n",
             "    log = tempfile_log(STATUS / (sha + '.auto-app.log'))\n"
             "    say('APP_TARGET_IMAGE_ID=' + target_id)\n"
             '    try:\n'
             '        cmd([APP_DEPLOY, sha], timeout=2100, log=log)\n'
             '        # S15P31F104-228: f104-deploy-app must start the very image recorded above.\n'
             "        now_id = json.loads(docker('image', 'inspect', target).stdout)[0]['Id']\n"
             '        if now_id != target_id:\n'
             "            say('APP_TAG_REBUILT_DURING_DEPLOY=' + now_id)\n"
             '        if not try_health(APP, target_id):\n'
             "            fail('APP_AUTO_RELEASE_IMAGE_OR_HEALTH_FAILED')\n"
             '    except (Exception, SystemExit) as exc:\n'
             '        if not isinstance(exc, SystemExit):\n'
             "            say('APP_AUTO_RELEASE_EXCEPTION=' + type(exc).__name__)\n"
             "        say('APP_AUTO_RELEASE_FAILED_ROLLBACK_START')\n"
             "        say('APP_DEPLOY_LOG=' + str(log))\n"
             "        keep_container_log(APP, sha + '.auto-app-container.log')\n", 'v3'),
            ("        say('AI_DEPLOY_FAILED_ROLLBACK_START')\n",
             "        say('AI_DEPLOY_FAILED_ROLLBACK_START')\n"
             "        keep_container_log(AI, sha + '.auto-ai-container.log')\n", 'v3'),
            ("STATE = {'staged': False}\n",
             "STATE = {'staged': False}\n"
             '# S15P31F104-228 (v4): sha256 of migration files a person reviewed, "<sha256>  <file>" per line.\n'
             "REVIEWED_MIGRATIONS = Path('/etc/f104-reviewed-migrations.sha256')\n", 'v4'),
            ('def validate_sql(migrations, current):\n',
             'def reviewed_migration_hashes():\n'
             '    # S15P31F104-228 (v4): only a root-owned list nobody else can write counts as a review record.\n'
             '    p = REVIEWED_MIGRATIONS\n'
             '    if not p.is_file() or p.is_symlink():\n'
             '        return set()\n'
             '    st = p.stat()\n'
             '    if st.st_uid != 0 or stat.S_IMODE(st.st_mode) & 0o022:\n'
             "        say('REVIEWED_MIGRATIONS_FILE_IGNORED=NOT_ROOT_OWNED_OR_WRITABLE')\n"
             '        return set()\n'
             '    return {line.split()[0] for line in p.read_text().splitlines()\n'
             "            if line.strip() and not line.startswith('#') and re.fullmatch(r'[0-9a-f]{64}', line.split()[0])}\n"
             '\n'
             '\n'
             'def drop_reviewed_triggers(norm):\n'
             '    """For a reviewed file only: drop body-only trigger functions and plain triggers, keep the rest.\n'
             '\n'
             '    Every dollar-quoted body must belong to CREATE FUNCTION f() RETURNS TRIGGER LANGUAGE plpgsql\n'
             '    (the reviewer read the body), and every CREATE TRIGGER must be a plain row/statement trigger\n'
             '    calling such a function. Anything else stays in the text and meets the normal rules.\n'
             '    """\n'
             '    func = re.compile(r\'\\s*CREATE\\s+FUNCTION\\s+[\\w".]+\\s*\\(\\s*\\)\\s+RETURNS\\s+TRIGGER\\s+LANGUAGE\\s+plpgsql\\s+AS\\s*\', re.I | re.S)\n'
             '    trigger = re.compile(r\'\\s*CREATE\\s+TRIGGER\\s+[\\w"]+\\s+(?:BEFORE|AFTER)\\s+(?:INSERT|UPDATE|DELETE)\'\n'
             '                         r\'(?:\\s+OR\\s+(?:INSERT|UPDATE|DELETE))*\\s+ON\\s+[\\w".]+\\s+FOR\\s+EACH\\s+(?:ROW|STATEMENT)\'\n'
             '                         r\'\\s+EXECUTE\\s+FUNCTION\\s+[\\w".]+\\s*\\(\\s*\\)\\s*\', re.I | re.S)\n'
             '    kept = []\n'
             "    for m in re.finditer(r'\\$([A-Za-z_0-9]*)\\$.*?\\$\\1\\$', norm, re.S):\n"
             "        head = norm[:m.start()].rsplit(';', 1)[-1]\n"
             '        if not func.fullmatch(head):\n'
             '            return None\n'
             "    rest = re.sub(r'\\$([A-Za-z_0-9]*)\\$.*?\\$\\1\\$', ' ', norm, flags=re.S)\n"
             "    if re.search(r'\\$[A-Za-z_0-9]*\\$', rest):\n"
             '        return None\n'
             "    for statement in rest.split(';'):\n"
             '        if func.fullmatch(statement) or trigger.fullmatch(statement):\n'
             '            continue\n'
             '        kept.append(statement)\n'
             "    return ';'.join(kept)\n"
             '\n'
             '\n'
             'def validate_sql(migrations, current):\n', 'v4'),
            ("        if re.search(r'\\$[A-Za-z_0-9]*\\$', norm):\n"
             "            say('REVIEW_REQUIRED_MIGRATION=' + file.name)\n"
             "            fail('DOLLAR_QUOTED_SQL_REQUIRES_REVIEW')\n",
             "        if re.search(r'\\$[A-Za-z_0-9]*\\$', norm):\n"
             '            # S15P31F104-228 (v4): allowed only for a file whose exact bytes a person reviewed.\n'
             '            digest = hashlib.sha256(file.read_bytes()).hexdigest()\n'
             '            reduced = drop_reviewed_triggers(norm) if digest in reviewed_migration_hashes() else None\n'
             '            if reduced is None:\n'
             "                say('REVIEW_REQUIRED_MIGRATION=' + file.name + ' SHA256=' + digest)\n"
             "                fail('DOLLAR_QUOTED_SQL_REQUIRES_REVIEW')\n"
             "            say('HUMAN_REVIEWED_MIGRATION=' + file.name + ' SHA256=' + digest)\n"
             '            norm = reduced\n', 'v4'),
        ],
    },
    DEPLOY_APP: {
        'original': '57220aae87c43a65bcc794059bdbacdb9e20c0cf8de346b6b0564547a81c0e51',
        'kind': 'bash',
        'edits': [
            ('if e.get("SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL") != "https://k15f104.p.ssafy.io":\n',
             '# S15P31F104-228 (v4): INF-003 moves the public account-deletion URL to the official domain.\n'
             'if e.get("SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL") not in ("https://k15f104.p.ssafy.io", "https://ssabangpalbang.kr"):\n',
             'v4'),
            ("for i in $(seq 1 30); do\n",
             "for i in $(seq 1 72); do  # S15P31F104-228: up to 360 s for a cold start with migrations\n"),
            ('docker build --label "org.opencontainers.image.revision=$SHA" -t "$TAG" -f "$STAGE/backend/Dockerfile" "$STAGE/backend"\n',
             '# S15P31F104-228: start exactly the image f104-auto-deploy built and recorded for this sha. A second\n'
             '# build of the same tag gets a new image id (BuildKit provenance attestation), which failed the\n'
             '# controller image check after a healthy start. Build only when no image of this sha exists.\n'
             'if [[ "$(docker image inspect -f \'{{index .Config.Labels "org.opencontainers.image.revision"}}\' "$TAG" 2>/dev/null || true)" == "$SHA" ]]; then\n'
             '  echo "BACKEND_IMAGE_REUSED=$TAG"\n'
             'else\n'
             '  docker build --label "org.opencontainers.image.revision=$SHA" -t "$TAG" -f "$STAGE/backend/Dockerfile" "$STAGE/backend"\n'
             'fi\n'
             'echo "BACKEND_IMAGE_ID=$(docker image inspect -f \'{{.Id}}\' "$TAG")"\n', 'v3'),
            ("  echo 'APP_HEALTH_FAILED_ATTEMPTING_PREVIOUS_IMAGE'\n",
             '  # S15P31F104-228: say why, and keep the log; the rollback below replaces the container.\n'
             '  echo "APP_HEALTH_FAILED_STATE config_image=$IMAGE health=$HEALTH $(docker inspect ssabangpalbang-prod-app-1 --format \'status={{.State.Status}} exit={{.State.ExitCode}} oom={{.State.OOMKilled}} restarts={{.RestartCount}}\' 2>/dev/null || true) public_http=$(curl -s -o /dev/null -w \'%{http_code}\' --max-time 5 https://k15f104.p.ssafy.io/actuator/health || true)"\n'
             '  docker logs --tail 400 --timestamps ssabangpalbang-prod-app-1 > "$CFG/cd/status/$SHA.app-failed-container.log" 2>&1 || true\n'
             '  echo "APP_FAILED_CONTAINER_LOG=$CFG/cd/status/$SHA.app-failed-container.log"\n'
             "  echo 'APP_HEALTH_FAILED_ATTEMPTING_PREVIOUS_IMAGE'\n", 'v3'),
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


# v5 embeds the exact same bounded parser as the MR gate. The protected
# controller never imports policy from an application release/MR workspace.
_AUTO_TRIGGER_SOURCE = Path(__file__).with_name('trigger_sql_policy.py').read_text(encoding='utf-8')
_AUTO_CATALOG_CHECK = '''
def _at_verify_catalog(container, user, database, migrations, current, after=False):
    sources = [file.read_text(encoding='utf8') for version, file in migrations if version > current]
    try:
        query = automatic_trigger_catalog_sql(sources, after)
    except ValueError:
        fail('AUTO_TRIGGER_CATALOG_UNSAFE')
    if query is None:
        return
    if db_sql(container, user, database, 'SELECT pg_catalog.current_schema();').strip() != 'public':
        fail('AUTO_TRIGGER_CATALOG_UNSAFE')
    result = db_sql(container, user, database, query).strip().splitlines()
    if result != ['BEGIN', 'SET', 'AUTO_TRIGGER_CATALOG_PASS', 'ROLLBACK']:
        fail('AUTO_TRIGGER_CATALOG_UNSAFE')
    say('AUTOMATIC_TRIGGER_CATALOG=PASS')

'''
TARGETS[AUTO_DEPLOY]['edits'].extend([
    ('def drop_reviewed_triggers(norm):\n',
     _AUTO_TRIGGER_SOURCE + '\n' + _AUTO_CATALOG_CHECK + '\ndef drop_reviewed_triggers(norm):\n', 'v5'),
    ("        raw = file.read_text(encoding='utf8')\n"
     "        norm = mask_comments_and_literals(raw)\n",
     "        raw = file.read_text(encoding='utf8')\n"
     "        reduced_auto = reduce_automatic_triggers(raw)\n"
     "        if reduced_auto is None:\n"
     "            fail('UNSUPPORTED_TRIGGER_SQL_' + file.name)\n"
     "        automatic_trigger_ddl = reduced_auto != raw\n"
     "        norm = mask_comments_and_literals(reduced_auto)\n"
     "        if automatic_trigger_ddl and not any(t[0] != 'SYMBOL' or t[1] != ';' for t in _at_lex(reduced_auto)):\n"
     "            say('AUTOMATIC_TRIGGER_ONLY_MIGRATION=' + file.name)\n"
     "            continue\n", 'v5'),
    ("        if re.search(r'\\$[A-Za-z_0-9]*\\$', norm):\n"
     '            # S15P31F104-228 (v4): allowed only for a file whose exact bytes a person reviewed.\n'
     '            digest = hashlib.sha256(file.read_bytes()).hexdigest()\n'
     '            reduced = drop_reviewed_triggers(norm) if digest in reviewed_migration_hashes() else None\n'
     '            if reduced is None:\n'
     "                say('REVIEW_REQUIRED_MIGRATION=' + file.name + ' SHA256=' + digest)\n"
     "                fail('DOLLAR_QUOTED_SQL_REQUIRES_REVIEW')\n"
     "            say('HUMAN_REVIEWED_MIGRATION=' + file.name + ' SHA256=' + digest)\n"
     '            norm = reduced\n',
     "        if re.search(r'\\$[A-Za-z_0-9]*\\$', norm):\n"
     "            fail('UNSUPPORTED_DOLLAR_SQL_' + file.name)\n", 'v5'),
    ('        validate_sql(migrations, curr_v)\n',
     '        validate_sql(migrations, curr_v)\n'
     '        _at_verify_catalog(PG, user, database, migrations, curr_v)\n', 'v5'),
    ('def sandbox_flyway(sha, path, source_version, max_version, outdir, backup_file):\n',
     'def sandbox_flyway(sha, path, source_version, max_version, outdir, backup_file, migrations=()):\n', 'v5'),
    ('        ensure_data_preserved(counts, table_counts(sb, \'postgres\', \'postgres\'))\n',
     "        _at_verify_catalog(sb, 'postgres', 'postgres', migrations, source_version, after=True)\n"
     "        ensure_data_preserved(counts, table_counts(sb, 'postgres', 'postgres'))\n", 'v5'),
    ('        sandbox_flyway(sha, path, curr_v, max_v, outdir, backup)\n',
     '        sandbox_flyway(sha, path, curr_v, max_v, outdir, backup, migrations)\n', 'v5'),
    ("        say('PRODUCTION_DB_MIGRATION_START=' + str(curr_v) + '_TO_' + str(max_v))\n",
     "        _at_verify_catalog(PG, user, database, migrations, curr_v)\n"
     "        say('PRODUCTION_DB_MIGRATION_START=' + str(curr_v) + '_TO_' + str(max_v))\n", 'v5'),
])


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def release_level(edit) -> int:
    """Patch release that introduced an edit: untagged = 1 (first release), 'v2' = 2, 'v3' = 3, ..."""
    return int(edit[2][1:]) if len(edit) > 2 else 1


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
        # Already patched by this or an earlier release of this patch: recompute from the reviewed
        # original kept in the backup, never from bytes we did not write.
        if not (backup.is_file() and sha256(backup.read_bytes()) == spec['original']):
            raise ValueError(f'{path} changed since review (sha256 {current_sha}); not patched')
        original = backup.read_text(encoding='utf-8')
        patched = apply(original, spec['edits']).encode('utf-8')
        if patched == current:
            print(f'CONTROLLER_FILE={path} ALREADY_PATCHED SHA256={current_sha}')
            return current_sha
        levels = sorted({release_level(e) for e in spec['edits']})
        for upto in reversed(levels[:-1]):
            if apply(original, [e for e in spec['edits'] if release_level(e) <= upto]).encode('utf-8') == current:
                print(f'CONTROLLER_FILE={path} UPGRADING_FROM_RELEASE_{upto} SHA256={current_sha}')
                break
        else:
            raise ValueError(f'{path} changed since review (sha256 {current_sha}); not patched')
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
