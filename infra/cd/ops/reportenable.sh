# shellcheck shell=bash
# Step "reportenable" (S15P31F104-279): turn on the AI report pipeline with a report-only read role.
#   plan  (default) read-only: report flags in .env.prod and the containers, AI/RAG accounts as presence
#         only, whether the running Compose already splits RAG_DB_* from AI_REPORT_DB_* (MR !193), the
#         shared LLM client, role f104_report_reader state, report topic, PENDING reports, CD lock
#   apply (person-approved; -ReportMode apply -TargetSha <sha the AI and app run>)
#     precheck  plan + production runs TargetSha, the running ai already has RAG_DB_* split and a
#               configured shared LLM client, report flags still off, the role absent (or exactly the
#               NOLOGIN role an earlier run left), the RAG account will not change
#     change    under the CD controller's release lock:
#               1. role f104_report_reader: SELECT on the 10 report input tables only,
#                  default_transaction_read_only=on, statement_timeout 30s; password generated here and
#                  sent as a SCRAM verifier (never plain text)
#               2. back up .env.prod; RAG_DB_USER/PASSWORD = the current AI_REPORT_DB_USER/PASSWORD (the RAG
#                  account moves, its values do not change); AI_REPORT_DB_USER/PASSWORD = the new role;
#                  AI_REPORT_DB_ENABLED, REPORT_WORKER_ENABLED, REPORT_KAFKA_ENABLED = true;
#                  REPORT_INTERNAL_TOKEN = generated (one value for ai and app)
#               3. rendered Compose: only those keys change (RAG_DB_* hash-equal), nothing else
#               4. recreate ai, then app, same images
#     verify    health reportWorkerEnabled/Healthy and reportDbEnabled, report role session read-only
#               with SELECT on exactly the 10 tables and no member/write right, RAG account unchanged,
#               token equal in ai and app, other containers not recreated. No LLM call.
#     rollback  any failure after a change: .env.prod restored, ai and app recreated with the same
#               images, role set NOLOGIN (kept for review; DROP ROLE is a separate decision)
#   replay (person-approved; after apply) publish one report request per PENDING report that never
#         left the backend (no PROCESSING lease, no completion), with the payload the backend itself
#         sends (studyId, sessionId, apartmentId, occurredAt). The database is not changed; the worker
#         then claims each report through the backend. -ReportIds limits it to the listed ids.
# Secrets, the generated password and token are never printed (lengths/sha12 only); the secret files
# are removed on every exit.
export LC_ALL=C
MODE=${F104_REPORT_MODE:-plan}
ROLE=f104_report_reader
TABLES="checklist checklist_answer checklist_item field_participant field_record field_session file_meta report stt_job study"
TABLES_SQL="checklist, checklist_answer, checklist_item, field_participant, field_record, field_session, file_meta, report, stt_job, study"
TOPIC=field-visit.report.request.v1
ENV_FILE=${F104_ENV_FILE:-$SRC/infra/.env.prod}
TS=$(date -u +%Y%m%dT%H%M%SZ)
WORK=$OPS_STATE/reportenable-$TS
mkdir -p "$WORK" && chmod 700 "$WORK" || fail WORKDIR_CREATE_FAILED "$WORK"
# What this run changed so far (none | role | env | ai | app | done | rolled_back); see ragenable.sh.
PHASE=none
on_exit() {
  case "$PHASE" in role|env|ai|app) echo "INTERRUPTED_AFTER_CHANGE=$PHASE (rolling back)"; rollback; unlock_release ;; esac
  rm -f "$WORK/report.pw" "$WORK/report.verifier" "$WORK/report.token" "$WORK/role.out"
}
trap on_exit EXIT
trap 'exit 1' HUP INT TERM
trap '' PIPE
case "$MODE" in plan|apply|replay) ;; *) fail INVALID_REPORT_MODE "$MODE" ;; esac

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
AI_KEYS_RE='^(AI_REPORT_DB_USER|AI_REPORT_DB_PASSWORD|AI_REPORT_DB_ENABLED|REPORT_WORKER_ENABLED|REPORT_INTERNAL_TOKEN)='
APP_KEYS_RE='^(REPORT_KAFKA_ENABLED|REPORT_INTERNAL_TOKEN)='
# The shared LLM client the checklist and the report worker use (purpose None). No LLM call.
llm_state() {
  docker exec "$AI" python -c '
from urllib.parse import urlsplit
from app.providers.llm_provider import create_llm_provider
p = create_llm_provider()
base = getattr(p, "endpoint_url", None) or getattr(p, "base_url", "")
print("configured=%s host=%s model=%s" % (p.is_configured(), urlsplit(base).hostname or "EMPTY", getattr(p, "model", "") or "EMPTY"))' 2>&1 | tail -1 | mask
}
ai_health() { docker exec "$AI" python -c 'import urllib.request; print(urllib.request.urlopen("http://127.0.0.1:8000/health", timeout=10).read().decode())' 2>/dev/null; }

