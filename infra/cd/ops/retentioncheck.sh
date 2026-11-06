# shellcheck shell=bash
# Step "retentioncheck" (read-only, S15P31F104-55 BE-016): data retention state before the member
# purge flag is turned on, and again after a database restore.
#   1. member purge flag: what Compose renders for the app and what the running app container has
#   2. withdrawal ledger by status, withdrawn members without a ledger, rows the BE-016 purge
#      extension targets (actor notifications and application intros per ledger state, sent messages
#      of deleteContents withdrawals), expired STT audio still in storage
#   2-1. residence evidence (S15P31F104-221, V88): the two feature flags of the running app (true/false/
#      ABSENT/OTHER only), stored and not yet destroyed originals, originals past destroy_after, admin
#      views and denials of the last 31 days (monthly access check, PM-010 #6). Before V88 is applied
#      the counts print TABLE_ABSENT (to_regclass guard).
#   2-2. location usage ledger (S15P31F104-127, V103): the ledger purge flag (true/false/ABSENT/OTHER),
#      the retention days the app uses (integer or code default 180, provisional until Q9 is decided),
#      ledger rows, rows past that retention, admin view denials of the last 31 days (location_ledger_view_audit),
#      and field visit start hashes of sessions ended 30+ days ago (Q8). Before V103 the ledger and view
#      audit counts print TABLE_ABSENT.
#   3. database dumps on the host and their age in days (retention 30 days, Q1 = S15P31F104-230),
#      whether infra/backup/f104-backup-retention is installed and what its last run logged
#   4. log settings: Docker LogConfig per container, nginx logrotate, whether the nginx access log
#      format writes query strings, personal-data-like line counts in the app/ai logs of the last
#      7 days (counts only, S15P31F104-98), PostgreSQL log settings
#   5. Kafka STT topic retention.ms, Redis appendonly (from the container command, no AUTH)
# Changes nothing. Prints counts and settings only: never e-mail, nickname, coordinates, tokens or
# message bodies. Every lookup is required: one failure makes the step FAIL.
# Inventory and decisions: docs/privacy/DATA_RETENTION_INVENTORY.md
export LC_ALL=C
REDIS=${F104_REDIS_CONTAINER:-ssabangpalbang-prod-redis-1}
KAFKA=${F104_KAFKA_CONTAINER:-ssabangpalbang-prod-kafka-1}
KAFKA_BOOTSTRAP=${F104_KAFKA_BOOTSTRAP:-kafka:19092}
NGINX_LOGROTATE=${F104_NGINX_LOGROTATE:-/etc/logrotate.d/nginx}
NGINX_LOG_DIR=${F104_NGINX_LOG_DIR:-/var/log/nginx}
DUMP_RETENTION_DAYS=30  # BE-031 / infra/backup/f104-backup-retention (S15P31F104-230)
RETENTION_CRON=${F104_RETENTION_CRON:-/etc/cron.daily/f104-backup-retention}
RETENTION_LOG=${F104_RETENTION_LOG:-/var/log/f104-backup-retention.log}
PURGE_KEY=SSABANGPALBANG_MEMBER_PURGE_ENABLED
NOW=$(date +%s)

# describe_flag VALUE: the purge flag is a boolean; anything else is shown by length only.
describe_flag() {
  case "$1" in
    '') echo EMPTY ;;
    true|false) echo "$1" ;;
    *) echo "OTHER(len=${#1})" ;;
  esac
}

# count NAME LABEL SQL: one integer from a read-only query, or a required failure. A value that is
# not an integer is never printed (a wrong query must not leak row content). Sets COUNT_VALUE.
count() {
  local v
  COUNT_VALUE=
  if ! v=$(pg_ro "$3" 2>>"$ERRLOG"); then
    req_fail RETENTION_QUERY "$2"; kv "$1" QUERY_FAILED; return
  fi
  if [[ $v =~ ^[0-9]+$ ]]; then kv "$1" "$v"; COUNT_VALUE=$v; else req_fail RETENTION_QUERY_NOT_A_COUNT "$2"; kv "$1" NOT_A_COUNT; fi
}

# setting NAME LABEL SQL: one PostgreSQL setting value (identifier-like), or a required failure.
setting() {
  local v
  if ! v=$(pg_ro "$3" 2>>"$ERRLOG"); then
    req_fail RETENTION_SETTING "$2"; kv "$1" QUERY_FAILED; return
  fi
  if [[ $v =~ ^-?[A-Za-z0-9_]{1,40}$ ]]; then kv "$1" "$v"; else req_fail RETENTION_SETTING_UNEXPECTED "$2"; kv "$1" UNEXPECTED; fi
}

