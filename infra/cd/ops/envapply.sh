# shellcheck shell=bash
# Step "envapply": set the account-deletion settings of the app and change nothing else.
#   always    SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL (contact line on /account/delete)
#   optional  SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL=https://ssabangpalbang.kr, only with
#             F104_PUBLIC_BASE_URL set, and only when patch release 4 is on the host (else every later
#             release fails CD_BLOCKED_ACCOUNT_DELETION_ENV), the new domain answers over valid HTTPS,
#             and the Kakao/Naver callback registration was confirmed (F104_OAUTH_CALLBACKS_CONFIRMED=yes)
#   never     SSABANGPALBANG_MEMBER_PURGE_ENABLED (held: the purge leaves chat, chatbot, field record,
#             photo/voice, review and GPS data; verified unchanged below)
#   precheck  production on the latest CI success (else the timer is about to recreate the app)
#   change    under the CD controller's own release lock (the timer stays enabled; its minute run
#             skips meanwhile): back up .env.prod and every Compose file the app was created from
#             (cp -p), set the keys in .env.prod; only if Compose then still lacks a value, edit the
#             file that defines it (or add the contact key next to the base URL line, or at the end
#             of the app environment block) — never a second line for a key
#   check     rendered Compose: the keys have the values, every other app/ai setting hash-equal
#   apply     recreate the app container only, with the image it runs now (no build, no pull)
#   verify    same image id, healthy, internal/public health, the container has the values and all
#             other env unchanged (hashes), /account/delete shows the mailto link, AI/DB/Redis/Kafka
#             not recreated, Flyway unchanged
#   rollback  any failure after the first file change: restore both files, recreate the app with
#             the same image, wait for health
export LC_ALL=C
CONTACT_KEY=SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL
URL_KEY=SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL
CONTACT=${F104_CONTACT_EMAIL:-dainreason0617@gmail.com}
NEW_URL=${F104_PUBLIC_BASE_URL:-}
ENV_FILE=${F104_ENV_FILE:-$SRC/infra/.env.prod}
TS=$(date -u +%Y%m%dT%H%M%SZ)
WORK=$OPS_STATE/envapply-$TS
mkdir -p "$WORK" || fail WORKDIR_CREATE_FAILED "$WORK"
[[ "$CONTACT" =~ ^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$ ]] || fail INVALID_CONTACT_EMAIL
SETS=("$CONTACT_KEY=$CONTACT")
if [ -n "$NEW_URL" ]; then
  [ "$NEW_URL" = https://ssabangpalbang.kr ] || fail UNSUPPORTED_PUBLIC_BASE_URL "only https://ssabangpalbang.kr"
  SETS+=("$URL_KEY=$NEW_URL")
fi
SET_KEYS_RE="^($CONTACT_KEY$([ -n "$NEW_URL" ] && echo "|$URL_KEY"))="

# KEY=sha12 for every key of a JSON env object on stdin (or of KEY=VALUE lines with --lines).
hash_env() {
  python3 -c '
import hashlib, json, sys
if sys.argv[1:] == ["--lines"]:
    e = dict(l.rstrip("\n").split("=", 1) for l in sys.stdin if "=" in l)
else:
    e = json.load(sys.stdin)
    e = dict(x.split("=", 1) for x in e if "=" in x) if isinstance(e, list) else (e or {})
for k in sorted(e):
    print(k + "=" + hashlib.sha256(str(e[k] or "").encode()).hexdigest()[:12])' "$@"
}
rendered() {  # $1 = app|ai: hashed environment Compose renders for that service
  HOME=/home/ubuntu "$COMPOSE" config --format json 2>>"$ERRLOG" \
    | python3 -c 'import json, sys; print(json.dumps(json.load(sys.stdin)["services"][sys.argv[1]].get("environment") or {}))' "$1" | hash_env
}
container_env() { docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$1" 2>/dev/null | hash_env --lines; }
for s in "${SETS[@]}"; do echo "${s%%=*}=$(printf %s "${s#*=}" | sha256sum | cut -c1-12)"; done > "$WORK/want"
has_all() { grep -q -x -F -f "$WORK/want" "$1" && [ "$(grep -c -x -F -f "$WORK/want" "$1")" = "${#SETS[@]}" ]; }
page_ok() {  # $1 = base URL: the deletion page there shows the contact line with the mailto link
  curl -s -m 15 "$1/account/delete" 2>/dev/null | grep -q "class=\"contact\".*href=\"mailto:$CONTACT\""
}
others_except_keys() { grep -v -E "$SET_KEYS_RE" "$1"; }

sec "1. precheck"
# A pending release does not conflict (it will recreate the app from the same edited files later);
# only one running at the same moment does, and the change below holds the CD lock for that.
if release_pending; then
  kv RELEASE_STATE "#$BUILD $SHA pending (envapply waits for the CD lock and holds it; the release follows afterwards)"
fi
kv LATEST_CI_SUCCESS "#$BUILD $SHA"; kv APP_REVISION "$APP_REV"
APP_IMAGE_REF=$(docker inspect -f '{{.Config.Image}}' "$APP"); APP_IMAGE_ID=$(image_id_of "$APP")
kv APP_IMAGE "$APP_IMAGE_REF $APP_IMAGE_ID"
kv SETTING "$(printf '%s\n' "${SETS[@]}" | cut -d= -f1 | paste -sd, -) (purge flag untouched)"
if [ -n "$NEW_URL" ]; then
  sudo -n grep -q -F '"https://ssabangpalbang.kr"' "$DEPLOY_APP" 2>/dev/null \
    || fail RELEASE_FIX_4_NOT_INSTALLED "run step controller first: f104-deploy-app would reject the new URL on every release"
  [ "$(http_code "$NEW_URL/actuator/health")" = 200 ] \
    || fail NEW_DOMAIN_NOT_SERVING "$NEW_URL/actuator/health is not 200 over verified HTTPS (run the INF-003 nginx/certificate step first)"
  [ "$(http_code "$NEW_URL/account/delete")" = 200 ] || fail NEW_DOMAIN_NOT_SERVING "$NEW_URL/account/delete"
  [ "${F104_OAUTH_CALLBACKS_CONFIRMED:-}" = yes ] \
    || fail OAUTH_CALLBACKS_NOT_CONFIRMED "register $NEW_URL/account/delete/oauth/{kakao,naver}/callback in the Kakao/Naver consoles, then pass -OAuthCallbacksConfirmed"
  kv NEW_DOMAIN "$NEW_URL serves health and /account/delete over verified HTTPS"
fi
OTHERS="$AI $PG ssabangpalbang-prod-redis-1 ssabangpalbang-prod-kafka-1"
for c in $OTHERS; do docker inspect -f "$c {{.Id}}" "$c" 2>/dev/null; done > "$WORK/others-before"
rendered app > "$WORK/render-app-before" && rendered ai > "$WORK/render-ai-before" || fail COMPOSE_CONFIG_UNREADABLE
container_env "$APP" > "$WORK/container-app-before"
FLYWAY_BEFORE=$(pg_ro "SELECT max(version::int) || '/' || (SELECT count(*) FROM flyway_schema_history WHERE NOT success) FROM flyway_schema_history WHERE version ~ '^[0-9]+\$' AND success")
kv FLYWAY_TOP_AND_FAILED "$FLYWAY_BEFORE"
kv PURGE_FLAG_CONTAINER "$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$APP" 2>/dev/null | sed -n 's/^SSABANGPALBANG_MEMBER_PURGE_ENABLED=//p' | grep . || echo absent)"
if has_all "$WORK/container-app-before" && page_ok "$PUBLIC_URL"; then kv ACCOUNT_DELETION_SETTINGS ALREADY_APPLIED; kv F104_OPS_RESULT PASS; exit 0; fi
# The Compose files the running app was created from, in Compose's order (later files win). The
# keys are set where the app's account-deletion settings already live: production's base file has
# no base URL line, it comes from an override (2026-10-27 COMPOSE_ANCHOR_MISSING).
mapfile -t CFILES < <(compose_files_all "$APP")
[ "${#CFILES[@]}" -gt 0 ] || fail COMPOSE_FILES_UNKNOWN "$APP has no com.docker.compose.project.config_files label"
for f in "${CFILES[@]}"; do sudo -n test -f "$f" || fail COMPOSE_FILE_MISSING "$f"; done
kv COMPOSE_FILES "$(printf '%s\n' "${CFILES[@]}" | paste -sd, -)"
for f in "${CFILES[@]}"; do
  sudo -n grep -n -o -E '^[[:space:]]*(- )?(env_file|SSABANGPALBANG_ACCOUNT_DELETION_[A-Z_]+|SSABANGPALBANG_MEMBER_PURGE_ENABLED)' "$f" 2>/dev/null \
    | sed -E "s#^([0-9]+):[[:space:]]*#KEY_SOURCE $f:\\1 #"
done

sec "2. change (under the CD controller's release lock)"
unlock() { unlock_release; }
F104_LOCK_WAIT_SECONDS=${F104_LOCK_WAIT_SECONDS:-2700} hold_release_lock "$WORK/lock-held"   || fail RELEASE_LOCK_BUSY "a release held $RELEASE_LOCK_FILE for ${F104_LOCK_WAIT_SECONDS:-2700}s; nothing changed"
kv RELEASE_LOCK HELD
# A release may have finished while waiting: then the app was just recreated from a new image.
if [ "$(image_id_of "$APP")" != "$APP_IMAGE_ID" ]; then
  unlock; fail RELEASE_RAN_WHILE_WAITING "the app was recreated by a release while waiting; nothing changed, run envapply again"
fi
BACKUPS=("$ENV_FILE" "${CFILES[@]}")
for f in "${BACKUPS[@]}"; do sudo -n cp -p "$f" "$f.before-envapply-$TS" || { unlock; fail BACKUP_FAILED "$f"; }; done
kv BACKUPS "$(printf '%s.before-envapply-'"$TS"'\n' "${BACKUPS[@]}" | paste -sd' ' -)"
restore() {
  local f rc=0
  for f in "${BACKUPS[@]}"; do sudo -n cp -p "$f.before-envapply-$TS" "$f" || rc=1; done
  return $rc
}
# Edits in place, keeping owner and mode. Mode env: set each key in .env.prod (replace or append).
# Mode compose: for a key Compose does not pass yet, a literal value is replaced on its own line; a
# missing contact key is added next to the effective base URL line (same indentation and syntax),
# else at the end of the app service's environment block of the base file. Never a second line.
edit() {
  sudo -n python3 - "$@" <<'PY' >> "$WORK/edit.out" 2>&1
import os, re, sys
mode, env_path, *rest = sys.argv[1:]
files = rest[:rest.index('--')] if '--' in rest else []
sets = rest[rest.index('--') + 1:] if '--' in rest else rest
CONTACT_KEY = 'SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL'
URL_KEY = 'SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL'
DEFAULT_CONTACT = 'dainreason0617@gmail.com'

def write(path, text):
    st = os.stat(path)
    tmp = path + '.envapply-tmp'
    with open(tmp, 'w', encoding='utf-8', newline='') as f:
        f.write(text)
    if hasattr(os, 'chown'):  # always on the Linux host; absent where the stub tests run on Windows
        os.chown(tmp, st.st_uid, st.st_gid)
    os.chmod(tmp, st.st_mode & 0o7777)
    os.replace(tmp, path)

for kv in sets:
    if kv.split('=', 1)[0] == 'SSABANGPALBANG_MEMBER_PURGE_ENABLED':
        sys.exit('REFUSED_PURGE_FLAG')

if mode == 'env':
    lines = open(env_path, encoding='utf-8', newline='').read().splitlines(keepends=True)
    for kv in sets:
        key, value = kv.split('=', 1)
        hits = [i for i, l in enumerate(lines) if re.match(re.escape(key) + r'=', l)]
        if len(hits) > 1:
            sys.exit('DUPLICATE_KEY_IN_ENV_FILE ' + key)
        if hits:
            eol = '\r\n' if lines[hits[0]].endswith('\r\n') else '\n'
            lines[hits[0]] = key + '=' + value + eol
            print('ENV_FILE ' + key + '=REPLACED')
        else:
            if lines and not lines[-1].endswith('\n'):
                lines[-1] += '\n'
            lines.append(key + '=' + value + '\n')
            print('ENV_FILE ' + key + '=APPENDED')
    write(env_path, ''.join(lines))
    sys.exit(0)

text = {f: open(f, encoding='utf-8', newline='').read().splitlines(keepends=True) for f in files}
entry = lambda key: re.compile(r'^(\s*)(- )?' + re.escape(key) + r'\s*([:=])\s*(.*?)\s*$')

def defining(key):
    """(file, line index, match) of the effective (last) definition of key, or None."""
    found = None
    for f in files:
        for i, l in enumerate(text[f]):
            m = entry(key).match(l.rstrip('\r\n'))
            if m:
                found = (f, i, m)
    return found

def eol_of(lines):
    return '\r\n' if any(l.endswith('\r\n') for l in lines) else '\n'

def terminated(lines, i):
    """Line i ends with a newline (a last line without one would swallow an inserted line)."""
    if not lines[i].endswith('\n'):
        lines[i] += eol_of(lines)

def line_for(m, key, value, eol='\n'):
    return m.group(1) + ('- ' + key + '=' + value if m.group(2) else key + ': ' + value) + eol

for kv in sets:
    key, value = kv.split('=', 1)
    hit = defining(key)
    if hit:
        f, i, m = hit
        if '${' in m.group(4):
            print('COMPOSE ' + key + '=FROM_ENV_FILE_VIA ' + f)
            continue
        text[f][i] = line_for(m, key, value, eol_of(text[f]))
        write(f, ''.join(text[f]))
        print('COMPOSE ' + key + '=LITERAL_REPLACED_IN ' + f)
        continue
    if key != CONTACT_KEY:
        sys.exit('KEY_NOT_IN_COMPOSE ' + key)
    ref = '${' + key + ':-' + DEFAULT_CONTACT + '}'
    anchor = defining(URL_KEY)
    if anchor:
        f, i, m = anchor
        terminated(text[f], i)
        text[f].insert(i + 1, line_for(m, key, ref, eol_of(text[f])))
        write(f, ''.join(text[f]))
        print('COMPOSE ' + key + '=ADDED_NEXT_TO_BASE_URL_IN ' + f)
        continue
    base = files[0]
    lines = text[base]
    app = next((i for i, l in enumerate(lines) if re.match(r'^  app:\s*$', l)), None)
    if app is None:
        sys.exit('APP_SERVICE_NOT_FOUND ' + base)
    end = next((i for i in range(app + 1, len(lines)) if lines[i].strip() and not lines[i].startswith('   ')), len(lines))
    env = next((i for i in range(app + 1, end) if re.match(r'^    environment:\s*$', lines[i])), None)
    if env is None:
        sys.exit('APP_ENVIRONMENT_NOT_FOUND ' + base)
    children = [i for i in range(env + 1, end) if lines[i].strip() and not lines[i].lstrip().startswith('#')]
    block = []
    for i in children:
        if len(lines[i]) - len(lines[i].lstrip(' ')) <= 4:
            break
        block.append(i)
    if not block:
        sys.exit('APP_ENVIRONMENT_EMPTY ' + base)
    first = lines[block[0]]
    indent = first[:len(first) - len(first.lstrip(' '))]
    style_list = first.lstrip(' ').startswith('- ')
    terminated(lines, block[-1])
    new = indent + ('- ' + key + '=' + ref if style_list else key + ': ' + ref) + eol_of(lines)
    lines.insert(block[-1] + 1, new)
    write(base, ''.join(lines))
    print('COMPOSE ' + key + '=ADDED_TO_APP_ENVIRONMENT_IN ' + base)
PY
}
: > "$WORK/edit.out"
edit env "$ENV_FILE" "${SETS[@]}"; EDIT_RC=$?
if [ "$EDIT_RC" = 0 ]; then
  rendered app > "$WORK/render-app-env-only" 2>/dev/null
  if has_all "$WORK/render-app-env-only"; then
    echo "COMPOSE_EDIT=NOT_NEEDED (Compose already passes the values from $ENV_FILE)" >> "$WORK/edit.out"
  else
    edit compose "$ENV_FILE" "${CFILES[@]}" -- "${SETS[@]}"; EDIT_RC=$?
  fi
fi
mask < "$WORK/edit.out"
[ "$EDIT_RC" = 0 ] || { restore; unlock; fail FILE_EDIT_FAILED "$(tail -1 "$WORK/edit.out" | mask)"; }

sec "3. rendered Compose check"
rollback_files() { restore; unlock; fail "$1" "$2 (files restored; the app was not recreated)"; }
HOME=/home/ubuntu "$COMPOSE" config --quiet 2>>"$ERRLOG" || rollback_files COMPOSE_CONFIG_INVALID "f104-compose config"
rendered app > "$WORK/render-app-after" && rendered ai > "$WORK/render-ai-after" || rollback_files COMPOSE_CONFIG_UNREADABLE "render"
has_all "$WORK/render-app-after" || rollback_files RENDERED_VALUE_WRONG "$(cut -d= -f1 "$WORK/want" | paste -sd, -)"
diff <(others_except_keys "$WORK/render-app-before") <(others_except_keys "$WORK/render-app-after") > "$WORK/render-app.diff" \
  || rollback_files OTHER_APP_SETTINGS_WOULD_CHANGE "$(grep -o -E '^[<>] [A-Z0-9_]+' "$WORK/render-app.diff" | cut -c3- | sort -u | paste -sd, -)"
cmp -s "$WORK/render-ai-before" "$WORK/render-ai-after" || rollback_files AI_SETTINGS_WOULD_CHANGE "ai"
kv RENDERED "app $(cut -d= -f1 "$WORK/want" | paste -sd, -)=expected; all other app and ai settings unchanged (purge flag included)"

sec "4. recreate the app container (same image)"
recreate_app() {
  BACKEND_IMAGE=$APP_IMAGE_REF HOME=/home/ubuntu "$COMPOSE" up -d --no-deps --no-build app >> "$WORK/compose-up.log" 2>&1 || return 1
  local _
  for _ in $(seq 1 "${F104_HEALTH_TRIES:-72}"); do
    [ "$(image_id_of "$APP")" = "$APP_IMAGE_ID" ] && container_healthy "$APP" && return 0
    sleep 5
  done
  return 1
}
verify_after() {
  container_env "$APP" > "$WORK/container-app-after"
  has_all "$WORK/container-app-after" || { echo CONTAINER_VALUE_MISSING; return 1; }
  diff <(others_except_keys "$WORK/container-app-before") <(others_except_keys "$WORK/container-app-after") > /dev/null \
    || { echo OTHER_CONTAINER_ENV_CHANGED; return 1; }
  app_internal_health || { echo APP_INTERNAL_HEALTH; return 1; }
  [ "$(http_code "$PUBLIC_URL/actuator/health")" = 200 ] || { echo PUBLIC_HEALTH; return 1; }
  page_ok "$PUBLIC_URL" || { echo CONTACT_NOT_ON_PAGE; return 1; }
  if [ -n "$NEW_URL" ]; then
    page_ok "$NEW_URL" || { echo CONTACT_NOT_ON_NEW_DOMAIN_PAGE; return 1; }
  fi
  for c in $OTHERS; do docker inspect -f "$c {{.Id}}" "$c" 2>/dev/null; done | cmp -s - "$WORK/others-before" \
    || { echo OTHER_CONTAINER_RECREATED; return 1; }
  [ "$(pg_ro "SELECT max(version::int) || '/' || (SELECT count(*) FROM flyway_schema_history WHERE NOT success) FROM flyway_schema_history WHERE version ~ '^[0-9]+\$' AND success")" = "$FLYWAY_BEFORE" ] \
    || { echo FLYWAY_CHANGED; return 1; }
  return 0
}
if recreate_app && result=$(verify_after); then
  unlock
  kv APP_CONTAINER "image=$(image_id_of "$APP") (unchanged) healthy"
  kv CONTAINER_HAS "$(cut -d= -f1 "$WORK/want" | paste -sd, -)=expected; all other env unchanged (hash compare, purge flag included)"
  kv ACCOUNT_DELETE_PAGE "contact line with mailto shown on $PUBLIC_URL${NEW_URL:+ and $NEW_URL}"
  kv OTHER_CONTAINERS "not recreated (ai, postgres, redis, kafka)"
  kv FLYWAY_TOP_AND_FAILED "$FLYWAY_BEFORE (unchanged)"
  kv PUBLIC_HEALTH_HTTP "$(http_code "$PUBLIC_URL/actuator/health")"
  kv TIMER "$(systemctl is-active f104-auto-deploy.timer)/$(systemctl is-enabled f104-auto-deploy.timer)"
  kv PERSISTENCE "values live in $ENV_FILE and the Compose files above; the CD controller recreates the app from the same files"
  kv F104_OPS_RESULT PASS
  exit 0
fi
kv VERIFY_FAIL "${result:-APP_NOT_HEALTHY_WITH_SAME_IMAGE}"
docker logs --tail 300 "$APP" > "$WORK/app.log" 2>&1; error_summary < "$WORK/app.log" | sed 's/^/APP_ERROR /'
restore
if recreate_app && app_internal_health; then kv ROLLBACK PASS; else kv ROLLBACK FAIL; fi
unlock
fail ENVAPPLY_VERIFY_FAILED "${result:-APP_NOT_HEALTHY_WITH_SAME_IMAGE}"