ROLE_STATE_SQL="
WITH r AS (
  SELECT oid AS role_oid, rolsuper, rolcreatedb, rolcreaterole, rolreplication, rolbypassrls, rolinherit,
         rolconnlimit, rolconfig, rolvaliduntil
  FROM pg_roles WHERE rolname = 'f104_report_reader')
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
  || ' default_acls=' || (SELECT count(*) FROM pg_default_acl a
      WHERE a.defaclrole = r.role_oid OR EXISTS (SELECT 1 FROM aclexplode(a.defaclacl) x WHERE x.grantee = r.role_oid))
  || ' db_settings=' || (SELECT count(*) FROM pg_db_role_setting s WHERE s.setrole = r.role_oid AND s.setdatabase <> 0)
  || ' valid_until=' || coalesce(rolvaliduntil::text, 'none')
FROM r"
expected_role_state() {
  local t tables=""
  for t in $TABLES; do tables="$tables,public.$t:SELECT"; done
  printf '%s' "attrs=falsefalsefalsefalsefalsefalse connlimit=10"
  printf '%s' " config=default_transaction_read_only=on,idle_in_transaction_session_timeout=30s,statement_timeout=30s"
  printf '%s' " tables=${tables#,} columns=0 schemas=public:USAGE databases=$1:CONNECT memberships=0 owns=0"
  printf '%s' " default_acls=0 db_settings=0 valid_until=none"
}
# PENDING reports that never left the backend: no processing lease, no result. Constant SQL.
PENDING_SQL="SELECT r.id || ' study=' || r.study_id || ' session=' || coalesce(r.field_session_id::text, 'NULL')
  || ' apartment=' || r.apartment_id || ' created=' || to_char(r.created_at AT TIME ZONE 'Asia/Seoul', 'MM-DD HH24:MI')
  FROM report r WHERE r.status = 'PENDING' ORDER BY r.id"

sec "1. precheck (read-only)"
kv MODE "$MODE"
for k in REPORT_KAFKA_ENABLED REPORT_WORKER_ENABLED AI_REPORT_DB_ENABLED RAG_ENABLED; do
  kv "ENV_$k" "$(envval $k) (lines=$(envcount $k))"
done
ENV_REPORT_USER=$(envval AI_REPORT_DB_USER); ENV_REPORT_PW=$(envval AI_REPORT_DB_PASSWORD)
ENV_RAG_USER=$(envval RAG_DB_USER); ENV_RAG_PW=$(envval RAG_DB_PASSWORD); ENV_TOKEN=$(envval REPORT_INTERNAL_TOKEN)
kv ENV_AI_REPORT_DB_ACCOUNT "user=${ENV_REPORT_USER:-EMPTY} pw=$(describe "$ENV_REPORT_PW") (lines=$(envcount AI_REPORT_DB_USER)/$(envcount AI_REPORT_DB_PASSWORD))"
kv ENV_RAG_DB_ACCOUNT "user=${ENV_RAG_USER:-EMPTY} pw=$(describe "$ENV_RAG_PW") (lines=$(envcount RAG_DB_USER)/$(envcount RAG_DB_PASSWORD))"
kv ENV_REPORT_INTERNAL_TOKEN "$(describe "$ENV_TOKEN") (lines=$(envcount REPORT_INTERNAL_TOKEN))"
kv ENV_FILE_BACKUPS "$(sudo -n sh -c 'ls -1 "$1".before-reportenable-* 2>/dev/null | wc -l' sh "$ENV_FILE")"
AI_RAG_USER=$(cenv "$AI" RAG_DB_USER); AI_RAG_PW=$(cenv "$AI" RAG_DB_PASSWORD)
kv AI_CONTAINER_RAG_ACCOUNT "user=${AI_RAG_USER:-EMPTY} pw_sha=$(fp "$AI_RAG_PW")"
kv AI_CONTAINER_FLAGS "REPORT_WORKER_ENABLED=$(cenv "$AI" REPORT_WORKER_ENABLED) AI_REPORT_DB_ENABLED=$(cenv "$AI" AI_REPORT_DB_ENABLED) token=$(describe "$(cenv "$AI" REPORT_INTERNAL_TOKEN)")"
kv APP_CONTAINER_FLAGS "REPORT_KAFKA_ENABLED=$(cenv "$APP" REPORT_KAFKA_ENABLED) token=$(describe "$(cenv "$APP" REPORT_INTERNAL_TOKEN)")"
for c in "$APP" "$AI"; do
  kv "CONTAINER $c" "health=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{end}}' "$c") started=$(docker inspect -f '{{.State.StartedAt}}' "$c")"
