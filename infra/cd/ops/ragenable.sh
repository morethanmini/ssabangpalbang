# shellcheck shell=bash
# Step "ragenable" (S15P31F104-23): turn on chatbot RAG with a dedicated read-only DB role.
#   plan  (default) read-only: current RAG settings, role state (attributes, every grant, login),
#         table/pgvector/index state, log_statement, memory/disk, model cache and a real download probe,
#         CD state and release lock, leftovers of earlier runs (password files, .env.prod backups,
#         the last warm-up error), Kumho Daewoo apartment id
#   probe plan + one real chatbot LLM call (synthetic question, no DB) with the LLM settings apply would set
#   apply (person-approved; -RagMode apply -TargetSha <sha the AI and app run>)
#     precheck  same as plan + production runs TargetSha, .env.prod still has RAG_ENABLED=false and an
#               empty RAG account, the role is absent or exactly the NOLOGIN role an earlier run left
#               (same attributes, settings and grants; anything else stops before any change)
#     change    under the CD controller's release lock:
#               1. warm the embedding model into the ai-model-cache volume first (no DB change yet)
#               2. role f104_rag_reader: create it, or give the existing NOLOGIN role a new password and
#                  LOGIN; SELECT on apartment, apartment_rag_document, apartment_transaction, report,
#                  study only, default_transaction_read_only=on, statement_timeout 10s; the password is
#                  generated here and sent to PostgreSQL as a SCRAM verifier (never as plain text)
#               3. back up .env.prod, set RAG_ENABLED=true, AI_REPORT_DB_USER/PASSWORD, and when the
#                  chatbot LLM client is not configured CHATBOT_AI_API_BASE_URL/CHATBOT_AI_MODEL (the GMS
#                  Gemini endpoint and model the ai container already has in GMS_GEMINI_*)
#               4. rendered Compose: only those keys change for ai, nothing for app
#               5. recreate the ai container only, same image
#     verify    health ragEnabled=true, RAG settings valid, role session read-only with exactly the
#               needed SELECT rights and no write right, model cached, one real chatbot answer for
#               the Kumho Daewoo apartment (1-2 LLM calls), other containers not recreated
#     rollback  any failure after a change: .env.prod restored, ai recreated with the same image,
#               role set NOLOGIN (kept for review; DROP ROLE is a separate decision)
# Secrets, the generated password and answers' text are never printed (lengths/sha12 only); the
# password files are removed on every exit.
# 2026-10-28 first apply failed MODEL_WARMUP_FAILED: `timeout 900 docker exec` ran the docker binary
# instead of lib.sh's sudo wrapper function (the ssh user is not in the docker group). Commands run
# under timeout/xargs must call `sudo -n docker` themselves.
# 2026-10-28 second apply: RAG worked (role, model, health) but the answer failed PROVIDER_FAILED. The chatbot
# LLM client takes AI_API_BASE_URL/AI_MODEL (or CHATBOT_AI_*), which .env.prod (from .env.prod.example) leaves
# empty; the checklist works because it reads GMS_GEMINI_*. The client was "not configured" and never called GMS.
export LC_ALL=C
MODE=${F104_RAG_MODE:-plan}
ROLE=f104_rag_reader
TABLES="apartment apartment_rag_document apartment_transaction report study"
ENV_FILE=${F104_ENV_FILE:-$SRC/infra/.env.prod}
WARMUP_SECONDS=${F104_WARMUP_SECONDS:-900}
TS=$(date -u +%Y%m%dT%H%M%SZ)
WORK=$OPS_STATE/ragenable-$TS
mkdir -p "$WORK" && chmod 700 "$WORK" || fail WORKDIR_CREATE_FAILED "$WORK"
# What this run changed so far (none | role | env | ai | done | rolled_back). If the step ends any other
# way than through abort/finish (ssh dropped, signal), the exit handler rolls the change back. SIGPIPE is
# ignored so a closed output stream cannot kill the step between a change and its rollback.
PHASE=none
on_exit() {
  case "$PHASE" in role|env|ai) echo "INTERRUPTED_AFTER_CHANGE=$PHASE (rolling back)"; rollback; unlock_release ;; esac
  rm -f "$WORK/rag.pw" "$WORK/rag.verifier" "$WORK/role.out"
}
trap on_exit EXIT
trap 'exit 1' HUP INT TERM
trap '' PIPE
case "$MODE" in plan|probe|apply) ;; *) fail INVALID_RAG_MODE "$MODE" ;; esac

