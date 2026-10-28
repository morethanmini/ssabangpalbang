# shellcheck shell=bash
# Step "ragenable" (S15P31F104-23): turn on chatbot RAG with a dedicated read-only DB role.
#   plan  (default) read-only: current RAG settings, role/table/pgvector/index state, log_statement,
#         memory/disk, Hugging Face reachability and model cache, CD state, Kumho Daewoo apartment id
#   apply (person-approved; -RagMode apply -TargetSha <sha the AI and app run>)
#     precheck  same as plan + production runs TargetSha (the S15P31F104-23 safety fixes), the role
#               does not exist yet, .env.prod still has RAG_ENABLED=false and an empty RAG account
#     change    under the CD controller's release lock:
#               1. role f104_rag_reader: LOGIN, SELECT on apartment, apartment_rag_document,
#                  apartment_transaction, report, study only, default_transaction_read_only=on,
#                  statement_timeout 10s; the password is generated on the host and sent to
#                  PostgreSQL as a SCRAM verifier (never as plain text)
#               2. warm the embedding model into the ai-model-cache volume (separate process)
#               3. back up .env.prod, set RAG_ENABLED=true, AI_REPORT_DB_USER/PASSWORD
#               4. rendered Compose: only those keys change for ai, nothing for app
#               5. recreate the ai container only, same image
#     verify    health ragEnabled=true, RAG settings valid, role session read-only with exactly the
#               needed SELECT rights and no write right, model cached, one real chatbot answer for
#               the Kumho Daewoo apartment (1-2 LLM calls), other containers not recreated
#     rollback  any failure after the role exists: .env.prod restored, ai recreated with the same
#               image, role set NOLOGIN (kept for review; DROP ROLE is a separate decision)
# Secrets, the generated password and answers' text are never printed (lengths/sha12 only).
export LC_ALL=C
MODE=${F104_RAG_MODE:-plan}
ROLE=f104_rag_reader
TABLES="apartment apartment_rag_document apartment_transaction report study"
ENV_FILE=${F104_ENV_FILE:-$SRC/infra/.env.prod}
TS=$(date -u +%Y%m%dT%H%M%SZ)
WORK=$OPS_STATE/ragenable-$TS
mkdir -p "$WORK" && chmod 700 "$WORK" || fail WORKDIR_CREATE_FAILED "$WORK"
case "$MODE" in plan|apply) ;; *) fail INVALID_RAG_MODE "$MODE" ;; esac