done
AI_IMAGE_REF=$(docker inspect -f '{{.Config.Image}}' "$AI"); AI_IMAGE_ID=$(image_id_of "$AI")
APP_IMAGE_REF=$(docker inspect -f '{{.Config.Image}}' "$APP"); APP_IMAGE_ID=$(image_id_of "$APP")
AI_REV=$(image_revision "$AI_IMAGE_ID"); APP_REV=$(image_revision "$APP_IMAGE_ID")
kv REVISIONS "ai=$AI_REV app=$APP_REV"
# MR !193: RAG_DB_* are read first and fall back to AI_REPORT_DB_*. Without it, moving AI_REPORT_DB_* would
# move the chatbot's RAG account too.
SPLIT=no
for f in $(compose_files "$AI" | tr ',' ' '); do
  sudo -n grep -q -F 'RAG_DB_USER: ${RAG_DB_USER:-' "$f" 2>/dev/null && SPLIT=yes
done
kv COMPOSE_RAG_ACCOUNT_SPLIT "$SPLIT"
LLM_NOW=$(llm_state)
kv SHARED_LLM_CLIENT "$LLM_NOW"
kv HEALTH "$(ai_health | mask | cut -c1-300)"
DB_NAME=$(pg_ro "SELECT current_database()")
ROLE_COUNT=$(pg_ro "SELECT count(*) FROM pg_roles WHERE rolname = 'f104_report_reader'")
ROLE_LOGIN=$(pg_ro "SELECT coalesce((SELECT rolcanlogin::text FROM pg_roles WHERE rolname = 'f104_report_reader'), 'absent')")
kv ROLE "$ROLE exists=${ROLE_COUNT:-query_failed} login=$ROLE_LOGIN"
if [ "$ROLE_COUNT" = 1 ]; then
  ROLE_STATE=$(pg_ro "$ROLE_STATE_SQL")
  kv ROLE_STATE "$ROLE_STATE"
  [ "$ROLE_STATE" = "$(expected_role_state "$DB_NAME")" ] && ROLE_MATCH=yes || ROLE_MATCH=no
  kv ROLE_MATCHES_EXPECTED "$ROLE_MATCH"
fi
kv TABLES_PRESENT "$(pg_ro "SELECT count(*) FROM pg_tables WHERE schemaname = 'public' AND tablename IN ('checklist', 'checklist_answer', 'checklist_item', 'field_participant', 'field_record', 'field_session', 'file_meta', 'report', 'stt_job', 'study')")/10"
kv PASSWORD_ENCRYPTION "$(pg_ro "SHOW password_encryption")"
kv REPORT_TOPIC "$(timeout 30 sudo -n docker exec ssabangpalbang-prod-kafka-1 /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:19092 --list 2>/dev/null | grep -c -x -F "$TOPIC") ($TOPIC)"
kv REPORTS_BY_STATUS "$(pg_ro "SELECT coalesce(string_agg(status || '=' || n, ' ' ORDER BY status), 'none') FROM (SELECT status, count(*) n FROM report GROUP BY status) s")"
echo "PENDING reports (id, study, session, apartment, created KST):"
pg_ro "$PENDING_SQL" | sed 's/^/PENDING /' | { grep . || echo "PENDING none"; }
if release_pending; then kv RELEASE_PENDING "#$BUILD $SHA (the timer will recreate app/ai with that image)"; else kv RELEASE_PENDING none; fi
if activity=$(deploy_activity); then kv DEPLOY_ACTIVITY "running: $activity"; else kv DEPLOY_ACTIVITY none; fi
sudo -n flock -n "$RELEASE_LOCK_FILE" true 2>/dev/null && kv RELEASE_LOCK FREE || kv RELEASE_LOCK HELD_BY_ANOTHER_PROCESS

