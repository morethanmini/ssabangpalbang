# shellcheck shell=bash
# Step "diagnose" (read-only): why did the last production app releases fail, proven from what the
# host kept, and do the release path's production-only conditions hold before anything changes.
#   1. docker engine and image store (a containerd store gives every build a new image id)
#   2. per failure marker: the image id the controller built and recorded, the id f104-deploy-app
#      built afterwards, f104-deploy-app's own verdict, the controller's STOP codes -> CAUSE
#   3. release-path conditions only production can show: Compose image resolution for the next
#      target, the image-pins override, installed fix, running containers, OOM kills, resources,
#      internal/public health
# Writes only $OPS_STATE/diagnosis/<sha>.cause, which step deploy requires before it retries a
# sha whose release failed (--retry-failed). Raw logs stay on the host; only ids, status codes and
# exception class names are printed.
export LC_ALL=C
DIAG=$OPS_STATE/diagnosis
mkdir -p "$DIAG" || fail WORKDIR_CREATE_FAILED "$DIAG"
FIXED_CAUSE=APP_IMAGE_REBUILT_BY_DEPLOY_APP
UNRESOLVED=""; PROBLEMS=""

# Last image id a docker build wrote into log $1: BuildKit with the containerd store prints
# "exporting manifest list sha256:..", the classic store "writing image sha256:..", the legacy
# builder "Successfully built <id>".
last_build_id() {
  local pat id
  for pat in 'exporting manifest list sha256:[0-9a-f]{64}' 'writing image sha256:[0-9a-f]{64}' 'Successfully built [0-9a-f]{12,64}'; do
    id=$(sudo -n grep -a -o -E "$pat" "$1" 2>/dev/null | tail -1 | awk '{print $NF}')
    [ -n "$id" ] && { echo "$id"; return; }
  done
}
id12() { local x=${1#sha256:}; echo "${x:0:12}"; }

sec "1. docker engine and image store"
kv DOCKER_SERVER "$(docker version -f '{{.Server.Version}}' 2>/dev/null)"
kv IMAGE_STORE "$(docker info -f '{{json .DriverStatus}}' 2>/dev/null | tr -d '[]"')"

sec "2. failed releases (newest 3 failure markers)"
MARKERS=$(sudo -n ls -t "$CD_STATUS" 2>/dev/null | grep -E '^[0-9a-f]{40}\.auto\.release\.failed$' | head -3)
[ -n "$MARKERS" ] || echo "no failure markers in $CD_STATUS"
for marker in $MARKERS; do
  S=${marker%%.*}
  echo "--- $S"
  CB=$(last_build_id "$CD_STATUS/$S.auto-backend-build.log")
  DB=$(last_build_id "$CD_STATUS/$S.auto-app.log")
  DA=$(sudo -n grep -a -o -E '^(APP_DEPLOY_AND_HEALTH=PASS|APP_HEALTH_FAILED[A-Z_]*|CD_BLOCKED[A-Z_]*(=[0-9A-Z_ =]*)?|RELEASE_[A-Z_]+|MEDIA_GATEWAY_NOT_DISABLED|MISSING_OVERRIDE=[a-z.-]+|PRODUCTION_ENV_MISSING|SAFE_COMPOSE_WRAPPER_MISSING)' \
       "$CD_STATUS/$S.auto-app.log" 2>/dev/null | tail -1)
  BUILDS=$(sudo -n grep -a -c -E 'naming to .*ssabangpalbang-backend:f104-|Successfully tagged ssabangpalbang-backend:f104-' "$CD_STATUS/$S.auto-app.log" 2>/dev/null)
  TAGID=$(docker image inspect -f '{{.Id}}' "ssabangpalbang-backend:f104-${S:0:12}" 2>/dev/null)
  STOPS=$(controller_lines "$S" '^STOP=' | sort -u | paste -sd' ' -)
  kv CONTROLLER_STOPS "${STOPS:-none in journal}"
  controller_lines "$S" '^(HEALTH_CHECK_FAILED|LAST_HEALTH_PROBE|APP_TAG_REBUILT_DURING_DEPLOY|APP_TARGET_IMAGE_ID|COMMAND_FAILED|APP_AUTO_RELEASE_EXCEPTION|FAILED_CONTAINER_LOG|REVIEW_REQUIRED_MIGRATION|HUMAN_REVIEWED_MIGRATION|PROD_FLYWAY|SOURCE_FLYWAY)' | sort -u | sed 's/^/CONTROLLER_EVIDENCE /'
  kv DEPLOY_APP_RESULT "${DA:-none}"
  kv CONTROLLER_BUILD_ID "${CB:-not found in $S.auto-backend-build.log}"
  kv DEPLOY_APP_BUILD_ID "${DB:-not found in $S.auto-app.log} (backend builds in that log: ${BUILDS:-0})"
  kv TAG_IMAGE_ID_NOW "${TAGID:-none}"
  for f in "$S.app-failed-container.log" "$S.auto-app-container.log" "$S.auto-ai-container.log"; do
    sudo -n test -s "$CD_STATUS/$f" && sudo -n cat "$CD_STATUS/$f" | error_summary 8 | sed "s/^/CONTAINER_ERROR $f /"
  done
  if [ -z "$DA" ] && [[ "$STOPS" != *APP_AUTO_RELEASE* ]]; then
    CAUSE=NOT_AN_APP_RELEASE_FAILURE            # e.g. a selection/bootstrap stop fixed earlier
  elif [ "$DA" = APP_DEPLOY_AND_HEALTH=PASS ]; then
    # f104-deploy-app saw the new container healthy and the public health 200; the controller then
    # compared the running image id with the id it recorded before f104-deploy-app built the tag again.
    if [ -n "$CB" ] && [ -n "$DB" ] && [ "$(id12 "$CB")" != "$(id12 "$DB")" ]; then
      CAUSE=$FIXED_CAUSE
      kv PROOF "controller recorded $(id12 "$CB"), f104-deploy-app rebuilt the tag as $(id12 "$DB") and started that; the controller's check needs Image == recorded id"
    else
      CAUSE=UNPROVEN_APP_HEALTHY_BUT_CONTROLLER_CHECK_FAILED
    fi
  elif [[ "$DA" == APP_HEALTH_FAILED* ]]; then
    CAUSE=APP_NOT_HEALTHY_IN_DEPLOY_APP
  elif [ -n "$DA" ]; then
    CAUSE=DEPLOY_APP_BLOCKED_${DA%%=*}
  else
    CAUSE=UNPROVEN_NO_DEPLOY_APP_RESULT
  fi
  kv CAUSE "$CAUSE"
  printf 'sha=%s\nCAUSE=%s\ncontroller_build=%s\ndeploy_app_build=%s\ndeploy_app_result=%s\nstops=%s\n' \
    "$S" "$CAUSE" "${CB:-}" "${DB:-}" "${DA:-}" "${STOPS:-}" > "$DIAG/$S.cause"
  case "$CAUSE" in
    "$FIXED_CAUSE"|NOT_AN_APP_RELEASE_FAILURE) ;;
    *) UNRESOLVED="$UNRESOLVED ${S:0:12}:$CAUSE" ;;
  esac
