"""CD queue isolation (AC4) and unchanged develop CI/CD (AC6), checked on the code both sides actually run."""
import re
import shutil
import subprocess
from pathlib import Path

import pytest

HERE = Path(__file__).resolve().parents[1]
REPO = HERE.parents[2]
VERIFY_FILES = [HERE / 'Jenkinsfile', HERE / 'run_checks.sh', HERE / 'mr_verify.py', HERE / 'gradle-memory.init.gradle']


def code_only(path):
    """Drop comment lines so documentation of what we do NOT touch does not count as touching it."""
    lines = path.read_text(encoding='utf-8').splitlines()
    return '\n'.join(l for l in lines if not re.match(r'\s*(#|//)', l))


@pytest.mark.parametrize('path', VERIFY_FILES, ids=lambda p: p.name)
def test_verify_job_never_touches_the_cd_queue_or_build_archives(path):
    code = code_only(path)
    for forbidden in ('f104-cd', '.ready', '.f104-ci-sha', 'archiveArtifacts', 'stash(', 'docker.sock',
                      'type=bind', '--volume', '--privileged', '--network host', '--network=host'):
        assert forbidden not in code, f'{path.name}: {forbidden}'


def test_develop_job_folder_is_only_read_for_its_running_state():
    code = code_only(HERE / 'run_checks.sh')
    uses = [l.strip() for l in code.splitlines() if 'F104-backend-ci' in l or 'DEVELOP_BUILDS' in l]
    assert uses == [
        'DEVELOP_BUILDS=${F104_JENKINS_JOB_DIR:-/var/jenkins_home/jobs/F104-backend-ci}/builds',
        'newest=$(ls -1 "$DEVELOP_BUILDS" 2>/dev/null | grep -E \'^[0-9]+$\' | sort -n | tail -n 1)',
        '! tail -n 5 "$DEVELOP_BUILDS/$newest/log" 2>/dev/null | grep -aq \'Finished: [A-Z_]*\'',
    ]


def test_mr_code_is_never_executed_by_the_jenkins_agent_itself():
    jf = code_only(HERE / 'Jenkinsfile')
    # Every sh step runs a develop-side script; MR sources are only passed as a path argument.
    steps = [a or b for a, b in re.findall(r"""\bsh(?:\(script:)?\s*(?:'([^']+)'|"([^"]+)")""", jf)]
    assert len(steps) == 12, steps  # cleanup, gate, mark-others, select, 2 start statuses, prepare, check, 3 end, cleanup
    assert all(re.match(r'bash "?\$\{?MR_VERIFY\}?/run_checks\.sh"? ', s) for s in steps), steps
    assert 'load ' not in jf and 'evaluate(' not in jf
    assert "relativeTargetDir: env.MR_SRC" in jf


def test_cd_controller_selects_only_the_develop_job():
    lib = (REPO / 'infra/cd/ops/lib.sh').read_text(encoding='utf-8')
    assert 'JOB=${F104_JENKINS_JOB_DIR:-/var/jenkins_home/jobs/F104-backend-ci}' in lib
    patch = (REPO / 'infra/cd/patch_controller.py').read_text(encoding='utf-8')
    assert "volume / 'jobs' / 'F104-backend-ci' / 'builds'" in patch
    for text in (lib, patch):
        assert "jobs/*" not in text and "'jobs').glob" not in text and "jobs' / '*'" not in text
    assert 'F104-mr-verify' in (HERE / 'Jenkinsfile').read_text(encoding='utf-8')


def test_the_only_success_status_goes_through_the_flyway_guard_check():
    jf = code_only(HERE / 'Jenkinsfile')
    success_block = jf[jf.index('success {'):jf.index('failure {')]
    assert 'run_checks.sh" gitlab pass "$MR_IID" "$MR_SHA" "$MR_REF"' in success_block
    assert not re.search(r'gitlab status [^\n]* success', jf)


def test_automatic_verification_is_off_until_jenkins_turns_it_on():
    jf = code_only(HERE / 'Jenkinsfile')
    switch = jf.index("boolean auto = env.MR_VERIFY_AUTO == 'true'")
    stop = jf.index('if (!auto && !force) {')
    first_gitlab_call = jf.index('run_checks.sh gitlab')
    assert switch < stop < first_gitlab_call
    assert re.search(r'if \(auto\) \{\s*sh\(script: "bash \$\{MR_VERIFY\}/run_checks\.sh gitlab mark-others"', jf)


def test_check_containers_use_their_own_network():
    code = code_only(HERE / 'run_checks.sh')
    assert 'docker create --name "f104-mr-verify-$part-$$" --label "$LABEL=$part" --network "$NETWORK"' in code
    assert 'NETWORK=${MR_VERIFY_NETWORK:-f104-mr-verify}' in code


def test_container_memory_limits_match_the_develop_ci():
    init = (HERE / 'gradle-memory.init.gradle').read_text(encoding='utf-8')
    for value in ("maxHeapSize = '1024m'", "'-XX:MaxMetaspaceSize=256m'", 'forkEvery = 40', 'maxParallelForks = 1'):
        assert value in init


@pytest.mark.skipif(not shutil.which('bash'), reason='bash not available')
def test_shell_script_parses():
    assert subprocess.run([shutil.which('bash'), '-n', str(HERE / 'run_checks.sh')]).returncode == 0