cat <<PLAN
apply would:
  1. role $ROLE: $([ "$ROLE_COUNT" = 1 ] && echo "reuse the existing NOLOGIN role (only when ROLE_MATCHES_EXPECTED=yes): new SCRAM verifier + LOGIN" || echo "CREATE ROLE ... LOGIN (SCRAM verifier) NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT CONNECTION LIMIT 10, default_transaction_read_only=on, statement_timeout=30s, idle_in_transaction_session_timeout=30s, CONNECT/USAGE, SELECT ON $TABLES_SQL")
  2. .env.prod (backup first): RAG_DB_USER=${ENV_REPORT_USER:-?} and RAG_DB_PASSWORD=<current AI_REPORT_DB_PASSWORD> (RAG account unchanged),
     AI_REPORT_DB_USER=$ROLE, AI_REPORT_DB_PASSWORD=<generated>, AI_REPORT_DB_ENABLED=true, REPORT_WORKER_ENABLED=true,
     REPORT_KAFKA_ENABLED=true, REPORT_INTERNAL_TOKEN=<generated>
  3. rendered Compose: ai changes only AI_REPORT_DB_*/REPORT_WORKER_ENABLED/REPORT_INTERNAL_TOKEN (RAG_DB_* hash-equal),
     app only REPORT_KAFKA_ENABLED/REPORT_INTERNAL_TOKEN
  4. recreate ai ($AI_IMAGE_REF) then app ($APP_IMAGE_REF), same images
  5. verify (no LLM call), else roll back (.env.prod restored, ai and app recreated, role NOLOGIN)
replay (separate approval) would publish one request per PENDING report above to $TOPIC (key=studyId).
PLAN
case "$MODE" in plan) finish_step; exit 0 ;; replay) ;; apply) ;; esac

if [ "$MODE" = replay ]; then
  sec "2. replay PENDING reports (database unchanged)"
  [ "$(cenv "$APP" REPORT_KAFKA_ENABLED)" = true ] && [ "$(cenv "$AI" REPORT_WORKER_ENABLED)" = true ] \
    || fail REPORT_PIPELINE_NOT_ENABLED "run apply first"
  ai_health | grep -q '"reportWorkerHealthy": *true' || fail REPORT_WORKER_NOT_HEALTHY "nothing published"
  # Payload exactly as KafkaReportRequestAdapter sends it; occurredAt = now (the retry API does the same).
  pg_ro "SELECT r.id || '|' || r.study_id || '|' || json_build_object('studyId', r.study_id, 'sessionId', r.field_session_id,
      'apartmentId', r.apartment_id, 'occurredAt', to_char(now() AT TIME ZONE 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS\"Z\"'))::text
    FROM report r WHERE r.status = 'PENDING' AND r.field_session_id IS NOT NULL ORDER BY r.id" > "$WORK/replay.all" \
    || fail PENDING_QUERY_FAILED
  if [ -n "${F104_REPORT_IDS:-}" ]; then
    grep -E "^($(printf '%s' "$F104_REPORT_IDS" | tr ',' '|'))\|" "$WORK/replay.all" > "$WORK/replay.sel" || true
  else
    cp "$WORK/replay.all" "$WORK/replay.sel"
  fi
  [ -s "$WORK/replay.sel" ] || fail NOTHING_TO_REPLAY "no matching PENDING report"
  sed 's/|.*//' "$WORK/replay.sel" | paste -sd, - | sed 's/^/REPLAY_REPORT_IDS=/'
  cut -d'|' -f2- "$WORK/replay.sel" | timeout 60 sudo -n docker exec -i ssabangpalbang-prod-kafka-1 \
    /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka:19092 --topic "$TOPIC" \
    --producer-property acks=all --property parse.key=true --property key.separator='|' > "$WORK/replay.out" 2>&1 \
    || fail REPLAY_PUBLISH_FAILED "$(tail -1 "$WORK/replay.out" | mask | cut -c1-200)"
  kv REPLAY_PUBLISHED "$(wc -l < "$WORK/replay.sel")"
  echo "waiting up to 10 minutes for the worker (status per replayed report):"
  IDS=$(sed 's/|.*//' "$WORK/replay.sel" | paste -sd, -)
  for _ in $(seq 1 60); do
    LEFT=$(pg_ro "SELECT count(*) FROM report WHERE id IN ($IDS) AND status IN ('PENDING', 'PROCESSING')")
    [ "$LEFT" = 0 ] && break
    sleep 10
  done
  pg_ro "SELECT 'REPORT ' || id || ' status=' || status || ' retryable=' || is_retryable || ' fail=' || coalesce(left(fail_reason, 80), '-') FROM report WHERE id IN ($IDS) ORDER BY id" | mask
  kv REPORT_DLT_ENDS "$(timeout 30 sudo -n docker exec ssabangpalbang-prod-kafka-1 /opt/kafka/bin/kafka-get-offsets.sh --bootstrap-server kafka:19092 --topic field-visit.report.request.dlq.v1 2>/dev/null | paste -sd' ' -)"
  [ "$LEFT" = 0 ] || fail REPLAY_NOT_FINISHED "$LEFT report(s) still PENDING/PROCESSING after 10 minutes (nothing rolled back; see ai logs)"
  finish_step; exit 0
fi

sec "2. apply preconditions"
[ -n "${F104_TARGET_SHA:-}" ] || fail TARGET_SHA_REQUIRED "pass -TargetSha <the develop sha production runs>"
revision_matches "$AI_REV" "$F104_TARGET_SHA" || fail AI_NOT_ON_TARGET_SHA "ai=$AI_REV"
revision_matches "$APP_REV" "$F104_TARGET_SHA" || fail APP_NOT_ON_TARGET_SHA "app=$APP_REV"
[ "$SPLIT" = yes ] || fail COMPOSE_RAG_SPLIT_MISSING "merge and deploy MR !193 first (nothing changed)"
case "$LLM_NOW" in configured=True*) ;; *) fail SHARED_LLM_NOT_CONFIGURED "$LLM_NOW (deploy MR !193 first; nothing changed)" ;; esac
case "$ROLE_COUNT" in
  0) ROLE_ACTION=create ;;
  1)
    [ "$ROLE_LOGIN" = false ] || fail ROLE_CAN_LOGIN "the existing role can log in; review it (nothing changed)"
    [ "$ROLE_MATCH" = yes ] || fail ROLE_STATE_UNEXPECTED "review ROLE_STATE (nothing changed)"
    ROLE_ACTION=reuse ;;
  *) fail ROLE_STATE_UNREADABLE "${ROLE_COUNT:-query_failed}" ;;
