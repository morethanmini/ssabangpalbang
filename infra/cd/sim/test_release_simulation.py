"""Release-path simulation of the real production CD code (S15P31F104-228).

Runs the reviewed f104-auto-deploy (main --once / --retry-failed, i.e. preflight -> CI sha ->
failure marker -> AI staging -> Flyway check -> backend build -> f104-deploy-app -> AI swap ->
public health -> success/rollback) and the reviewed f104-deploy-app bash script, both patched by
patch_controller.py, against fake_host.py (docker, f104-compose, curl, tar, services worker).

The reviewed originals are not in the repository. Point F104_REVIEWED_SOURCES at a directory with
f104-auto-deploy and f104-deploy-app whose sha256 equal patch_controller.TARGETS[...]['original'];
otherwise the module is skipped.
    F104_REVIEWED_SOURCES=<dir> python -m pytest infra/cd/sim -q
"""
import hashlib
import importlib.util
import json
import os
import re
import shutil
import subprocess
import sys
import types
from pathlib import Path

import pytest

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent))
import patch_controller as pc  # noqa: E402

SOURCES = os.environ.get('F104_REVIEWED_SOURCES')
SHA = 'ad67eb5962a43fd2b12c1952564f432560252c11'
OLD_REV = '0522482deb6500000000000000000000000000aa'
BASH = shutil.which('bash')


def reviewed(name, path):
    data = (Path(SOURCES) / name).read_bytes()
    if hashlib.sha256(data).hexdigest() != pc.TARGETS[path]['original']:
        pytest.skip(name + ' is not the reviewed original')
    return data.decode('utf-8')


pytestmark = pytest.mark.skipif(not SOURCES or not BASH, reason='F104_REVIEWED_SOURCES or bash not available')


def posix(p):
    s = str(p).replace('\\', '/')
    m = re.match(r'^([A-Za-z]):/(.*)$', s)
    return '/' + m.group(1).lower() + '/' + m.group(2) if m and os.name == 'nt' else s


def shim(path, body):
    path.write_text('#!/bin/bash\n' + body + '\n', encoding='utf-8', newline='\n')
    path.chmod(0o755)


