# shellcheck shell=bash
# Step "deploy": run ONE production release through the existing controller and prove it.
#   precheck  no other deploy running; newest SUCCESS CI build; history gate PASS; AI secret kept;
#             patch release 3 installed; image-pins override holds images only; Compose resolves
#             the controller's app/ai images; a failed sha only with a diagnosed, fixed cause
#   deploy    sudo -n systemctl start f104-auto-deploy.service, or for that failed sha a transient
#             unit running f104-auto-deploy --retry-failed (the controller's own path: it creates
#             and removes the per-sha approval file; f104-deploy-app is never called here)
#   verify    app and ai run images built from the target sha, containers healthy, internal and
#             public health 200, production Flyway top = release top with no failed rows,
#             compose overrides and protected env values unchanged
#   rollback  only when verification fails AND the containers no longer run the pre-deploy
#             images: re-pin the pre-deploy images (tagged before the run) with f104-compose.
#             The database is never rolled back (pending migrations are additive and were
#             rehearsed, so the previous app keeps working).
export LC_ALL=C
umask 077
TS=$(date -u +%Y%m%dT%H%M%SZ)
WORK=$OPS_STATE/deploy-$TS
mkdir -p "$WORK" "$OPS_STATE/deployments" || fail WORKDIR_CREATE_FAILED "$WORK"
kv DEPLOY_WORKDIR "$WORK"
WAIT_SECONDS=${F104_VERIFY_WAIT_SECONDS:-300}
PROTECTED_ENV='SSABANGPALBANG_MEMBER_PURGE_ENABLED|MEDIA_GATEWAY_ENABLED|SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL|SPRING_PROFILES_ACTIVE|GMS_KEY'

# name=value for the protected keys, values hashed so nothing secret is printed. A container with
# none of the keys (the AI container) yields empty output and success; only a failed inspect fails.
# (grep's "no match" exit under pipefail made the AI container look changed: 2026-10-27 false drift.)
protected_env() {
  local env
  env=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$1" 2>/dev/null) || return 1
  printf '%s\n' "$env" | { grep -E "^($PROTECTED_ENV)=" || true; } | sort \
    | while IFS='=' read -r k v; do echo "$k=$(printf %s "$v" | sha256sum | cut -c1-12)"; done
}

sec "1. precheck"
if activity=$(deploy_activity); then fail DEPLOY_ALREADY_RUNNING "$activity"; fi
# The controller picks its own target when it runs (and re-checks it before migrating); wait for a
# running build to end so the target below is final and AI image staging is not skipped.
wait_for_ci_idle
read -r BUILD SHA <<<"$(latest_success_build)"
[[ "${SHA:-}" =~ ^[0-9a-f]{40}$ ]] || fail NO_SUCCESSFUL_CI_BUILD "$(jenkins_builds 5 | tr '\n' ';')"
[ -z "${F104_TARGET_SHA:-}" ] || [ "$F104_TARGET_SHA" = "$SHA" ] \
  || fail TARGET_IS_NOT_LATEST_CI_SUCCESS "requested=$F104_TARGET_SHA latest_success=$SHA (the controller deploys the latest success)"
on_develop "$SHA" || fail TARGET_NOT_ON_DEVELOP "$SHA"
kv TARGET_BUILD "$BUILD"; kv TARGET_SHA "$SHA"
# The controller chooses its target from Jenkins' success queue; it must be the same sha.
sudo -n "$CONTROLLER" --check 2>>"$ERRLOG" | mask > "$WORK/controller-check.out"
CTRL_SHA=$(sed -n 's/^CI_SUCCESS_SHA=//p' "$WORK/controller-check.out" | tail -1)
[ "$CTRL_SHA" = "$SHA" ] \
  || fail TARGET_DIFFERS_FROM_CONTROLLER "ops=$SHA controller=${CTRL_SHA:-none} $(grep -m1 -E '^(STOP|CD_QUEUE)' "$WORK/controller-check.out")"
release_migrations "$SHA" "$WORK/migration" "$WORK/archive.err" \
  || fail MIGRATION_SOURCE_UNAVAILABLE "$(tail -3 "$WORK/archive.err" | tr '\n' ' ')"
