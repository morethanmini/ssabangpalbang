#!/usr/bin/env bash
# Behaviour tests for infra/cd/ops deploy.sh and timer.sh against stubbed docker/systemctl/sudo/
# journalctl/curl/f104-compose. No network, no Docker. Run: bash infra/cd/ops/tests/stub_test.sh
set -uo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
OPS=$(cd "$HERE/.." && pwd)
PYTHON=${PYTHON:-python3}
SHA=1111111111111111111111111111111111111111
OLD=0000000000000000000000000000000000000000
PASSED=0; FAILED=0

new_env() {
  T=$(mktemp -d); S=$T/state; mkdir -p "$S/labels" "$S/tags" "$T/bin" "$T/tmp" "$T/repo/backend/src/main/resources/db/migration"
  cp "$OPS/../flyway_history_gate.py" "$T/tmp/"
  M=$T/repo/backend/src/main/resources/db/migration
  printf 'CREATE TABLE a (id BIGINT PRIMARY KEY);\n' > "$M/V1__a.sql"
  printf 'CREATE TABLE b (id BIGINT PRIMARY KEY);\n' > "$M/V2__b.sql"
  local ck; ck=$("$PYTHON" -c "import sys; sys.path.insert(0, sys.argv[1]); import flyway_history_gate as g; print(g.flyway_checksum(open(sys.argv[2],'rb').read()))" "$T/tmp" "$M/V1__a.sql")
  printf '1\tV1__a.sql\t%s\tt\n' "$ck" > "$S/history"
  echo "41 SUCCESS $SHA READY" > "$S/builds"
  echo 1 > "$S/top"
  echo inactive > "$S/service.state"; echo inactive > "$S/timer.state"
  echo 200 > "$S/public_code"
  set_container app sha256:preapp "$OLD" healthy up
  set_container ai sha256:preai "$OLD" healthy up
  printf 'SPRING_PROFILES_ACTIVE=prod\nSSABANGPALBANG_MEMBER_PURGE_ENABLED=false\nSECRET_X=hidden\n' > "$S/app.env"
  # like production: the AI container has none of the protected keys (2026-10-27 false drift)
  printf 'AI_PORT=8000\nGMS_KEY=hidden\n' > "$S/ai.env"
  printf '#!/usr/bin/env bash\nexit 0\n' > "$S/on_start"
  printf '#!/usr/bin/env bash\n# controller v1\ncase "$1" in --check) echo "CI_SUCCESS_SHA=$(cat "$STUB_STATE/ctrl_sha" 2>/dev/null || echo %s)"; echo READ_ONLY_CHECK=PASS ;; --self-test) echo SELF_TEST=PASS ;; esac\n' "$SHA" > "$T/controller"
  chmod +x "$T/controller"
  write_stubs
}

set_container() {  # name image revision health internal
  echo "$2" > "$S/$1.image"; echo "$3" > "$S/labels/${2//:/_}"; echo "$4" > "$S/$1.health"; echo "$5" > "$S/$1.internal"
}

write_stubs() {
  cat > "$T/bin/docker" <<'EOF'
#!/usr/bin/env bash
S=$STUB_STATE
name_of() { case "$1" in *app*) echo app ;; *-ai-*|*ai-1) echo ai ;; *postgres*) echo pg ;; *jenkins*) echo jk ;; *) echo "$1" ;; esac; }
cmd=$1; shift
case "$cmd" in
  exec)
    while [[ "$1" == -* ]]; do [[ "$1" == -e ]] && shift; shift; done
    c=$(name_of "$1"); shift
    case "$c" in
      jk) if [ "$1" = git ] && [[ "$*" == *merge-base* ]]; then [ ! -f "$S/not_on_develop" ]; exit $?
          elif [ "$1" = git ]; then tar -c -C "$STUB_REPO" backend/src/main/resources/db/migration
          elif [[ "$*" == *builds* ]]; then n=${!#}
            c=$(( $(cat "$S/builds_calls" 2>/dev/null || echo 0) + 1 )); echo "$c" > "$S/builds_calls"
            [ -f "$S/builds_next" ] && [ "$c" -ge 3 ] && mv "$S/builds_next" "$S/builds"
            head -n "$n" "$S/builds"; fi ;;
      pg) [ -f "$S/pg_fail" ] && { echo "psql: connection refused" >&2; exit 2; }
          sql=${!#}
          case "$sql" in
            *"WHERE version IS NOT NULL"*) cat "$S/history" ;;
            *"max(version"*) cat "$S/top" ;;
            *"NOT success"*) echo 0 ;;
          esac ;;
      app) [ "$(cat "$S/app.internal")" = up ] && echo '{"status":"UP"}' ;;
      ai) [ "$(cat "$S/ai.internal")" = up ] ;;
    esac ;;
  version) [ -f "$S/docker_down" ] && { echo "permission denied while trying to connect to the docker API" >&2; exit 1; }; echo 27.0 ;;
  inspect)
    fmt=$2; c=$(name_of "$3")
    case "$fmt" in
      *'{{.Image}}'*) cat "$S/$c.image" ;;
      *Health*) cat "$S/$c.health" ;;
      *State.Status*) echo running ;;
      *config_files*) echo "/apps/infra/docker-compose.prod.yml,/cfg/firebase.override.yml,/cfg/oauth.override.yml,/cfg/stt-paused.override.yml" ;;
      *Config.Env*) cat "$S/$c.env" ;;
    esac ;;
  image)
    fmt=$3; ref=$4
    case "$fmt" in *org.opencontainers.image.revision*) cat "$S/labels/${ref//:/_}" 2>/dev/null ;; esac ;;
  tag) echo "$1" > "$S/tags/$(echo "$2" | tr ':/' '__')" ;;
  logs|ps|images|stats) ;;