done

sec "3. release-path conditions only production can show"
read -r BUILD TSHA <<<"$(latest_success_build)"
kv NEXT_TARGET "#${BUILD:-none} ${TSHA:-none}"
pins_file_check || PROBLEMS="$PROBLEMS PINS_FILE"
if [[ "${TSHA:-}" =~ ^[0-9a-f]{40}$ ]]; then
  compose_image_check "ssabangpalbang-backend:f104-${TSHA:0:12}" "ssabangpalbang-ai:f104-${TSHA:0:12}" \
    || PROBLEMS="$PROBLEMS COMPOSE_IGNORES_IMAGE_OVERRIDE"
  for ref in "ssabangpalbang-backend:f104-${TSHA:0:12}" "ssabangpalbang-ai:f104-${TSHA:0:12}"; do
    kv "IMAGE $ref" "$(docker image inspect -f '{{.Id}} revision={{index .Config.Labels "org.opencontainers.image.revision"}}' "$ref" 2>/dev/null || echo 'not built yet (the controller builds it)')"
  done
  if sudo -n test -e "$CD_STATUS/$TSHA.auto.release.failed"; then
    kv TARGET_FAILED_MARKER "present, cause=$(sed -n 's/^CAUSE=//p' "$DIAG/$TSHA.cause" 2>/dev/null)"
  fi
fi
if release_fix_installed; then kv RELEASE_FIX_INSTALLED yes
else kv RELEASE_FIX_INSTALLED "no (step controller installs patch release 3 before deploy)"; fi
for c in "$APP" "$AI"; do
  docker inspect -f "$c image={{.Image}} config_image={{.Config.Image}} status={{.State.Status}} health={{if .State.Health}}{{.State.Health.Status}}{{end}} exit={{.State.ExitCode}} oom={{.State.OOMKilled}} restarts={{.RestartCount}}" "$c" 2>/dev/null
  kv "COMPOSE_FILES $c" "$(compose_files "$c")"
done
kv KERNEL_OOM_KILLS_3D "$(sudo -n journalctl -k --since '-3 days' --no-pager -o cat 2>/dev/null | grep -c -i -E 'oom-kill|out of memory')"
kv MEM_AVAILABLE_MB "$(awk '/^MemAvailable:/ {print int($2/1024)}' /proc/meminfo 2>/dev/null)"
kv DOCKER_DISK_FREE_GB "$(df -P /var/lib/docker 2>/dev/null | awk 'NR==2 {print int($4/1048576)}')"
app_internal_health && kv APP_INTERNAL_HEALTH UP || kv APP_INTERNAL_HEALTH DOWN
ai_internal_health && kv AI_INTERNAL_HEALTH UP || kv AI_INTERNAL_HEALTH DOWN
kv PUBLIC_HEALTH_HTTP "$(http_code "$PUBLIC_URL/actuator/health")"

sec "4. verdict"
[ -z "$UNRESOLVED" ] || fail APP_FAILURE_CAUSE_NOT_ADDRESSED "$UNRESOLVED (not fixed by patch release 3: inspect the evidence above before any release)"
[ -z "$PROBLEMS" ] || fail RELEASE_PATH_CONDITION_FAILED "$PROBLEMS"
kv DIAGNOSIS "every failed app release is explained by $FIXED_CAUSE or is not an app release failure; release-path conditions hold"
finish_step