history_gate "$WORK/migration" "$WORK/gate.out" \
  || fail FLYWAY_HISTORY_GATE_BLOCKED "$(grep -v '^PENDING\|^APPLIED_TOP\|^RELEASE_TOP\|^FLYWAY_GATE=PASS' "$WORK/gate.out" | head -5 | mask | tr '\n' ' ')"
cat "$WORK/gate.out"
RELEASE_TOP=$(gate_value "$WORK/gate.out" RELEASE_TOP_VERSION)
PENDING=$(gate_value "$WORK/gate.out" PENDING_COUNT)
if [ "${PENDING:-0}" != 0 ]; then
  # The controller always backs up production, restores it in isolation, migrates and compares
  # row counts before touching the production schema (sandbox_flyway). The ops rehearsal is an
  # extra pre-check: reported, not required, so a newer CI success never forces a rerun loop.
  if [ -f "$OPS_STATE/rehearsal/$SHA.pass" ] \
     && grep -qx "prod_top=$(gate_value "$WORK/gate.out" APPLIED_TOP_VERSION)" "$OPS_STATE/rehearsal/$SHA.pass"; then
    kv REHEARSAL_MARKER "$OPS_STATE/rehearsal/$SHA.pass"
  else
    kv REHEARSAL_MARKER "NONE_FOR_TARGET_CONTROLLER_REHEARSES pending=$PENDING"
  fi
fi