esac
exit 0
EOF
  cat > "$T/bin/systemctl" <<'EOF'
#!/usr/bin/env bash
S=$STUB_STATE
case "$1" in
  is-active) case "$2" in *.timer) cat "$S/timer.state" ;; *) cat "$S/service.state" ;; esac ;;
  is-enabled) echo enabled ;;
  show) echo success ;;
  start) echo start >> "$S/calls"; bash "$S/on_start"; exit $? ;;
  enable) echo active > "$S/timer.state"; echo enable >> "$S/calls" ;;
  cat|list-timers) echo "unit" ;;
esac
EOF
  printf '#!/usr/bin/env bash\n[ "$1" = -n ] && shift\n[ -f "$STUB_STATE/sudo_needs_password" ] && { echo "sudo: a password is required" >&2; exit 1; }\nexec "$@"\n' > "$T/bin/sudo"
  printf '#!/usr/bin/env bash\ncat "$STUB_STATE/journal" 2>/dev/null; exit 0\n' > "$T/bin/journalctl"
  printf '#!/usr/bin/env bash\ncat "$STUB_STATE/public_code"\n' > "$T/bin/curl"
  printf '#!/usr/bin/env bash\nexit 1\n' > "$T/bin/pgrep"
  printf '#!/usr/bin/env bash\nexec %q "$@"\n' "$(command -v "$PYTHON")" > "$T/bin/python3"
  cat > "$T/bin/f104-compose" <<'EOF'
#!/usr/bin/env bash
S=$STUB_STATE
if [ "$1" = config ]; then
  printf '{"services":{"ai":{"environment":{"AI_PORT":"8000","GMS_KEY":"%s"}}}}\n' "$(cat "$S/compose_gms_key" 2>/dev/null || echo hidden)"
  exit 0
fi
echo "BACKEND_IMAGE=${BACKEND_IMAGE:-} AI_IMAGE=${AI_IMAGE:-} $*" >> "$S/compose_calls"
svc=${!#}; tag=${BACKEND_IMAGE:-$AI_IMAGE}; [ "$svc" = ai ] && tag=$AI_IMAGE
id=$(cat "$S/tags/$(echo "$tag" | tr ':/' '__')")
echo "$id" > "$S/$svc.image"; echo healthy > "$S/$svc.health"; echo up > "$S/$svc.internal"
EOF
  chmod +x "$T/bin/"*
}

run_step() {
  (
    export PATH="$T/bin:$PATH" STUB_STATE=$S STUB_REPO=$T/repo F104_OPS_TMP=$T/tmp F104_OPS_STATE=$T/ops \
      F104_COMPOSE=$T/bin/f104-compose F104_VERIFY_WAIT_SECONDS=0 F104_TARGET_SHA='' F104_TIMER_FORCE='' \
      F104_CI_WAIT_MINUTES=${CI_WAIT_MINUTES:-0} F104_CI_POLL_SECONDS=0 \
      F104_CONTROLLER=$T/controller F104_REVIEWED_CONTROLLER_SHA256="$(cat "$S/reviewed" 2>/dev/null)"
    set -uo pipefail
    # shellcheck source=/dev/null
    source "$OPS/lib.sh"
    access_preflight
    # shellcheck source=/dev/null
    source "$OPS/$1.sh"
  ) > "$T/out" 2>&1
  echo $? > "$T/rc"
}