fp() { printf '%s' "$1" | sha256sum | cut -c1-12; }
envval() { sudo -n sed -n "s/^$1=//p" "$ENV_FILE" 2>/dev/null | tail -1 | tr -d '"'"'"'\r'; }
describe() { if [ -z "$1" ]; then echo EMPTY; else echo "SET(len=${#1})"; fi; }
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
CHANGED_KEYS_RE='^(RAG_ENABLED|RAG_DB_USER|RAG_DB_PASSWORD|AI_REPORT_DB_USER|AI_REPORT_DB_PASSWORD|CHATBOT_AI_API_BASE_URL|CHATBOT_AI_MODEL)='
without_changed() { grep -v -E "$CHANGED_KEYS_RE" "$1"; }
# The chatbot's LLM client as the ai code builds it (extra args: docker exec -e overrides). No LLM call.
llm_state() {
  docker exec "$@" "$AI" python -c '
from urllib.parse import urlsplit
from app.providers.llm_provider import create_llm_provider
from app.schemas.chatbot import CHATBOT_ANSWER_RESPONSE_SCHEMA
p = create_llm_provider(CHATBOT_ANSWER_RESPONSE_SCHEMA, purpose="CHATBOT")
base = getattr(p, "endpoint_url", None) or getattr(p, "base_url", "")
print("configured=%s client=%s host=%s model=%s" % (p.is_configured(), type(p).__name__, urlsplit(base).hostname or "EMPTY", getattr(p, "model", "") or "EMPTY"))' 2>&1 | tail -1 | mask
}

# Everything that decides what the role can do, as one comparable line (constant SQL).
ROLE_STATE_SQL="
WITH r AS (
  SELECT oid AS role_oid, rolsuper, rolcreatedb, rolcreaterole, rolreplication, rolbypassrls, rolinherit,
         rolconnlimit, rolconfig, rolvaliduntil
  FROM pg_roles WHERE rolname = 'f104_rag_reader')