fp() { printf '%s' "$1" | sha256sum | cut -c1-12; }
envval() { sudo -n sed -n "s/^$1=//p" "$ENV_FILE" 2>/dev/null | tail -1 | tr -d '"'"'"'\r'; }
describe() { if [ -z "$1" ]; then echo EMPTY; else echo "SET(len=${#1} sha12=$(fp "$1"))"; fi; }
ai_env() { docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$AI" 2>/dev/null | sed -n "s/^$1=//p" | head -1; }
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
rendered() {
  HOME=/home/ubuntu "$COMPOSE" config --format json 2>>"$ERRLOG" \
    | python3 -c 'import json, sys; print(json.dumps(json.load(sys.stdin)["services"][sys.argv[1]].get("environment") or {}))' "$1" | hash_env
}
container_env() { docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$1" 2>/dev/null | hash_env --lines; }
CHANGED_KEYS_RE='^(RAG_ENABLED|RAG_DB_USER|RAG_DB_PASSWORD|AI_REPORT_DB_USER|AI_REPORT_DB_PASSWORD)='
without_changed() { grep -v -E "$CHANGED_KEYS_RE" "$1"; }

sec "1. precheck (read-only)"
kv MODE "$MODE"
ENV_RAG=$(envval RAG_ENABLED); ENV_USER=$(envval AI_REPORT_DB_USER); ENV_PW=$(envval AI_REPORT_DB_PASSWORD)
kv ENV_RAG_ENABLED "${ENV_RAG:-EMPTY}"
kv ENV_AI_REPORT_DB_ENABLED "$(envval AI_REPORT_DB_ENABLED)"
kv ENV_RAG_ACCOUNT "user=$(describe "$ENV_USER") pw=$(describe "$ENV_PW")"
kv AI_CONTAINER_RAG_ENABLED "$(ai_env RAG_ENABLED)"
AI_IMAGE_REF=$(docker inspect -f '{{.Config.Image}}' "$AI"); AI_IMAGE_ID=$(image_id_of "$AI")
AI_REV=$(image_revision "$AI_IMAGE_ID"); APP_REV=$(image_revision "$(image_id_of "$APP")")
kv REVISIONS "ai=$AI_REV app=$APP_REV"
ROLE_COUNT=$(pg_ro "SELECT count(*) FROM pg_roles WHERE rolname = 'f104_rag_reader'")
kv ROLE_EXISTS "$ROLE ${ROLE_COUNT:-query_failed}"
kv LOG_STATEMENT "$(pg_ro "SHOW log_statement")"
kv PASSWORD_ENCRYPTION "$(pg_ro "SHOW password_encryption")"
kv TABLES_PRESENT "$(pg_ro "SELECT count(*) FROM pg_tables WHERE schemaname = 'public' AND tablename IN ('apartment', 'apartment_rag_document', 'apartment_transaction', 'report', 'study')")/5"
kv PGVECTOR "$(pg_ro "SELECT coalesce((SELECT extversion FROM pg_extension WHERE extname = 'vector'), 'MISSING')")"
kv RAG_DOCS "$(pg_ro "SELECT count(*) || ' null_embedding=' || count(*) FILTER (WHERE embedding IS NULL) FROM apartment_rag_document")"
APT_ID=$(pg_ro "SELECT id FROM apartment WHERE name LIKE '%금호대우%' ORDER BY id LIMIT 1")
kv KUMHO_DAEWOO_APARTMENT_ID "${APT_ID:-none}"
kv HOST_MEMORY_MB "$(free -m | awk '/^Mem:/ {print "total=" $2 " available=" $7}')"
kv AI_MEMORY "$(docker stats --no-stream --format '{{.MemUsage}}' "$AI" 2>/dev/null)"
kv MODEL_VOLUME_DISK "$(docker exec "$AI" df -h /models 2>/dev/null | awk 'NR==2 {print "size=" $2 " avail=" $4}')"
MODEL=$(ai_env RAG_EMBEDDING_MODEL); MODEL=${MODEL:-dragonkue/multilingual-e5-small-ko-v2}
model_state() {
  docker exec -e F104_MODEL="$MODEL" "$AI" python -c '
import os, urllib.request
m = os.environ["F104_MODEL"]
cache = os.path.join(os.getenv("HF_HOME", "/models/huggingface"), "hub", "models--" + m.replace("/", "--"))
try:
    code = urllib.request.urlopen("https://huggingface.co/api/models/" + m, timeout=10).status
except Exception as exc:
    code = type(exc).__name__
print("cached=%s hub=%s" % (os.path.isdir(cache), code))' 2>/dev/null
}
MODEL_STATE=$(model_state)
kv EMBEDDING_MODEL "$MODEL $MODEL_STATE"
if release_pending; then kv RELEASE_PENDING "#$BUILD $SHA (the timer will recreate app/ai with that image)"; else kv RELEASE_PENDING none; fi
if activity=$(deploy_activity); then kv DEPLOY_ACTIVITY "running: $activity"; else kv DEPLOY_ACTIVITY none; fi

cat <<PLAN
apply would:
  1. CREATE ROLE $ROLE LOGIN (SCRAM verifier) NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS
     NOINHERIT CONNECTION LIMIT 10; ALTER ROLE SET default_transaction_read_only=on,
     statement_timeout=10s, idle_in_transaction_session_timeout=30s; GRANT CONNECT, USAGE ON SCHEMA public,
     SELECT ON $TABLES (no other right)
  2. warm $MODEL into the ai-model-cache volume
  3. .env.prod (backup first): RAG_ENABLED=true, AI_REPORT_DB_USER=$ROLE, AI_REPORT_DB_PASSWORD=<generated>
     (AI_REPORT_DB_ENABLED stays $(envval AI_REPORT_DB_ENABLED))
  4. recreate ai only with $AI_IMAGE_REF ($AI_IMAGE_ID)
  5. verify, else roll back (.env.prod restored, ai recreated, role NOLOGIN)
PLAN
if [ "$MODE" = plan ]; then finish_step; exit 0; fi

sec "2. apply preconditions"
[ -n "${F104_TARGET_SHA:-}" ] || fail TARGET_SHA_REQUIRED "pass -TargetSha <the develop sha with the S15P31F104-23 fixes that production runs>"
revision_matches "$AI_REV" "$F104_TARGET_SHA" || fail AI_NOT_ON_TARGET_SHA "ai=$AI_REV"
revision_matches "$APP_REV" "$F104_TARGET_SHA" || fail APP_NOT_ON_TARGET_SHA "app=$APP_REV"
[ "${ROLE_COUNT:-}" = 0 ] || fail ROLE_ALREADY_EXISTS "$ROLE exists (review it before reuse; nothing changed)"
[ "$ENV_RAG" = false ] || fail ENV_RAG_NOT_FALSE "${ENV_RAG:-missing}"
[ -z "$ENV_USER" ] && [ -z "$ENV_PW" ] || fail ENV_RAG_ACCOUNT_ALREADY_SET "nothing changed"
[ "$(sudo -n grep -c -E '^(RAG_ENABLED|AI_REPORT_DB_USER|AI_REPORT_DB_PASSWORD)=' "$ENV_FILE")" = 3 ] \
  || fail ENV_KEYS_NOT_EXACTLY_ONCE "RAG_ENABLED/AI_REPORT_DB_USER/AI_REPORT_DB_PASSWORD must each appear once"
[ -n "$APT_ID" ] || fail KUMHO_DAEWOO_NOT_FOUND
case "$MODEL_STATE" in *cached=True*|*hub=200*) ;; *) fail MODEL_NOT_REACHABLE "$MODEL_STATE" ;; esac
container_healthy "$AI" && container_healthy "$APP" || fail CONTAINERS_NOT_HEALTHY