esac
kv ROLE_ACTION "$ROLE_ACTION"
for k in REPORT_KAFKA_ENABLED REPORT_WORKER_ENABLED AI_REPORT_DB_ENABLED; do
  [ "$(envval $k)" != true ] || fail ENV_ALREADY_ENABLED "$k=true (nothing changed)"
  [ "$(envcount $k)" -le 1 ] || fail ENV_KEYS_NOT_EXACTLY_ONCE "$k"
done
for k in AI_REPORT_DB_USER AI_REPORT_DB_PASSWORD; do
  [ "$(envcount $k)" = 1 ] || fail ENV_KEYS_NOT_EXACTLY_ONCE "$k"
done
for k in RAG_DB_USER RAG_DB_PASSWORD REPORT_INTERNAL_TOKEN; do
  [ "$(envcount $k)" -le 1 ] || fail ENV_KEYS_NOT_EXACTLY_ONCE "$k"
done
[ -n "$ENV_REPORT_USER" ] && [ -n "$ENV_REPORT_PW" ] || fail ENV_RAG_ACCOUNT_EMPTY "AI_REPORT_DB_* is the RAG account to move (nothing changed)"
[ "$ENV_REPORT_USER" != "$ROLE" ] || fail ENV_ALREADY_REPORT_ROLE "nothing changed"
[ -z "$ENV_RAG_USER" ] && [ -z "$ENV_RAG_PW" ] || fail ENV_RAG_DB_ALREADY_SET "RAG_DB_* already has values; review (nothing changed)"
[ -z "$ENV_TOKEN" ] || fail ENV_TOKEN_ALREADY_SET "REPORT_INTERNAL_TOKEN has a value; review (nothing changed)"
# The account the running ai uses for RAG must be the one we move into RAG_DB_*.
[ "$AI_RAG_USER" = "$ENV_REPORT_USER" ] && [ "$(fp "$AI_RAG_PW")" = "$(fp "$ENV_REPORT_PW")" ] \
  || fail RAG_ACCOUNT_MISMATCH "the running ai RAG account differs from AI_REPORT_DB_* in .env.prod (nothing changed)"
container_healthy "$AI" && container_healthy "$APP" || fail CONTAINERS_NOT_HEALTHY