# The controller refuses an AI release whose Compose config would change or drop GMS_KEY
# (AI_GMS_SECRET_WOULD_CHANGE_OR_DISAPPEAR), but only after the image builds and the production
# migration. Same comparison up front, by 12-char hash only (values never printed).
AI_KEY_LIVE=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$AI" 2>>"$ERRLOG" | python3 -c '
import hashlib, sys
v = next((l.rstrip("\n")[8:] for l in sys.stdin if l.startswith("GMS_KEY=")), "")
print(hashlib.sha256(v.encode()).hexdigest()[:12] if v else "EMPTY")')
AI_KEY_COMPOSE=$(HOME=/home/ubuntu "$COMPOSE" config --format json 2>>"$ERRLOG" | python3 -c '
import hashlib, json, sys
e = json.load(sys.stdin)["services"]["ai"].get("environment") or {}
e = dict(x.split("=", 1) for x in e if "=" in x) if isinstance(e, list) else e
v = e.get("GMS_KEY") or ""
print(hashlib.sha256(v.encode()).hexdigest()[:12] if v else "EMPTY")' 2>>"$ERRLOG")
kv AI_SECRET_FINGERPRINTS "live=${AI_KEY_LIVE:-unreadable} compose=${AI_KEY_COMPOSE:-unreadable}"
[ -n "$AI_KEY_LIVE" ] && [ "$AI_KEY_LIVE" != EMPTY ] && [ "$AI_KEY_LIVE" = "$AI_KEY_COMPOSE" ] \
  || fail AI_SECRET_WOULD_CHANGE "the AI Compose config would not keep the running GMS_KEY; fix the private env/override first"

# Production-only release-path conditions (2026-10-27): the fix for the failure that stopped
# releases #48 and #49 must be on the host, the image-pins override may only choose images, and
# Compose must start exactly the images the controller passes.
release_fix_installed \
  || fail RELEASE_FIX_NOT_INSTALLED "run step controller first: patch release 3 (backend image reuse, failure evidence) is not on the host"
pins_file_check || fail PINS_FILE_NOT_IMAGES_ONLY "$PINS_FILE"
compose_image_check "ssabangpalbang-backend:f104-${SHA:0:12}" "ssabangpalbang-ai:f104-${SHA:0:12}" \
  || fail COMPOSE_IGNORES_IMAGE_OVERRIDE "an override pins app/ai to a fixed image, so the controller could not swap it"
# The controller (--once) skips a sha whose release failed. It is retried only when step diagnose
# proved a cause that the installed patch fixes.
MODE=--once
if sudo -n test -e "$CD_STATUS/$SHA.auto.release.failed"; then
  CAUSE=$(sed -n 's/^CAUSE=//p' "$OPS_STATE/diagnosis/$SHA.cause" 2>/dev/null)
  [ "$CAUSE" = APP_IMAGE_REBUILT_BY_DEPLOY_APP ] \
    || fail RELEASE_FAILED_BEFORE_CAUSE_NOT_ADDRESSED "$SHA.auto.release.failed with diagnosed cause=${CAUSE:-none}; run step diagnose and fix the cause first"
  MODE=--retry-failed
  kv FAILED_MARKER "$SHA cause=$CAUSE (fixed by patch release 3) -> controller --retry-failed"
fi

PRE_APP=$(image_id_of "$APP"); PRE_AI=$(image_id_of "$AI")
[ -n "$PRE_APP" ] && [ -n "$PRE_AI" ] || fail PRE_STATE_UNREADABLE "app=$PRE_APP ai=$PRE_AI"
PRE_APP_REV=$(image_revision "$PRE_APP"); PRE_AI_REV=$(image_revision "$PRE_AI")
PRE_FILES_APP=$(compose_files "$APP"); PRE_FILES_AI=$(compose_files "$AI")
{ protected_env "$APP" > "$WORK/env-app-before" && protected_env "$AI" > "$WORK/env-ai-before"; } || fail PRE_STATE_UNREADABLE "protected env"
kv PRE_APP_IMAGE "$PRE_APP"; kv PRE_APP_REVISION "$PRE_APP_REV"
kv PRE_AI_IMAGE "$PRE_AI"; kv PRE_AI_REVISION "$PRE_AI_REV"
SKIP_CONTROLLER=0
if revision_matches "$PRE_APP_REV" "$SHA" && revision_matches "$PRE_AI_REV" "$SHA"; then
  kv DEPLOY_NEEDED NO_ALREADY_RUNNING_TARGET_VERIFY_ONLY
  SKIP_CONTROLLER=1
fi
# Rollback handles that survive any re-tagging by the controller.
ROLLBACK_APP_TAG=ssabangpalbang-backend:f104-rollback-$TS
ROLLBACK_AI_TAG=ssabangpalbang-ai:f104-rollback-$TS
docker tag "$PRE_APP" "$ROLLBACK_APP_TAG" && docker tag "$PRE_AI" "$ROLLBACK_AI_TAG" || fail ROLLBACK_TAG_FAILED
kv ROLLBACK_APP_TAG "$ROLLBACK_APP_TAG"; kv ROLLBACK_AI_TAG "$ROLLBACK_AI_TAG"

sec "2. deploy through the existing controller"
if [ "$SKIP_CONTROLLER" = 0 ]; then
  START=$(date +%s)
  if [ "$MODE" = --once ]; then
    UNIT=f104-auto-deploy.service
    timeout 3600 sudo -n systemctl start "$UNIT"; RC=$?
  else
    # Settings of f104-auto-deploy.service in a transient unit, so an ssh drop cannot stop it.
    UNIT=f104-auto-deploy-retry-$TS.service
    timeout 5700 sudo -n systemd-run --unit="$UNIT" --service-type=oneshot --property=Nice=10 \
      --property=TimeoutStartSec=5400 --wait --collect --quiet "$CONTROLLER" --retry-failed; RC=$?
  fi
  # start returns at once for a non-oneshot unit: wait until the controller has really finished,
  # so verification and rollback never race with it.
  for _ in $(seq 1 360); do
    case "$(systemctl is-active "$UNIT" 2>/dev/null)" in
      activating|active|reloading|deactivating) sleep 10 ;;
      *) break ;;
    esac
  done
  kv CONTROLLER_UNIT "$UNIT $MODE"
  kv CONTROLLER_STATE "$(systemctl is-active "$UNIT" 2>/dev/null)"
  kv CONTROLLER_EXIT "$RC"
  kv CONTROLLER_RESULT "$(systemctl show -p Result --value "$UNIT" 2>/dev/null)"
  sudo -n journalctl -u "$UNIT" --since "@$START" --no-pager -o cat 2>&1 | mask > "$WORK/controller.log"
  tail -80 "$WORK/controller.log"
  # Known controller markers, reported verbatim so the cause is visible without opening the log.
  grep -E -o '(STOP|BLOCKED|AUTO_DEPLOY_BLOCKED|REVIEW_REQUIRED|RELEASE_APPROVAL_MISSING|UNREVIEWED_SCHEMA_CHANGE|APP_HEALTH_FAILED|ROLLBACK)[A-Z_]*(=[^ ]*)?|Validate failed[^.]*|Detected [^.]*' \
    "$WORK/controller.log" | sort | uniq -c | sed 's/^/CONTROLLER_MARKER /'
  # Which condition failed (patch release 3): image, container state, health probe, kept logs.
  grep -E '^(HEALTH_CHECK_FAILED|LAST_HEALTH_PROBE|APP_TAG_REBUILT_DURING_DEPLOY|COMMAND_FAILED|APP_AUTO_RELEASE_EXCEPTION|FAILED_CONTAINER_LOG)' \
    "$WORK/controller.log" | sed 's/^/CONTROLLER_EVIDENCE /'
  if [ "$RC" != 0 ]; then
    sudo -n grep -a -E '^(APP_[A-Z_]+|CD_BLOCKED[A-Z_]*|BACKEND_IMAGE_(REUSED|ID)|RELEASE_[A-Z_]+|MEDIA_GATEWAY_NOT_DISABLED|MISSING_OVERRIDE)' \
      "$CD_STATUS/$SHA.auto-app.log" 2>/dev/null | tail -8 | mask | sed 's/^/DEPLOY_APP /'
    for f in app-failed-container auto-app-container auto-ai-container; do
      sudo -n test -s "$CD_STATUS/$SHA.$f.log" \
        && sudo -n cat "$CD_STATUS/$SHA.$f.log" | error_summary 8 | sed "s/^/CONTAINER_ERROR $f /"
    done
  fi
  read -r _ NOW_LATEST <<<"$(latest_success_build)"
  [ "${NOW_LATEST:-}" = "$SHA" ] || kv TARGET_CHANGED_DURING_DEPLOY "precheck=$SHA now=${NOW_LATEST:-none}"
