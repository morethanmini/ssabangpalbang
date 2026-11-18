# shellcheck shell=bash
# Step "watch" (read-only): evidence that a NEW develop commit reaches production with no human
# deploy command: Jenkins builds it (SCM polling) -> SUCCESS -> f104-auto-deploy.timer runs the
# controller -> app and ai run that sha, healthy, internal and public health. Changes nothing.
# The baseline is the sha of the last ops-verified deploy (step deploy's manifest), not whatever
# runs when watch starts, so the evidence holds when watch starts after the release finished.
export LC_ALL=C
START=$(date +%s)
MINUTES=${F104_WATCH_MINUTES:-60}
MANIFEST=$(ls -t "$OPS_STATE"/deployments/*.env 2>/dev/null | head -1)
[ -n "$MANIFEST" ] || fail NO_VERIFIED_DEPLOY_BASELINE "run step deploy first"
BASE=$(sed -n 's/^sha=//p' "$MANIFEST"); BASE_AT=$(sed -n 's/^at=//p' "$MANIFEST")
kv WATCH_BASELINE "$BASE (ops-verified deploy $BASE_AT)"
kv WATCH_TIMER "$(systemctl is-active f104-auto-deploy.timer)/$(systemctl is-enabled f104-auto-deploy.timer)"
[ "$(systemctl is-active f104-auto-deploy.timer)" = active ] || fail TIMER_NOT_ACTIVE "run step timer first"

evidence() {
  kv AUTO_DEPLOYED_BUILD "$BUILD"; kv AUTO_DEPLOYED_SHA "$SHA"
  kv APP_IMAGE "$(image_id_of "$APP") revision=$APP_REV"; kv AI_IMAGE "$(image_id_of "$AI") revision=$AI_REV"
  docker exec "$JK" sh -c 'grep -a -m2 -E "Started by|Checking out Revision" "$1"; tail -n 1 "$1"' sh "$JOB/builds/$BUILD/log" 2>/dev/null \
    | sed 's/^/JENKINS_EVIDENCE /'
  # The controller run that swapped the containers, with timestamps (lines of this sha only).
  sudo -n journalctl -u f104-auto-deploy.service --since "-1 days" --no-pager -o short-iso 2>/dev/null \
    | awk -v s="$SHA" '/CI_SUCCESS_SHA=/ { cur = index($0, s) > 0 } cur' \
    | grep -E 'CI_SUCCESS_BUILD|BACKEND_IMAGE_BUILD=PASS|PRODUCTION_FLYWAY_MIGRATION|PRESERVED_TABLES|APP_TARGET_IMAGE_ID|APP_LIVE_AUTO_DEPLOY|AI_LIVE_AUTO_DEPLOY|AUTO_LIVE_RELEASE' \
    | head -10 | mask | sed 's/^/CD_EVIDENCE /'
  kv CD_TRIGGERED_BY "$(systemctl show -p TriggeredBy --value f104-auto-deploy.service 2>/dev/null)"
  # No person deployed it: no later ops deploy run and no retry unit since the baseline.
  local manual epoch
  manual=$(find "$OPS_STATE" -maxdepth 2 -newer "$MANIFEST" \( -path '*/deployments/*.env' -o -name 'deploy-*' \) 2>/dev/null | wc -l)
  epoch=$(date -u -d "${BASE_AT:0:4}-${BASE_AT:4:2}-${BASE_AT:6:2} ${BASE_AT:9:2}:${BASE_AT:11:2}:${BASE_AT:13:2}" +%s 2>/dev/null || echo "$START")
  manual=$(( manual + $(sudo -n journalctl -u 'f104-auto-deploy-retry-*' --since "@$epoch" --no-pager -o cat 2>/dev/null | grep -c 'CI_SUCCESS_SHA=') ))
  kv MANUAL_OPS_DEPLOYS_SINCE_BASELINE "$manual"
  [ "$manual" = 0 ] || fail AUTO_DEPLOY_NOT_PROVEN "an ops deploy or retry ran after the baseline"
  # Settings and secrets kept: protected values (hashed) equal the baseline deploy's snapshot.
  local snap=$OPS_STATE/deploy-$BASE_AT
  if [ -f "$snap/env-app-before" ] && [ -f "$snap/env-ai-before" ]; then
    if [ "$(protected_env "$APP")" = "$(cat "$snap/env-app-before")" ] && [ "$(protected_env "$AI")" = "$(cat "$snap/env-ai-before")" ]; then
      kv PROTECTED_SETTINGS "UNCHANGED since $BASE_AT ($(cut -d= -f1 "$snap/env-app-before" "$snap/env-ai-before" | sort -u | paste -sd, -), compared by hash)"
    else
      fail PROTECTED_SETTINGS_CHANGED "app/ai protected env differs from the $BASE_AT snapshot"
    fi
  else
    kv PROTECTED_SETTINGS "NOT_VERIFIED (no snapshot in $snap)"
  fi
  kv COMPOSE_FILES_APP "$(compose_files "$APP")"
  local top failed
  top=$(pg_ro "SELECT max(version::int) FROM flyway_schema_history WHERE version ~ '^[0-9]+\$' AND success")
  failed=$(pg_ro "SELECT count(*) FROM flyway_schema_history WHERE NOT success")
  kv FLYWAY "top=$top failed_rows=$failed"
  [ "$failed" = 0 ] || fail FLYWAY_FAILED_ROWS "$failed"
  app_internal_health && kv APP_INTERNAL_HEALTH UP || fail APP_INTERNAL_HEALTH_DOWN
  ai_internal_health && kv AI_INTERNAL_HEALTH UP || fail AI_INTERNAL_HEALTH_DOWN
  kv PUBLIC_HEALTH_HTTP "$(http_code "$PUBLIC_URL/actuator/health")"
  kv F104_OPS_RESULT PASS
  exit 0
}

seen=""
while [ "$(date +%s)" -lt $(( START + MINUTES * 60 )) ]; do
  read -r BUILD SHA <<<"$(latest_success_build)"
  newest=$(jenkins_builds 1)
  [ "$newest" != "$seen" ] && { echo "$(date -Is) jenkins newest: $newest"; seen=$newest; }
  if [[ "${SHA:-}" =~ ^[0-9a-f]{40}$ ]] && [ "$SHA" != "$BASE" ]; then
    APP_REV=$(image_revision "$(image_id_of "$APP")"); AI_REV=$(image_revision "$(image_id_of "$AI")")
    if revision_matches "$APP_REV" "$SHA" && revision_matches "$AI_REV" "$SHA" \
       && container_healthy "$APP" && container_healthy "$AI" \
       && [ "$(http_code "$PUBLIC_URL/actuator/health")" = 200 ]; then
      evidence
    fi
    # The timer's release of this sha failed and was rolled back: say why now.
    if sudo -n test -e "$CD_STATUS/$SHA.auto.release.failed"; then
      controller_lines "$SHA" '^(STOP=|HEALTH_CHECK_FAILED|LAST_HEALTH_PROBE|APP_TAG_REBUILT_DURING_DEPLOY|COMMAND_FAILED|FAILED_CONTAINER_LOG)' \
        | sort -u | sed 's/^/CD_EVIDENCE /'
      fail AUTO_DEPLOY_FAILED "$SHA: the timer's release failed and was rolled back (CD_EVIDENCE above; run step diagnose)"
    fi
  fi
  sleep "${F104_WATCH_POLL_SECONDS:-60}"
done
sudo -n journalctl -u f104-auto-deploy.service --since "@$START" --no-pager -o cat 2>&1 | mask | tail -40
fail AUTO_DEPLOY_NOT_OBSERVED "within ${MINUTES}m; latest_success=${SHA:-none} app=$(image_revision "$(image_id_of "$APP")")"
