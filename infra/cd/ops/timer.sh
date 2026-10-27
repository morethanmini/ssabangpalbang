# shellcheck shell=bash
# Step "timer": re-enable the EXISTING f104-auto-deploy.timer (no unit file is rewritten).
# Once enabled, later develop commits are deployed by the controller alone, without this
# repository's history gate or rehearsal. So the timer is only enabled for a controller whose
# exact bytes were reviewed (sha256 passed in F104_REVIEWED_CONTROLLER_SHA256 after reading the
# snapshot), and only while production runs the newest successful CI build.
ACTUAL=$(sudo -n sha256sum "$CONTROLLER" 2>/dev/null | cut -d' ' -f1)
# Reviewed hash: given explicitly, or recorded by the controller step (patch of the reviewed file).
REVIEWED=${F104_REVIEWED_CONTROLLER_SHA256:-$(cat "$OPS_STATE/controller-reviewed.sha256" 2>/dev/null)}
kv CONTROLLER_SHA256 "${ACTUAL:-unreadable}"
[ -n "$REVIEWED" ] && [ "$ACTUAL" = "$REVIEWED" ] \
  || fail CONTROLLER_NOT_REVIEWED "run step controller (or pass -ReviewedControllerSha256); current=${ACTUAL:-unreadable}"

read -r BUILD SHA <<<"$(latest_success_build)"
[[ "${SHA:-}" =~ ^[0-9a-f]{40}$ ]] || fail NO_SUCCESSFUL_CI_BUILD
APP_REV=$(image_revision "$(image_id_of "$APP")")
AI_REV=$(image_revision "$(image_id_of "$AI")")
kv LATEST_SUCCESS "#$BUILD $SHA"; kv APP_REVISION "$APP_REV"; kv AI_REVISION "$AI_REV"
if [ "${F104_TIMER_FORCE:-}" != yes ]; then
  revision_matches "$APP_REV" "$SHA" && revision_matches "$AI_REV" "$SHA" \
    || fail PRODUCTION_NOT_ON_LATEST_CI_SUCCESS "run step deploy first (or -TimerForce when a newer CI build is expected to be deployed by the timer)"
fi
systemctl cat f104-auto-deploy.timer >/dev/null 2>&1 || fail TIMER_UNIT_MISSING
sudo -n systemctl enable --now f104-auto-deploy.timer 2>&1 | mask
kv TIMER_ACTIVE "$(systemctl is-active f104-auto-deploy.timer)"
kv TIMER_ENABLED "$(systemctl is-enabled f104-auto-deploy.timer)"
systemctl list-timers --all 2>/dev/null | grep -E 'NEXT|f104-auto-deploy'
[ "$(systemctl is-active f104-auto-deploy.timer)" = active ] || fail TIMER_NOT_ACTIVE
kv F104_OPS_RESULT PASS