else
  echo "controller not started: production already runs $SHA"
fi

sec "3. verify"
verify() {
  local app_rev ai_rev top failed
  container_healthy "$APP" || { echo "VERIFY_FAIL=APP_NOT_HEALTHY"; return 1; }
  container_healthy "$AI" || { echo "VERIFY_FAIL=AI_NOT_HEALTHY"; return 1; }
  app_rev=$(image_revision "$(image_id_of "$APP")"); ai_rev=$(image_revision "$(image_id_of "$AI")")
  revision_matches "$app_rev" "$SHA" || { echo "VERIFY_FAIL=APP_REVISION $app_rev"; return 1; }
  revision_matches "$ai_rev" "$SHA" || { echo "VERIFY_FAIL=AI_REVISION $ai_rev"; return 1; }
  app_internal_health || { echo "VERIFY_FAIL=APP_INTERNAL_HEALTH"; return 1; }
  ai_internal_health || { echo "VERIFY_FAIL=AI_INTERNAL_HEALTH"; return 1; }
  [ "$(http_code "$PUBLIC_URL/actuator/health")" = 200 ] || { echo "VERIFY_FAIL=PUBLIC_HEALTH"; return 1; }
  top=$(pg_ro "SELECT max(version::int) FROM flyway_schema_history WHERE version ~ '^[0-9]+\$' AND success")
  failed=$(pg_ro "SELECT count(*) FROM flyway_schema_history WHERE NOT success")
  [ "$top" = "$RELEASE_TOP" ] && [ "$failed" = 0 ] || { echo "VERIFY_FAIL=FLYWAY top=$top release=$RELEASE_TOP failed=$failed"; return 1; }
  config_drift && { echo "VERIFY_FAIL=CONFIG_DRIFT $DRIFT"; return 1; }
  return 0
}
# Compose override files or protected env values differ from before the deploy. Re-pinning an
# image does not undo this (env comes from the current compose/env files), so it needs a person.
config_drift() {
  DRIFT=""
  [ "$(compose_files "$APP")" = "$PRE_FILES_APP" ] && [ "$(compose_files "$AI")" = "$PRE_FILES_AI" ] || DRIFT="$DRIFT COMPOSE_OVERRIDES"
  local now
  now=$(protected_env "$APP") && [ "$now" = "$(cat "$WORK/env-app-before")" ] || DRIFT="$DRIFT APP_PROTECTED_ENV"
  now=$(protected_env "$AI") && [ "$now" = "$(cat "$WORK/env-ai-before")" ] || DRIFT="$DRIFT AI_PROTECTED_ENV"
  [ -n "$DRIFT" ]
}
deadline=$(( $(date +%s) + WAIT_SECONDS ))
until result=$(verify); do
  [ "$(date +%s)" -ge "$deadline" ] && break
  sleep 10