SELECT 'attrs=' || rolsuper || rolcreatedb || rolcreaterole || rolreplication || rolbypassrls || rolinherit
  || ' connlimit=' || rolconnlimit
  || ' config=' || coalesce((SELECT string_agg(s, ',' ORDER BY s) FROM unnest(rolconfig) s), '')
  || ' tables=' || coalesce((SELECT string_agg(n.nspname || '.' || c.relname || ':' || a.privilege_type, ','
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
  || ' shdeps=' || (SELECT coalesce(string_agg(d.deptype::text || ':' || d.classid::regclass::text, ',' ORDER BY d.deptype, d.classid::regclass::text), '')
      FROM pg_shdepend d WHERE d.refclassid = 'pg_authid'::regclass AND d.refobjid = r.role_oid)
  || ' default_acls=' || (SELECT count(*) FROM pg_default_acl a
      WHERE a.defaclrole = r.role_oid OR EXISTS (SELECT 1 FROM aclexplode(a.defaclacl) x WHERE x.grantee = r.role_oid))
  || ' db_settings=' || (SELECT count(*) FROM pg_db_role_setting s WHERE s.setrole = r.role_oid AND s.setdatabase <> 0)
  || ' valid_until=' || coalesce(rolvaliduntil::text, 'none')
FROM r"
expected_role_state() {
  printf '%s' "attrs=falsefalsefalsefalsefalsefalse connlimit=10"
  printf '%s' " config=default_transaction_read_only=on,idle_in_transaction_session_timeout=30s,statement_timeout=10s"
  printf '%s' " tables=public.apartment:SELECT,public.apartment_rag_document:SELECT,public.apartment_transaction:SELECT,public.report:SELECT,public.study:SELECT"
  printf '%s' " columns=0 schemas=public:USAGE databases=$1:CONNECT memberships=0 owns=0"
  # ACL references only: the 5 tables, the database and the schema (anything owned or granted elsewhere adds entries)
  printf '%s' " shdeps=a:pg_class,a:pg_class,a:pg_class,a:pg_class,a:pg_class,a:pg_database,a:pg_namespace"
  printf '%s' " default_acls=0 db_settings=0 valid_until=none"
}
model_state() {
  docker exec -e F104_MODEL="$MODEL" "$AI" python -c '
import os
m = os.environ["F104_MODEL"]
cache = os.path.join(os.getenv("HF_HOME", "/models/huggingface"), "hub", "models--" + m.replace("/", "--"))
print("cached=%s" % os.path.isdir(os.path.join(cache, "snapshots")))' 2>/dev/null
}
# A real file download (config.json) through the hub's redirect to its file CDN: an API page that
# answers 200 does not prove the weights can be fetched.
model_download_probe() {
  docker exec -e F104_MODEL="$MODEL" "$AI" python -c '
import os, time, urllib.parse, urllib.request
m = os.environ["F104_MODEL"]
t0 = time.monotonic()
out = []
# config.json is served by the hub itself; the weights are LFS/Xet objects behind a CDN redirect.
for name, extra in (("config.json", {}), ("model.safetensors", {"Range": "bytes=0-1023"})):
    try:
        req = urllib.request.Request("https://huggingface.co/%s/resolve/main/%s" % (m, name), headers=extra)
        with urllib.request.urlopen(req, timeout=20) as r:
            n = len(r.read())
            out.append("%s=OK http=%s bytes=%d host=%s" % (name, r.status, n, urllib.parse.urlparse(r.url).hostname))
    except Exception as exc:
        out.append("%s=FAILED %s" % (name, type(exc).__name__))
ok = all("=OK" in x for x in out)
print("download=%s %s secs=%.1f" % ("OK" if ok else "FAILED", " ".join(out), time.monotonic() - t0))' 2>/dev/null
}

sec "1. precheck (read-only)"
kv MODE "$MODE"
ENV_RAG=$(envval RAG_ENABLED); ENV_USER=$(envval AI_REPORT_DB_USER); ENV_PW=$(envval AI_REPORT_DB_PASSWORD)
kv ENV_RAG_ENABLED "${ENV_RAG:-EMPTY}"
kv ENV_AI_REPORT_DB_ENABLED "$(envval AI_REPORT_DB_ENABLED)"
kv ENV_RAG_ACCOUNT "user=$(describe "$ENV_USER") pw=$(describe "$ENV_PW")"
kv ENV_FILE_BACKUPS "$(sudo -n sh -c 'ls -1 "$1".before-ragenable-* 2>/dev/null | wc -l' sh "$ENV_FILE")"
kv AI_CONTAINER_RAG_ENABLED "$(ai_env RAG_ENABLED)"
for c in "$APP" "$AI"; do
  kv "CONTAINER $c" "health=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{end}}' "$c") started=$(docker inspect -f '{{.State.StartedAt}}' "$c")"
done
AI_IMAGE_REF=$(docker inspect -f '{{.Config.Image}}' "$AI"); AI_IMAGE_ID=$(image_id_of "$AI")
AI_REV=$(image_revision "$AI_IMAGE_ID"); APP_REV=$(image_revision "$(image_id_of "$APP")")
kv REVISIONS "ai=$AI_REV app=$APP_REV"
# Chatbot LLM settings apply would add: the GMS Gemini endpoint/model the ai container already has.
GMS_MODEL=$(ai_env GMS_GEMINI_MODEL); GMS_ENDPOINT=$(ai_env GMS_GEMINI_ENDPOINT_URL)
LLM_MODEL=${F104_CHATBOT_LLM_MODEL:-$GMS_MODEL}
LLM_BASE=${F104_CHATBOT_LLM_BASE_URL:-}
if [ -z "$LLM_BASE" ] && [ -n "$GMS_MODEL" ] && [ "${GMS_ENDPOINT%/v1beta/models/"$GMS_MODEL":generateContent}" != "$GMS_ENDPOINT" ]; then
  LLM_BASE=${GMS_ENDPOINT%/v1beta/models/"$GMS_MODEL":generateContent}
fi
ENV_LLM_BASE=$(envval CHATBOT_AI_API_BASE_URL); ENV_LLM_MODEL=$(envval CHATBOT_AI_MODEL)
LLM_NOW=$(llm_state)
LLM_PROPOSED=$(llm_state -e CHATBOT_AI_API_BASE_URL="$LLM_BASE" -e CHATBOT_AI_MODEL="$LLM_MODEL")
case "$LLM_NOW" in configured=True*) SET_LLM=no ;; *) SET_LLM=yes ;; esac
kv CHATBOT_LLM_NOW "$LLM_NOW"
kv ENV_CHATBOT_LLM "CHATBOT_AI_API_BASE_URL=${ENV_LLM_BASE:-EMPTY} CHATBOT_AI_MODEL=${ENV_LLM_MODEL:-EMPTY}"
kv CHATBOT_LLM_PROPOSED "set=$SET_LLM CHATBOT_AI_API_BASE_URL=${LLM_BASE:-UNKNOWN} CHATBOT_AI_MODEL=${LLM_MODEL:-UNKNOWN} -> $LLM_PROPOSED"
DB_NAME=$(pg_ro "SELECT current_database()")
ROLE_COUNT=$(pg_ro "SELECT count(*) FROM pg_roles WHERE rolname = 'f104_rag_reader'")
ROLE_LOGIN=$(pg_ro "SELECT coalesce((SELECT rolcanlogin::text FROM pg_roles WHERE rolname = 'f104_rag_reader'), 'absent')")
ROLE_STATE=$(pg_ro "$ROLE_STATE_SQL")
kv ROLE "$ROLE exists=${ROLE_COUNT:-query_failed} login=$ROLE_LOGIN"
if [ "$ROLE_COUNT" = 1 ]; then
  kv ROLE_STATE "$ROLE_STATE"
  [ "$ROLE_STATE" = "$(expected_role_state "$DB_NAME")" ] && ROLE_MATCH=yes || ROLE_MATCH=no
  kv ROLE_MATCHES_EXPECTED "$ROLE_MATCH"
  kv ROLE_SESSIONS "$(pg_ro "SELECT count(*) FROM pg_stat_activity WHERE usename = 'f104_rag_reader'")"
fi
kv SERVER_VERSION "$(pg_ro "SHOW server_version")"
kv LOG_STATEMENT "$(pg_ro "SHOW log_statement")"
kv PASSWORD_ENCRYPTION "$(pg_ro "SHOW password_encryption")"
kv TABLES_PRESENT "$(pg_ro "SELECT count(*) FROM pg_tables WHERE schemaname = 'public' AND tablename IN ('apartment', 'apartment_rag_document', 'apartment_transaction', 'report', 'study')")/5"
kv PGVECTOR "$(pg_ro "SELECT coalesce((SELECT extversion FROM pg_extension WHERE extname = 'vector'), 'MISSING')")"
kv RAG_DOCS "$(pg_ro "SELECT count(*) || ' null_embedding=' || count(*) FILTER (WHERE embedding IS NULL) FROM apartment_rag_document")"
echo "chatbot answer history (assistant messages per KST month and status) and when this database got its schema:"
pg_ro "SELECT 'ANSWERS ' || m || ' ' || status || '=' || n FROM (SELECT to_char(created_at AT TIME ZONE 'Asia/Seoul', 'YYYY-MM') m, status, count(*) n FROM chatbot_message WHERE role = 'ASSISTANT' GROUP BY 1, 2) s ORDER BY m, status" | { grep . || echo "ANSWERS none"; }
kv FIRST_FAILED_AFTER_LAST_COMPLETED "$(pg_ro "SELECT coalesce(to_char(min(created_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI'), 'none') FROM chatbot_message WHERE role = 'ASSISTANT' AND status = 'FAILED' AND created_at > (SELECT max(completed_at) FROM chatbot_message WHERE status = 'COMPLETED' AND role = 'ASSISTANT')") KST"
kv FLYWAY_INSTALLED "$(pg_ro "SELECT 'V1=' || coalesce(to_char(min(installed_on) FILTER (WHERE version = '1') AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI'), '?') || ' V35(rag 384)=' || coalesce(to_char(min(installed_on) FILTER (WHERE version = '35') AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI'), '?') || ' latest=' || max(version::int) FROM flyway_schema_history WHERE version ~ '^[0-9]+\$'")"
kv RAG_DOCS_CREATED "$(pg_ro "SELECT coalesce(to_char(min(created_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD'), '?') || '..' || coalesce(to_char(max(created_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD'), '?') FROM apartment_rag_document")"
APT_ID=$(pg_ro "SELECT id FROM apartment WHERE name LIKE '%금호대우%' ORDER BY id LIMIT 1")
kv KUMHO_DAEWOO_APARTMENT_ID "${APT_ID:-none}"
kv HOST_MEMORY_MB "$(free -m | awk '/^Mem:/ {print "total=" $2 " available=" $7}')"
kv AI_MEMORY "$(docker stats --no-stream --format '{{.MemUsage}}' "$AI" 2>/dev/null)"
kv MODEL_VOLUME_DISK "$(docker exec "$AI" df -h /models 2>/dev/null | awk 'NR==2 {print "size=" $2 " avail=" $4}')"
kv MODEL_CACHE_WRITABLE "$(docker exec "$AI" sh -c 'd=${HF_HOME:-/models/huggingface}; mkdir -p "$d" && t=$(mktemp -p "$d") && rm -f "$t" && echo yes || echo no' 2>/dev/null)"
MODEL=$(ai_env RAG_EMBEDDING_MODEL); MODEL=${MODEL:-dragonkue/multilingual-e5-small-ko-v2}
MODEL_STATE=$(model_state)
kv EMBEDDING_MODEL "$MODEL $MODEL_STATE"
MODEL_PROBE=$(model_download_probe)
kv MODEL_DOWNLOAD_PROBE "${MODEL_PROBE:-download=FAILED no_output}"
if release_pending; then kv RELEASE_PENDING "#$BUILD $SHA (the timer will recreate app/ai with that image)"; else kv RELEASE_PENDING none; fi
if activity=$(deploy_activity); then kv DEPLOY_ACTIVITY "running: $activity"; else kv DEPLOY_ACTIVITY none; fi
sudo -n flock -n "$RELEASE_LOCK_FILE" true 2>/dev/null && kv RELEASE_LOCK FREE || kv RELEASE_LOCK HELD_BY_ANOTHER_PROCESS
echo "earlier ragenable runs (password files must be gone; newest 5):"
sudo -n sh -c 'for d in $(ls -1dt "$1"/ragenable-* 2>/dev/null | head -6); do
  [ "$d" = "$2" ] && continue
  echo "RUN $(basename "$d") pw_files=$(ls -1 "$d"/rag.pw "$d"/rag.verifier 2>/dev/null | wc -l) role_out_lines=$(cat "$d"/role.out 2>/dev/null | wc -l)"
done' sh "$OPS_STATE" "$WORK"
LAST_WARMUP_ERR=$(sudo -n sh -c 'ls -1t "$1"/errors-*.log 2>/dev/null' sh "$OPS_STATE" | while read -r f; do
  sudo -n grep -l -a -E 'docker|huggingface|Error|denied' "$f" >/dev/null 2>&1 && { echo "$f"; break; }; done)
if [ -n "$LAST_WARMUP_ERR" ]; then
  echo "newest ops error log with docker/model errors: $LAST_WARMUP_ERR (exception classes and docker errors, masked)"
  sudo -n cat "$LAST_WARMUP_ERR" | { grep -a -E 'permission denied|docker|Error|Exception' || true; } | mask | cut -c1-200 | tail -8
fi

cat <<PLAN
apply would:
  1. warm $MODEL into the ai-model-cache volume (sudo docker exec in $AI, up to ${WARMUP_SECONDS}s)
  2. role $ROLE: $([ "$ROLE_COUNT" = 1 ] && echo "reuse the existing NOLOGIN role (only when ROLE_MATCHES_EXPECTED=yes): new SCRAM verifier + LOGIN" || echo "CREATE ROLE ... LOGIN (SCRAM verifier) NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT CONNECTION LIMIT 10, default_transaction_read_only=on, statement_timeout=10s, idle_in_transaction_session_timeout=30s, CONNECT/USAGE, SELECT ON $TABLES")
  3. .env.prod (backup first): RAG_ENABLED=true, AI_REPORT_DB_USER=$ROLE, AI_REPORT_DB_PASSWORD=<generated>
     (AI_REPORT_DB_ENABLED stays $(envval AI_REPORT_DB_ENABLED))
     $([ "$SET_LLM" = yes ] && echo "and CHATBOT_AI_API_BASE_URL=$LLM_BASE, CHATBOT_AI_MODEL=$LLM_MODEL (chatbot LLM client only)" || echo "chatbot LLM client already configured: CHATBOT_AI_* unchanged")
  4. recreate ai only with $AI_IMAGE_REF ($AI_IMAGE_ID)
  5. verify incl. one real Kumho Daewoo answer (1-2 LLM calls), else roll back (.env.prod restored,
     ai recreated, role NOLOGIN)
PLAN
if [ "$MODE" = probe ]; then
  sec "1b. chatbot LLM probe (one real call: synthetic question, no apartment, no DB)"
  PROBE=$(docker exec -i -e CHATBOT_AI_API_BASE_URL="$LLM_BASE" -e CHATBOT_AI_MODEL="$LLM_MODEL" "$AI" python - <<'PY' 2>&1 | mask | tail -3
import asyncio, time
from app.prompts.chatbot_prompt import ANSWER_SYSTEM_PROMPT, build_answer_prompt, current_kst_date
from app.providers.llm_provider import LlmProviderError, create_llm_provider
from app.schemas.chatbot import CHATBOT_ANSWER_RESPONSE_SCHEMA
p = create_llm_provider(CHATBOT_ANSWER_RESPONSE_SCHEMA, purpose="CHATBOT")
prompt = build_answer_prompt("이 단지의 세대수를 알려 주세요.", None, [], [], today=current_kst_date())
t0 = time.monotonic()
try:
    d = asyncio.run(p.complete_json(ANSWER_SYSTEM_PROMPT, prompt))
    print("LLM_PROBE=OK fields=%s answer_chars=%d elapsed_s=%.1f" % (",".join(sorted(d)), len(str(d.get("answer") or "")), time.monotonic() - t0))
except LlmProviderError as e:
    print("LLM_PROBE=FAIL status=%s message=%s elapsed_s=%.1f" % (e.status_code, str(e)[:120], time.monotonic() - t0))
PY
)
  printf '%s\n' "$PROBE"
  printf '%s\n' "$PROBE" | grep -q '^LLM_PROBE=OK' || fail LLM_PROBE_FAILED "see LLM_PROBE"
fi
if [ "$MODE" != apply ]; then finish_step; exit 0; fi

sec "2. apply preconditions"
[ -n "${F104_TARGET_SHA:-}" ] || fail TARGET_SHA_REQUIRED "pass -TargetSha <the develop sha production runs>"
revision_matches "$AI_REV" "$F104_TARGET_SHA" || fail AI_NOT_ON_TARGET_SHA "ai=$AI_REV"
revision_matches "$APP_REV" "$F104_TARGET_SHA" || fail APP_NOT_ON_TARGET_SHA "app=$APP_REV"
case "$ROLE_COUNT" in
  0) ROLE_ACTION=create ;;
  1)
    [ "$ROLE_LOGIN" = false ] || fail ROLE_CAN_LOGIN "the existing role can log in; review it (nothing changed)"
    [ "$ROLE_MATCH" = yes ] || fail ROLE_STATE_UNEXPECTED "the existing role differs from what this step creates; review ROLE_STATE (nothing changed)"
    [ "$(pg_ro "SELECT count(*) FROM pg_stat_activity WHERE usename = 'f104_rag_reader'")" = 0 ] || fail ROLE_HAS_SESSIONS "nothing changed"
    ROLE_ACTION=reuse ;;
  *) fail ROLE_STATE_UNREADABLE "${ROLE_COUNT:-query_failed}" ;;
esac
kv ROLE_ACTION "$ROLE_ACTION"
[ "$ENV_RAG" = false ] || fail ENV_RAG_NOT_FALSE "${ENV_RAG:-missing}"
[ -z "$ENV_USER" ] && [ -z "$ENV_PW" ] || fail ENV_RAG_ACCOUNT_ALREADY_SET "nothing changed"
[ "$(sudo -n grep -c -E '^(RAG_ENABLED|AI_REPORT_DB_USER|AI_REPORT_DB_PASSWORD)=' "$ENV_FILE")" = 3 ] \
  || fail ENV_KEYS_NOT_EXACTLY_ONCE "RAG_ENABLED/AI_REPORT_DB_USER/AI_REPORT_DB_PASSWORD must each appear once"
[ -n "$APT_ID" ] || fail KUMHO_DAEWOO_NOT_FOUND
if [ "$SET_LLM" = yes ]; then
  [ -z "$ENV_LLM_BASE" ] && [ -z "$ENV_LLM_MODEL" ] || fail ENV_CHATBOT_LLM_ALREADY_SET "the client is not configured but CHATBOT_AI_* has values; review (nothing changed)"
  for k in CHATBOT_AI_API_BASE_URL CHATBOT_AI_MODEL; do
    [ "$(sudo -n grep -c "^$k=" "$ENV_FILE")" -le 1 ] || fail ENV_KEYS_NOT_EXACTLY_ONCE "$k appears more than once"
  done
  case "$LLM_PROPOSED" in configured=True*) ;; *) fail CHATBOT_LLM_NOT_CONFIGURABLE "$LLM_PROPOSED (nothing changed)" ;; esac
