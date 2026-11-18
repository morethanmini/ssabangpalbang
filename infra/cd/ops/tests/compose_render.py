"""Tiny stand-in for `docker compose config` of the app service, for stub_test.sh only.

Merges services.app.environment (map `KEY: value` or list `- KEY=value`) over the given files in
order (later files win), adds every key of the env file when a file sets env_file for app, and
resolves ${VAR}, ${VAR:-default} from the env file. Prints the app environment as JSON.
    python compose_render.py ENV_FILE FILE [FILE...]
"""
import json
import re
import sys


def env_values(path):
    out = {}
    for line in open(path, encoding='utf-8'):
        line = line.rstrip('\r\n')
        if line and not line.startswith('#') and '=' in line:
            k, v = line.split('=', 1)
            out[k] = v
    return out


def resolve(value, env):
    def sub(m):
        name, default = m.group(1), m.group(3)
        return env.get(name) or (default if default is not None else '')
    return re.sub(r'\$\{([A-Za-z_][A-Za-z0-9_]*)(:-([^}]*))?\}', sub, value.strip().strip('"'))


def app_environment(path, env):
    result, in_app, in_env = {}, False, False
    for raw in open(path, encoding='utf-8'):
        line = raw.rstrip('\r\n')
        if not line.strip() or line.lstrip().startswith('#'):
            continue
        indent = len(line) - len(line.lstrip(' '))
        if indent == 2:
            in_app, in_env = line.strip() == 'app:', False
            continue
        if not in_app:
            continue
        if indent == 4:
            in_env = line.strip() == 'environment:'
            if line.strip().startswith('env_file:'):
                result.update(env)
            continue
        if in_env and indent > 4:
            item = line.strip()
            m = re.match(r'^- ([A-Za-z_][A-Za-z0-9_]*)=(.*)$', item) or re.match(r'^([A-Za-z_][A-Za-z0-9_]*):\s*(.*)$', item)
            if m:
                result[m.group(1)] = resolve(m.group(2), env)
    return result


if __name__ == '__main__':
    env = env_values(sys.argv[1])
    merged = {}
    for f in sys.argv[2:]:
        merged.update(app_environment(f, env))
    print(json.dumps(merged))