class Host:
    def __init__(self, tmp, monkeypatch, level, scenario):
        self.tmp = tmp
        self.root = tmp / 'root'
        self.cfg = tmp / 'cfg'
        self.status = self.cfg / 'cd' / 'status'
        self.volume = tmp / 'jenkins-home'
        self.bin = tmp / 'bin'
        for d in [self.root / 'infra', self.status, self.cfg / 'cd' / 'approved', self.bin,
                  self.volume / 'f104-cd' / 'requests', self.volume / 'jobs/F104-backend-ci/builds/49/archive']:
            d.mkdir(parents=True, exist_ok=True)
        (self.root / 'infra' / '.env.prod').write_text('X=1\n')
        for f in ['firebase.override.yml', 'oauth.override.yml', 'stt-paused.override.yml']:
            (self.cfg / f).write_text('services: {}\n')
        (self.volume / 'f104-cd/requests' / (SHA + '.ready')).write_text(SHA + '\n')
        (self.volume / 'jobs/F104-backend-ci/builds/49/archive/.f104-ci-sha').write_text(SHA + '\n')
        (self.volume / 'jobs/F104-backend-ci/builds/49/build.xml').write_text('<result>SUCCESS</result>')
        self.state = tmp / 'state.json'
        self.write_state(scenario)
        py, fake = posix(sys.executable), posix(HERE / 'fake_host.py')
        shim(self.bin / 'docker', f'exec "{py}" "{fake}" docker "$@"')
        shim(self.bin / 'curl', f'exec "{py}" "{fake}" curl "$@"')
        shim(self.bin / 'f104-compose', f'exec "{py}" "{fake}" compose "$@"')
        shim(self.bin / 'python3', f'exec "{py}" "$@"')
        shim(self.bin / 'sleep', 'exit 0')
        shim(self.bin / 'stat', 'if [ "$1" = -c ] && [ "$2" = %U ]; then echo root; else exec /usr/bin/stat "$@"; fi')
        # The reviewed scripts, patched up to the given release, with host paths moved into tmp.
        auto = pc.apply(reviewed('f104-auto-deploy', pc.AUTO_DEPLOY),
                        [e for e in pc.TARGETS[pc.AUTO_DEPLOY]['edits'] if pc.release_level(e) <= level])
        app = pc.apply(reviewed('f104-deploy-app', pc.DEPLOY_APP),
                       [e for e in pc.TARGETS[pc.DEPLOY_APP]['edits'] if pc.release_level(e) <= level])
        for old, new in [('/home/ubuntu/.config/ssabangpalbang-f104', posix(self.cfg)),
                         ('/home/ubuntu/apps/S15P31F104', posix(self.root)),
                         ('/home/ubuntu/.local/bin/f104-compose', posix(self.bin / 'f104-compose'))]:
            app = app.replace(old, new)
        self.deploy_app = tmp / 'f104-deploy-app'
        self.deploy_app.write_text(app, encoding='utf-8', newline='\n')
        src = tmp / 'f104_auto_deploy_sim.py'
        src.write_text(auto, encoding='utf-8', newline='\n')
        sys.modules.setdefault('fcntl', types.SimpleNamespace(flock=lambda *a: None, LOCK_EX=2, LOCK_NB=4))
        spec = importlib.util.spec_from_file_location('f104_auto_deploy_sim', src)
        m = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(m)
        m.ROOT, m.CFG, m.CD, m.STATUS = self.root, self.cfg, self.cfg / 'cd', self.status
        m.APPROVED = self.cfg / 'cd' / 'approved'
        m.WRAPPER, m.SERVICES_WORKER, m.APP_DEPLOY = self.bin / 'f104-compose', tmp / 'services-worker', self.deploy_app
        (tmp / 'services-worker').write_text('fake\n')
        m.LOCK, m.LOG = str(tmp / 'lock'), str(tmp / 'auto.log')
        m.AUTO_SAFE_MIGRATIONS = tmp / 'auto-safe'
        m.subprocess = self.subprocess_shim(m)
        self.m = m
        monkeypatch.setattr(m.time, 'sleep', lambda *_: None)
        monkeypatch.setattr(os, 'geteuid', lambda: 0, raising=False)
        monkeypatch.setenv('F104_FAKE_STATE', str(self.state))
        monkeypatch.setenv('F104_SIM_STATUS', str(self.status))
        monkeypatch.setenv('PATH', str(self.bin) + os.pathsep + os.environ['PATH'])

    def subprocess_shim(self, m):
        fake = str(HERE / 'fake_host.py')

        def run(argv, *a, **kw):
            argv = [str(x) for x in argv]
            name = argv[0]
            if name in ('docker', 'curl', 'tar'):
                argv = [sys.executable, fake, name] + argv[1:]
            elif name == str(m.WRAPPER):
                argv = [sys.executable, fake, 'compose'] + argv[1:]
            elif name == str(m.SERVICES_WORKER):
                argv = [sys.executable, fake, 'worker'] + argv[1:]
            elif name == str(m.APP_DEPLOY):
                argv = [BASH, posix(m.APP_DEPLOY)] + argv[1:]
            else:
                raise AssertionError('unexpected command in release path: ' + name)
            return subprocess.run(argv, *a, **kw)
        return types.SimpleNamespace(run=run, PIPE=subprocess.PIPE, STDOUT=subprocess.STDOUT,
                                     TimeoutExpired=subprocess.TimeoutExpired,
                                     SubprocessError=subprocess.SubprocessError)

    def write_state(self, scenario):
        def img(ident, rev=None):
            return {'Id': ident, 'Labels': {'org.opencontainers.image.revision': rev} if rev else {}}

        def running(name, ident, ref, env, mounts=()):
            return {'Id': 'sha256:' + hashlib.sha256(name.encode()).hexdigest(), 'Name': '/' + name,
                    'Image': ident, 'Config': {'Image': ref, 'Env': env, 'Labels': {}},
                    'State': {'Status': 'running', 'ExitCode': 0, 'OOMKilled': False,
                              'Health': {'Status': 'healthy', 'Log': [{'ExitCode': 0, 'Output': 'ok'}]}},
                    'RestartCount': 0, 'Mounts': list(mounts), 'Log': ['previous app']}
        old_app, old_ai = 'sha256:' + '39' * 32, 'sha256:' + 'a4' * 32
        app_env = ['SPRING_PROFILES_ACTIVE=prod', 'MEDIA_GATEWAY_ENABLED=false',
                   'SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL=https://k15f104.p.ssafy.io']
        ai_env = ['AI_PORT=8000', 'GMS_KEY=live-key']
        s = {
            'target_sha': SHA, 'db_version': 73, 'scenario': scenario, 'counter': 0,
            'compose_account_url': scenario.get('account_url', 'https://k15f104.p.ssafy.io'),
            'compose_gms_key': scenario.get('compose_gms_key', 'live-key'),
            'env': {'app': app_env, 'ai': ai_env},
            'images': {old_app: img(old_app, OLD_REV), old_ai: img(old_ai)},
            'tags': {'ssabangpalbang-backend:prod': old_app, 'ssabangpalbang-ai:prod': old_ai},
            'containers': {
                'ssabangpalbang-prod-app-1': running('ssabangpalbang-prod-app-1', old_app, 'ssabangpalbang-backend:prod', app_env),
                'ssabangpalbang-prod-ai-1': running('ssabangpalbang-prod-ai-1', old_ai, 'ssabangpalbang-ai:prod', ai_env),
                'ssabangpalbang-prod-postgres-1': running('ssabangpalbang-prod-postgres-1', 'sha256:' + 'pg' * 32, 'pg',
                                                          ['POSTGRES_USER=app', 'POSTGRES_DB=app', 'POSTGRES_PASSWORD=pw']),
                'ssabangpalbang-prod-redis-1': running('ssabangpalbang-prod-redis-1', 'sha256:' + 'rd' * 32, 'redis', []),
                'ssabangpalbang-prod-kafka-1': running('ssabangpalbang-prod-kafka-1', 'sha256:' + 'kf' * 32, 'kafka', []),
                'f104-jenkins-v2': running('f104-jenkins-v2', 'sha256:' + 'jk' * 32, 'jenkins', [],
                                           [{'Destination': '/var/jenkins_home', 'Source': str(self.volume)}]),
            },
        }
        self.state.write_text(json.dumps(s))

    def run(self, mode, capsys):
        self.m.sys.argv = ['f104-auto-deploy', mode]
        code = 0
        try:
            self.m.main()
        except SystemExit as e:
            code = e.code or 0
        return code, capsys.readouterr().out

    @property
    def s(self):
        return json.loads(self.state.read_text())

    def app_image(self):
        return self.s['containers']['ssabangpalbang-prod-app-1']['Image']

    def ai_image(self):
        return self.s['containers']['ssabangpalbang-prod-ai-1']['Image']

    def text(self, name):
        p = self.status / name
        return p.read_text(errors='replace') if p.exists() else ''


