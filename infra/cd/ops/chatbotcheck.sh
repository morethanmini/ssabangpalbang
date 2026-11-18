# shellcheck shell=bash
# Step "chatbotcheck" (read-only, S15P31F104-23): why a chatbot question ends FAILED
# ("답변을 생성하지 못했습니다") although app and AI are healthy.
#   1. containers: revision, created/started, restarts, health, log driver, networks
#   2. AI settings: plain flags/model ids as values, credentials as PRESENT/EMPTY/ABSENT + sha12 only,
#      where RAG_ENABLED / the RAG DB account come from (host Compose, overrides, env files)
#   3. AI runtime: RAG flag and settings as the running code sees them, one synthetic answer request
#      only while RAG is disabled (it stops at the RAG_DISABLED check: no DB, no LLM call)
#   4. logs: stdout/stderr line counts, report window counts, chatbot failure lines (no bodies)
#   5. database (read-only session): chatbot answer status/latency counts (no content, no member),
#      RAG table/index/embedding readiness, whether the configured RAG role exists and can read
# Changes nothing. Question text, answers, secrets and member data are never printed.
export LC_ALL=C
# The report said "14시경" but was filed before 13:00 KST on 10-28: cover 10-27 00:00 KST until now.
WIN_FROM=${F104_CHATBOT_FROM:-2026-10-26T15:00:00Z}
WIN_TO=${F104_CHATBOT_TO:-$(date -u +%Y-%m-%dT%H:%M:%SZ)}
# The window goes into docker --since/--until and SQL literals: accept a plain UTC timestamp only.
for w in "$WIN_FROM" "$WIN_TO"; do
  [[ $w =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z$ ]] || fail CHATBOT_WINDOW_INVALID "$w"
done
ENV_FILE=$SRC/infra/.env.prod
COMPOSE_FILE=$SRC/infra/docker-compose.prod.yml