fi
case "$MODEL_STATE $MODEL_PROBE" in *cached=True*|*download=OK*) ;; *) fail MODEL_NOT_REACHABLE "$MODEL_STATE $MODEL_PROBE" ;; esac
container_healthy "$AI" && container_healthy "$APP" || fail CONTAINERS_NOT_HEALTHY

sec "3. change (under the CD release lock)"
unlock() { unlock_release; }
role_nologin() {
  printf '%s\n' "ALTER ROLE f104_rag_reader NOLOGIN;" \
    | docker exec -i "$PG" sh -c 'psql -X -q -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1' >> "$WORK/role.out" 2>&1
}
restore_env() { sudo -n cp -p "$ENV_FILE.before-ragenable-$TS" "$ENV_FILE"; }
recreate_ai() {
  AI_IMAGE=$AI_IMAGE_REF HOME=/home/ubuntu "$COMPOSE" up -d --no-deps --no-build ai >> "$WORK/compose-up.log" 2>&1 || return 1
  local _
  for _ in $(seq 1 "${F104_HEALTH_TRIES:-72}"); do
    [ "$(image_id_of "$AI")" = "$AI_IMAGE_ID" ] && container_healthy "$AI" && return 0
    sleep 5
  done
  return 1
}
# Undo what this run changed and report what the undo achieved (checked, not assumed).
rollback() {
  local p=$PHASE
  case "$p" in role|env|ai) ;; *) return 0 ;; esac
  PHASE=rolling_back
  if [ "$p" != role ]; then
    restore_env && sudo -n cmp -s "$ENV_FILE.before-ragenable-$TS" "$ENV_FILE" && kv ROLLBACK_ENV restored || kv ROLLBACK_ENV FAILED
  fi
  if [ "$p" = ai ]; then
    recreate_ai && kv ROLLBACK_AI "recreated with RAG disabled, healthy" || kv ROLLBACK_AI "FAILED (check $AI)"
  fi
  role_nologin
  if [ "$(pg_ro "SELECT coalesce((SELECT rolcanlogin::text FROM pg_roles WHERE rolname = 'f104_rag_reader'), 'absent')")" != true ]; then
    kv ROLLBACK_ROLE "NOLOGIN (or absent)"
  else
    kv ROLLBACK_ROLE "FAILED (the role can still log in)"
  fi
  PHASE=rolled_back
}
abort() { rollback; unlock; fail "$1" "$2"; }
# The release lock ends by itself after F104_LOCK_SECONDS: longer than warm-up + recreate + verify + rollback.
export F104_LOCK_SECONDS=${F104_LOCK_SECONDS:-3600}
F104_LOCK_WAIT_SECONDS=${F104_LOCK_WAIT_SECONDS:-2700} hold_release_lock "$WORK/lock-held" \
  || fail RELEASE_LOCK_BUSY "nothing changed"