# table_count NAME LABEL TABLE SQL: like count, for a table a later migration creates. TABLE_ABSENT
# when the table does not exist (yet); the count query is never sent then.
table_count() {
  local present
  if ! present=$(pg_ro "SELECT to_regclass('public.$3') IS NOT NULL" 2>>"$ERRLOG"); then
    req_fail RETENTION_QUERY "$2"; kv "$1" QUERY_FAILED; return
  fi
  case "$present" in
    t) count "$1" "$2" "$4" ;;
    f) kv "$1" TABLE_ABSENT ;;
    *) req_fail RETENTION_QUERY_UNEXPECTED "$2"; kv "$1" UNEXPECTED ;;
  esac
}

# app_flag VALUE_OR_<absent>: a feature flag of the app container shown as true/false/ABSENT/OTHER only.
app_flag() {
  case "$1" in
    '<absent>') echo 'ABSENT (code default false)' ;;
    true|false) echo "$1" ;;
    *) echo OTHER ;;
  esac
}

age_days() { echo $(( (NOW - ${1%.*}) / 86400 )); }

# host_path TEST PATH: PRESENT or ABSENT as root (TEST is -f or -d). Prints nothing when sudo itself
# fails, so a permission problem is never reported as an absent file.
host_path() { sudo -n sh -c 'if [ "$1" "$2" ]; then echo PRESENT; elif [ -e "$2" ]; then echo WRONG_TYPE; else echo ABSENT; fi' sh "$1" "$2" 2>>"$ERRLOG"; }
# access_preflight already required non-interactive sudo; a policy that denies some commands is still
# possible, so every host lookup below checks its own sudo result.
sudo -n true 2>>"$ERRLOG" || req_fail SUDO_NONINTERACTIVE_UNAVAILABLE

