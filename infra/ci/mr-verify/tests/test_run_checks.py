"""run_checks.sh with a fake docker and a real git fixture: gate, merge, which checks run, container isolation."""
import os
import shutil
import subprocess
from pathlib import Path

import pytest

SCRIPT = Path(__file__).resolve().parents[1] / 'run_checks.sh'
BASH = shutil.which('bash')
pytestmark = pytest.mark.skipif(not BASH, reason='bash not available')

FAKE_DOCKER = r'''#!/usr/bin/env bash
# Records every call. "create" prints an id (or fails with $FAKE_CREATE_FAIL), "cp -" swallows the tar,
# "start" exits with $FAKE_START_RC_<part> after $FAKE_START_SLEEP seconds (visible to "ps" meanwhile),
# inspect answers health/OOM queries, the network exists once created.
printf '%s\n' "$*" >> "$FAKE_DOCKER_LOG"
case "$1" in
  create)
    [ -n "${FAKE_CREATE_FAIL:-}" ] && exit 125
    for a in "$@"; do case "$a" in f104-mr-verify-*) echo "$a" > "$FAKE_DOCKER_LOG.last";; esac; done
    echo "cid-$(cat "$FAKE_DOCKER_LOG.last")" ;;
  cp) [ "$2" = - ] && cat > /dev/null; exit 0 ;;
  start)
    part=$(cut -d- -f4 "$FAKE_DOCKER_LOG.last")
    touch "$FAKE_DOCKER_LOG.running"
    sleep "${FAKE_START_SLEEP:-0}"
    rm -f "$FAKE_DOCKER_LOG.running"
    var="FAKE_START_RC_$part"
    exit "${!var:-0}" ;;
  ps) [ -e "$FAKE_DOCKER_LOG.running" ] && echo cid-running; exit 0 ;;
  inspect) case "$*" in *OOMKilled*) echo "${FAKE_OOM:-false}" ;; *) echo healthy ;; esac ;;
  network)
    case "$2" in
      inspect) [ -e "$FAKE_DOCKER_LOG.net" ] ;;
      create) touch "$FAKE_DOCKER_LOG.net" ;;
    esac
    exit $? ;;
esac
exit 0
'''


def git(cwd, *args):
    return subprocess.run(['git', '-C', str(cwd), '-c', 'user.name=t', '-c', 'user.email=t@t', *args],
                          check=True, capture_output=True, text=True).stdout.strip()


@pytest.fixture
def env(tmp_path):
    bin_dir = tmp_path / 'bin'
    bin_dir.mkdir()
    (bin_dir / 'docker').write_text(FAKE_DOCKER, newline='\n')
    os.chmod(bin_dir / 'docker', 0o755)
    meminfo = tmp_path / 'meminfo'
    meminfo.write_text('MemTotal:       16000000 kB\nMemAvailable:    8000000 kB\n')
    builds = tmp_path / 'jobs' / 'F104-backend-ci' / 'builds' / '131'
    builds.mkdir(parents=True)
    (builds / 'log').write_text('...\nFinished: SUCCESS\n')
    e = dict(os.environ, PATH=f'{bin_dir}{os.pathsep}{os.environ["PATH"]}', FAKE_DOCKER_LOG=str(tmp_path / 'docker.log'),
             MR_VERIFY_MEMINFO=str(meminfo), F104_JENKINS_JOB_DIR=str(tmp_path / 'jobs' / 'F104-backend-ci'),
             MR_VERIFY_HEALTH_CONTAINERS='app ai', MR_VERIFY_SAMPLE_SECONDS='1')
    e['_tmp'] = str(tmp_path)
    return e


def run(env, *args):
    p = subprocess.run([BASH, str(SCRIPT), *args], env=env, capture_output=True, text=True, encoding='utf-8')
    return p.returncode, p.stdout, p.stderr


def docker_calls(env):
    log = Path(env['FAKE_DOCKER_LOG'])
    return log.read_text().splitlines() if log.exists() else []


@pytest.fixture
def repo(tmp_path):
    """A clone-like repo: refs/remotes/origin/develop and refs/remotes/origin/mr-7, as the Jenkins checkout leaves them."""
    d = tmp_path / 'src'
    d.mkdir()
    git(d, 'init', '-q', '-b', 'develop')
    for path in ('backend/A.java', 'frontend/a.ts', 'docs/a.md'):
        (d / path).parent.mkdir(parents=True, exist_ok=True)
        (d / path).write_text('base\n')
    git(d, 'add', '-A')
    git(d, 'commit', '-q', '-m', 'base')
    git(d, 'update-ref', 'refs/remotes/origin/develop', 'HEAD')
    return d