kv RELEASE_LOCK HELD
[ "$(image_id_of "$AI")" = "$AI_IMAGE_ID" ] || { unlock; fail RELEASE_RAN_WHILE_WAITING "nothing changed"; }
# Password files an earlier failed run left (the 2026-10-28 first apply did not remove them).
STALE=$(sudo -n sh -c 'ls -1 "$1"/ragenable-*/rag.pw "$1"/ragenable-*/rag.verifier 2>/dev/null | grep -v -F "$2/"' sh "$OPS_STATE" "$WORK" | wc -l)
sudo -n sh -c 'for f in "$1"/ragenable-*/rag.pw "$1"/ragenable-*/rag.verifier; do [ -e "$f" ] && rm -f "$f"; done; true' sh "$OPS_STATE"
kv STALE_PASSWORD_FILES_REMOVED "$STALE"
OTHERS="$APP $PG ssabangpalbang-prod-redis-1 ssabangpalbang-prod-kafka-1"
# A missing container only drops its line (inspect fails); pipefail must not turn that into a change.
others_ids() { { for c in $OTHERS; do docker inspect -f "$c {{.Id}}" "$c" 2>/dev/null; done; true; } | { grep -E '^[^ ]+ [0-9a-f]{64}$' || true; }; }
others_ids > "$WORK/others-before"
rendered app > "$WORK/render-app-before" && rendered ai > "$WORK/render-ai-before" || { unlock; fail COMPOSE_CONFIG_UNREADABLE; }