fp() { printf '%s' "$1" | sha256sum | cut -c1-12; }
env_of() { docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$1" 2>/dev/null; }
# describe_env ENV_DUMP NAME plain|secret
describe_env() {
  local line v
  line=$(printf '%s\n' "$1" | grep -m1 "^$2=") || { echo ABSENT; return; }
  v=${line#*=}
  [ -z "$v" ] && { echo PRESENT_EMPTY; return; }
  if [ "$3" = plain ]; then printf 'value=%s\n' "$v" | mask; else echo "SET(len=${#v} sha12=$(fp "$v"))"; fi
}
value_of() { printf '%s\n' "$1" | sed -n "s/^$2=//p" | head -1; }

sec "1. containers"
for c in "$APP" "$AI"; do
  kv "CONTAINER $c" "revision=$(image_revision "$(image_id_of "$c")") created=$(docker inspect -f '{{.Created}}' "$c") started=$(docker inspect -f '{{.State.StartedAt}}' "$c") restarts=$(docker inspect -f '{{.RestartCount}}' "$c") health=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{end}}' "$c") log=$(docker inspect -f '{{.HostConfig.LogConfig.Type}}' "$c") networks=$(docker inspect -f '{{range $k, $v := .NetworkSettings.Networks}}{{$k}} {{end}}' "$c")"
  kv "COMPOSE_FILES $c" "$(compose_files_all "$c" | paste -sd, -)"
done
kv REPORT_WINDOW_UTC "$WIN_FROM..$WIN_TO"

sec "2. AI settings (values only for flags, endpoints and model ids)"
AIENV=$(env_of "$AI")
APPENV=$(env_of "$APP")
PGENV=$(env_of "$PG")
for k in RAG_ENABLED RAG_DB_HOST RAG_DB_PORT RAG_DB_NAME RAG_EMBEDDING_MODEL RAG_EMBEDDING_DEVICE AI_REPORT_DB_ENABLED \
         AI_PROVIDER AI_MODEL AI_API_BASE_URL CHATBOT_AI_PROVIDER CHATBOT_AI_MODEL CHATBOT_AI_API_BASE_URL \
         GMS_GEMINI_MODEL GMS_GEMINI_ENDPOINT_URL GMS_OPENAI_MODEL GMS_ANTHROPIC_MODEL AI_STRUCTURED_OUTPUT \
         AI_JSON_RETRY_COUNT AI_READ_TIMEOUT AI_CONNECT_TIMEOUT CHATBOT_SEARCH_REWRITE_ENABLED CHATBOT_LAZY_WEB_ENABLED \
         WEB_SEARCH_PROVIDER LOG_LEVEL TZ; do
  kv "AI_ENV $k" "$(describe_env "$AIENV" "$k" plain)"
done
# Credentials: presence, length and fingerprint only (labels avoid the mask's KEY/PASS words).
for k in RAG_DB_USER:rag_db_user RAG_DB_PASSWORD:rag_db_pw AI_REPORT_DB_USER:report_db_user \
         AI_REPORT_DB_PASSWORD:report_db_pw GMS_KEY:gms_k AI_API_KEY:ai_api_k CHATBOT_AI_API_KEY:chatbot_api_k \
         WEB_SEARCH_API_KEY:web_search_k; do
  kv "AI_CRED ${k#*:}" "$(describe_env "$AIENV" "${k%%:*}" secret)"
done
RAG_USER=$(value_of "$AIENV" RAG_DB_USER)
REPORT_USER=$(value_of "$AIENV" AI_REPORT_DB_USER)
PG_ADMIN=$(value_of "$PGENV" POSTGRES_USER)
if [ -n "$RAG_USER" ]; then
  [ "$RAG_USER" = "$REPORT_USER" ] && kv RAG_USER_EQUALS_REPORT_USER yes || kv RAG_USER_EQUALS_REPORT_USER no
  [ "$RAG_USER" = "$PG_ADMIN" ] && kv RAG_USER_IS_POSTGRES_ADMIN "yes (runbook forbids reusing POSTGRES_USER)" \
    || kv RAG_USER_IS_POSTGRES_ADMIN no
fi
for k in CHATBOT_AI_BASE_URL CHATBOT_AI_READ_TIMEOUT CHATBOT_ANSWER_RECOVERY_ENABLED SPRING_PROFILES_ACTIVE TZ; do
  kv "APP_ENV $k" "$(describe_env "$APPENV" "$k" plain)"
done

echo "where the RAG keys are defined (host files; values masked):"
kv HOST_SOURCE_HEAD "$(git -C "$SRC" log -1 --format='%H %cI' 2>/dev/null || echo unreadable) dirty_files=$(git -C "$SRC" status --porcelain 2>/dev/null | wc -l)"
for f in "$COMPOSE_FILE" "$CFG"/*.override.yml "$PINS_FILE"; do
  sudo -n test -f "$f" || continue
  sudo -n grep -n -E '(RAG_|AI_REPORT_DB_|CHATBOT_AI_)' "$f" 2>/dev/null | mask | sed "s#^#DEFINED_IN $f:#"
done
for f in "$ENV_FILE" /run/secrets/ssabangpalbang.env; do
  if ! sudo -n test -f "$f"; then kv "ENV_FILE $f" ABSENT; continue; fi
  for k in RAG_ENABLED AI_REPORT_DB_ENABLED AI_REPORT_DB_USER AI_REPORT_DB_PASSWORD; do
    n=$(sudo -n grep -c -E "^$k=" "$f" 2>/dev/null)
    v=$(sudo -n sed -n "s/^$k=//p" "$f" 2>/dev/null | tail -1 | tr -d '"'"'"'\r')
    case "$k:$v" in
      *:) d=EMPTY ;;
      RAG_ENABLED:*|AI_REPORT_DB_ENABLED:*) d="value=$v" ;;
      *) d="SET(len=${#v} sha12=$(fp "$v"))" ;;
    esac
    kv "ENV_FILE $f ${k/PASSWORD/PW}" "lines=${n:-0} $d"
  done
done
RENDERED=$(HOME=/home/ubuntu "$COMPOSE" config --format json 2>>"$ERRLOG" | python3 -c '
import json, sys
e = json.load(sys.stdin)["services"]["ai"].get("environment") or {}
e = dict(x.split("=", 1) for x in e if "=" in x) if isinstance(e, list) else e
for k in ("RAG_ENABLED", "AI_REPORT_DB_ENABLED", "RAG_DB_USER", "RAG_DB_PASSWORD"):
    v = e.get(k)
    d = "ABSENT" if k not in e else ("EMPTY" if not v else (v if k.endswith("ENABLED") else "SET"))
    print("COMPOSE_RENDERS_AI " + k.replace("PASSWORD", "PW") + "=" + d)' 2>>"$ERRLOG")
if [ -n "$RENDERED" ]; then printf '%s\n' "$RENDERED"; else kv COMPOSE_RENDERS_AI UNREADABLE; fi

sec "3. AI runtime (no LLM call, no write)"
docker exec -i "$AI" python - <<'PY' 2>&1 | mask | head -40
import json, os, urllib.error, urllib.request
from app.rag.config import RagSettings, is_rag_enabled
enabled = is_rag_enabled()
print("RUNTIME_RAG_ENABLED=%s" % enabled)
settings = None
try:
    settings = RagSettings.from_env()
    print("RUNTIME_RAG_SETTINGS=VALID")
except ValueError as exc:
    text = str(exc)
    safe = text if text.startswith(("missing required RAG settings", "RAG_DB_PORT")) else type(exc).__name__
    print("RUNTIME_RAG_SETTINGS=INVALID " + safe)
try:
    from app.rag.settings_chatbot import ChatbotSettings
    ChatbotSettings.from_env()
    print("RUNTIME_CHATBOT_SETTINGS=VALID")
except Exception as exc:
    print("RUNTIME_CHATBOT_SETTINGS=INVALID " + type(exc).__name__)
model = os.getenv("RAG_EMBEDDING_MODEL", "dragonkue/multilingual-e5-small-ko-v2")
cache = os.path.join(os.getenv("HF_HOME", "/models/huggingface"), "hub", "models--" + model.replace("/", "--"))
print("EMBEDDING_MODEL_CACHED=%s" % os.path.isdir(cache))
if settings is not None:
    try:
        import psycopg
        with psycopg.connect(host=settings.host, port=settings.port, dbname=settings.database,
                             user=settings.user, password=settings.password, connect_timeout=5,
                             options="-c default_transaction_read_only=on -c statement_timeout=5000") as conn:
            cur = conn.cursor()
            cur.execute("SELECT extversion FROM pg_extension WHERE extname = 'vector'")
            row = cur.fetchone()
            print("RAG_DB_CONNECT=OK vector=%s" % (row[0] if row else "MISSING"))
            for table in ("apartment_rag_document", "apartment", "apartment_transaction", "report", "study"):
                cur.execute("SELECT has_table_privilege(current_user, %s, 'SELECT')", (table,))
                print("RAG_DB_SELECT_%s=%s" % (table, cur.fetchone()[0]))
    except Exception as exc:
        print("RAG_DB_CONNECT=FAILED " + type(exc).__name__)
else:
    print("RAG_DB_CONNECT=SKIPPED (settings invalid)")
if not enabled:
    body = json.dumps({"apartmentId": 1, "question": "chatbotcheck synthetic request"}).encode()
    request = urllib.request.Request("http://127.0.0.1:8000/internal/v1/chatbot/answers", data=body,
                                     headers={"Content-Type": "application/json"}, method="POST")
    try:
        with urllib.request.urlopen(request, timeout=10) as response:
            print("SYNTHETIC_ANSWER_HTTP=%s" % response.status)
    except urllib.error.HTTPError as exc:
        try:
            code = json.loads(exc.read()).get("detail", {}).get("code")
        except Exception:
            code = "unparsed"
        print("SYNTHETIC_ANSWER_HTTP=%s code=%s" % (exc.code, code))
    except Exception as exc:
        print("SYNTHETIC_ANSWER_HTTP=ERROR " + type(exc).__name__)
else:
    print("SYNTHETIC_ANSWER_HTTP=SKIPPED (RAG enabled: a request would call the DB and the LLM)")
PY

sec "4. logs (counts and fixed failure phrases only)"
for c in "$APP" "$AI"; do
  out=$(docker logs "$c" 2>/dev/null | wc -l)
  err=$(docker logs "$c" 2>&1 >/dev/null | wc -l)
  wout=$(docker logs --since "$WIN_FROM" --until "$WIN_TO" "$c" 2>/dev/null | wc -l)
  werr=$(docker logs --since "$WIN_FROM" --until "$WIN_TO" "$c" 2>&1 >/dev/null | wc -l)
  first=$(docker logs --timestamps "$c" 2>&1 | head -1 | cut -c1-30)
  kv "LOG_LINES $c" "all_stdout=$out all_stderr=$err window_stdout=$wout window_stderr=$werr first_line_at=${first:-none}"
done
APPLOG=$(docker logs --timestamps --since "$WIN_FROM" --until "$WIN_TO" "$APP" 2>&1)
for p in 'AI 답변 호출이 실패했습니다' '챗봇 답변 생성에 실패했습니다' 'AI가 빈 답변을 반환했습니다' 'ChatbotAiException' \
         'HTTP 503' 'HTTP 502' 'HTTP 422' '연결하지 못했습니다' 'Read timed out' '챗봇 PENDING 복구' '챗봇 답변 복구 문맥'; do
  kv "APP_WINDOW_COUNT $p" "$(printf '%s\n' "$APPLOG" | grep -c -F "$p")"
done
echo "AI error codes seen in app stack traces (window):"
printf '%s\n' "$APPLOG" | grep -o -E '"code":"[A-Z_]{3,40}"' | sort | uniq -c | head -10
echo "chatbot failure lines (window, first 20: timestamp + fixed text + messageId):"
# sed -n ...p prints only lines it rewrote, so an unexpected log format never leaks a raw line.
printf '%s\n' "$APPLOG" \
  | sed -n -E 's/^([0-9TZ:.-]+) .*(AI 답변 호출이 실패했습니다|챗봇 답변 생성에 실패했습니다|AI가 빈 답변을 반환했습니다)\. messageId=([0-9]+)(, aiErrorCode=([A-Z_]+|null))?.*/\1 \2 messageId=\3 aiErrorCode=\5/p' \
  | head -20
AILOG=$(docker logs --timestamps --since "$WIN_FROM" --until "$WIN_TO" "$AI" 2>&1)
echo "AI chatbot answer requests (window): status counts"
printf '%s\n' "$AILOG" | grep -F '"POST /internal/v1/chatbot/answers' | grep -o -E '" [0-9]{3}' | sort | uniq -c
echo "AI chatbot answer requests (window, first 20: timestamp + status)"
printf '%s\n' "$AILOG" | grep -F '"POST /internal/v1/chatbot/answers' \
  | sed -n -E 's/^([0-9TZ:.-]+) .*" ([0-9]{3}) .*/\1 \2/p' | head -20
echo "AI chatbot failure codes logged by the route (window; logged from the S15P31F104-23 fix on):"
printf '%s\n' "$AILOG" | grep -o -E 'chatbot answer (rejected|failed) code=[A-Z_]+' | sort | uniq -c
kv AI_WINDOW_HEALTH_LINES "$(printf '%s\n' "$AILOG" | grep -c -F 'GET /health')"
kv AI_ALL_CHATBOT_ANSWER_REQUESTS "$(docker logs "$AI" 2>&1 | grep -c -F '"POST /internal/v1/chatbot/answers')"

sec "5. database (read-only session; counts, timings and fixed strings only)"
q() { pg_ro "$1" 2>>"$ERRLOG" || req_fail CHATBOT_QUERY "$2"; }
echo "assistant answers all time by status:"
q "SELECT status || '=' || count(*) FROM chatbot_message WHERE role = 'ASSISTANT' GROUP BY status ORDER BY status" all
kv LAST_COMPLETED_ANSWER_AT "$(q "SELECT coalesce(to_char(max(completed_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI:SS'), 'never') FROM chatbot_message WHERE role = 'ASSISTANT' AND status = 'COMPLETED'" last) KST"
echo "fail reasons (system strings) all time:"
q "SELECT count(*) || ' ' || coalesce(left(fail_reason, 60), '<null>') FROM chatbot_message WHERE role = 'ASSISTANT' AND status = 'FAILED' GROUP BY fail_reason ORDER BY count(*) DESC" reasons | mask
echo "assistant answers per KST hour since 2026-10-27 (hour status count p50_s max_s):"
q "SELECT to_char(created_at AT TIME ZONE 'Asia/Seoul', 'MM-DD HH24'), status, count(*), round(percentile_cont(0.5) WITHIN GROUP (ORDER BY extract(epoch FROM coalesce(completed_at, updated_at) - created_at))::numeric, 2), round(max(extract(epoch FROM coalesce(completed_at, updated_at) - created_at))::numeric, 2) FROM chatbot_message WHERE role = 'ASSISTANT' AND created_at >= '2026-10-26T15:00:00Z' GROUP BY 1, 2 ORDER BY 1, 2" hourly
echo "window answers, newest 60 (created KST, status, seconds to finish, apartment name matches 금호대우):"
q "SELECT to_char(m.created_at AT TIME ZONE 'Asia/Seoul', 'MM-DD HH24:MI:SS'), m.status, round(extract(epoch FROM coalesce(m.completed_at, m.updated_at) - m.created_at)::numeric, 3), (a.name LIKE '%금호대우%') FROM chatbot_message m JOIN chatbot_conversation c ON c.id = m.conversation_id JOIN apartment a ON a.id = c.apartment_id WHERE m.role = 'ASSISTANT' AND m.created_at BETWEEN '$WIN_FROM' AND '$WIN_TO' ORDER BY m.created_at DESC LIMIT 60" window
kv STUCK_IN_PROGRESS_OVER_10M "$(q "SELECT count(*) FROM chatbot_message WHERE role = 'ASSISTANT' AND status IN ('PENDING', 'PROCESSING') AND updated_at < now() - interval '10 minutes'" stuck)"
kv STUCK_OLDEST_CREATED_AT "$(q "SELECT coalesce(to_char(min(created_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI'), 'none') FROM chatbot_message WHERE role = 'ASSISTANT' AND status IN ('PENDING', 'PROCESSING') AND updated_at < now() - interval '10 minutes'" stuckmin) KST"
kv APARTMENTS_NAMED_KUMHO_DAEWOO "$(q "SELECT count(*) FROM apartment WHERE name LIKE '%금호대우%'" kumho)"
echo "RAG readiness:"
kv PGVECTOR "$(q "SELECT coalesce((SELECT extversion FROM pg_extension WHERE extname = 'vector'), 'MISSING')" vector)"
q "SELECT 'RAG_DOCS ' || source_type || '=' || count(*) || ' null_embedding=' || count(*) FILTER (WHERE embedding IS NULL) FROM apartment_rag_document GROUP BY source_type ORDER BY source_type" docs
kv RAG_DOCS_TOTAL "$(q "SELECT count(*) FROM apartment_rag_document" total)"
kv RAG_DOCS_KUMHO_DAEWOO "$(q "SELECT count(*) FROM apartment_rag_document d JOIN apartment a ON a.id = d.apartment_id WHERE a.name LIKE '%금호대우%'" kumhodocs)"
kv RAG_EMBEDDING_TYPE "$(q "SELECT format_type(atttypid, atttypmod) FROM pg_attribute WHERE attrelid = 'apartment_rag_document'::regclass AND attname = 'embedding'" dim)"
q "SELECT 'RAG_INDEX ' || indexname || ' ' || replace(indexdef, 'public.', '') FROM pg_indexes WHERE tablename = 'apartment_rag_document' ORDER BY indexname" idx
kv RAG_TABLE_NON_OWNER_GRANTEES "$(q "SELECT count(DISTINCT grantee) FROM information_schema.role_table_grants WHERE table_name = 'apartment_rag_document' AND grantee NOT IN (SELECT tableowner FROM pg_tables WHERE tablename = 'apartment_rag_document')" grants)"
if [ -n "$RAG_USER" ]; then
  # The role name goes in as a psql variable on stdin, never into the SQL text or the output.
  ROLE_SQL="SELECT 'exists=' || (SELECT count(*) FROM pg_roles WHERE rolname = :'r')
    || ' superuser=' || coalesce((SELECT rolsuper::text FROM pg_roles WHERE rolname = :'r'), 'n/a')
    || ' select_rag=' || coalesce((SELECT has_table_privilege(oid, 'apartment_rag_document', 'SELECT')::text FROM pg_roles WHERE rolname = :'r'), 'n/a');"
  ROLE=$(printf '%s\n' "$ROLE_SQL" | docker exec -i -e PGOPTIONS='-c default_transaction_read_only=on' -e F104_ROLE="$RAG_USER" "$PG" \
    sh -c 'psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -v r="$F104_ROLE" -At' 2>>"$ERRLOG")
  kv RAG_ROLE "${ROLE:-query_failed}"
else
  kv RAG_ROLE "not checked (RAG_DB_USER empty or absent in the AI container)"
fi
finish_step