sec "3. change (under the CD release lock)"
unlock() { unlock_release; }
role_nologin() {
  printf '%s\n' "ALTER ROLE f104_report_reader NOLOGIN;" \
    | docker exec -i "$PG" sh -c 'psql -X -q -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1' >> "$WORK/role.out" 2>&1
}
restore_env() { sudo -n cp -p "$ENV_FILE.before-reportenable-$TS" "$ENV_FILE"; }
recreate() {  # $1 service, $2 container, $3 image ref, $4 image id
  local svc=$1 c=$2 _
  if [ "$svc" = ai ]; then AI_IMAGE=$3 HOME=/home/ubuntu "$COMPOSE" up -d --no-deps --no-build ai >> "$WORK/compose-up.log" 2>&1 || return 1
  else BACKEND_IMAGE=$3 HOME=/home/ubuntu "$COMPOSE" up -d --no-deps --no-build app >> "$WORK/compose-up.log" 2>&1 || return 1; fi
  for _ in $(seq 1 "${F104_HEALTH_TRIES:-72}"); do
    [ "$(image_id_of "$c")" = "$4" ] && container_healthy "$c" && return 0
    sleep 5
  done
  return 1
}
rollback() {
  local p=$PHASE
  case "$p" in role|env|ai|app) ;; *) return 0 ;; esac
  PHASE=rolling_back
  if [ "$p" != role ]; then
    restore_env && sudo -n cmp -s "$ENV_FILE.before-reportenable-$TS" "$ENV_FILE" && kv ROLLBACK_ENV restored || kv ROLLBACK_ENV FAILED
  fi
  case "$p" in ai|app) recreate ai "$AI" "$AI_IMAGE_REF" "$AI_IMAGE_ID" && kv ROLLBACK_AI "recreated, healthy" || kv ROLLBACK_AI "FAILED (check $AI)" ;; esac
  [ "$p" = app ] && { recreate app "$APP" "$APP_IMAGE_REF" "$APP_IMAGE_ID" && kv ROLLBACK_APP "recreated, healthy" || kv ROLLBACK_APP "FAILED (check $APP)"; }
  role_nologin
  if [ "$(pg_ro "SELECT coalesce((SELECT rolcanlogin::text FROM pg_roles WHERE rolname = 'f104_report_reader'), 'absent')")" != true ]; then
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
[ "$(image_id_of "$AI")" = "$AI_IMAGE_ID" ] && [ "$(image_id_of "$APP")" = "$APP_IMAGE_ID" ] \
  || { unlock; fail RELEASE_RAN_WHILE_WAITING "nothing changed"; }
OTHERS="$PG ssabangpalbang-prod-redis-1 ssabangpalbang-prod-kafka-1"
others_ids() { { for c in $OTHERS; do docker inspect -f "$c {{.Id}}" "$c" 2>/dev/null; done; true; } | { grep -E '^[^ ]+ [0-9a-f]{64}$' || true; }; }
others_ids > "$WORK/others-before"
rendered app > "$WORK/render-app-before" && rendered ai > "$WORK/render-ai-before" || { unlock; fail COMPOSE_CONFIG_UNREADABLE; }

NOW_COUNT=$(pg_ro "SELECT count(*) FROM pg_roles WHERE rolname = 'f104_report_reader'")
if [ "$ROLE_ACTION" = create ]; then
  [ "$NOW_COUNT" = 0 ] || { unlock; fail ROLE_CHANGED_WHILE_WAITING "the role appeared (nothing changed)"; }
else
  [ "$NOW_COUNT" = 1 ] && [ "$(pg_ro "$ROLE_STATE_SQL")" = "$(expected_role_state "$DB_NAME")" ] \
    || { unlock; fail ROLE_CHANGED_WHILE_WAITING "nothing changed"; }
fi