echo "warming the embedding model before any database change (first download can take minutes)"
# sudo -n docker, not the docker function: timeout cannot run a shell function.
timeout -k 10 "$WARMUP_SECONDS" sudo -n docker exec -e F104_MODEL="$MODEL" "$AI" python -c '
import os
from app.rag.embedder import get_shared_embedder_for
e = get_shared_embedder_for(os.environ["F104_MODEL"], os.getenv("RAG_EMBEDDING_DEVICE", "cpu"))
print("MODEL_WARM dimension=%d" % e.dimension)' > "$WORK/warmup.log" 2>&1
WARM_RC=$?
grep -E '^MODEL_WARM' "$WORK/warmup.log" || {
  kv WARMUP_EXIT "$WARM_RC$([ "$WARM_RC" = 124 ] && echo ' (timeout)')"
  error_summary 5 < "$WORK/warmup.log"
  tail -2 "$WORK/warmup.log" | mask | cut -c1-200
  unlock; fail MODEL_WARMUP_FAILED "nothing else changed (no role change, .env.prod unchanged)"
}
case "$(model_state)" in *cached=True*) kv MODEL_CACHED yes ;; *) unlock; fail MODEL_NOT_CACHED_AFTER_WARMUP "nothing else changed" ;; esac

# The role may have changed while waiting for the lock and warming the model: decide again.
NOW_COUNT=$(pg_ro "SELECT count(*) FROM pg_roles WHERE rolname = 'f104_rag_reader'")
NOW_LOGIN=$(pg_ro "SELECT coalesce((SELECT rolcanlogin::text FROM pg_roles WHERE rolname = 'f104_rag_reader'), 'absent')")
NOW_SESSIONS=$(pg_ro "SELECT count(*) FROM pg_stat_activity WHERE usename = 'f104_rag_reader'")
if [ "$ROLE_ACTION" = create ]; then
  [ "$NOW_COUNT" = 0 ] || { unlock; fail ROLE_CHANGED_WHILE_WAITING "the role appeared (nothing changed)"; }
