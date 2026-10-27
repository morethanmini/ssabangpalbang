# shellcheck shell=bash
# Step "envcheck" (read-only): state of SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL and
# SSABANGPALBANG_MEMBER_PURGE_ENABLED before any change, and what turning the purge on would do.
#   1. where each key is defined (host Compose, .env.prod, overrides), what Compose renders for the
#      app, what the running app container has, and whether /account/delete shows the contact line
#   2. member purge preview: counts only (no personal data) of withdrawals the scheduler would
#      process at its first hourly run, rows it would fail on, legacy withdrawn members it never
#      touches, active studies it would cancel; backups on the host
#   3. CD state: a running release, the latest CI success vs production, the timer
# Changes nothing. Values are compared, never printed (the contact address shows as MATCH/DIFFERENT).
export LC_ALL=C
EXPECTED_EMAIL=${F104_CONTACT_EMAIL:-dainreason0617@gmail.com}
KEYS='SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL|SSABANGPALBANG_MEMBER_PURGE_ENABLED'
ENV_FILE=$SRC/infra/.env.prod
COMPOSE_FILE=$SRC/infra/docker-compose.prod.yml

# describe VALUE: purge flag values are shown as they are, the e-mail only as MATCH/DIFFERENT/EMPTY.
describe() {
  case "$1" in
    '') echo EMPTY ;;
    true|false) echo "$1" ;;
    "$EXPECTED_EMAIL") echo "MATCH_EXPECTED_EMAIL" ;;
    *@*) echo "DIFFERENT_EMAIL(domain=${1##*@})" ;;
    *) echo "OTHER(len=${#1})" ;;
  esac
}