check() {  # description, then grep patterns that must all match the output
  local desc=$1 ok=1; shift
  for pattern in "$@"; do
    if [[ "$pattern" == '!'* ]]; then grep -q -E -- "${pattern:1}" "$T/out" && ok=0
    else grep -q -E -- "$pattern" "$T/out" || ok=0; fi
  done
  if [ "$ok" = 1 ]; then PASSED=$((PASSED + 1)); echo "ok   $desc"
  else FAILED=$((FAILED + 1)); echo "FAIL $desc"; sed 's/^/     | /' "$T/out" | tail -25; fi
  rm -rf "$T"
}

deploys_new_images() {  # on_start body: controller swaps both containers to images of $SHA
  cat > "$S/on_start" <<EOF
echo sha256:newapp > "$S/app.image"; echo $SHA > "$S/labels/sha256_newapp"
echo sha256:newai > "$S/ai.image"; echo $SHA > "$S/labels/sha256_newai"
echo 2 > "$S/top"
EOF
}
add_marker() { mkdir -p "$T/ops/rehearsal"; printf 'sha=%s\nprod_top=%s\nrelease_top=2\n' "$SHA" "${1:-1}" > "$T/ops/rehearsal/$SHA.pass"; }

# 1. happy path: pending V2 rehearsed, controller deploys, everything verified
new_env; add_marker; deploys_new_images; run_step deploy
check "deploy: verified release writes manifest" '^F104_OPS_RESULT=PASS$' "^APP_REVISION=$SHA$" "^AI_REVISION=$SHA$" '^FLYWAY_TOP=2$' '^DEPLOY_MANIFEST=' '!^ROLLBACK='

# 2. pending migration without rehearsal marker: controller must not run
new_env; deploys_new_images; run_step deploy
check "deploy: without an ops rehearsal the controller's own rehearsal is relied on" 'REHEARSAL_MARKER=NONE_FOR_TARGET_CONTROLLER_REHEARSES' 'CONTROLLER_EXIT=0' '^F104_OPS_RESULT=PASS$'

# 3. no successful CI build (running + failed only)
new_env; printf '42 FAILURE %s NOT_READY\n41 ABORTED %s NOT_READY\n' "$SHA" "$SHA" > "$S/builds"; run_step deploy
check "deploy: blocked without a SUCCESS build" 'F104_OPS_FAIL_REASON=NO_SUCCESSFUL_CI_BUILD' '!CONTROLLER_EXIT'

# 4. applied migration renamed in the release (2026-10-26 V51 incident)
new_env; add_marker; sed -i 's/V1__a.sql/V1__old_name.sql/' "$S/history"; run_step deploy
check "deploy: history gate blocks renamed applied migration" 'F104_OPS_FAIL_REASON=FLYWAY_HISTORY_GATE_BLOCKED' 'APPLIED_MIGRATION' '!CONTROLLER_EXIT'

# 5. another deploy already running
new_env; echo activating > "$S/service.state"; run_step deploy
check "deploy: refuses while controller is running" 'F104_OPS_FAIL_REASON=DEPLOY_ALREADY_RUNNING'

# 6. controller refuses / does nothing: previous images keep running, no rollback needed
new_env; add_marker; printf 'echo STOP=UNREVIEWED_SCHEMA_CHANGE\nexit 1\n' > "$S/on_start"
echo 'STOP=UNREVIEWED_SCHEMA_CHANGE V60' > "$S/journal"; run_step deploy
check "deploy: controller block reported, no rollback" 'CONTROLLER_EXIT=1' 'CONTROLLER_MARKER .*STOP=UNREVIEWED_SCHEMA_CHANGE' \
  'ROLLBACK=NOT_NEEDED' 'F104_OPS_FAIL_REASON=DEPLOY_NOT_APPLIED'

# 7. new app image unhealthy: previous images re-pinned through f104-compose
new_env; add_marker; deploys_new_images; echo 'echo unhealthy > "'"$S"'/app.health"' >> "$S/on_start"; run_step deploy
check "deploy: unhealthy app rolls back to previous images" 'VERIFY_FAIL=APP_NOT_HEALTHY' '^ROLLBACK=PASS$' \
  'F104_OPS_FAIL_REASON=DEPLOY_VERIFY_FAILED'