else
  [ "$NOW_COUNT" = 1 ] && [ "$NOW_LOGIN" = false ] && [ "$NOW_SESSIONS" = 0 ] \
    && [ "$(pg_ro "$ROLE_STATE_SQL")" = "$(expected_role_state "$DB_NAME")" ] \
    || { unlock; fail ROLE_CHANGED_WHILE_WAITING "count=$NOW_COUNT login=$NOW_LOGIN sessions=$NOW_SESSIONS (nothing changed)"; }
fi

# Password and SCRAM verifier: generated here, kept in mode-600 files under $WORK (removed on exit).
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
  if [ "$ROLE_ACTION" = reuse ]; then
    # Only the password and LOGIN change; attributes, settings and grants were checked above.
    printf '%s\n' "ALTER ROLE f104_rag_reader LOGIN PASSWORD '$(cat "$WORK/rag.verifier")';"
    return
  fi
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
# From here on every failure goes through abort (or the exit handler): the role is at least NOLOGIN again.
# psql output stays in role.out (removed on exit) and only SQLSTATEs/exception names are printed:
# an echoed statement would carry the verifier.
PHASE=role
role_sql | docker exec -i "$PG" sh -c 'psql -X -1 -q -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -v db="$POSTGRES_DB"' \
  >> "$WORK/role.out" 2>&1 || abort ROLE_CHANGE_FAILED "$(error_summary 3 < "$WORK/role.out" | tr '\n' ' ')"
[ "$(pg_ro "$ROLE_STATE_SQL")" = "$(expected_role_state "$DB_NAME")" ] || abort ROLE_STATE_AFTER_CHANGE_UNEXPECTED "state differs"
kv ROLE_READY "$ROLE ($ROLE_ACTION, LOGIN, state as expected)"

sudo -n cp -p "$ENV_FILE" "$ENV_FILE.before-ragenable-$TS" || abort BACKUP_FAILED "$ENV_FILE"
kv BACKUP "$ENV_FILE.before-ragenable-$TS"
PHASE=env
sudo -n python3 - "$ENV_FILE" "$WORK/rag.pw" "$SET_LLM" "$LLM_BASE" "$LLM_MODEL" <<'PY' > "$WORK/edit.out" 2>&1
import os, re, sys
path, pw_file, set_llm, llm_base, llm_model = sys.argv[1:]
pw = open(pw_file).read()
values = {"RAG_ENABLED": "true", "AI_REPORT_DB_USER": "f104_rag_reader", "AI_REPORT_DB_PASSWORD": pw}
optional = {"CHATBOT_AI_API_BASE_URL": llm_base, "CHATBOT_AI_MODEL": llm_model} if set_llm == "yes" else {}
lines = open(path, encoding="utf-8", newline="").read().splitlines(keepends=True)
for key, value in {**values, **optional}.items():
    hits = [i for i, l in enumerate(lines) if re.match(re.escape(key) + "=", l)]
    if not hits and key in optional:  # absent from .env.prod: append
        if lines and not lines[-1].endswith("\n"):
            lines[-1] += "\n"
        lines.append(key + "=" + value + "\n")
        continue
    if len(hits) != 1:
        sys.exit("KEY_COUNT_NOT_ONE " + key)
    eol = "\r\n" if lines[hits[0]].endswith("\r\n") else "\n"
    lines[hits[0]] = key + "=" + value + eol
