"""Fake production host for the release simulation (S15P31F104-228).

One script plays docker, the f104-compose wrapper, curl, tar and the services worker, sharing one
JSON state file (F104_FAKE_STATE). It models only what the controller and f104-deploy-app read:
images (id, tags, revision label), containers (image, env, state, health, log), the Jenkins git
archive and the Flyway version. Behaviour switches live in state['scenario'].
"""
import hashlib
import io
import json
import os
import sys
import tarfile
from pathlib import Path

STATE = Path(os.environ['F104_FAKE_STATE'])
REV = 'org.opencontainers.image.revision'
J = 'f104-jenkins-v2'
APP = 'ssabangpalbang-prod-app-1'
AI = 'ssabangpalbang-prod-ai-1'
PG = 'ssabangpalbang-prod-postgres-1'
SERVICE_CONTAINER = {'app': APP, 'ai': AI}
DEFAULT_IMAGE = {'app': 'ssabangpalbang-backend:prod', 'ai': 'ssabangpalbang-ai:prod'}
FILES = {
    'backend/Dockerfile': 'FROM eclipse-temurin:17-jre-jammy\n',
    'backend/src/main/resources/db/migration/V1__init.sql': 'CREATE TABLE a (id bigint);\n',
    'backend/src/main/resources/db/migration/V73__add_apartment_transfer_history.sql': 'CREATE TABLE b (id bigint);\n',
}


def load():
    return json.loads(STATE.read_text())


def save(s):
    STATE.write_text(json.dumps(s, indent=1))


def log_call(s, argv):
    s.setdefault('calls', []).append(' '.join(argv))


def new_id(s, seed):
    s['counter'] = s.get('counter', 0) + 1
    return 'sha256:' + hashlib.sha256((seed + str(s['counter'])).encode()).hexdigest()


def image(s, ref):
    if ref in s['tags']:
        return s['images'][s['tags'][ref]]
    return s['images'].get(ref)


def fmt(template, obj):
    """The Go templates the controller and f104-deploy-app use, nothing else."""
    cfg = obj.get('Config') or {}
    st = obj.get('State') or {}
    known = {
        '{{.Id}}': lambda: obj['Id'],
        '{{.Image}}': lambda: obj['Image'],
        '{{.Config.Image}}': lambda: cfg.get('Image', ''),
        '{{range .Config.Env}}{{println .}}{{end}}': lambda: ''.join(e + '\n' for e in cfg.get('Env', [])),
        '{{if .State.Health}}{{.State.Health.Status}}{{else}}unknown{{end}}':
            lambda: (st.get('Health') or {}).get('Status', 'unknown'),
        '{{index .Config.Labels "org.opencontainers.image.revision"}}': lambda: (cfg.get('Labels') or {}).get(REV, '<no value>'),
        'status={{.State.Status}} exit={{.State.ExitCode}} oom={{.State.OOMKilled}} restarts={{.RestartCount}}':
            lambda: f"status={st.get('Status')} exit={st.get('ExitCode')} oom={str(st.get('OOMKilled')).lower()} restarts={obj.get('RestartCount', 0)}",
    }
    if template not in known:
        sys.stderr.write('FAKE_DOCKER_UNKNOWN_FORMAT ' + template + '\n')
        sys.exit(2)
    return known[template]()


def split_format(args):
    rest, f = [], None
    i = 0
    while i < len(args):
        if args[i] in ('-f', '--format'):
            f = args[i + 1]
            i += 2
            continue
        rest.append(args[i])
        i += 1
    return rest, f


def archive(paths):
    buf = io.BytesIO()
    with tarfile.open(fileobj=buf, mode='w', format=tarfile.USTAR_FORMAT) as t:
        for name, text in FILES.items():
            if any(name == p or name.startswith(p.rstrip('/') + '/') for p in paths):
                data = text.encode()
                info = tarfile.TarInfo(name)
                info.size = len(data)
                info.mode = 0o644
                t.addfile(info, io.BytesIO(data))
    return buf.getvalue()


