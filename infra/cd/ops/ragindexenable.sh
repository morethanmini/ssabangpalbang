# shellcheck shell=bash
# Step "ragindexenable" (S15P31F104-279): give report RAG indexing its own writer DB role.
# After a report completes the backend calls POST /internal/v1/rag/reports/{id}; the AI indexed it with the
# chatbot's read-only RAG_DB_* account (f104_rag_reader, default_transaction_read_only=on) and failed with
# ReadOnlySqlTransaction (first seen 2026-11-03 for report 127). The AI now reads RAG_INDEX_DB_* for indexing only.
#   plan  (default) read-only: RAG_INDEX_DB_* in .env.prod and the ai container (presence only), whether the running
#         Compose passes RAG_INDEX_DB_*, role f104_rag_indexer state, DONE reports and how many have REPORT chunks,
#         the reader account, CD lock
#   apply (person-approved; -RagIndexMode apply -TargetSha <sha the AI runs>)
#     precheck  plan + production runs TargetSha, Compose passes RAG_INDEX_DB_*, .env.prod has no RAG_INDEX_DB_*
#               values, the role absent (or exactly the NOLOGIN role an earlier run left)
#     change    under the CD controller's release lock:
#               1. role f104_rag_indexer: SELECT on report, study, apartment, apartment_rag_document;
#                  INSERT/UPDATE/DELETE on apartment_rag_document; USAGE/SELECT on its id sequence; nothing else.
#                  statement_timeout 60s; password generated here and sent as a SCRAM verifier
#               2. back up .env.prod; RAG_INDEX_DB_USER/PASSWORD = the new role
#               3. rendered Compose: ai changes only RAG_INDEX_DB_*, app not at all
#               4. recreate ai only, same image
#     verify    the indexing settings connect as f104_rag_indexer with exactly those rights (no member, no report
#               write), chatbot search still uses f104_rag_reader, health ragEnabled, then one real index call for
#               the newest DONE report (embedding model only, no LLM call) returns indexed=true
#     rollback  any failure after a change: .env.prod restored, ai recreated with the same image, role NOLOGIN
#   backfill (person-approved; after apply) index every visible DONE report that has no REPORT chunk yet,
#         one internal call per report (embedding only). Rows are derived data; the call is idempotent.
# Secrets and the generated password are never printed; the secret files are removed on every exit.
export LC_ALL=C
MODE=${F104_RAG_INDEX_MODE:-plan}
ROLE=f104_rag_indexer
ENV_FILE=${F104_ENV_FILE:-$SRC/infra/.env.prod}
TS=$(date -u +%Y%m%dT%H%M%SZ)
WORK=$OPS_STATE/ragindexenable-$TS
mkdir -p "$WORK" && chmod 700 "$WORK" || fail WORKDIR_CREATE_FAILED "$WORK"
PHASE=none
on_exit() {
  case "$PHASE" in role|env|ai) echo "INTERRUPTED_AFTER_CHANGE=$PHASE (rolling back)"; rollback; unlock_release ;; esac
  rm -f "$WORK/indexer.pw" "$WORK/indexer.verifier" "$WORK/role.out"
}
trap on_exit EXIT
trap 'exit 1' HUP INT TERM
trap '' PIPE
case "$MODE" in plan|apply|backfill) ;; *) fail INVALID_RAG_INDEX_MODE "$MODE" ;; esac