OLD_APP, OLD_AI = 'sha256:' + '39' * 32, 'sha256:' + 'a4' * 32


def test_reproduces_the_2026_10_27_failure_with_the_installed_release_2(tmp_path, monkeypatch, capsys):
    # Production state at 12:06: controller and deploy-app patched up to release 2, BuildKit
    # provenance on. deploy-app reports a healthy start, yet the controller stops and rolls back.
    h = Host(tmp_path, monkeypatch, 2, {})
    code, out = h.run('--once', capsys)
    assert code == 1
    assert 'BACKEND_IMAGE_BUILD=PASS' in out
    assert 'COMMAND_FAILED' not in out                       # f104-deploy-app exited 0 ...
    assert 'APP_DEPLOY_AND_HEALTH=PASS' in h.text(SHA + '.auto-app.log')   # ... after a healthy start
    assert 'STOP=APP_AUTO_RELEASE_IMAGE_OR_HEALTH_FAILED' in out
    assert 'APP_AUTO_ROLLBACK=PASS' in out and 'STOP=APP_AUTO_RELEASE_FAILED' in out
    assert h.s['builds'] == 2                                 # controller build + deploy-app build
    assert h.app_image() == OLD_APP
    assert (h.status / (SHA + '.auto.release.failed')).exists()