def start_container(s, service, ref):
    sc = s['scenario']
    if service == 'ai' and sc.get('compose_ignores_ai_image'):
        ref = DEFAULT_IMAGE['ai']        # an override file that pins a fixed AI image
    img = image(s, ref)
    if img is None:
        sys.stderr.write('pull access denied for ' + ref + '\n')
        sys.exit(1)
    target = (img['Labels'].get(REV) == s['target_sha'])
    behaviour = sc.get(service + '_start', 'healthy') if target else 'healthy'
    name = SERVICE_CONTAINER[service]
    env = list(s['env'][service])
    if service == 'ai':
        env = [e for e in env if not e.startswith('GMS_KEY=')] + ['GMS_KEY=' + s['compose_gms_key']]
    state = {'Status': 'running', 'ExitCode': 0, 'OOMKilled': False,
             'Health': {'Status': 'healthy', 'Log': [{'ExitCode': 0, 'Output': '{"status":"UP"}'}]}}
    log = ['Started SsabangpalbangApplication in 31.2 seconds']
    if behaviour == 'exit1':
        state = {'Status': 'exited', 'ExitCode': 1, 'OOMKilled': False,
                 'Health': {'Status': 'unhealthy', 'Log': [{'ExitCode': 7, 'Output': 'curl: (7) Failed to connect to localhost port 8080'}]}}
        log = ['APPLICATION FAILED TO START',
               'Caused by: org.flywaydb.core.api.exception.FlywayValidateException: Validate failed: Migrations have failed validation']
    elif behaviour == 'unhealthy':
        state['Health'] = {'Status': 'unhealthy', 'Log': [{'ExitCode': 22, 'Output': 'curl: (22) The requested URL returned error: 503'}]}
        log = ['Started SsabangpalbangApplication in 30.0 seconds', 'HealthIndicator redis DOWN']
    elif behaviour == 'oom':
        state = {'Status': 'exited', 'ExitCode': 137, 'OOMKilled': True, 'Health': {'Status': 'unhealthy', 'Log': []}}
        log = ['java.lang.OutOfMemoryError: Java heap space']
    s['containers'][name] = {
        'Id': new_id(s, name), 'Name': '/' + name, 'Image': img['Id'],
        'Config': {'Image': ref, 'Env': env, 'Labels': dict(img['Labels'])},
        'State': state, 'RestartCount': 0, 'Mounts': [], 'Log': log}


def docker(args):
    s = load()
    log_call(s, ['docker'] + args)
    cmd = args[0]
    if cmd == 'image' and args[1] == 'inspect':
        rest, f = split_format(args[2:])
        img = image(s, rest[0])
        if img is None:
            sys.stderr.write('Error: No such image: ' + rest[0] + '\n')
            save(s)
            return 1
        obj = {'Id': img['Id'], 'RepoTags': [t for t, i in s['tags'].items() if i == img['Id']],
               'Config': {'Labels': img['Labels']}}
        print(fmt(f, obj) if f else json.dumps([obj]))
    elif cmd == 'inspect':
        rest, f = split_format(args[1:])
        c = s['containers'].get(rest[0])
        if c is None:
            sys.stderr.write('Error: No such object: ' + rest[0] + '\n')
            save(s)
            return 1
        print(fmt(f, c) if f else json.dumps([c]))
    elif cmd == 'tag':
        img = image(s, args[1])
        s['tags'][args[2]] = img['Id']
    elif cmd == 'build':
        rest, _ = split_format(args[1:])
        label = rest[rest.index('--label') + 1].split('=', 1)[1]
        tag = rest[rest.index('-t') + 1]
        seed = 'backend-' + label
        if s['scenario'].get('provenance', True):
            ident = new_id(s, seed)                      # BuildKit attestation: new id every build
        else:
            ident = 'sha256:' + hashlib.sha256(seed.encode()).hexdigest()
        s['images'][ident] = {'Id': ident, 'Labels': {REV: label}}
        s['tags'][tag] = ident
        s['builds'] = s.get('builds', 0) + 1
        print('#12 exporting manifest list ' + ident + ' done')
        print('#12 naming to docker.io/library/' + tag + ' done')
    elif cmd == 'exec':
        rest = args[1:]
        if 'git' in rest:
            if 'archive' in rest:
                i = rest.index('archive')
                save(s)
                sys.stdout.buffer.write(archive(rest[i + 2:]))
                return 0
            return 0
        print(s['db_version'])
    elif cmd == 'logs':
        c = s['containers'][args[-1]]
        print('\n'.join(c.get('Log', [])))
    elif cmd == 'rm':
        pass
    else:
        sys.stderr.write('FAKE_DOCKER_UNSUPPORTED ' + ' '.join(args) + '\n')
        save(s)
        return 2
    save(s)
    return 0


