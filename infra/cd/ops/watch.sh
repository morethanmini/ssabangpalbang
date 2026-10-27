# shellcheck shell=bash
# Step "watch": evidence that a NEW develop commit reaches production with no human deploy command.
# Starts nothing and changes nothing; it only observes for F104_WATCH_MINUTES (default 60):
#   Jenkins builds a newer develop sha (SCM polling)  ->  build SUCCESS  ->
#   f104-auto-deploy.timer runs the controller        ->  app and ai run that sha, health 200.
export LC_ALL=C
START=$(date +%s)
MINUTES=${F104_WATCH_MINUTES:-60}
BASE_APP_REV=$(image_revision "$(image_id_of "$APP")")
kv WATCH_BASE_APP_REVISION "$BASE_APP_REV"
kv WATCH_TIMER_ACTIVE "$(systemctl is-active f104-auto-deploy.timer)"
[ "$(systemctl is-active f104-auto-deploy.timer)" = active ] || fail TIMER_NOT_ACTIVE "run step timer first"
seen=""
while [ "$(date +%s)" -lt $(( START + MINUTES * 60 )) ]; do
  read -r BUILD SHA <<<"$(latest_success_build)"
  newest=$(jenkins_builds 1)
  [ "$newest" != "$seen" ] && { echo "$(date -Is) jenkins newest: $newest"; seen=$newest; }
  if [ -n "${SHA:-}" ] && ! revision_matches "$BASE_APP_REV" "$SHA"; then
    APP_REV=$(image_revision "$(image_id_of "$APP")"); AI_REV=$(image_revision "$(image_id_of "$AI")")
    if revision_matches "$APP_REV" "$SHA" && revision_matches "$AI_REV" "$SHA" \
       && container_healthy "$APP" && container_healthy "$AI" \
       && [ "$(http_code "$PUBLIC_URL/actuator/health")" = 200 ]; then
      kv AUTO_DEPLOYED_BUILD "$BUILD"; kv AUTO_DEPLOYED_SHA "$SHA"
      kv AUTO_DEPLOYED_APP_IMAGE "$(image_id_of "$APP")"; kv AUTO_DEPLOYED_AI_IMAGE "$(image_id_of "$AI")"
      docker exec "$JK" grep -a -m3 -E 'Started by|Checking out Revision' "$JOB/builds/$BUILD/log" | sed 's/^/JENKINS_EVIDENCE /'
      sudo -n journalctl -u f104-auto-deploy.service --since "@$START" --no-pager -o short-iso 2>&1 | mask | tail -40 | sed 's/^/CD_EVIDENCE /'
      sudo -n journalctl -u f104-auto-deploy.timer --since "@$START" --no-pager -o short-iso 2>&1 | tail -5 | sed 's/^/TIMER_EVIDENCE /'
      kv F104_OPS_RESULT PASS
      exit 0
    fi
  fi
  sleep 60
done
sudo -n journalctl -u f104-auto-deploy.service --since "@$START" --no-pager -o cat 2>&1 | mask | tail -60
fail AUTO_DEPLOY_NOT_OBSERVED "within ${MINUTES}m; latest_success=${SHA:-none} app=$(image_revision "$(image_id_of "$APP")")"