fp() { printf '%s' "$1" | sha256sum | cut -c1-12; }
envval() { sudo -n sed -n "s/^$1=//p" "$ENV_FILE" 2>/dev/null | tail -1 | tr -d '"'"'"'\r'; }
envcount() { sudo -n grep -c "^$1=" "$ENV_FILE" 2>/dev/null || true; }
describe() { if [ -z "$1" ]; then echo EMPTY; else echo "SET(len=${#1})"; fi; }
cenv() { docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$1" 2>/dev/null | sed -n "s/^$2=//p" | head -1; }
hash_env() {
  python3 -c '
import hashlib, json, sys
e = json.load(sys.stdin)
e = dict(x.split("=", 1) for x in e if "=" in x) if isinstance(e, list) else (e or {})
for k in sorted(e):
    print(k + "=" + hashlib.sha256(str(e[k] or "").encode()).hexdigest()[:12])'
}
rendered() {
  HOME=/home/ubuntu "$COMPOSE" config --format json 2>>"$ERRLOG" \
    | python3 -c 'import json, sys; print(json.dumps(json.load(sys.stdin)["services"][sys.argv[1]].get("environment") or {}))' "$1" | hash_env
}
AI_KEYS_RE='^(RAG_INDEX_DB_USER|RAG_INDEX_DB_PASSWORD)='
ai_health() { docker exec "$AI" python -c 'import urllib.request; print(urllib.request.urlopen("http://127.0.0.1:8000/health", timeout=10).read().decode())' 2>/dev/null; }
# One internal index call from inside the ai container (embedding model only). Prints HTTP status and JSON.
# /internal/v1 routes need "Authorization: Bearer $REPORT_INTERNAL_TOKEN" (S15P31F104-231); the token is read
# from the ai container's own environment inside docker exec and never leaves it.
index_call() {
  docker exec -e F104_REPORT_ID="$1" "$AI" python -c '
import json, os, urllib.error, urllib.request
headers = {}
token = os.environ.get("REPORT_INTERNAL_TOKEN", "").strip()
if token:
    headers["Authorization"] = "Bearer " + token
req = urllib.request.Request("http://127.0.0.1:8000/internal/v1/rag/reports/" + os.environ["F104_REPORT_ID"], data=b"", method="POST", headers=headers)
try:
    with urllib.request.urlopen(req, timeout=120) as r:
        d = json.loads(r.read())
        print("INDEX_HTTP=200 report=%s indexed=%s chunks=%s deleted=%s skip=%s" % (d.get("reportId"), d.get("indexed"), d.get("chunkCount"), d.get("deletedCount"), d.get("skipReason")))
except urllib.error.HTTPError as e:
    print("INDEX_HTTP=%s code=%s" % (e.code, (json.loads(e.read() or b"{}").get("detail") or {}).get("code")))' 2>&1 | tail -1 | mask
}

ROLE_STATE_SQL="
WITH r AS (
  SELECT oid AS role_oid, rolsuper, rolcreatedb, rolcreaterole, rolreplication, rolbypassrls, rolinherit,
         rolconnlimit, rolconfig, rolvaliduntil
  FROM pg_roles WHERE rolname = 'f104_rag_indexer')
SELECT 'attrs=' || rolsuper || rolcreatedb || rolcreaterole || rolreplication || rolbypassrls || rolinherit
  || ' connlimit=' || rolconnlimit
  || ' config=' || coalesce((SELECT string_agg(s, ',' ORDER BY s) FROM unnest(rolconfig) s), '')
  || ' relations=' || coalesce((SELECT string_agg(n.nspname || '.' || c.relname || ':' || a.privilege_type, ','
        ORDER BY n.nspname, c.relname, a.privilege_type)
      FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace CROSS JOIN LATERAL aclexplode(c.relacl) a
      WHERE a.grantee = r.role_oid), '')
  || ' columns=' || (SELECT count(*) FROM pg_attribute t CROSS JOIN LATERAL aclexplode(t.attacl) a WHERE a.grantee = r.role_oid)
  || ' schemas=' || coalesce((SELECT string_agg(n.nspname || ':' || a.privilege_type, ',' ORDER BY n.nspname, a.privilege_type)
      FROM pg_namespace n CROSS JOIN LATERAL aclexplode(n.nspacl) a WHERE a.grantee = r.role_oid), '')
  || ' databases=' || coalesce((SELECT string_agg(d.datname || ':' || a.privilege_type, ',' ORDER BY d.datname, a.privilege_type)
      FROM pg_database d CROSS JOIN LATERAL aclexplode(d.datacl) a WHERE a.grantee = r.role_oid), '')
  || ' memberships=' || (SELECT count(*) FROM pg_auth_members m WHERE m.member = r.role_oid OR m.roleid = r.role_oid)
  || ' owns=' || (SELECT count(*) FROM pg_class c WHERE c.relowner = r.role_oid)
  || ' default_acls=' || (SELECT count(*) FROM pg_default_acl a
      WHERE a.defaclrole = r.role_oid OR EXISTS (SELECT 1 FROM aclexplode(a.defaclacl) x WHERE x.grantee = r.role_oid))
  || ' db_settings=' || (SELECT count(*) FROM pg_db_role_setting s WHERE s.setrole = r.role_oid AND s.setdatabase <> 0)
  || ' valid_until=' || coalesce(rolvaliduntil::text, 'none')
FROM r"
expected_role_state() {  # $1 database, $2 id sequence (relname)
  printf '%s' "attrs=falsefalsefalsefalsefalsefalse connlimit=5"
  printf '%s' " config=idle_in_transaction_session_timeout=30s,statement_timeout=60s"
  printf '%s' " relations=public.apartment:SELECT,public.apartment_rag_document:DELETE,public.apartment_rag_document:INSERT,public.apartment_rag_document:SELECT,public.apartment_rag_document:UPDATE"
  printf '%s' ",public.$2:SELECT,public.$2:USAGE,public.report:SELECT,public.study:SELECT"
  printf '%s' " columns=0 schemas=public:USAGE databases=$1:CONNECT memberships=0 owns=0 default_acls=0 db_settings=0 valid_until=none"
}
# Visible DONE reports (same rule as the indexer) without any REPORT chunk. Constant SQL.
UNINDEXED_SQL="SELECT r.id FROM report r JOIN study s ON s.id = r.study_id
  WHERE r.status = 'DONE' AND s.deleted_at IS NULL AND s.status <> 'CANCELED'
    AND NOT EXISTS (SELECT 1 FROM apartment_rag_document d WHERE d.source_type = 'REPORT' AND d.source_id = r.id)
  ORDER BY r.id"

sec "1. precheck (read-only)"
kv MODE "$MODE"
ENV_IDX_USER=$(envval RAG_INDEX_DB_USER); ENV_IDX_PW=$(envval RAG_INDEX_DB_PASSWORD)
kv ENV_RAG_INDEX_DB_ACCOUNT "user=${ENV_IDX_USER:-EMPTY} pw=$(describe "$ENV_IDX_PW") (lines=$(envcount RAG_INDEX_DB_USER)/$(envcount RAG_INDEX_DB_PASSWORD))"
kv ENV_RAG_ENABLED "$(envval RAG_ENABLED)"
kv ENV_FILE_BACKUPS "$(sudo -n sh -c 'ls -1 "$1".before-ragindexenable-* 2>/dev/null | wc -l' sh "$ENV_FILE")"
AI_RAG_USER=$(cenv "$AI" RAG_DB_USER); AI_RAG_PW=$(cenv "$AI" RAG_DB_PASSWORD)
kv AI_CONTAINER_RAG_ACCOUNT "reader=${AI_RAG_USER:-EMPTY} pw_sha=$(fp "$AI_RAG_PW") indexer=$(cenv "$AI" RAG_INDEX_DB_USER | sed 's/^$/EMPTY/')"
kv "CONTAINER $AI" "health=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{end}}' "$AI") started=$(docker inspect -f '{{.State.StartedAt}}' "$AI")"
AI_IMAGE_REF=$(docker inspect -f '{{.Config.Image}}' "$AI"); AI_IMAGE_ID=$(image_id_of "$AI")
AI_REV=$(image_revision "$AI_IMAGE_ID")
kv REVISION "ai=$AI_REV"
PASSES=no
for f in $(compose_files "$AI" | tr ',' ' '); do
  sudo -n grep -q -F 'RAG_INDEX_DB_USER: ${RAG_INDEX_DB_USER:-' "$f" 2>/dev/null && PASSES=yes
done
kv COMPOSE_PASSES_RAG_INDEX_DB "$PASSES"
CODE_READS=$(docker exec "$AI" sh -c 'grep -c RAG_INDEX_DB_USER /app/app/rag/config.py 2>/dev/null || echo 0' | head -1)
kv CODE_READS_RAG_INDEX_DB "$CODE_READS"
kv HEALTH "$(ai_health | mask | cut -c1-300)"
DB_NAME=$(pg_ro "SELECT current_database()")
SEQ=$(pg_ro "SELECT coalesce(split_part(pg_get_serial_sequence('public.apartment_rag_document', 'id'), '.', 2), '')")
kv ID_SEQUENCE "${SEQ:-MISSING}"
ROLE_COUNT=$(pg_ro "SELECT count(*) FROM pg_roles WHERE rolname = 'f104_rag_indexer'")
ROLE_LOGIN=$(pg_ro "SELECT coalesce((SELECT rolcanlogin::text FROM pg_roles WHERE rolname = 'f104_rag_indexer'), 'absent')")
kv ROLE "$ROLE exists=${ROLE_COUNT:-query_failed} login=$ROLE_LOGIN"
if [ "$ROLE_COUNT" = 1 ]; then
  ROLE_STATE=$(pg_ro "$ROLE_STATE_SQL")
  kv ROLE_STATE "$ROLE_STATE"
  [ "$ROLE_STATE" = "$(expected_role_state "$DB_NAME" "$SEQ")" ] && ROLE_MATCH=yes || ROLE_MATCH=no
  kv ROLE_MATCHES_EXPECTED "$ROLE_MATCH"
fi
kv RAG_REPORT_CHUNKS "$(pg_ro "SELECT count(*) || ' rows / ' || count(DISTINCT source_id) || ' reports' FROM apartment_rag_document WHERE source_type = 'REPORT'")"
pg_ro "$UNINDEXED_SQL" > "$WORK/unindexed"
kv UNINDEXED_DONE_REPORTS "$(wc -l < "$WORK/unindexed") ($(tail -5 "$WORK/unindexed" | paste -sd, -) newest)"
if release_pending; then kv RELEASE_PENDING "#$BUILD $SHA (the timer will recreate app/ai with that image)"; else kv RELEASE_PENDING none; fi
if activity=$(deploy_activity); then kv DEPLOY_ACTIVITY "running: $activity"; else kv DEPLOY_ACTIVITY none; fi
sudo -n flock -n "$RELEASE_LOCK_FILE" true 2>/dev/null && kv RELEASE_LOCK FREE || kv RELEASE_LOCK HELD_BY_ANOTHER_PROCESS

cat <<PLAN
apply would:
  1. role $ROLE: $([ "$ROLE_COUNT" = 1 ] && echo "reuse the existing NOLOGIN role (only when ROLE_MATCHES_EXPECTED=yes): new SCRAM verifier + LOGIN" || echo "CREATE ROLE ... LOGIN (SCRAM verifier) NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT CONNECTION LIMIT 5, statement_timeout=60s, idle_in_transaction_session_timeout=30s, CONNECT/USAGE, SELECT ON report, study, apartment, apartment_rag_document, INSERT/UPDATE/DELETE ON apartment_rag_document, USAGE/SELECT ON ${SEQ:-<id sequence>}")
  2. .env.prod (backup first): RAG_INDEX_DB_USER=$ROLE, RAG_INDEX_DB_PASSWORD=<generated> (RAG_DB_* unchanged)
  3. rendered Compose: ai changes only RAG_INDEX_DB_*, app unchanged
  4. recreate ai only ($AI_IMAGE_REF), same image
  5. verify incl. one real index call for report $(tail -1 "$WORK/unindexed" | sed 's/^$/<none>/') (embedding only), else roll back
backfill (separate approval) would index the $(wc -l < "$WORK/unindexed") DONE report(s) without REPORT chunks, one call each.
PLAN
case "$MODE" in plan) finish_step; exit 0 ;; esac