sec "1. member purge flag (values are true/false only)"
RENDERED=$(HOME=/home/ubuntu "$COMPOSE" config --format json 2>>"$ERRLOG" | python3 -c '
import json, sys
e = json.load(sys.stdin)["services"]["app"].get("environment") or {}
e = dict(x.split("=", 1) for x in e if "=" in x) if isinstance(e, list) else e
k = sys.argv[1]
print("<absent>" if k not in e else str(e[k] or ""))' "$PURGE_KEY" 2>>"$ERRLOG")
if [ -z "$RENDERED" ]; then
  req_fail COMPOSE_CONFIG_UNREADABLE "f104-compose config"; kv "COMPOSE_RENDERS $PURGE_KEY" UNREADABLE
elif [ "$RENDERED" = '<absent>' ]; then
  kv "COMPOSE_RENDERS $PURGE_KEY" "ABSENT (code default false)"
else
  kv "COMPOSE_RENDERS $PURGE_KEY" "$(describe_flag "$RENDERED")"
fi
if LIVE=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$APP" 2>>"$ERRLOG"); then
  if printf '%s\n' "$LIVE" | grep -q "^$PURGE_KEY="; then
    kv "CONTAINER $PURGE_KEY" "$(describe_flag "$(printf '%s\n' "$LIVE" | sed -n "s/^$PURGE_KEY=//p" | tail -1)")"
  else
    kv "CONTAINER $PURGE_KEY" "ABSENT (code default false)"
  fi
else
  req_fail APP_ENV_UNREADABLE "$APP"; kv "CONTAINER $PURGE_KEY" UNREADABLE
fi

sec "2. withdrawal ledger and purge targets (counts only)"
if ! PERFORMANCE_SCHEMA=$(pg_ro "SELECT CASE WHEN to_regclass('public.business_performance_event') IS NULL THEN 0 ELSE 1 END" 2>>"$ERRLOG"); then
  req_fail PERFORMANCE_SCHEMA_UNREADABLE
elif [ "$PERFORMANCE_SCHEMA" = 1 ]; then
  count PERFORMANCE_EXPIRED performance_expired "SELECT count(*) FROM business_performance_event WHERE expires_at<=now()"
  count PERFORMANCE_WITHDRAWN performance_withdrawn "SELECT count(*) FROM business_performance_event e JOIN member m ON m.id=e.member_id WHERE m.status='WITHDRAWN'"
  count PERFORMANCE_GRANTS_WITHDRAWN performance_grants "SELECT count(*) FROM business_metric_viewer v JOIN member m ON m.id=v.member_id WHERE m.status='WITHDRAWN'"
else
  kv PERFORMANCE_SCHEMA "ABSENT (before V90)"
fi
if ! INQUIRY_SCHEMA=$(pg_ro "SELECT CASE WHEN to_regclass('public.bm_inquiry') IS NULL THEN 0 ELSE 1 END" 2>>"$ERRLOG"); then
  req_fail INQUIRY_SCHEMA_UNREADABLE
elif [ "$INQUIRY_SCHEMA" = 1 ]; then
  count INQUIRY_UNPROCESSED_EXPIRED inquiry_expired "SELECT count(*) FROM bm_inquiry WHERE lifecycle='ACTIVE' AND delivery_status='NOT_DELIVERED' AND received_at<=now()-interval '30 days'"
  count INQUIRY_WITHDRAWN_CONTACTS inquiry_withdrawn "SELECT count(*) FROM bm_inquiry i JOIN member m ON m.id=i.member_id WHERE m.status='WITHDRAWN' AND i.contact_ciphertext IS NOT NULL"
  count INQUIRY_DELETION_UNCONFIRMED inquiry_followup "SELECT count(*) FROM bm_inquiry WHERE deletion_follow_up IN ('REQUIRED','REQUESTED')"
else
  kv INQUIRY_SCHEMA "ABSENT (before V89)"
fi
if ! METRIC_SCHEMA=$(pg_ro "SELECT CASE WHEN to_regclass('public.service_metric_event') IS NULL THEN 0 ELSE 1 END" 2>>"$ERRLOG"); then
  req_fail METRIC_SCHEMA_UNREADABLE
elif [ "$METRIC_SCHEMA" = 1 ]; then
  count METRIC_EVENTS metric_events "SELECT count(*) FROM service_metric_event"
  count METRIC_EXPIRED metric_expired "SELECT count(*) FROM service_metric_event WHERE expires_at <= now()"
  count METRIC_WITHDRAWN_RESIDUE metric_withdrawn "SELECT count(*) FROM service_metric_event e JOIN member m ON m.id=e.member_id WHERE m.status='WITHDRAWN'"
else
  kv METRIC_SCHEMA "ABSENT (before V88)"
fi
count WITHDRAWAL_PENDING pending "SELECT count(*) FROM member_withdrawal WHERE status = 'PENDING'"
count WITHDRAWAL_PENDING_DUE_NOW due "SELECT count(*) FROM member_withdrawal WHERE status = 'PENDING' AND purge_scheduled_at <= now()"
count WITHDRAWAL_CANCELLED cancelled "SELECT count(*) FROM member_withdrawal WHERE status = 'CANCELLED'"
count WITHDRAWAL_COMPLETED completed "SELECT count(*) FROM member_withdrawal WHERE status = 'COMPLETED'"
COMPLETED_N=$COUNT_VALUE
RESIDUE=0  # BE-016 targets still present for COMPLETED ledgers (purged before the extension)
count WITHDRAWN_MEMBERS_WITHOUT_LEDGER legacy "SELECT count(*) FROM member m WHERE m.status = 'WITHDRAWN' AND NOT EXISTS (SELECT 1 FROM member_withdrawal w WHERE w.member_id = m.id)"
# Rows the BE-016 extension removes or clears, split by the actor's ledger state:
#   pending   = will be handled by the next purge once the flag is on
#   completed = left by a purge that ran before the extension (re-purge decision needed if > 0)
#   no_ledger = withdrawn members without a ledger: the one-time backfill SQL run by a person right
#               before the purge flag is turned on (F104_CD_RECOVERY_STATUS.md 8-1-1) makes this 0.
#               V87 only adds an index and creates no ledger.
for state in pending completed no_ledger; do
  case "$state" in
    pending)   who="EXISTS (SELECT 1 FROM member_withdrawal w WHERE w.member_id = @ID@ AND w.status = 'PENDING')" ;;
    completed) who="EXISTS (SELECT 1 FROM member_withdrawal w WHERE w.member_id = @ID@ AND w.status = 'COMPLETED')" ;;
    no_ledger) who="EXISTS (SELECT 1 FROM member m WHERE m.id = @ID@ AND m.status = 'WITHDRAWN') AND NOT EXISTS (SELECT 1 FROM member_withdrawal w WHERE w.member_id = @ID@)" ;;
  esac
  n_actor=${who//@ID@/n.actor_id}; a_appl=${who//@ID@/a.applicant_id}
  STATE=$(echo "$state" | tr '[:lower:]' '[:upper:]')
  count "ACTOR_NOTIFICATIONS_$STATE" "actor_$state" "SELECT count(*) FROM notification n WHERE n.type IN ('MEMBER_FOLLOWED', 'STUDY_APPLICATION_SUBMITTED') AND n.actor_id IS NOT NULL AND $n_actor"
  [ "$state" = completed ] && RESIDUE=$((RESIDUE + ${COUNT_VALUE:-0}))
  count "APPLICATION_INTROS_$STATE" "intro_$state" "SELECT count(*) FROM study_application a WHERE a.intro IS NOT NULL AND $a_appl"
  [ "$state" = completed ] && RESIDUE=$((RESIDUE + ${COUNT_VALUE:-0}))
done
# Sent messages go only when the member chose deleteContents (Q3a); the others stay by design.
for state in PENDING COMPLETED; do
  count "SENT_MESSAGES_${state}_DELETE_CONTENTS" "messages_$state" "SELECT count(*) FROM notification n WHERE n.type = 'MESSAGE' AND EXISTS (SELECT 1 FROM member_withdrawal w WHERE w.member_id = n.actor_id AND w.status = '$state' AND w.delete_contents)"
  [ "$state" = COMPLETED ] && RESIDUE=$((RESIDUE + ${COUNT_VALUE:-0}))
done
count STT_AUDIO_EXPIRED_IN_STORAGE stt_expired "SELECT count(*) FROM file_meta WHERE file_usage = 'STT_AUDIO' AND upload_status = 'COMPLETED' AND deleted_at IS NULL AND expires_at <= now()"
count STT_AUDIO_EXPIRED_WITH_ACTIVE_JOB stt_active "SELECT count(*) FROM file_meta f WHERE f.file_usage = 'STT_AUDIO' AND f.upload_status = 'COMPLETED' AND f.deleted_at IS NULL AND f.expires_at <= now() AND EXISTS (SELECT 1 FROM stt_job j WHERE j.audio_file_id = f.id AND j.status IN ('PENDING', 'PROCESSING'))"
# Spec I/O matrix: COMPLETED=0 -> go on; rows left by a purge that ran before BE-016 -> ask how to
# re-purge before turning the flag on (the scheduler never revisits COMPLETED ledgers).
if [ -n "$COMPLETED_N" ] && [ "$RESIDUE" -gt 0 ]; then
  kv COMPLETED_REPURGE_DECISION "NEEDED (COMPLETED=$COMPLETED_N, BE-016 targets still present=$RESIDUE: decide how to re-purge first)"
elif [ -n "$COMPLETED_N" ]; then
  kv COMPLETED_REPURGE_DECISION "NOT_NEEDED (COMPLETED=$COMPLETED_N, BE-016 targets still present=0)"
fi

sec "2-1. residence evidence (S15P31F104-221, counts only; flags are true/false/ABSENT/OTHER)"
# Production keeps both flags off (code default false, not in Compose). Keys, URLs and admin IDs are never read.
if EVENV=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$APP" 2>>"$ERRLOG"); then
  for ev_pair in RESIDENCE_EVIDENCE_ENABLED:SSABANGPALBANG_RESIDENCE_EVIDENCE_ENABLED \
              RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED:SSABANGPALBANG_RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED; do
    ev_name=${ev_pair%%:*}; ev_key=${ev_pair#*:}
    if printf '%s\n' "$EVENV" | grep -q "^$ev_key="; then
      kv "$ev_name" "$(app_flag "$(printf '%s\n' "$EVENV" | sed -n "s/^$ev_key=//p" | tail -1)")"
    else
      kv "$ev_name" "$(app_flag '<absent>')"
    fi
  done
else
  req_fail APP_ENV_UNREADABLE "$APP"; kv RESIDENCE_EVIDENCE_ENABLED UNREADABLE
fi
table_count RESIDENCE_EVIDENCE_STORED evidence_stored residence_evidence_file \
  "SELECT count(*) FROM residence_evidence_file WHERE status = 'STORED'"
# Originals not destroyed yet (PENDING or STORED, any deadline): needed before turning the feature off.
table_count RESIDENCE_EVIDENCE_NOT_DESTROYED evidence_not_destroyed residence_evidence_file \
  "SELECT count(*) FROM residence_evidence_file WHERE destroyed_at IS NULL"
# Due for destruction but still in storage: 0 after one destruction run (10 min) when the job is on.
table_count RESIDENCE_EVIDENCE_DESTROY_OVERDUE evidence_overdue residence_evidence_file \
  "SELECT count(*) FROM residence_evidence_file WHERE destroy_after <= now() AND destroyed_at IS NULL"
table_count EVIDENCE_VIEWS_LAST_31D evidence_views residence_evidence_access_log \
  "SELECT count(*) FROM residence_evidence_access_log WHERE action = 'EVIDENCE_VIEWED' AND created_at >= now() - interval '31 days'"
table_count EVIDENCE_VIEW_DENIALS_LAST_31D evidence_denials residence_evidence_access_log \
  "SELECT count(*) FROM residence_evidence_access_log WHERE action = 'EVIDENCE_VIEW_DENIED' AND created_at >= now() - interval '31 days'"

sec "2-2. location usage ledger (S15P31F104-127, counts only; retention is undecided Q9, 180 days is provisional)"
# The ledger never holds coordinates. The purge flag is shown as true/false/ABSENT/OTHER; the retention days
# value is used only when it is a plain integer 1-3650 (the app refuses to start otherwise).
LEDGER_RETENTION_DAYS=
if LLENV=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$APP" 2>>"$ERRLOG"); then
  if printf '%s\n' "$LLENV" | grep -q '^SSABANGPALBANG_LOCATION_LEDGER_PURGE_ENABLED='; then
    kv LOCATION_LEDGER_PURGE_ENABLED "$(app_flag "$(printf '%s\n' "$LLENV" | sed -n 's/^SSABANGPALBANG_LOCATION_LEDGER_PURGE_ENABLED=//p' | tail -1)")"
  else
    kv LOCATION_LEDGER_PURGE_ENABLED "$(app_flag '<absent>')"
  fi
  if printf '%s\n' "$LLENV" | grep -q '^SSABANGPALBANG_LOCATION_LEDGER_RETENTION_DAYS='; then
    ll_days=$(printf '%s\n' "$LLENV" | sed -n 's/^SSABANGPALBANG_LOCATION_LEDGER_RETENTION_DAYS=//p' | tail -1)
    if [[ $ll_days =~ ^[0-9]{1,4}$ ]] && [ "$((10#$ll_days))" -ge 1 ] && [ "$((10#$ll_days))" -le 3650 ]; then
      LEDGER_RETENTION_DAYS=$((10#$ll_days)); kv LOCATION_LEDGER_RETENTION_DAYS "$LEDGER_RETENTION_DAYS"
    elif [ -z "$ll_days" ]; then
      LEDGER_RETENTION_DAYS=180; kv LOCATION_LEDGER_RETENTION_DAYS "180 (empty, code default)"
    else
      req_fail LOCATION_LEDGER_RETENTION_DAYS_INVALID; kv LOCATION_LEDGER_RETENTION_DAYS OTHER
    fi
  else
    LEDGER_RETENTION_DAYS=180; kv LOCATION_LEDGER_RETENTION_DAYS "180 (ABSENT, code default)"
  fi
else
  req_fail APP_ENV_UNREADABLE "$APP"; kv LOCATION_LEDGER_PURGE_ENABLED UNREADABLE
fi
table_count LOCATION_LEDGER_ROWS ledger_rows location_usage_ledger \
  "SELECT count(*) FROM location_usage_ledger"
if [ -n "$LEDGER_RETENTION_DAYS" ]; then
  # 0 after one purge run when the flag is on; rows stay while it is off (production default).
  table_count LOCATION_LEDGER_PAST_RETENTION ledger_past location_usage_ledger \
    "SELECT count(*) FROM location_usage_ledger WHERE occurred_at <= now() - make_interval(days => $LEDGER_RETENTION_DAYS)"
else
  kv LOCATION_LEDGER_PAST_RETENTION NOT_CHECKED
fi
table_count LOCATION_LEDGER_VIEW_DENIALS_LAST_31D ledger_denials location_ledger_view_audit \
  "SELECT count(*) FROM location_ledger_view_audit WHERE action = 'LOCATION_LEDGER_VIEW_DENIED' AND created_at >= now() - interval '31 days'"
# Field visit start hashes (coordinate-derived) of sessions ended 30+ days ago: the ledger purge removes them (Q8).
count START_FINGERPRINTS_PAST_30D start_fingerprints \
  "SELECT count(*) FROM field_visit_start_request r JOIN field_session s ON s.id = r.session_id WHERE s.ended_at <= now() - interval '30 days'"

sec "3. database dumps on the host (retention $DUMP_RETENTION_DAYS days, newest restore-verified dump kept; contain member data)"
# Same dump kinds as infra/backup/f104-backup-retention: CD auto deploy, early manual rehearsal, ops-228
# rehearsal and the daily backup (infra/backup/f104-daily-backup, S15P31F104-98).
if DUMPS=$(sudo -n find "$CFG/cd" -maxdepth 3 -type f \( -path "$CFG/cd/db-auto-bootstrap-*/pre-migration.dump" \
             -o -path "$CFG/cd/db-rehearsal-*/production.dump" -o -path "$CFG/cd/ops-228/rehearsal-*/prod-*.dump" \
             -o -path "$CFG/cd/daily-backup-*/prod.dump" \) \
             -printf '%T@ %p\n' 2>>"$ERRLOG"); then
  total=0; over=0; newest=
  while read -r mtime path; do
    [ -n "$path" ] || continue
    d=$(age_days "$mtime"); total=$((total + 1))
    [ $((NOW - ${mtime%.*})) -gt $((DUMP_RETENTION_DAYS * 86400)) ] && over=$((over + 1))
    { [ -z "$newest" ] || [ "$d" -lt "$newest" ]; } && newest=$d
    kv DUMP "age_days=$d path=$path" | mask
  done < <(printf '%s\n' "$DUMPS" | sort -rn)
  kv DUMPS_TOTAL "$total"
  kv "DUMPS_OLDER_THAN_${DUMP_RETENTION_DAYS}D" "$over (f104-backup-retention deletes their folders daily, except the newest restore-verified dump)"
  kv DUMP_NEWEST_AGE_DAYS "${newest:-none}"
else
  req_fail DUMP_LIST "$CFG/cd"; kv DUMPS UNREADABLE
fi
CRON_STATE=$(host_path -f "$RETENTION_CRON")
case "$CRON_STATE" in
  PRESENT|ABSENT) kv RETENTION_CRON "$CRON_STATE $RETENTION_CRON" ;;
  *) req_fail RETENTION_CRON_UNREADABLE "$RETENTION_CRON ${CRON_STATE:-sudo failed}"; kv RETENTION_CRON UNREADABLE ;;
esac
LOG_STATE=$(host_path -f "$RETENTION_LOG")
if [ "$LOG_STATE" = PRESENT ]; then
  # Only the fixed summary line of the newest run (time, mode, counts); folder paths are not printed.
  if LAST=$(sudo -n tail -n 500 "$RETENTION_LOG" 2>>"$ERRLOG"); then
    kv RETENTION_LAST_RUN "$(printf '%s\n' "$LAST" | sed -n -E 's/^([0-9T:-]+Z) (DELETE|DRY_RUN) (DONE retention_days=[0-9]+ candidates=[0-9]+ failed=[0-9]+|SKIP no verified backup found).*/\1 \2 \3/p' | tail -1)"
  else
    req_fail RETENTION_LOG_UNREADABLE "$RETENTION_LOG"; kv RETENTION_LAST_RUN UNREADABLE
  fi
elif [ "$LOG_STATE" = ABSENT ]; then
  kv RETENTION_LAST_RUN "none ($RETENTION_LOG absent)"
else
  req_fail RETENTION_LOG_UNREADABLE "$RETENTION_LOG ${LOG_STATE:-sudo failed}"; kv RETENTION_LAST_RUN UNREADABLE
fi

sec "4. log settings"
DEFAULT_DRIVER=$(docker info --format '{{.LoggingDriver}}' 2>>"$ERRLOG")
if [ -n "$DEFAULT_DRIVER" ]; then kv DOCKER_DEFAULT_LOG_DRIVER "$DEFAULT_DRIVER"; else req_fail DOCKER_INFO; kv DOCKER_DEFAULT_LOG_DRIVER UNREADABLE; fi
for c in "$APP" "$AI" "$PG" "$REDIS" "$KAFKA"; do
  if lc=$(docker inspect -f '{{.HostConfig.LogConfig.Type}} {{json .HostConfig.LogConfig.Config}}' "$c" 2>>"$ERRLOG") && [ -n "$lc" ]; then
    kv "LOG_CONFIG $c" "$lc" | mask
  else
    req_fail LOG_CONFIG "$c"; kv "LOG_CONFIG $c" UNREADABLE
  fi
done
LR_STATE=$(host_path -f "$NGINX_LOGROTATE")
if [ "$LR_STATE" = PRESENT ]; then
  if LR=$(sudo -n cat "$NGINX_LOGROTATE" 2>>"$ERRLOG"); then
    # Directives only; the file is never printed as is (a mail directive would carry an address).
    LR=$(printf '%s\n' "$LR" | sed -e 's/#.*//')
    kv NGINX_LOGROTATE_FILE "$NGINX_LOGROTATE"
    kv NGINX_LOGROTATE_FREQUENCY "$(printf '%s\n' "$LR" | grep -o -w -E 'hourly|daily|weekly|monthly|yearly' | sort -u | paste -sd, -)"
    kv NGINX_LOGROTATE_ROTATE "$(printf '%s\n' "$LR" | sed -n -E 's/^[[:space:]]*rotate[[:space:]]+(-?[0-9]+).*/\1/p' | paste -sd, -)"
    kv NGINX_LOGROTATE_MAXAGE "$(printf '%s\n' "$LR" | sed -n -E 's/^[[:space:]]*maxage[[:space:]]+([0-9]+).*/\1/p' | paste -sd, -)"
    kv NGINX_LOGROTATE_SIZE "$(printf '%s\n' "$LR" | sed -n -E 's/^[[:space:]]*(size|maxsize|minsize)[[:space:]]+([0-9]+[kMG]?).*/\1=\2/p' | paste -sd, -)"
    kv NGINX_LOGROTATE_COMPRESS "$(printf '%s\n' "$LR" | grep -c -w -E '^[[:space:]]*compress')"
    kv NGINX_LOGROTATE_MAIL_DIRECTIVES "$(printf '%s\n' "$LR" | grep -c -E '^[[:space:]]*mail[[:space:]]')"
  else
    req_fail NGINX_LOGROTATE_UNREADABLE "$NGINX_LOGROTATE"; kv NGINX_LOGROTATE UNREADABLE
  fi
elif [ "$LR_STATE" = ABSENT ]; then
  kv NGINX_LOGROTATE "ABSENT $NGINX_LOGROTATE"
else
  req_fail NGINX_LOGROTATE_UNREADABLE "$NGINX_LOGROTATE ${LR_STATE:-sudo failed}"; kv NGINX_LOGROTATE UNREADABLE
fi
NL_STATE=$(host_path -d "$NGINX_LOG_DIR")
if [ "$NL_STATE" = PRESENT ]; then
  if NLOGS=$(sudo -n find "$NGINX_LOG_DIR" -maxdepth 1 -type f -printf '%T@\n' 2>>"$ERRLOG"); then
    oldest=$(printf '%s\n' "$NLOGS" | grep . | sort -n | head -1)
    kv NGINX_LOG_FILES "count=$(printf '%s\n' "$NLOGS" | grep -c .) oldest_age_days=$([ -n "$oldest" ] && age_days "$oldest" || echo none)"
  else
    req_fail NGINX_LOG_DIR_UNREADABLE "$NGINX_LOG_DIR"; kv NGINX_LOG_FILES UNREADABLE
  fi
elif [ "$NL_STATE" = ABSENT ]; then
  kv NGINX_LOG_FILES "ABSENT $NGINX_LOG_DIR"
else
  req_fail NGINX_LOG_DIR_UNREADABLE "$NGINX_LOG_DIR ${NL_STATE:-sudo failed}"; kv NGINX_LOG_FILES UNREADABLE
fi
# nginx access log format (S15P31F104-98): whether the formats access_log uses write the query string.
# $request, $request_uri, $args, $query_string (and $arg_<name>) carry it; $uri alone does not. An
# access_log without a format name uses nginx's built-in combined ("$request" -> yes). access_log off
# is ignored. Only format names and yes/no are printed, never the configuration itself.
if NGINX_T=$(sudo -n nginx -T 2>>"$ERRLOG") && [ -n "$NGINX_T" ]; then
  NGINX_ACCESS=$(printf '%s\n' "$NGINX_T" | python3 -c '
import re, sys

def statements(text):
    # nginx tokens: quoted strings, comments, ; { } end a statement
    words, word, quote, i = [], "", None, 0
    while i < len(text):
        ch = text[i]
        if quote:
            if ch == "\\" and i + 1 < len(text):
                word += text[i + 1]; i += 2; continue
            if ch == quote:
                quote = None
            else:
                word += ch
        elif ch in "\"'"'"'":
            quote = ch
        elif ch == "#" and not word:
            while i < len(text) and text[i] != "\n":
                i += 1
            continue
        elif ch.isspace() or ch in ";{}":
            if word:
                words.append(word); word = ""
            if ch in ";{}":
                if words:
                    yield words
                words = []
        else:
            word += ch
        i += 1

QUERY = re.compile(r"\$\{?(request|request_uri|args|query_string|arg_[A-Za-z0-9_]+)\}?(?![A-Za-z0-9_])")
formats = {"combined": "$remote_addr - $remote_user [$time_local] \"$request\" $status $body_bytes_sent \"$http_referer\" \"$http_user_agent\""}
used, off_seen = [], False
for w in statements(sys.stdin.read()):
    if w[0] == "log_format" and len(w) >= 2:
        formats[w[1]] = " ".join(x for x in w[2:] if not x.startswith("escape="))
    elif w[0] == "access_log" and len(w) >= 2:
        if w[1] == "off":
            off_seen = True
        elif len(w) >= 3 and "=" not in w[2] and w[2] != "gzip":
            used.append(w[2])
        else:
            used.append("default")
if not used and not off_seen:
    used = ["default"]  # no access_log at all: nginx logs to its default file in combined
names = sorted(set(used))
verdicts = set()
for n in names:
    body = formats.get("combined" if n == "default" else n)
    verdicts.add("UNKNOWN" if body is None else ("yes" if QUERY.search(body) else "no"))
shown = " ".join(n if re.fullmatch(r"[A-Za-z0-9_.-]{1,40}", n) else "OTHER" for n in names) or "off"
print(shown + "|" + ("yes" if "yes" in verdicts else "UNKNOWN" if "UNKNOWN" in verdicts else "no"))' 2>>"$ERRLOG")
fi
if [ -n "${NGINX_ACCESS:-}" ]; then
  kv NGINX_ACCESS_LOG_FORMATS "${NGINX_ACCESS%|*}"
  kv NGINX_ACCESS_LOG_QUERY "${NGINX_ACCESS##*|}"
else
  req_fail NGINX_CONFIG_UNREADABLE "nginx -T"; kv NGINX_ACCESS_LOG_FORMATS UNKNOWN; kv NGINX_ACCESS_LOG_QUERY UNKNOWN
fi
# Personal-data-like lines in the app and ai logs of the last 7 days (S15P31F104-98): line counts per
# pattern only. The log goes straight from docker logs into grep -c; nothing is stored or printed.
LOG_PII_PATTERNS="email=[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}
phone=01[016789][- ]?[0-9]{3,4}[- ]?[0-9]{4}
bearer=[Bb]earer [A-Za-z0-9._-]{10,}
signed_url=X-Amz-(Signature|Credential)=
password_kv=(password|passwd|secret)[\"']?[=:]"
for c in "$APP" "$AI"; do
  counts=; unreadable=
  while IFS= read -r p; do
    # the subshell's status is docker's (grep -c exits 1 for zero matches)
    if n=$(docker logs --since 168h "$c" 2>&1 < /dev/null | grep -a -c -E -- "${p#*=}"; exit "${PIPESTATUS[0]}") && [[ $n =~ ^[0-9]+$ ]]; then
      counts="$counts ${p%%=*}=$n"
    else
      counts="$counts ${p%%=*}=UNREADABLE"; unreadable=1
    fi
  done <<< "$LOG_PII_PATTERNS"
  [ -n "$unreadable" ] && req_fail LOG_SAMPLE "$c"
  kv "LOG_PII_LIKE $c" "${counts# }"
done
setting PG_LOG_STATEMENT log_statement "SHOW log_statement"
setting PG_LOG_MIN_ERROR_STATEMENT log_min_error_statement "SHOW log_min_error_statement"
setting PG_LOG_MIN_DURATION_STATEMENT log_min_duration_statement "SHOW log_min_duration_statement"
setting PG_LOGGING_COLLECTOR logging_collector "SHOW logging_collector"

sec "5. Kafka STT topics and Redis persistence"
APPENV=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$APP" 2>/dev/null)
topic_of() { local v; v=$(printf '%s\n' "$APPENV" | sed -n "s/^$1=//p" | tail -1); echo "${v:-$2}"; }
if TOPICS=$(docker exec "$KAFKA" /opt/kafka/bin/kafka-topics.sh --bootstrap-server "$KAFKA_BOOTSTRAP" --list 2>>"$ERRLOG"); then
  for t in "$(topic_of STT_KAFKA_REQUEST_TOPIC field-visit.stt.request.v1)" "$(topic_of STT_KAFKA_RESULT_TOPIC field-visit.stt.result.v1)" \
           "$(topic_of STT_KAFKA_DLQ_TOPIC field-visit.stt.request.dlq.v1)" "$(topic_of STT_KAFKA_RESULT_DLT_TOPIC field-visit.stt.result.dlt.v1)"; do
    if ! [[ $t =~ ^[A-Za-z0-9._-]{1,200}$ ]]; then req_fail KAFKA_TOPIC_NAME_INVALID; kv KAFKA_TOPIC "INVALID_NAME(len=${#t})"; continue; fi
    if ! printf '%s\n' "$TOPICS" | grep -F -x -q "$t"; then kv "KAFKA_TOPIC $t" "ABSENT (created on first use with broker defaults)"; continue; fi
    r=$(docker exec "$KAFKA" /opt/kafka/bin/kafka-configs.sh --bootstrap-server "$KAFKA_BOOTSTRAP" --entity-type topics \
          --entity-name "$t" --describe --all 2>>"$ERRLOG" | grep -o -E '(^|[[:space:]])retention\.ms=-?[0-9]+' | head -1 | sed 's/.*=//')
    case "$r" in
      -1) kv "KAFKA_TOPIC $t" "retention.ms=-1 (unlimited)" ;;
      ''|*[!0-9]*) req_fail KAFKA_TOPIC_CONFIG "$t"; kv "KAFKA_TOPIC $t" UNREADABLE ;;
      *) kv "KAFKA_TOPIC $t" "retention.ms=$r (days=$((r / 86400000)))" ;;
    esac
  done
else
  req_fail KAFKA_TOPIC_LIST "$KAFKA"; kv KAFKA_TOPICS UNREADABLE
fi
# appendonly comes from the container command (the password next to it is never read or printed).
if RCMD=$(docker inspect -f '{{json .Config.Cmd}}' "$REDIS" 2>>"$ERRLOG") && [ -n "$RCMD" ]; then
  AOF=$(printf '%s' "$RCMD" | python3 -c '
import json, sys
a = json.load(sys.stdin) or []
v = a[a.index("--appendonly") + 1] if "--appendonly" in a[:-1] else "ABSENT"
print(v if v in ("yes", "no", "ABSENT") else "OTHER")' 2>>"$ERRLOG")
  if [ -n "$AOF" ]; then kv REDIS_APPENDONLY "$AOF (container command; ABSENT = redis default no)"; else req_fail REDIS_COMMAND_UNPARSED "$REDIS"; kv REDIS_APPENDONLY UNREADABLE; fi
else
  req_fail REDIS_INSPECT "$REDIS"; kv REDIS_APPENDONLY UNREADABLE
fi
finish_step