sec "3. change (under the CD release lock)"
unlock() { unlock_release; }
F104_LOCK_WAIT_SECONDS=${F104_LOCK_WAIT_SECONDS:-2700} hold_release_lock "$WORK/lock-held" \
  || fail RELEASE_LOCK_BUSY "nothing changed"
kv RELEASE_LOCK HELD
[ "$(image_id_of "$AI")" = "$AI_IMAGE_ID" ] || { unlock; fail RELEASE_RAN_WHILE_WAITING "nothing changed"; }
OTHERS="$APP $PG ssabangpalbang-prod-redis-1 ssabangpalbang-prod-kafka-1"
for c in $OTHERS; do docker inspect -f "$c {{.Id}}" "$c" 2>/dev/null; done > "$WORK/others-before"
rendered app > "$WORK/render-app-before" && rendered ai > "$WORK/render-ai-before" || { unlock; fail COMPOSE_CONFIG_UNREADABLE; }

# Password and SCRAM verifier: generated here, kept in mode-600 files under $WORK, never printed.
python3 - "$WORK" <<'PY' || { unlock; fail PASSWORD_GENERATION_FAILED; }
import base64, hashlib, hmac, os, secrets, sys
work = sys.argv[1]
pw = secrets.token_urlsafe(32)
salt, it = os.urandom(16), 4096
salted = hashlib.pbkdf2_hmac("sha256", pw.encode(), salt, it)
client = hmac.new(salted, b"Client Key", "sha256").digest()
server = hmac.new(salted, b"Server Key", "sha256").digest()
b64 = lambda b: base64.b64encode(b).decode()
verifier = "SCRAM-SHA-256$%d:%s$%s:%s" % (it, b64(salt), b64(hashlib.sha256(client).digest()), b64(server))
for name, value in (("rag.pw", pw), ("rag.verifier", verifier)):
    fd = os.open(os.path.join(work, name), os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    os.write(fd, value.encode()); os.close(fd)
PY
role_sql() {
  cat <<SQL
CREATE ROLE f104_rag_reader LOGIN PASSWORD '$(cat "$WORK/rag.verifier")'
  NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT CONNECTION LIMIT 10;
ALTER ROLE f104_rag_reader SET default_transaction_read_only = on;
ALTER ROLE f104_rag_reader SET statement_timeout = '10s';
ALTER ROLE f104_rag_reader SET idle_in_transaction_session_timeout = '30s';
GRANT CONNECT ON DATABASE :"db" TO f104_rag_reader;
GRANT USAGE ON SCHEMA public TO f104_rag_reader;
GRANT SELECT ON TABLE apartment, apartment_rag_document, apartment_transaction, report, study TO f104_rag_reader;
SQL
}
role_sql | docker exec -i "$PG" sh -c 'psql -X -1 -q -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -v db="$POSTGRES_DB"' \
  >> "$WORK/role.out" 2>&1 || { unlock; fail ROLE_CREATE_FAILED "$(tail -1 "$WORK/role.out" | mask | cut -c1-200) (transaction rolled back; nothing else changed)"; }
kv ROLE_CREATED "$ROLE"
role_nologin() {
  printf '%s\n' "ALTER ROLE f104_rag_reader NOLOGIN;" \
    | docker exec -i "$PG" sh -c 'psql -X -q -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1' >> "$WORK/role.out" 2>&1
}

echo "warming the embedding model (first download can take minutes)"
timeout 900 docker exec -e F104_MODEL="$MODEL" "$AI" python -c '
import os
from app.rag.embedder import get_shared_embedder_for
e = get_shared_embedder_for(os.environ["F104_MODEL"], os.getenv("RAG_EMBEDDING_DEVICE", "cpu"))
print("MODEL_WARM dimension=%d" % e.dimension)' 2>>"$ERRLOG" | grep -E '^MODEL_WARM' \
  || { role_nologin; unlock; fail MODEL_WARMUP_FAILED "role set NOLOGIN; .env.prod unchanged"; }
case "$(model_state)" in *cached=True*) kv MODEL_CACHED yes ;; *) role_nologin; unlock; fail MODEL_NOT_CACHED_AFTER_WARMUP "role NOLOGIN" ;; esac