if [ "$MODE" = backfill ]; then
  sec "2. backfill report RAG chunks (embedding only)"
  [ -n "$(cenv "$AI" RAG_INDEX_DB_USER)" ] || fail RAG_INDEX_DB_NOT_SET "run apply first"
  [ -s "$WORK/unindexed" ] || { kv BACKFILL nothing_to_do; finish_step; exit 0; }
  ok=0; bad=""
  while read -r id; do
    out=$(index_call "$id"); echo "REPORT $id $out"
    case "$out" in "INDEX_HTTP=200"*) ok=$((ok + 1)) ;; *) bad="$bad $id" ;; esac
  done < "$WORK/unindexed"
  kv BACKFILL_OK "$ok"
  [ -z "$bad" ] || fail BACKFILL_FAILED "reports:$bad (indexed rows of the others stay; the call is idempotent)"
  finish_step; exit 0
fi

sec "2. apply preconditions"
[ -n "${F104_TARGET_SHA:-}" ] || fail TARGET_SHA_REQUIRED "pass -TargetSha <the develop sha production runs>"
revision_matches "$AI_REV" "$F104_TARGET_SHA" || fail AI_NOT_ON_TARGET_SHA "ai=$AI_REV"
[ "${CODE_READS:-0}" -ge 1 ] 2>/dev/null || fail AI_CODE_TOO_OLD "the running ai does not read RAG_INDEX_DB_* yet (deploy the MR first; nothing changed)"
[ "$PASSES" = yes ] || fail COMPOSE_RAG_INDEX_DB_MISSING "the running Compose does not pass RAG_INDEX_DB_* (sync Compose first; nothing changed)"
[ -n "$SEQ" ] || fail ID_SEQUENCE_MISSING "nothing changed"
case "$ROLE_COUNT" in
  0) ROLE_ACTION=create ;;
  1)
    [ "$ROLE_LOGIN" = false ] || fail ROLE_CAN_LOGIN "the existing role can log in; review it (nothing changed)"
    [ "$ROLE_MATCH" = yes ] || fail ROLE_STATE_UNEXPECTED "review ROLE_STATE (nothing changed)"
    ROLE_ACTION=reuse ;;
  *) fail ROLE_STATE_UNREADABLE "${ROLE_COUNT:-query_failed}" ;;