def mr_commit(repo, files, base='refs/remotes/origin/develop'):
    git(repo, 'checkout', '-q', '--detach', base)
    for path, text in files.items():
        (repo / path).parent.mkdir(parents=True, exist_ok=True)
        (repo / path).write_text(text)
    git(repo, 'add', '-A')
    git(repo, 'commit', '-q', '-m', 'mr')
    sha = git(repo, 'rev-parse', 'HEAD')
    git(repo, 'update-ref', 'refs/remotes/origin/mr-7', sha)
    return sha


# ---- gate ----

def test_gate_opens_when_develop_ci_finished_and_memory_is_free(env):
    rc, out, _ = run(env, 'gate')
    assert (rc, out.strip()) == (0, 'GATE=OPEN AVAILABLE_MIB=7812')


def test_gate_waits_while_the_develop_ci_runs(env):
    newer = Path(env['F104_JENKINS_JOB_DIR']) / 'builds' / '132'
    newer.mkdir()
    (newer / 'log').write_text('Started by an SCM change\n[Pipeline] stage\n')
    rc, out, _ = run(env, 'gate')
    assert (rc, out.strip()) == (3, 'GATE=BUSY REASON=DEVELOP_CI_RUNNING')


def test_gate_waits_when_free_memory_is_below_the_minimum(env):
    Path(env['MR_VERIFY_MEMINFO']).write_text('MemAvailable:    2000000 kB\n')
    rc, out, _ = run(env, 'gate')
    assert rc == 3 and out.strip() == 'GATE=BUSY REASON=LOW_MEMORY AVAILABLE_MIB=1953 MIN_MIB=4096'


def test_gate_errors_when_meminfo_is_unreadable(env):
    env['MR_VERIFY_MEMINFO'] = str(Path(env['_tmp']) / 'missing')
    rc, out, _ = run(env, 'gate')
    assert (rc, out.strip()) == (2, 'GATE=ERROR REASON=MEMINFO_UNREADABLE')


# ---- prepare ----

def test_prepare_merges_the_mr_head_into_develop(env, repo):
    sha = mr_commit(repo, {'backend/A.java': 'changed\n'})
    rc, out, _ = run(env, 'prepare', str(repo), '7', sha)
    assert rc == 0 and out.startswith('PREPARE=MERGED ')
    assert git(repo, 'rev-parse', 'HEAD^2') == sha
    assert git(repo, 'rev-parse', 'HEAD^1') == git(repo, 'rev-parse', 'refs/remotes/origin/develop')


def test_prepare_reports_a_merge_conflict(env, repo):
    sha = mr_commit(repo, {'docs/a.md': 'mr side\n'})
    git(repo, 'checkout', '-q', '--detach', 'refs/remotes/origin/develop')
    (repo / 'docs/a.md').write_text('develop side\n')
    git(repo, 'commit', '-q', '-am', 'develop moved')
    git(repo, 'update-ref', 'refs/remotes/origin/develop', 'HEAD')
    rc, out, _ = run(env, 'prepare', str(repo), '7', sha)
    assert rc == 10 and out.startswith('PREPARE=MERGE_CONFLICT')
    assert git(repo, 'status', '--porcelain') == ''


def test_prepare_refuses_when_the_mr_moved_after_selection(env, repo):
    mr_commit(repo, {'backend/A.java': 'changed\n'})
    rc, out, _ = run(env, 'prepare', str(repo), '7', '0' * 40)
    assert rc == 11 and out.startswith('PREPARE=MR_MOVED')


# ---- check ----

def prepared(env, repo, files):
    sha = mr_commit(repo, files)
    assert run(env, 'prepare', str(repo), '7', sha)[0] == 0
    return sha


def creates(env):
    return [c for c in docker_calls(env) if c.startswith('create ')]


def test_backend_change_runs_only_the_backend_check_in_a_limited_container(env, repo):
    prepared(env, repo, {'backend/A.java': 'changed\n'})
    rc, out, _ = run(env, 'check', str(repo))
    assert rc == 0, out
    assert 'BACKEND=yes FRONTEND=no' in out and 'CHECK_backend=PASS' in out and 'CHECKS_RESULT=PASS' in out
    (create,) = creates(env)
    for flag in ('--network f104-mr-verify', '--memory 3072m', '--memory-swap 3072m', '--cpus 1.5',
                 '--pids-limit 2048', '--cap-drop ALL', '--security-opt no-new-privileges',
                 '--mount type=volume,src=f104-mr-verify-gradle,dst=/cache', '-w /src/backend',
                 'rm -rf /cache/gradle/init.d /cache/gradle/gradle.properties;',
                 '--init-script /tmp/mr-verify-init.gradle test'):
        assert flag in create
    calls = docker_calls(env)
    assert 'cp - cid-f104-mr-verify-backend' in '\n'.join(calls)
    assert ('network create --driver bridge --label com.ssabangpalbang.mr-verify=network '
            '-o com.docker.network.bridge.enable_icc=false f104-mr-verify') in calls
    assert 'HEALTH_BEFORE AVAILABLE_MIB=7812 app=healthy ai=healthy' in out
    assert 'HEALTH_AFTER ' in out