sudo -n cp -p "$ENV_FILE" "$ENV_FILE.before-ragenable-$TS" || { role_nologin; unlock; fail BACKUP_FAILED; }
kv BACKUP "$ENV_FILE.before-ragenable-$TS"
restore_env() { sudo -n cp -p "$ENV_FILE.before-ragenable-$TS" "$ENV_FILE"; }
sudo -n python3 - "$ENV_FILE" "$WORK/rag.pw" <<'PY' > "$WORK/edit.out" 2>&1
import os, re, sys
path, pw_file = sys.argv[1:]
pw = open(pw_file).read()
values = {"RAG_ENABLED": "true", "AI_REPORT_DB_USER": "f104_rag_reader", "AI_REPORT_DB_PASSWORD": pw}
lines = open(path, encoding="utf-8", newline="").read().splitlines(keepends=True)
for key, value in values.items():
    hits = [i for i, l in enumerate(lines) if re.match(re.escape(key) + "=", l)]
    if len(hits) != 1:
        sys.exit("KEY_COUNT_NOT_ONE " + key)
    eol = "\r\n" if lines[hits[0]].endswith("\r\n") else "\n"
    lines[hits[0]] = key + "=" + value + eol
st = os.stat(path)
tmp = path + ".ragenable-tmp"
with open(tmp, "w", encoding="utf-8", newline="") as f:
    f.write("".join(lines))
os.chown(tmp, st.st_uid, st.st_gid)
os.chmod(tmp, st.st_mode & 0o7777)
os.replace(tmp, path)
print("ENV_FILE_EDITED")
PY
grep -q ENV_FILE_EDITED "$WORK/edit.out" || { restore_env; role_nologin; unlock; fail ENV_EDIT_FAILED "$(tail -1 "$WORK/edit.out" | mask)"; }

sec "4. rendered Compose check"
rollback_files() { restore_env; role_nologin; unlock; fail "$1" "$2 (.env.prod restored, role NOLOGIN, ai not recreated)"; }
rendered app > "$WORK/render-app-after" && rendered ai > "$WORK/render-ai-after" || rollback_files COMPOSE_CONFIG_UNREADABLE render
cmp -s "$WORK/render-app-before" "$WORK/render-app-after" || rollback_files APP_SETTINGS_WOULD_CHANGE app
diff <(without_changed "$WORK/render-ai-before") <(without_changed "$WORK/render-ai-after") > /dev/null \
  || rollback_files OTHER_AI_SETTINGS_WOULD_CHANGE ai
PW_SHA=$(sha256sum < "$WORK/rag.pw" | cut -c1-12)
grep -q -x "RAG_ENABLED=$(fp true)" "$WORK/render-ai-after" && grep -q -x "RAG_DB_USER=$(fp "$ROLE")" "$WORK/render-ai-after" \
  && grep -q -x "RAG_DB_PASSWORD=$PW_SHA" "$WORK/render-ai-after" || rollback_files RENDERED_RAG_VALUES_WRONG ai
kv RENDERED "ai RAG_ENABLED/RAG_DB_USER/RAG_DB_PASSWORD (and AI_REPORT_DB_USER/PASSWORD) set; app and every other ai setting unchanged"