esac
kv ROLE_ACTION "$ROLE_ACTION"
[ -z "$ENV_IDX_USER" ] && [ -z "$ENV_IDX_PW" ] || fail ENV_RAG_INDEX_DB_ALREADY_SET "review (nothing changed)"
for k in RAG_INDEX_DB_USER RAG_INDEX_DB_PASSWORD; do
  [ "$(envcount $k)" -le 1 ] || fail ENV_KEYS_NOT_EXACTLY_ONCE "$k"
done
[ "$(envval RAG_ENABLED)" = true ] || fail RAG_NOT_ENABLED "indexing needs RAG_ENABLED=true (nothing changed)"
container_healthy "$AI" || fail AI_NOT_HEALTHY

sec "3. change (under the CD release lock)"
unlock() { unlock_release; }
role_nologin() {
  printf '%s\n' "ALTER ROLE f104_rag_indexer NOLOGIN;" \
    | docker exec -i "$PG" sh -c 'psql -X -q -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1' >> "$WORK/role.out" 2>&1
}
restore_env() { sudo -n cp -p "$ENV_FILE.before-ragindexenable-$TS" "$ENV_FILE"; }
recreate_ai() {
  AI_IMAGE=$AI_IMAGE_REF HOME=/home/ubuntu "$COMPOSE" up -d --no-deps --no-build ai >> "$WORK/compose-up.log" 2>&1 || return 1
  local _
  for _ in $(seq 1 "${F104_HEALTH_TRIES:-72}"); do
    [ "$(image_id_of "$AI")" = "$AI_IMAGE_ID" ] && container_healthy "$AI" && return 0
    sleep 5
  done
  return 1
}
rollback() {
  local p=$PHASE
  case "$p" in role|env|ai) ;; *) return 0 ;; esac
  PHASE=rolling_back
  if [ "$p" != role ]; then
    restore_env && sudo -n cmp -s "$ENV_FILE.before-ragindexenable-$TS" "$ENV_FILE" && kv ROLLBACK_ENV restored || kv ROLLBACK_ENV FAILED
  fi
  [ "$p" = ai ] && { recreate_ai && kv ROLLBACK_AI "recreated, healthy" || kv ROLLBACK_AI "FAILED (check $AI)"; }
  role_nologin
  if [ "$(pg_ro "SELECT coalesce((SELECT rolcanlogin::text FROM pg_roles WHERE rolname = 'f104_rag_indexer'), 'absent')")" != true ]; then
    kv ROLLBACK_ROLE "NOLOGIN (or absent)"
  else
    kv ROLLBACK_ROLE "FAILED (the role can still log in)"
  fi
  PHASE=rolled_back
}
abort() { rollback; unlock; fail "$1" "$2"; }
export F104_LOCK_SECONDS=${F104_LOCK_SECONDS:-3600}
F104_LOCK_WAIT_SECONDS=${F104_LOCK_WAIT_SECONDS:-2700} hold_release_lock "$WORK/lock-held" \
  || fail RELEASE_LOCK_BUSY "nothing changed"