st = os.stat(path)
tmp = path + ".ragenable-tmp"
fd = os.open(tmp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
try:
    with os.fdopen(fd, "w", encoding="utf-8", newline="") as f:
        f.write("".join(lines))
    if hasattr(os, "chown"):  # always on the Linux host; absent where the stub tests run on Windows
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
diff <(without_changed "$WORK/render-ai-before") <(without_changed "$WORK/render-ai-after") > /dev/null \
  || abort OTHER_AI_SETTINGS_WOULD_CHANGE ai
PW_SHA=$(sha256sum < "$WORK/rag.pw" | cut -c1-12)
grep -q -x "RAG_ENABLED=$(fp true)" "$WORK/render-ai-after" && grep -q -x "RAG_DB_USER=$(fp "$ROLE")" "$WORK/render-ai-after" \
  && grep -q -x "RAG_DB_PASSWORD=$PW_SHA" "$WORK/render-ai-after" || abort RENDERED_RAG_VALUES_WRONG ai
if [ "$SET_LLM" = yes ]; then
  grep -q -x "CHATBOT_AI_API_BASE_URL=$(fp "$LLM_BASE")" "$WORK/render-ai-after" \
    && grep -q -x "CHATBOT_AI_MODEL=$(fp "$LLM_MODEL")" "$WORK/render-ai-after" || abort RENDERED_CHATBOT_LLM_WRONG ai
fi
kv RENDERED "ai RAG_ENABLED/RAG_DB_USER/RAG_DB_PASSWORD (and AI_REPORT_DB_USER/PASSWORD)$([ "$SET_LLM" = yes ] && echo ", CHATBOT_AI_API_BASE_URL/MODEL") set; app and every other ai setting unchanged"

sec "5. recreate ai (same image)"
PHASE=ai
recreate_ai || abort AI_RECREATE_FAILED "$(tail -1 "$WORK/compose-up.log" | mask | cut -c1-200)"
AI_STARTED=$(docker inspect -f '{{.State.StartedAt}}' "$AI")
kv AI_RECREATED "$AI_STARTED image=$AI_IMAGE_ID"

sec "6. verify"
VERIFY=$(docker exec -i -e F104_APT_ID="$APT_ID" "$AI" python - <<'PY' 2>&1 | mask
import json, os, time, urllib.error, urllib.request
import psycopg
from app.providers.llm_provider import create_llm_provider
from app.rag.config import RagSettings, is_rag_enabled
from app.schemas.chatbot import CHATBOT_ANSWER_RESPONSE_SCHEMA, INSUFFICIENT_EVIDENCE_ANSWER
out = []
out.append("RUNTIME_RAG_ENABLED=%s" % is_rag_enabled())
out.append("CHATBOT_LLM_CONFIGURED=%s" % create_llm_provider(CHATBOT_ANSWER_RESPONSE_SCHEMA, purpose="CHATBOT").is_configured())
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
        grounded = (d.get("answer") or "").strip() not in ("", INSUFFICIENT_EVIDENCE_ANSWER)
        out.append("ANSWER_HTTP=200 basisType=%s sources=%d answer_chars=%d grounded_answer=%s elapsed_s=%.1f" % (d.get("basisType"), len(d.get("sources") or []), len(d.get("answer") or ""), grounded, time.monotonic() - t0))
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
            HEALTH_RAG_ENABLED=True CHATBOT_LLM_CONFIGURED=True ANSWER_HTTP=200; do
  printf '%s\n' "$VERIFY" | grep -q -F "$want" || fails="$fails $want"
done
[ "$(others_ids)" = "$(cat "$WORK/others-before")" ] || fails="$fails OTHER_CONTAINER_RECREATED"
case "$(model_state)" in *cached=True*) ;; *) fails="$fails MODEL_NOT_CACHED" ;; esac
if [ -n "$fails" ]; then
  # The rollback replaces the recreated container and its log: keep the failure lines first.
  echo "ai failure log lines since the recreate (code, cause type, provider status):"
  docker logs --since "$AI_STARTED" "$AI" 2>&1 | grep -a -E 'chatbot answer failed|JSON parse failed|query rewrite failed|not configured' \
    | mask | cut -c1-220 | tail -6
  abort VERIFY_FAILED "missing:$fails"
fi
PHASE=done
unlock
kv RAG_ENABLE_RESULT PASS
finish_step