sec "5. recreate ai (same image)"
recreate_ai() {
  AI_IMAGE=$AI_IMAGE_REF HOME=/home/ubuntu "$COMPOSE" up -d --no-deps --no-build ai >> "$WORK/compose-up.log" 2>&1 || return 1
  local _
  for _ in $(seq 1 72); do
    [ "$(image_id_of "$AI")" = "$AI_IMAGE_ID" ] && container_healthy "$AI" && return 0
    sleep 5
  done
  return 1
}
rollback_all() {
  restore_env; recreate_ai && kv ROLLBACK_AI "recreated with RAG disabled, healthy" || kv ROLLBACK_AI "FAILED (check $AI)"
  role_nologin && kv ROLLBACK_ROLE NOLOGIN || kv ROLLBACK_ROLE FAILED
  unlock; fail "$1" "$2"
}
recreate_ai || rollback_all AI_RECREATE_FAILED "$(tail -1 "$WORK/compose-up.log" | mask | cut -c1-200)"
kv AI_RECREATED "$(docker inspect -f '{{.State.StartedAt}}' "$AI") image=$AI_IMAGE_ID"

sec "6. verify"
VERIFY=$(docker exec -i -e F104_APT_ID="$APT_ID" "$AI" python - <<'PY' 2>&1 | mask
import json, os, time, urllib.error, urllib.request
import psycopg
from app.rag.config import RagSettings, is_rag_enabled
out = []
out.append("RUNTIME_RAG_ENABLED=%s" % is_rag_enabled())
s = RagSettings.from_env()
with psycopg.connect(host=s.host, port=s.port, dbname=s.database, user=s.user, password=s.password, connect_timeout=5) as c:
    cur = c.cursor()
    cur.execute("SHOW default_transaction_read_only"); out.append("ROLE_READ_ONLY=%s" % cur.fetchone()[0])
    for t in ("apartment", "apartment_rag_document", "apartment_transaction", "report", "study"):
        cur.execute("SELECT has_table_privilege(current_user, %s, 'SELECT')", (t,)); out.append("SELECT_%s=%s" % (t, cur.fetchone()[0]))
    cur.execute("SELECT has_table_privilege(current_user, 'apartment_rag_document', 'INSERT,UPDATE,DELETE')"); out.append("WRITE_RAG=%s" % cur.fetchone()[0])
    cur.execute("SELECT has_table_privilege(current_user, 'member', 'SELECT')"); out.append("SELECT_member=%s" % cur.fetchone()[0])
health = json.loads(urllib.request.urlopen("http://127.0.0.1:8000/health", timeout=10).read())
out.append("HEALTH_RAG_ENABLED=%s" % health.get("ragEnabled"))
body = json.dumps({"apartmentId": int(os.environ["F104_APT_ID"]), "question": "이 단지의 세대수와 주차 정보를 알려 주세요."}).encode()
req = urllib.request.Request("http://127.0.0.1:8000/internal/v1/chatbot/answers", data=body, headers={"Content-Type": "application/json"}, method="POST")
t0 = time.monotonic()
try:
    with urllib.request.urlopen(req, timeout=70) as r:
        d = json.loads(r.read())
        out.append("ANSWER_HTTP=200 basisType=%s sources=%d answer_chars=%d elapsed_s=%.1f" % (d.get("basisType"), len(d.get("sources") or []), len(d.get("answer") or ""), time.monotonic() - t0))
except urllib.error.HTTPError as e:
    code = json.loads(e.read() or b"{}").get("detail", {}).get("code")
    out.append("ANSWER_HTTP=%s code=%s elapsed_s=%.1f" % (e.code, code, time.monotonic() - t0))
print("\n".join(out))
PY
)
printf '%s\n' "$VERIFY"
fails=""
for want in RUNTIME_RAG_ENABLED=True ROLE_READ_ONLY=on SELECT_apartment=True SELECT_apartment_rag_document=True \
            SELECT_apartment_transaction=True SELECT_report=True SELECT_study=True WRITE_RAG=False SELECT_member=False \
            HEALTH_RAG_ENABLED=True ANSWER_HTTP=200; do
  printf '%s\n' "$VERIFY" | grep -q -F "$want" || fails="$fails $want"
done
for c in $OTHERS; do docker inspect -f "$c {{.Id}}" "$c" 2>/dev/null; done | cmp -s - "$WORK/others-before" || fails="$fails OTHER_CONTAINER_RECREATED"
case "$(model_state)" in *cached=True*) ;; *) fails="$fails MODEL_NOT_CACHED" ;; esac
[ -z "$fails" ] || rollback_all VERIFY_FAILED "missing:$fails"
rm -f "$WORK/rag.pw" "$WORK/rag.verifier"
unlock
kv RAG_ENABLE_RESULT PASS
finish_step