def test_same_release_2_passes_when_a_rebuild_keeps_the_image_id(tmp_path, monkeypatch, capsys):
    # Control: without provenance attestations the second build has the same id and nothing fails.
    h = Host(tmp_path, monkeypatch, 2, {'provenance': False})
    code, out = h.run('--once', capsys)
    assert code == 0 and 'AUTO_LIVE_RELEASE=PASS' in out


def test_fixed_release_deploys_the_recorded_image_and_keeps_ai_secret(tmp_path, monkeypatch, capsys):
    h = Host(tmp_path, monkeypatch, 3, {})
    code, out = h.run('--once', capsys)
    assert code == 0, out
    assert 'APP_LIVE_AUTO_DEPLOY=PASS' in out and 'AI_LIVE_AUTO_DEPLOY=PASS' in out
    assert 'AUTO_LIVE_RELEASE=PASS SHA=' + SHA in out
    assert h.s['builds'] == 1
    applog = h.text(SHA + '.auto-app.log')
    assert 'BACKEND_IMAGE_REUSED=ssabangpalbang-backend:f104-' + SHA[:12] in applog
    target = h.s['tags']['ssabangpalbang-backend:f104-' + SHA[:12]]
    assert h.app_image() == target and 'APP_TARGET_IMAGE_ID=' + target in out
    assert 'BACKEND_IMAGE_ID=' + target in applog
    assert h.ai_image() == h.s['tags']['ssabangpalbang-ai:f104-' + SHA[:12]]
    ai = h.s['containers']['ssabangpalbang-prod-ai-1']
    assert 'GMS_KEY=live-key' in ai['Config']['Env']
    assert (h.status / (SHA + '.auto.release.success')).exists()
    assert not (h.status / (SHA + '.auto.release.failed')).exists()


@pytest.mark.parametrize('start,expect', [
    ('exit1', ['status=exited exit=1', 'FlywayValidateException']),
    ('oom', ['status=exited exit=137 oom=true', 'OutOfMemoryError']),
    ('unhealthy', ['health=unhealthy', 'HealthIndicator redis DOWN']),
])
def test_app_start_failures_name_the_condition_and_keep_the_log(tmp_path, monkeypatch, capsys, start, expect):
    h = Host(tmp_path, monkeypatch, 3, {'app_start': start})
    code, out = h.run('--once', capsys)
    assert code == 1
    applog = h.text(SHA + '.auto-app.log')
    assert 'APP_HEALTH_FAILED_STATE' in applog and expect[0] in applog
    assert expect[1] in h.text(SHA + '.app-failed-container.log')
    assert 'COMMAND_FAILED=f104-deploy-app EXIT=1' in out
    assert 'APP_AUTO_ROLLBACK=PASS' in out and h.app_image() == OLD_APP
    assert h.ai_image() == OLD_AI
    assert (h.status / (SHA + '.auto.release.failed')).exists()


def test_public_health_down_is_reported_with_the_http_code(tmp_path, monkeypatch, capsys):
    h = Host(tmp_path, monkeypatch, 3, {'public_down': True})
    code, out = h.run('--once', capsys)
    assert code == 1
    assert 'public_http=502' in h.text(SHA + '.auto-app.log')
    assert 'APP_AUTO_ROLLBACK=PASS' in out and h.app_image() == OLD_APP


def test_account_deletion_env_mismatch_blocks_before_the_container_changes(tmp_path, monkeypatch, capsys):
    h = Host(tmp_path, monkeypatch, 3, {'account_url': 'https://i15a701.p.ssafy.io'})
    code, out = h.run('--once', capsys)
    assert code == 1
    assert 'CD_BLOCKED_ACCOUNT_DELETION_ENV' in h.text(SHA + '.auto-app.log')
    assert not any('up -d --no-deps --no-build app BACKEND_IMAGE=ssabangpalbang-backend:f104' in c for c in h.s['calls'])
    assert h.app_image() == OLD_APP and 'APP_AUTO_ROLLBACK=PASS' in out