# Password, SCRAM verifier and internal token: generated here, mode-600 files under $WORK (removed on exit).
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
for name, value in (("report.pw", pw), ("report.verifier", verifier), ("report.token", secrets.token_urlsafe(48))):
    fd = os.open(os.path.join(work, name), os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    os.write(fd, value.encode()); os.close(fd)
PY
role_sql() {
  if [ "$ROLE_ACTION" = reuse ]; then
    printf '%s\n' "ALTER ROLE f104_report_reader LOGIN PASSWORD '$(cat "$WORK/report.verifier")';"
    return
  fi
  cat <<SQL
CREATE ROLE f104_report_reader LOGIN PASSWORD '$(cat "$WORK/report.verifier")'
  NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS NOINHERIT CONNECTION LIMIT 10;
ALTER ROLE f104_report_reader SET default_transaction_read_only = on;
ALTER ROLE f104_report_reader SET statement_timeout = '30s';
ALTER ROLE f104_report_reader SET idle_in_transaction_session_timeout = '30s';
GRANT CONNECT ON DATABASE :"db" TO f104_report_reader;
GRANT USAGE ON SCHEMA public TO f104_report_reader;
GRANT SELECT ON TABLE $TABLES_SQL TO f104_report_reader;
SQL
}
PHASE=role
role_sql | docker exec -i "$PG" sh -c 'psql -X -1 -q -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -v db="$POSTGRES_DB"' \
  >> "$WORK/role.out" 2>&1 || abort ROLE_CHANGE_FAILED "$(error_summary 3 < "$WORK/role.out" | tr '\n' ' ')"
[ "$(pg_ro "$ROLE_STATE_SQL")" = "$(expected_role_state "$DB_NAME")" ] || abort ROLE_STATE_AFTER_CHANGE_UNEXPECTED "state differs"
kv ROLE_READY "$ROLE ($ROLE_ACTION, LOGIN, state as expected)"

sudo -n cp -p "$ENV_FILE" "$ENV_FILE.before-reportenable-$TS" || abort BACKUP_FAILED "$ENV_FILE"
kv BACKUP "$ENV_FILE.before-reportenable-$TS"
PHASE=env
sudo -n python3 - "$ENV_FILE" "$WORK/report.pw" "$WORK/report.token" <<'PY' > "$WORK/edit.out" 2>&1
import os, re, sys
path, pw_file, token_file = sys.argv[1:]
lines = open(path, encoding="utf-8", newline="").read().splitlines(keepends=True)
def value_of(key):
    hits = [l for l in lines if re.match(re.escape(key) + "=", l)]
    return hits[-1].split("=", 1)[1].rstrip("\r\n") if hits else ""
values = {
    # The RAG account moves to RAG_DB_*; its values stay exactly what AI_REPORT_DB_* held.
    "RAG_DB_USER": value_of("AI_REPORT_DB_USER"),
    "RAG_DB_PASSWORD": value_of("AI_REPORT_DB_PASSWORD"),
    "AI_REPORT_DB_USER": "f104_report_reader",
    "AI_REPORT_DB_PASSWORD": open(pw_file).read(),
    "AI_REPORT_DB_ENABLED": "true",
    "REPORT_WORKER_ENABLED": "true",
    "REPORT_KAFKA_ENABLED": "true",
    "REPORT_INTERNAL_TOKEN": open(token_file).read(),
}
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
tmp = path + ".reportenable-tmp"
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
diff <(grep -v -E "$APP_KEYS_RE" "$WORK/render-app-before") <(grep -v -E "$APP_KEYS_RE" "$WORK/render-app-after") > /dev/null \
  || abort OTHER_APP_SETTINGS_WOULD_CHANGE app
diff <(grep -v -E "$AI_KEYS_RE" "$WORK/render-ai-before") <(grep -v -E "$AI_KEYS_RE" "$WORK/render-ai-after") > /dev/null \
  || abort OTHER_AI_SETTINGS_WOULD_CHANGE "ai (RAG_DB_* or another key would change)"
PW_SHA=$(sha256sum < "$WORK/report.pw" | cut -c1-12); TOKEN_SHA=$(sha256sum < "$WORK/report.token" | cut -c1-12)
grep -q -x "AI_REPORT_DB_USER=$(fp "$ROLE")" "$WORK/render-ai-after" && grep -q -x "AI_REPORT_DB_PASSWORD=$PW_SHA" "$WORK/render-ai-after" \
  && grep -q -x "AI_REPORT_DB_ENABLED=$(fp true)" "$WORK/render-ai-after" && grep -q -x "REPORT_WORKER_ENABLED=$(fp true)" "$WORK/render-ai-after" \
  && grep -q -x "REPORT_INTERNAL_TOKEN=$TOKEN_SHA" "$WORK/render-ai-after" || abort RENDERED_AI_VALUES_WRONG ai
grep -q -x "REPORT_KAFKA_ENABLED=$(fp true)" "$WORK/render-app-after" && grep -q -x "REPORT_INTERNAL_TOKEN=$TOKEN_SHA" "$WORK/render-app-after" \
  || abort RENDERED_APP_VALUES_WRONG app
kv RENDERED "ai report keys and app REPORT_KAFKA_ENABLED/REPORT_INTERNAL_TOKEN set; RAG_DB_* and every other setting unchanged"

sec "5. recreate ai, then app (same images)"
PHASE=ai
recreate ai "$AI" "$AI_IMAGE_REF" "$AI_IMAGE_ID" || abort AI_RECREATE_FAILED "$(tail -1 "$WORK/compose-up.log" | mask | cut -c1-200)"
kv AI_RECREATED "$(docker inspect -f '{{.State.StartedAt}}' "$AI") image=$AI_IMAGE_ID"
PHASE=app
recreate app "$APP" "$APP_IMAGE_REF" "$APP_IMAGE_ID" || abort APP_RECREATE_FAILED "$(tail -1 "$WORK/compose-up.log" | mask | cut -c1-200)"
kv APP_RECREATED "$(docker inspect -f '{{.State.StartedAt}}' "$APP") image=$APP_IMAGE_ID"

sec "6. verify (no LLM call)"
VERIFY=$(docker exec -i "$AI" python - <<'PY' 2>&1 | mask
import json, urllib.request
import psycopg
from app.config import ReportDatabaseSettings
from app.rag.config import RagSettings
out = []
h = json.loads(urllib.request.urlopen("http://127.0.0.1:8000/health", timeout=10).read())
for k in ("reportDbEnabled", "reportWorkerEnabled", "reportWorkerHealthy", "ragEnabled"):
    out.append("HEALTH_%s=%s" % (k, h.get(k)))
s = ReportDatabaseSettings.from_env()
out.append("REPORT_DB_USER=%s" % s.user)
with psycopg.connect(host=s.host, port=s.port, dbname=s.database, user=s.user, password=s.password, connect_timeout=5) as c:
    cur = c.cursor()
    cur.execute("SHOW default_transaction_read_only"); out.append("ROLE_READ_ONLY=%s" % cur.fetchone()[0])
    for t in ("checklist", "checklist_answer", "checklist_item", "field_participant", "field_record", "field_session", "file_meta", "report", "stt_job", "study"):
        cur.execute("SELECT has_table_privilege(current_user, %s, 'SELECT')", (t,)); out.append("SELECT_%s=%s" % (t, cur.fetchone()[0]))
    cur.execute("SELECT has_table_privilege(current_user, 'report', 'INSERT,UPDATE,DELETE')"); out.append("WRITE_report=%s" % cur.fetchone()[0])
    cur.execute("SELECT has_table_privilege(current_user, 'member', 'SELECT')"); out.append("SELECT_member=%s" % cur.fetchone()[0])
r = RagSettings.from_env()
out.append("RAG_DB_USER=%s" % r.user)
print("\n".join(out))
PY
)
printf '%s\n' "$VERIFY"
fails=""
for want in HEALTH_reportDbEnabled=True HEALTH_reportWorkerEnabled=True HEALTH_reportWorkerHealthy=True \
            "REPORT_DB_USER=$ROLE" ROLE_READ_ONLY=on WRITE_report=False SELECT_member=False "RAG_DB_USER=$ENV_REPORT_USER"; do
  printf '%s\n' "$VERIFY" | grep -q -x -F "$want" || fails="$fails $want"
done
for t in $TABLES; do printf '%s\n' "$VERIFY" | grep -q -x -F "SELECT_$t=True" || fails="$fails SELECT_$t"; done
[ "$(fp "$(cenv "$AI" RAG_DB_PASSWORD)")" = "$(fp "$AI_RAG_PW")" ] || fails="$fails RAG_PASSWORD_CHANGED"
[ "$(fp "$(cenv "$AI" REPORT_INTERNAL_TOKEN)")" = "$(fp "$(cenv "$APP" REPORT_INTERNAL_TOKEN)")" ] || fails="$fails TOKEN_DIFFERS"
[ "$(cenv "$APP" REPORT_KAFKA_ENABLED)" = true ] || fails="$fails APP_REPORT_KAFKA_ENABLED"
[ "$(others_ids)" = "$(cat "$WORK/others-before")" ] || fails="$fails OTHER_CONTAINER_RECREATED"
app_internal_health >/dev/null 2>&1 || fails="$fails APP_HEALTH"
if [ -n "$fails" ]; then
  echo "ai/app failure log lines since the recreate:"
  docker logs --since 10m "$AI" 2>&1 | grep -a -iE 'report.*(error|fail)|Traceback' | mask | cut -c1-220 | tail -6
  docker logs --since 10m "$APP" 2>&1 | grep -a -iE 'report.*(error|fail)|APPLICATION FAILED' | mask | cut -c1-220 | tail -6
  abort VERIFY_FAILED "missing:$fails"
fi
PHASE=done
unlock
kv REPORT_ENABLE_RESULT PASS
finish_step