def compose(args):
    s = load()
    log_call(s, ['compose'] + args + ['BACKEND_IMAGE=' + os.environ.get('BACKEND_IMAGE', ''),
                                      'AI_IMAGE=' + os.environ.get('AI_IMAGE', '')])
    sc = s['scenario']
    refs = {'app': os.environ.get('BACKEND_IMAGE') or DEFAULT_IMAGE['app'],
            'ai': os.environ.get('AI_IMAGE') or DEFAULT_IMAGE['ai']}
    if sc.get('compose_ignores_ai_image'):
        refs['ai'] = DEFAULT_IMAGE['ai']
    if args[0] == 'config':
        if '--format' in args:
            app_env = dict(e.split('=', 1) for e in s['env']['app'])
            app_env['SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL'] = s['compose_account_url']
            ai_env = dict(e.split('=', 1) for e in s['env']['ai'])
            ai_env['GMS_KEY'] = s['compose_gms_key']
            print(json.dumps({'services': {'app': {'image': refs['app'], 'environment': app_env},
                                           'ai': {'image': refs['ai'], 'environment': ai_env}}}))
        save(s)
        return 0
    if args[0] == 'up':
        service = args[-1]
        start_container(s, service, refs[service])
        save(s)
        return 0
    save(s)
    return 2


def curl(args):
    s = load()
    log_call(s, ['curl'] + args)
    save(s)
    app = s['containers'][APP]
    up = app['State']['Status'] == 'running' and app['State']['Health']['Status'] == 'healthy' \
        and not s['scenario'].get('public_down')
    if '-w' in args:
        print('200' if up else '502', end='')
        return 0
    if up:
        print('{"status":"UP"}')
        return 0
    return 22


def tar(args):
    dest = Path(args[args.index('-C') + 1])
    with tarfile.open(fileobj=io.BytesIO(sys.stdin.buffer.read()), mode='r:') as t:
        t.extractall(dest)
    return 0


def worker(_args):
    s = load()
    log_call(s, ['services-worker'])
    sha = s['target_sha']
    tag = 'ssabangpalbang-ai:f104-' + sha[:12]
    if tag not in s['tags']:
        ident = 'sha256:' + hashlib.sha256(('ai-' + sha).encode()).hexdigest()
        s['images'][ident] = {'Id': ident, 'Labels': {REV: sha}}
        s['tags'][tag] = ident
    (Path(os.environ['F104_SIM_STATUS']) / (sha + '.admin.preview.success')).write_text('ok\n')
    save(s)
    print('AI_IMAGE_BUILD=PASS SHA=' + sha)
    return 0


if __name__ == '__main__':
    tool = sys.argv[1]
    sys.exit({'docker': docker, 'compose': compose, 'curl': curl, 'tar': tar, 'worker': worker}[tool](sys.argv[2:]))