# 8. protected env changed by the release (member purge switched on): rollback
new_env; add_marker; deploys_new_images
echo "sed -i 's/PURGE_ENABLED=false/PURGE_ENABLED=true/' \"$S/app.env\"" >> "$S/on_start"; run_step deploy
check "deploy: protected env drift is not reported as a clean rollback" 'VERIFY_FAIL=CONFIG_DRIFT +APP_PROTECTED_ENV' '^ROLLBACK=FAIL_CONFIG_DRIFT$' '!^ROLLBACK=PASS$' '!hidden'

# 9. Flyway not at release top after deploy (migration did not run): rollback
new_env; add_marker; deploys_new_images; echo "echo 1 > \"$S/top\"" >> "$S/on_start"; run_step deploy
check "deploy: Flyway top mismatch fails verification" 'VERIFY_FAIL=FLYWAY top=1 release=2' 'F104_OPS_FAIL_REASON=DEPLOY_VERIFY_FAILED'

# 10. production already runs the target: controller is not started, state is only verified
new_env; add_marker; set_container app sha256:x "$SHA" healthy up; set_container ai sha256:y "$SHA" healthy up
ck2=$("$PYTHON" -c "import sys; sys.path.insert(0, sys.argv[1]); import flyway_history_gate as g; print(g.flyway_checksum(open(sys.argv[2],'rb').read()))" "$T/tmp" "$M/V2__b.sql")
printf '2\tV2__b.sql\t%s\tt\n' "$ck2" >> "$S/history"; echo 2 > "$S/top"; run_step deploy
check "deploy: already on target only verifies" 'DEPLOY_NEEDED=NO_ALREADY_RUNNING_TARGET_VERIFY_ONLY' '!CONTROLLER_EXIT' '^F104_OPS_RESULT=PASS$'

# 11. timer refuses while production is behind the latest CI success
new_env; sha256sum "$T/controller" | cut -d' ' -f1 > "$S/reviewed"; run_step timer
check "timer: refuses when prod is not on latest CI success" 'F104_OPS_FAIL_REASON=PRODUCTION_NOT_ON_LATEST_CI_SUCCESS'

# 12. timer enabled when prod runs the latest CI success
new_env; set_container app sha256:x "$SHA" healthy up; set_container ai sha256:y "$SHA" healthy up
sha256sum "$T/controller" | cut -d' ' -f1 > "$S/reviewed"; run_step timer
check "timer: enabled after verified deploy" '^TIMER_ACTIVE=active$' '^F104_OPS_RESULT=PASS$'

# 13. timer refuses a controller whose bytes were not reviewed
new_env; set_container app sha256:x "$SHA" healthy up; set_container ai sha256:y "$SHA" healthy up
echo 0000000000000000000000000000000000000000000000000000000000000000 > "$S/reviewed"; run_step timer
check "timer: refuses an unreviewed controller" 'F104_OPS_FAIL_REASON=CONTROLLER_NOT_REVIEWED' '!enable'

# 14. a CI build still running could change the controller's target mid-deploy
new_env; add_marker; printf '42 RUNNING - NOT_READY\n41 SUCCESS %s READY\n' "$SHA" > "$S/builds"; run_step deploy
check "deploy: waits for running CI builds" 'F104_OPS_FAIL_REASON=CI_BUILD_IN_PROGRESS' '!CONTROLLER_EXIT'

# 15. CI sha that is not on develop
new_env; add_marker; touch "$S/not_on_develop"; run_step deploy
check "deploy: refuses a sha outside develop" 'F104_OPS_FAIL_REASON=TARGET_NOT_ON_DEVELOP'

# 16. env changed while images stayed: reported as drift, not as "not applied"
new_env; add_marker; echo "sed -i 's/PURGE_ENABLED=false/PURGE_ENABLED=true/' \"$S/app.env\"" > "$S/on_start"; run_step deploy
check "deploy: config drift without image change" 'F104_OPS_FAIL_REASON=CONFIG_DRIFT_WITHOUT_IMAGE_CHANGE' '^ROLLBACK=FAIL_CONFIG_DRIFT$'

# 17. mask hides secrets and e-mail in the formats controllers and Jenkins use (fake values)
T=$(mktemp -d)
( source "$OPS/lib.sh"; mask < "$HERE/mask_samples.txt" ) > "$T/out"
check "mask: secrets and e-mail never printed" '!s3cr3t' '!example\.org' 'BACKEND_IMAGE=ssabangpalbang-backend:f104-abc'