sec "1. where the two keys come from"
for f in "$COMPOSE_FILE" "$CFG"/*.override.yml "$PINS_FILE"; do
  sudo -n test -f "$f" || continue
  sudo -n grep -n -E "($KEYS)" "$f" 2>/dev/null | mask | sed "s#^#DEFINED_IN $f:#"
done
sudo -n grep -q -E "^[[:space:]]*SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL:" "$COMPOSE_FILE" \
  && kv HOST_COMPOSE_PASSES_CONTACT_EMAIL yes || kv HOST_COMPOSE_PASSES_CONTACT_EMAIL "no (host Compose predates develop 1d38924 / !47)"
sudo -n grep -q -E "^[[:space:]]*SSABANGPALBANG_MEMBER_PURGE_ENABLED:" "$COMPOSE_FILE" \
  && kv HOST_COMPOSE_PASSES_PURGE_FLAG yes || kv HOST_COMPOSE_PASSES_PURGE_FLAG no
for k in SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL SSABANGPALBANG_MEMBER_PURGE_ENABLED; do
  n=$(sudo -n grep -c -E "^$k=" "$ENV_FILE" 2>/dev/null)
  v=$(sudo -n sed -n "s/^$k=//p" "$ENV_FILE" 2>/dev/null | tail -1 | tr -d '"'"'"'\r')
  kv "ENV_PROD $k" "lines=${n:-0} value=$(describe "$v")"
done
RENDERED=$(HOME=/home/ubuntu "$COMPOSE" config --format json 2>>"$ERRLOG" | python3 -c '
import json, sys
e = json.load(sys.stdin)["services"]["app"].get("environment") or {}
e = dict(x.split("=", 1) for x in e if "=" in x) if isinstance(e, list) else e
for k in ("SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL", "SSABANGPALBANG_MEMBER_PURGE_ENABLED"):
    print(k + "\t" + ("<absent>" if k not in e else str(e[k] or "")))' 2>>"$ERRLOG")
[ -n "$RENDERED" ] || req_fail COMPOSE_CONFIG_UNREADABLE "f104-compose config"
printf '%s\n' "$RENDERED" | while IFS=$'\t' read -r k v; do
  [ "$v" = '<absent>' ] && kv "COMPOSE_RENDERS $k" ABSENT || kv "COMPOSE_RENDERS $k" "$(describe "$v")"
done
LIVE=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$APP" 2>/dev/null)
for k in SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL SSABANGPALBANG_MEMBER_PURGE_ENABLED; do
  if printf '%s\n' "$LIVE" | grep -q "^$k="; then
    kv "CONTAINER $k" "$(describe "$(printf '%s\n' "$LIVE" | sed -n "s/^$k=//p" | tail -1)")"
  else
    kv "CONTAINER $k" ABSENT
  fi
done
kv APP_CONTAINER "image=$(image_id_of "$APP") revision=$(image_revision "$(image_id_of "$APP")") created=$(docker inspect -f '{{.Created}}' "$APP" 2>/dev/null)"
PAGE=$(curl -s -m 15 "$PUBLIC_URL/account/delete" 2>/dev/null)
if printf '%s' "$PAGE" | grep -q 'class="contact"'; then
  printf '%s' "$PAGE" | grep -q "href=\"mailto:$EXPECTED_EMAIL\"" && kv ACCOUNT_DELETE_CONTACT_LINE "SHOWN mailto=MATCH_EXPECTED_EMAIL" \
    || kv ACCOUNT_DELETE_CONTACT_LINE "SHOWN mailto=DIFFERENT"
else
  kv ACCOUNT_DELETE_CONTACT_LINE "NOT_SHOWN (http=$(http_code "$PUBLIC_URL/account/delete"))"
fi

sec "2. member purge preview (counts only; the scheduler runs hourly at :00 Asia/Seoul, 100 per run)"
q() { pg_ro "$1" 2>>"$ERRLOG" || req_fail PURGE_PREVIEW_QUERY "$2"; }
kv WITHDRAWAL_BY_STATUS "$(q "SELECT coalesce(string_agg(status || '=' || n, ' ' ORDER BY status), 'none') FROM (SELECT status, count(*) n FROM member_withdrawal GROUP BY status) s" status)"
kv PENDING_DUE_NOW "$(q "SELECT count(*) FROM member_withdrawal WHERE status = 'PENDING' AND purge_scheduled_at <= now()" due)"
kv PENDING_DUE_NEXT_24H "$(q "SELECT count(*) FROM member_withdrawal WHERE status = 'PENDING' AND purge_scheduled_at > now() AND purge_scheduled_at <= now() + interval '24 hours'" due24)"
kv PENDING_DUE_NEXT_14D "$(q "SELECT count(*) FROM member_withdrawal WHERE status = 'PENDING' AND purge_scheduled_at > now() + interval '24 hours'" due14)"
kv PENDING_DUE_DELETE_CONTENTS "$(q "SELECT count(*) FROM member_withdrawal WHERE status = 'PENDING' AND purge_scheduled_at <= now() AND delete_contents" contents)"
# The scheduler throws (and retries hourly) for a due row whose member is not WITHDRAWN.
kv PENDING_DUE_MEMBER_NOT_WITHDRAWN "$(q "SELECT count(*) FROM member_withdrawal w JOIN member m ON m.id = w.member_id WHERE w.status = 'PENDING' AND w.purge_scheduled_at <= now() AND m.status <> 'WITHDRAWN'" mismatch)"
kv PENDING_14_DAY_RULE_VIOLATIONS "$(q "SELECT count(*) FROM member_withdrawal WHERE status = 'PENDING' AND purge_scheduled_at <> requested_at + interval '14 days'" rule)"
kv WITHDRAWN_MEMBERS_WITHOUT_LEDGER "$(q "SELECT count(*) FROM member m WHERE m.status = 'WITHDRAWN' AND NOT EXISTS (SELECT 1 FROM member_withdrawal w WHERE w.member_id = m.id)" legacy) (never purged by the scheduler)"
kv DUE_LEADERS_ACTIVE_STUDIES "$(q "SELECT count(*) FROM study s JOIN member_withdrawal w ON w.member_id = s.leader_id WHERE w.status = 'PENDING' AND w.purge_scheduled_at <= now() AND s.deleted_at IS NULL AND s.status IN ('RECRUITING', 'CLOSED', 'IN_PROGRESS')" studies) (cancelled with participant notifications at purge)"
# Data the purge does NOT remove (MemberDataPurgeRepository covers only the core tables): rows owned
# by members whose withdrawal is pending, i.e. what would stay after their purge. Counts only.
for spec in chat_message:sender_id chatbot_conversation:member_id field_record:author_id file_meta:owner_id \
            field_visit_route:generated_by_id member_review:reviewer_id member_review:reviewee_id stt_job:member_id photo_job:member_id; do
  t=${spec%%:*}; c=${spec#*:}
  kv "LEFT_AFTER_PURGE $t.$c" "$(q "SELECT count(*) FROM $t x JOIN member_withdrawal w ON w.member_id = x.$c AND w.status IN ('PENDING', 'COMPLETED')" "left $t")"
done
kv OLDEST_DUE_AT "$(q "SELECT coalesce(to_char(min(purge_scheduled_at) AT TIME ZONE 'Asia/Seoul', 'YYYY-MM-DD HH24:MI'), 'none') FROM member_withdrawal WHERE status = 'PENDING'" oldest) KST"
kv FLYWAY "top=$(q "SELECT max(version::int) FROM flyway_schema_history WHERE version ~ '^[0-9]+\$' AND success" top) failed_rows=$(q "SELECT count(*) FROM flyway_schema_history WHERE NOT success" failed)"
echo "database backups on the host (newest 3; contain personal data, mode 600):"
sudo -n sh -c 'ls -1t "$1"/cd/db-auto-bootstrap-*/pre-migration.dump "$1"/cd/ops-228/rehearsal-*/prod-*.dump 2>/dev/null | head -3' sh "$CFG" \
  | while read -r f; do kv BACKUP "$f $(sudo -n stat -c '%s bytes %y' "$f" 2>/dev/null | cut -d. -f1)"; done

sec "3. CD state"
if activity=$(deploy_activity); then kv DEPLOY_ACTIVITY "running: $activity"; else kv DEPLOY_ACTIVITY none; fi
read -r BUILD SHA <<<"$(latest_success_build)"
kv LATEST_CI_SUCCESS "#${BUILD:-none} ${SHA:-none}"
kv JENKINS_NEWEST "$(jenkins_builds 1)"
kv TIMER "$(systemctl is-active f104-auto-deploy.timer)/$(systemctl is-enabled f104-auto-deploy.timer)"
app_internal_health && kv APP_INTERNAL_HEALTH UP || kv APP_INTERNAL_HEALTH DOWN
ai_internal_health && kv AI_INTERNAL_HEALTH UP || kv AI_INTERNAL_HEALTH DOWN
kv PUBLIC_HEALTH_HTTP "$(http_code "$PUBLIC_URL/actuator/health")"
finish_step