def test_official_domain_account_deletion_url_is_accepted(tmp_path, monkeypatch, capsys):
    # INF-003 moves the public account-deletion URL to https://ssabangpalbang.kr (patch release 4).
    h = Host(tmp_path, monkeypatch, 4, {'account_url': 'https://ssabangpalbang.kr'})
    code, out = h.run('--once', capsys)
    assert code == 0, out
    assert 'AUTO_LIVE_RELEASE=PASS' in out
    assert 'CD_BLOCKED_ACCOUNT_DELETION_ENV' not in h.text(SHA + '.auto-app.log')


def test_official_domain_url_failed_every_release_before_release_4(tmp_path, monkeypatch, capsys):
    h = Host(tmp_path, monkeypatch, 3, {'account_url': 'https://ssabangpalbang.kr'})
    code, out = h.run('--once', capsys)
    assert code == 1
    assert 'CD_BLOCKED_ACCOUNT_DELETION_ENV' in h.text(SHA + '.auto-app.log')
    assert h.app_image() == OLD_APP


def test_ai_secret_change_rolls_the_app_back(tmp_path, monkeypatch, capsys):
    h = Host(tmp_path, monkeypatch, 3, {'compose_gms_key': 'other'})
    code, out = h.run('--once', capsys)
    assert code == 1
    assert 'STOP=AI_GMS_SECRET_WOULD_CHANGE_OR_DISAPPEAR' in out
    assert 'APP_AUTO_ROLLBACK=PASS' in out
    assert h.app_image() == OLD_APP and h.ai_image() == OLD_AI
    assert 'live-key' not in out and 'other' not in out


def test_compose_pin_that_ignores_ai_image_is_named_and_rolled_back(tmp_path, monkeypatch, capsys):
    h = Host(tmp_path, monkeypatch, 3, {'compose_ignores_ai_image': True})
    code, out = h.run('--once', capsys)
    assert code == 1
    assert 'HEALTH_CHECK_FAILED=ssabangpalbang-prod-ai-1 REASON=IMAGE_MISMATCH' in out
    assert 'CONFIG_IMAGE=ssabangpalbang-ai:prod' in out
    assert 'AI_AUTO_ROLLBACK=PASS' in out and 'APP_AUTO_ROLLBACK=PASS' in out
    assert h.app_image() == OLD_APP and h.ai_image() == OLD_AI


def test_ai_container_exit_is_named_and_its_log_kept(tmp_path, monkeypatch, capsys):
    h = Host(tmp_path, monkeypatch, 3, {'ai_start': 'exit1'})
    code, out = h.run('--once', capsys)
    assert code == 1
    assert 'HEALTH_CHECK_FAILED=ssabangpalbang-prod-ai-1 REASON=CONTAINER_EXITED' in out
    assert 'EXIT_CODE=1' in out and 'LAST_HEALTH_PROBE=ssabangpalbang-prod-ai-1 EXIT=7' in out
    assert 'APPLICATION FAILED TO START' in h.text(SHA + '.auto-ai-container.log')
    assert h.app_image() == OLD_APP and h.ai_image() == OLD_AI


def test_failed_sha_is_skipped_by_the_timer_and_released_by_retry_failed(tmp_path, monkeypatch, capsys):
    h = Host(tmp_path, monkeypatch, 3, {'app_start': 'exit1'})
    assert h.run('--once', capsys)[0] == 1
    code, out = h.run('--once', capsys)
    assert code == 0 and 'AUTO_RELEASE_SKIPPED_FAILED_SHA=' + SHA in out
    assert h.app_image() == OLD_APP
    s = h.s
    s['scenario'] = {}
    h.state.write_text(json.dumps(s))
    code, out = h.run('--retry-failed', capsys)
    assert code == 0 and 'AUTO_LIVE_RELEASE=PASS' in out
    assert not (h.status / (SHA + '.auto.release.failed')).exists()