kv RELEASE_LOCK HELD
[ "$(image_id_of "$AI")" = "$AI_IMAGE_ID" ] || { unlock; fail RELEASE_RAN_WHILE_WAITING "nothing changed"; }
OTHERS="$APP $PG ssabangpalbang-prod-redis-1 ssabangpalbang-prod-kafka-1"
others_ids() { { for c in $OTHERS; do docker inspect -f "$c {{.Id}}" "$c" 2>/dev/null; done; true; } | { grep -E '^[^ ]+ [0-9a-f]{64}$' || true; }; }
others_ids > "$WORK/others-before"
rendered app > "$WORK/render-app-before" && rendered ai > "$WORK/render-ai-before" || { unlock; fail COMPOSE_CONFIG_UNREADABLE; }
NOW_COUNT=$(pg_ro "SELECT count(*) FROM pg_roles WHERE rolname = 'f104_rag_indexer'")
if [ "$ROLE_ACTION" = create ]; then
  [ "$NOW_COUNT" = 0 ] || { unlock; fail ROLE_CHANGED_WHILE_WAITING "the role appeared (nothing changed)"; }
else
  [ "$NOW_COUNT" = 1 ] && [ "$(pg_ro "$ROLE_STATE_SQL")" = "$(expected_role_state "$DB_NAME" "$SEQ")" ] \
    || { unlock; fail ROLE_CHANGED_WHILE_WAITING "nothing changed"; }