def test_frontend_change_runs_the_frontend_check(env, repo):
    prepared(env, repo, {'frontend/a.ts': 'changed\n'})
    rc, out, _ = run(env, 'check', str(repo))
    assert rc == 0 and 'BACKEND=no FRONTEND=yes' in out and 'CHECK_frontend=PASS' in out
    (create,) = creates(env)
    assert 'npm ci' in create and 'npm run typecheck && npm test' in create and '-w /src/frontend' in create


def test_failing_check_fails_the_mr_but_still_runs_the_other_part(env, repo):
    prepared(env, repo, {'backend/A.java': 'x\n', 'frontend/a.ts': 'y\n'})
    env['FAKE_START_RC_backend'] = '1'
    rc, out, _ = run(env, 'check', str(repo))
    assert rc == 1
    assert 'CHECK_backend=FAIL EXIT=1 OOM_KILLED=false' in out and 'CHECK_frontend=PASS' in out
    assert 'CHECKS_RESULT=FAIL' in out


def test_out_of_memory_is_an_infrastructure_error_and_skips_the_rest(env, repo):
    prepared(env, repo, {'backend/A.java': 'x\n', 'frontend/a.ts': 'y\n'})
    env['FAKE_START_RC_backend'] = '137'
    env['FAKE_OOM'] = 'true'
    rc, out, _ = run(env, 'check', str(repo))
    assert rc == 2
    assert 'CHECK_backend=INFRA_ERROR STEP=memory EXIT=137 OOM_KILLED=true' in out
    assert 'CHECK_frontend' not in out and 'CHECKS_RESULT=INFRA_ERROR' in out


def test_container_create_failure_is_an_infrastructure_error(env, repo):
    prepared(env, repo, {'backend/A.java': 'x\n'})
    env['FAKE_CREATE_FAIL'] = '1'
    rc, out, _ = run(env, 'check', str(repo))
    assert rc == 2 and 'CHECK_backend=INFRA_ERROR STEP=create' in out


def test_checks_stop_when_the_develop_ci_starts_meanwhile(env, repo):
    prepared(env, repo, {'backend/A.java': 'x\n'})
    running = Path(env['F104_JENKINS_JOB_DIR']) / 'builds' / '132'
    running.mkdir()
    (running / 'log').write_text('Started by an SCM change\n')
    env['FAKE_START_SLEEP'] = '4'
    rc, out, _ = run(env, 'check', str(repo))
    assert rc == 2
    assert 'ABORT REASON=DEVELOP_CI_STARTED' in out and 'CHECK_backend=ABORTED' in out
    assert 'stop -t 10 cid-running' in docker_calls(env)


def test_docs_only_change_needs_no_container(env, repo):
    prepared(env, repo, {'docs/a.md': 'changed\n'})
    rc, out, _ = run(env, 'check', str(repo))
    assert rc == 0 and 'CHECKS=NONE_REQUIRED' in out and creates(env) == []


def test_check_refuses_an_unprepared_tree(env, repo):
    rc, out, _ = run(env, 'check', str(repo))
    assert (rc, out.strip()) == (2, 'CHECKS=ERROR REASON=NOT_PREPARED')


def test_no_container_ever_gets_a_host_path_jenkins_home_or_the_docker_socket(env, repo):
    prepared(env, repo, {'backend/A.java': 'x\n', 'frontend/a.ts': 'y\n'})
    run(env, 'check', str(repo))
    run(env, 'cleanup')
    calls = '\n'.join(docker_calls(env))
    assert len(creates(env)) == 2
    for forbidden in (' -v ', '--volume', 'type=bind', 'docker.sock', 'jenkins_home', '--privileged',
                      '--network host', 'f104-cd'):
        assert forbidden not in calls, forbidden
    assert all('--mount type=volume,src=f104-mr-verify-' in c for c in creates(env))


def test_cleanup_removes_only_labelled_verify_containers(env):
    rc, out, _ = run(env, 'cleanup')
    assert rc == 0 and out.strip() == 'CLEANUP_REMOVED=0'
    assert docker_calls(env) == ['ps -aq --filter label=com.ssabangpalbang.mr-verify']