done
if [ -z "$result" ]; then
  POST_APP=$(image_id_of "$APP"); POST_AI=$(image_id_of "$AI")
  kv APP_IMAGE "$POST_APP"; kv APP_REVISION "$(image_revision "$POST_APP")"
  kv AI_IMAGE "$POST_AI"; kv AI_REVISION "$(image_revision "$POST_AI")"
  kv FLYWAY_TOP "$RELEASE_TOP"
  for u in /actuator/health /account/delete /.well-known/assetlinks.json /v3/api-docs; do kv "PUBLIC_HTTP$u" "$(http_code "$PUBLIC_URL$u")"; done
  { echo "sha=$SHA"; echo "build=$BUILD"; echo "at=$TS"; echo "app_image=$POST_APP"; echo "ai_image=$POST_AI"
    echo "flyway_top=$RELEASE_TOP"; echo "previous_app_image=$PRE_APP"; echo "previous_ai_image=$PRE_AI"; } > "$OPS_STATE/deployments/$TS.env"
  kv DEPLOY_MANIFEST "$OPS_STATE/deployments/$TS.env"
  kv F104_OPS_RESULT PASS
  exit 0
fi
echo "$result"

sec "4. rollback"
# Raw application log stays on the host (mode 600); only exception classes are printed.
docker logs --tail 300 "$APP" > "$WORK/app.log" 2>&1
echo "app log: $WORK/app.log"; error_summary < "$WORK/app.log" | sed 's/^/APP_ERROR /'
NOW_APP=$(image_id_of "$APP"); NOW_AI=$(image_id_of "$AI")
if [ "$NOW_APP" = "$PRE_APP" ] && [ "$NOW_AI" = "$PRE_AI" ]; then
  if config_drift; then
    kv ROLLBACK FAIL_CONFIG_DRIFT
    fail CONFIG_DRIFT_WITHOUT_IMAGE_CHANGE "$DRIFT"
  fi
  kv ROLLBACK NOT_NEEDED_PREVIOUS_IMAGES_STILL_RUNNING
  fail DEPLOY_NOT_APPLIED "${result#VERIFY_FAIL=}"
fi
rb_ok=1
if [ "$NOW_APP" != "$PRE_APP" ]; then
  BACKEND_IMAGE=$ROLLBACK_APP_TAG "$COMPOSE" up -d --no-deps --no-build app > "$WORK/rollback-app.log" 2>&1 || rb_ok=0
fi
if [ "$NOW_AI" != "$PRE_AI" ]; then
  AI_IMAGE=$ROLLBACK_AI_TAG "$COMPOSE" up -d --no-deps --no-build ai > "$WORK/rollback-ai.log" 2>&1 || rb_ok=0
fi
for _ in $(seq 1 30); do
  container_healthy "$APP" && container_healthy "$AI" && break; sleep 10
done
if config_drift; then
  kv ROLLBACK FAIL_CONFIG_DRIFT
  kv ROLLBACK_DRIFT "$DRIFT"
elif [ "$rb_ok" = 1 ] && [ "$(image_id_of "$APP")" = "$PRE_APP" ] && [ "$(image_id_of "$AI")" = "$PRE_AI" ] \
   && container_healthy "$APP" && container_healthy "$AI" && [ "$(http_code "$PUBLIC_URL/actuator/health")" = 200 ]; then
  kv ROLLBACK PASS
else
  kv ROLLBACK FAIL
  tail -20 "$WORK"/rollback-*.log 2>/dev/null | mask
fi
fail DEPLOY_VERIFY_FAILED "${result#VERIFY_FAIL=}"