fi

python3 - "$WORK" <<'PY' || { unlock; fail SECRET_GENERATION_FAILED; }
import base64, hashlib, hmac, os, secrets, sys
work = sys.argv[1]
pw = secrets.token_urlsafe(32)
salt, it = os.urandom(16), 4096
salted = hashlib.pbkdf2_hmac("sha256", pw.encode(), salt, it)
client = hmac.new(salted, b"Client Key", "sha256").digest()
server = hmac.new(salted, b"Server Key", "sha256").digest()
b64 = lambda b: base64.b64encode(b).decode()
verifier = "SCRAM-SHA-256$%d:%s$%s:%s" % (it, b64(salt), b64(hashlib.sha256(client).digest()), b64(server))
for name, value in (("indexer.pw", pw), ("indexer.verifier", verifier)):
    fd = os.open(os.path.join(work, name), os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    os.write(fd, value.encode()); os.close(fd)
PY
role_sql() {
  if [ "$ROLE_ACTION" = reuse ]; then
    printf '%s\n' "ALTER ROLE f104_rag_indexer LOGIN PASSWORD '$(cat "$WORK/indexer.verifier")';"
    return
  fi
  cat <<SQL
CREATE ROLE f104_rag_indexer LOGIN PASSWORD '$(cat "$WORK/indexer.verifier")'
  NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT CONNECTION LIMIT 5;
ALTER ROLE f104_rag_indexer SET statement_timeout = '60s';
ALTER ROLE f104_rag_indexer SET idle_in_transaction_session_timeout = '30s';
GRANT CONNECT ON DATABASE :"db" TO f104_rag_indexer;
GRANT USAGE ON SCHEMA public TO f104_rag_indexer;
GRANT SELECT ON TABLE report, study, apartment TO f104_rag_indexer;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE apartment_rag_document TO f104_rag_indexer;
GRANT USAGE, SELECT ON SEQUENCE public.$SEQ TO f104_rag_indexer;
SQL
}
PHASE=role
role_sql | docker exec -i "$PG" sh -c 'psql -X -1 -q -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -v db="$POSTGRES_DB"' \
  >> "$WORK/role.out" 2>&1 || abort ROLE_CHANGE_FAILED "$(error_summary 3 < "$WORK/role.out" | tr '\n' ' ')"
[ "$(pg_ro "$ROLE_STATE_SQL")" = "$(expected_role_state "$DB_NAME" "$SEQ")" ] || abort ROLE_STATE_AFTER_CHANGE_UNEXPECTED "state differs"
kv ROLE_READY "$ROLE ($ROLE_ACTION, LOGIN, state as expected)"

sudo -n cp -p "$ENV_FILE" "$ENV_FILE.before-ragindexenable-$TS" || abort BACKUP_FAILED "$ENV_FILE"
kv BACKUP "$ENV_FILE.before-ragindexenable-$TS"
PHASE=env
sudo -n python3 - "$ENV_FILE" "$WORK/indexer.pw" <<'PY' > "$WORK/edit.out" 2>&1
import os, re, sys
path, pw_file = sys.argv[1:]
lines = open(path, encoding="utf-8", newline="").read().splitlines(keepends=True)
values = {"RAG_INDEX_DB_USER": "f104_rag_indexer", "RAG_INDEX_DB_PASSWORD": open(pw_file).read()}
for key, value in values.items():
    hits = [i for i, l in enumerate(lines) if re.match(re.escape(key) + "=", l)]
    if not hits:
        if lines and not lines[-1].endswith("\n"):
            lines[-1] += "\n"
        lines.append(key + "=" + value + "\n")
        continue
    if len(hits) != 1:
        sys.exit("KEY_COUNT_NOT_ONE " + key)
    eol = "\r\n" if lines[hits[0]].endswith("\r\n") else "\n"
    lines[hits[0]] = key + "=" + value + eol
st = os.stat(path)
tmp = path + ".ragindexenable-tmp"
fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
try:
    with os.fdopen(fd, "w", encoding="utf-8", newline="") as f:
        f.write("".join(lines))
    if hasattr(os, "chown"):
        os.chown(tmp, st.st_uid, st.st_gid)
    os.chmod(tmp, st.st_mode & 0o7777)
    os.replace(tmp, path)
finally:
    if os.path.exists(tmp):
        os.remove(tmp)
print("ENV_FILE_EDITED")
PY
grep -q ENV_FILE_EDITED "$WORK/edit.out" || abort ENV_EDIT_FAILED "$(tail -1 "$WORK/edit.out" | mask)"

sec "4. rendered Compose check"
rendered app > "$WORK/render-app-after" && rendered ai > "$WORK/render-ai-after" || abort COMPOSE_CONFIG_UNREADABLE render
cmp -s "$WORK/render-app-before" "$WORK/render-app-after" || abort APP_SETTINGS_WOULD_CHANGE app
diff <(grep -v -E "$AI_KEYS_RE" "$WORK/render-ai-before") <(grep -v -E "$AI_KEYS_RE" "$WORK/render-ai-after") > /dev/null \
  || abort OTHER_AI_SETTINGS_WOULD_CHANGE ai
grep -q -x "RAG_INDEX_DB_USER=$(fp "$ROLE")" "$WORK/render-ai-after" \
  && grep -q -x "RAG_INDEX_DB_PASSWORD=$(sha256sum < "$WORK/indexer.pw" | cut -c1-12)" "$WORK/render-ai-after" \
  || abort RENDERED_VALUES_WRONG ai
kv RENDERED "ai RAG_INDEX_DB_* set; app and every other ai setting (RAG_DB_* included) unchanged"

sec "5. recreate ai (same image)"
PHASE=ai
recreate_ai || abort AI_RECREATE_FAILED "$(tail -1 "$WORK/compose-up.log" | mask | cut -c1-200)"
kv AI_RECREATED "$(docker inspect -f '{{.State.StartedAt}}' "$AI") image=$AI_IMAGE_ID"

sec "6. verify (embedding only, no LLM call)"
VERIFY=$(docker exec -i "$AI" python - <<'PY' 2>&1 | mask
import json, urllib.request
import psycopg
from app.rag.config import RagSettings
out = []
h = json.loads(urllib.request.urlopen("http://127.0.0.1:8000/health", timeout=10).read())
out.append("HEALTH_ragEnabled=%s" % h.get("ragEnabled"))
out.append("SEARCH_USER=%s" % RagSettings.from_env().user)
s = RagSettings.from_env(for_indexing=True)
out.append("INDEX_USER=%s" % s.user)
with psycopg.connect(host=s.host, port=s.port, dbname=s.database, user=s.user, password=s.password, connect_timeout=5) as c:
    cur = c.cursor()
    cur.execute("SHOW transaction_read_only"); out.append("INDEX_READ_ONLY=%s" % cur.fetchone()[0])
    for t, p in (("apartment_rag_document", "SELECT,INSERT,UPDATE,DELETE"), ("report", "SELECT"), ("study", "SELECT"), ("apartment", "SELECT")):
        cur.execute("SELECT has_table_privilege(current_user, %s, %s)", (t, p)); out.append("CAN_%s=%s" % (t, cur.fetchone()[0]))
    cur.execute("SELECT has_table_privilege(current_user, 'report', 'INSERT,UPDATE,DELETE')"); out.append("WRITE_report=%s" % cur.fetchone()[0])
    cur.execute("SELECT has_table_privilege(current_user, 'member', 'SELECT')"); out.append("SELECT_member=%s" % cur.fetchone()[0])
print("\n".join(out))
PY
)
printf '%s\n' "$VERIFY"
fails=""
for want in HEALTH_ragEnabled=True "SEARCH_USER=$AI_RAG_USER" "INDEX_USER=$ROLE" INDEX_READ_ONLY=off \
            CAN_apartment_rag_document=True CAN_report=True CAN_study=True CAN_apartment=True WRITE_report=False SELECT_member=False; do
  printf '%s\n' "$VERIFY" | grep -q -x -F "$want" || fails="$fails $want"
done
[ "$(fp "$(cenv "$AI" RAG_DB_PASSWORD)")" = "$(fp "$AI_RAG_PW")" ] || fails="$fails RAG_PASSWORD_CHANGED"
[ "$(others_ids)" = "$(cat "$WORK/others-before")" ] || fails="$fails OTHER_CONTAINER_RECREATED"
SAMPLE=$(tail -1 "$WORK/unindexed")
if [ -n "$SAMPLE" ]; then
  INDEXED=$(index_call "$SAMPLE"); kv INDEX_SAMPLE "report=$SAMPLE $INDEXED"
  case "$INDEXED" in "INDEX_HTTP=200"*"indexed=True"*) ;; *) fails="$fails INDEX_CALL" ;; esac
else
  kv INDEX_SAMPLE "none (every DONE report already has chunks)"
fi
if [ -n "$fails" ]; then
  docker logs --since 10m "$AI" 2>&1 | grep -a -iE 'rag index|Traceback' | mask | cut -c1-220 | tail -6
  abort VERIFY_FAILED "missing:$fails"
fi
PHASE=done
unlock
kv RAG_INDEX_ENABLE_RESULT PASS
finish_step