# 18. no passwordless sudo: precise reason, nothing else runs
new_env; touch "$S/sudo_needs_password"; run_step deploy
check "preflight: sudo -n unavailable" 'F104_OPS_FAIL_REASON=SUDO_NONINTERACTIVE_UNAVAILABLE' '!CONTROLLER_EXIT'

# 19. Docker API not reachable (2026-10-27 snapshot): precise reason instead of empty results
new_env; touch "$S/docker_down"; run_step snapshot
check "preflight: docker API unavailable fails the step" 'F104_OPS_FAIL_REASON=DOCKER_API_UNAVAILABLE' '!F104_OPS_RESULT=PASS'

# 20. a required lookup failing can never end in PASS (2026-10-27 snapshot printed PASS)
new_env; touch "$S/pg_fail"; run_step snapshot
check "snapshot: required lookup failure fails the step" 'REQUIRED_FAIL=flyway_history' 'F104_OPS_FAIL_REASON=REQUIRED_CHECKS_FAILED' '!F104_OPS_RESULT=PASS'

# 21. ops target and controller target must agree
new_env; add_marker; echo 2222222222222222222222222222222222222222 > "$S/ctrl_sha"; run_step deploy
check "deploy: refuses when the controller would deploy another sha" 'F104_OPS_FAIL_REASON=TARGET_DIFFERS_FROM_CONTROLLER' '!CONTROLLER_EXIT'

# 22. 2026-10-27: newest success not deploy-ready (no .ready / archive yet): never fall back
new_env; add_marker; printf '45 SUCCESS %s NOT_READY\n44 SUCCESS %s READY\n' "$SHA" "$OLD" > "$S/builds"; run_step deploy
check "deploy: newest success not ready, no fallback to an older sha" 'F104_OPS_FAIL_REASON=NO_SUCCESSFUL_CI_BUILD' '!CONTROLLER_EXIT' "!TARGET_SHA=$OLD"

# 23. rehearsal from another production Flyway version is not reused for the deploy
new_env; add_marker 0; deploys_new_images; run_step deploy
check "deploy: a stale ops rehearsal is not reported as valid" 'REHEARSAL_MARKER=NONE_FOR_TARGET_CONTROLLER_REHEARSES' '^F104_OPS_RESULT=PASS$'

# 24. a passed rehearsal of the same sha and production state is reused (no dump, no restore)
new_env; add_marker; run_step rehearsal
check "rehearsal: reused for the same sha and Flyway state" "^REHEARSAL_REUSED=.*$SHA.pass" '^F104_OPS_RESULT=PASS$' '!BACKUP_FILE'

# 25. golive 2026-10-27: a running build is waited for, then the newest READY success is deployed
new_env; add_marker; deploys_new_images
printf '47 RUNNING - NOT_READY\n46 FAILURE %s NOT_READY\n41 SUCCESS %s READY\n' "$OLD" "$SHA" > "$S/builds"
printf '47 FAILURE %s NOT_READY\n46 FAILURE %s NOT_READY\n41 SUCCESS %s READY\n' "$OLD" "$OLD" "$SHA" > "$S/builds_next"
CI_WAIT_MINUTES=5 run_step deploy
check "deploy: waits for the running build, then deploys the READY success" 'CI_BUILD_RUNNING_WAIT' "^TARGET_SHA=$SHA$" '^F104_OPS_RESULT=PASS$'

# 26. a newer CI success landed during the deploy: the timer is still enabled for the verified sha
new_env; set_container app sha256:x "$OLD" healthy up; set_container ai sha256:y "$OLD" healthy up
sha256sum "$T/controller" | cut -d' ' -f1 > "$S/reviewed"
mkdir -p "$T/ops/deployments"; printf 'sha=%s\n' "$OLD" > "$T/ops/deployments/20261027T030000Z.env"; run_step timer
check "timer: enabled for the just-verified deploy while a newer success waits" "PRODUCTION_ON=VERIFIED_DEPLOY $OLD" '^TIMER_ACTIVE=active$' '^F104_OPS_RESULT=PASS$'

# 27. AI Compose config would drop/change the running GMS key: stop before any build or migration
new_env; add_marker; deploys_new_images; echo other > "$S/compose_gms_key"; run_step deploy
check "deploy: AI secret mismatch stops before the controller runs" 'F104_OPS_FAIL_REASON=AI_SECRET_WOULD_CHANGE' '!CONTROLLER_EXIT' '!hidden' '!other'

echo "stub tests: $PASSED passed, $FAILED failed"
[ "$FAILED" = 0 ]
