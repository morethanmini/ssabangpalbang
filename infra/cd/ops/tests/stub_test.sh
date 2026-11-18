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
  mkdir -p "$T/status"
  printf 'services:\n  app:\n    image: ${BACKEND_IMAGE:-ssabangpalbang-backend:prod}\n  ai:\n    image: ${AI_IMAGE:-ssabangpalbang-ai:prod}\n' > "$T/pins.yml"
  printf '#!/usr/bin/env bash\necho "BACKEND_IMAGE_REUSED=$TAG"\n' > "$T/deploy-app"
  printf '#!/usr/bin/env bash\n# controller v1\n# def health_failure(name, expected_imgid, x):\ncase "$1" in --check) echo "CI_SUCCESS_SHA=$(cat "$STUB_STATE/ctrl_sha" 2>/dev/null || echo %s)"; echo READ_ONLY_CHECK=PASS ;; --self-test) echo SELF_TEST=PASS ;; esac\n' "$SHA" > "$T/controller"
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
name_of() { case "$1" in *app*) echo app ;; *-ai-*|*ai-1) echo ai ;; *postgres*) echo pg ;; *jenkins*) echo jk ;; *kafka*) echo kafka ;; *redis*) echo redis ;; *) echo "$1" ;; esac; }
cmd=$1; shift
case "$cmd" in
  exec)
    while [[ "$1" == -* ]]; do [[ "$1" == -e ]] && shift; shift; done
    c=$(name_of "$1"); shift
    case "$c" in
      jk) if [ "$1" = git ] && [[ "$*" == *merge-base* ]]; then [ ! -f "$S/not_on_develop" ]; exit $?
          elif [ "$1" = git ] && [[ "$*" == *" show "* ]]; then p=${!#}; cat "$STUB_REPO/${p#*:}"
          elif [ "$1" = git ] && [[ "$*" == *"infra/nginx/www/share"* ]]; then tar -c -C "$STUB_REPO" infra/nginx/www/share
          elif [ "$1" = git ]; then tar -c -C "$STUB_REPO" backend/src/main/resources/db/migration
          elif [[ "$*" == *builds* ]]; then n=${!#}
            c=$(( $(cat "$S/builds_calls" 2>/dev/null || echo 0) + 1 )); echo "$c" > "$S/builds_calls"
            [ -f "$S/builds_next" ] && [ "$c" -ge 3 ] && mv "$S/builds_next" "$S/builds"
            head -n "$n" "$S/builds"; fi ;;
      pg) [ -f "$S/pg_fail" ] && { echo "psql: connection refused" >&2; exit 2; }
          sql=${!#}
          case "$sql" in
            # rehearsal backup (S15P31F104-98 -RehearsalFresh): every pg_dump call is recorded
            *pg_dump*) case "$sql" in *--exclude-table-data=public.identity_verification_request*) ;; *) echo 'identity data exclusion missing' >&2; exit 1 ;; esac
                       echo pg_dump >> "$S/calls"; printf 'PGDMP fake custom dump\n' ;;
            --list) cat > /dev/null; printf ';\n; Archive created at fake\n1; 2615 2200 SCHEMA - public\n2; 1259 16385 TABLE public a\n' ;;
            *pg_database_size*) echo 1000 ;;
            *"WHERE version IS NOT NULL"*) cat "$S/history" ;;
            *"max(version"*) cat "$S/top" ;;
            *"NOT success"*) echo 0 ;;
            *"SHOW "*) cat "$S/pg_show" 2>/dev/null || echo none ;;
            # retentioncheck table guard (S15P31F104-221): t unless a test says the table is absent (f)
            *to_regclass*) cat "$S/pg_regclass" 2>/dev/null || echo t ;;
            # retentioncheck / envcheck counts: one integer unless a test puts other content in pg_count
            *member_withdrawal*|*notification*|*study_application*|*file_meta*|*"FROM member "*|*residence_evidence*) cat "$S/pg_count" 2>/dev/null || echo 0 ;;
            # location usage ledger (S15P31F104-127): same count file
            *location_usage_ledger*|*location_ledger_view_audit*|*field_visit_start_request*) cat "$S/pg_count" 2>/dev/null || echo 0 ;;
          esac ;;
      kafka) case "$*" in
               *--list*) cat "$S/kafka_topics" 2>/dev/null || printf 'field-visit.stt.request.v1
field-visit.stt.result.v1
field-visit.stt.request.dlq.v1
__consumer_offsets
' ;;
               *--describe*) [ -f "$S/kafka_fail" ] && { echo "org.apache.kafka.common.errors.TimeoutException" >&2; exit 1; }
                             echo '  retention.ms=604800000 sensitive=false synonyms={DEFAULT_CONFIG:log.retention.hours=168}' ;;
             esac ;;
      app) [ "$(cat "$S/app.internal")" = up ] && echo '{"status":"UP"}' ;;
      ai) [ "$(cat "$S/ai.internal")" = up ] ;;
      # rehearsal's temporary PostgreSQL: one table a with 0 rows; top version 2 once Flyway ran
      f104-rehearsal-*) sql=${!#}
          case "$sql" in
            *string_agg*) echo "SELECT 'public.a', count(*) FROM public.a" ;;
            *"FROM public.a"*) printf 'public.a\t0\n' ;;
            *"max(version"*) if [ -f "$S/tmp_migrated" ]; then echo 2; else echo 1; fi ;;
            *"NOT success"*) echo 0 ;;
          esac ;;
    esac ;;
  run) echo "run $*" >> "$S/calls"; case "$*" in *" migrate"*) touch "$S/tmp_migrated" ;; esac ;;
  info) echo json-file ;;
  version) [ -f "$S/docker_down" ] && { echo "permission denied while trying to connect to the docker API" >&2; exit 1; }; echo 27.0 ;;
  inspect)
    fmt=$2; c=$(name_of "$3")
    case "$fmt" in
      *'{{.Image}}'*) cat "$S/$c.image" ;;
      *Health*) cat "$S/$c.health" ;;
      *State.Status*) echo running ;;
      *config_files*) cat "$S/$c.files" 2>/dev/null || echo "/apps/infra/docker-compose.prod.yml,/cfg/firebase.override.yml,/cfg/oauth.override.yml,/cfg/stt-paused.override.yml" ;;
      *Config.Env*) cat "$S/$c.env" ;;
      *Config.Image*) echo ssabangpalbang-backend:f104-x ;;
      *LogConfig*) cat "$S/$c.logconfig" 2>/dev/null || echo 'json-file {"max-file":"5","max-size":"10m"}' ;;
      *Config.Cmd*) cat "$S/$c.cmd" 2>/dev/null || echo '["redis-server","--appendonly","yes","--requirepass","hidden"]' ;;
    esac ;;
  image)
    fmt=$3; ref=$4
    case "$fmt" in
      *org.opencontainers.image.revision*) cat "$S/labels/${ref//:/_}" 2>/dev/null ;;
      '{{.Id}}') cat "$S/tagid_$(echo "$ref" | tr ':/' '__')" 2>/dev/null ;;
    esac ;;
  tag) echo "$1" > "$S/tags/$(echo "$2" | tr ':/' '__')" ;;
  # docker logs: the container's lines from <name>.logs; logs_fail_<name> makes the call fail
  logs) c=$(name_of "${!#}"); [ -f "$S/logs_fail_$c" ] && { echo "Error response from daemon: fake" >&2; exit 1; }
        cat "$S/$c.logs" 2>/dev/null ;;
  ps|images|stats) ;;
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
  printf '#!/usr/bin/env bash\necho "systemd-run $*" >> "$STUB_STATE/calls"; bash "$STUB_STATE/on_start"\n' > "$T/bin/systemd-run"
  printf '#!/usr/bin/env bash\n[ "$1" = -n ] && shift\n[ -f "$STUB_STATE/sudo_needs_password" ] && { echo "sudo: a password is required" >&2; exit 1; }\n# sudo_deny: a sudoers policy that refuses commands mentioning the given text\n[ -f "$STUB_STATE/sudo_deny" ] && case "$*" in *"$(cat "$STUB_STATE/sudo_deny")"*) echo "sudo: a password is required" >&2; exit 1 ;; esac\nexec "$@"\n' > "$T/bin/sudo"
  # a query for the retry units alone (step deploy --retry-failed) reads its own file
  printf '#!/usr/bin/env bash\ncase "$1 $2" in "-u f104-auto-deploy-retry-"*) cat "$STUB_STATE/journal_retry" ;; *) cat "$STUB_STATE/journal" ;; esac 2>/dev/null; exit 0\n' > "$T/bin/journalctl"
  # /account/delete (no -w) renders the contact line when the app container has the e-mail
  cat > "$T/bin/curl" <<'EOF'
#!/usr/bin/env bash
S=$STUB_STATE
case "$*" in
  *-w*http://ssabangpalbang.kr*) echo 301 ;;
  *-w*ssabangpalbang.kr*) cat "$S/new_domain_code" 2>/dev/null || cat "$S/public_code" ;;
  *-w*) cat "$S/public_code" ;;
  *account/delete*) ce=$(sed -n 's/^SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL=//p' "$S/app.env")
                    [ -n "$ce" ] && printf '<p class="contact">contact <a href="mailto:%s">%s</a></p>\n' "$ce" "$ce" ;;
  *) cat "$S/public_code" ;;
esac
exit 0
EOF
  cat > "$T/bin/stat" <<'EOF'
#!/usr/bin/env bash
if [ "$1" = -c ]; then fmt=${2//%U/root}; fmt=${fmt//%G/root}; shift 2; exec /usr/bin/stat -c "$fmt" "$@"; fi
exec /usr/bin/stat "$@"
EOF
  cat > "$T/bin/install" <<'EOF'
#!/usr/bin/env bash
# owner, group and mode are not testable on Windows: -d makes directories, otherwise copy
dir=no; mode=; args=(); while [ $# -gt 0 ]; do case "$1" in -o|-g) shift 2 ;; -m) mode=$2; shift 2 ;; -d) dir=yes; shift ;; *) args+=("$1"); shift ;; esac; done
if [ "$dir" = yes ]; then mkdir -p "${args[@]}"; else cp "${args[0]}" "${args[1]}" && { [ -z "$mode" ] || chmod "$mode" "${args[1]}"; }; fi
EOF
  printf '#!/usr/bin/env bash
echo "nginx $*" >> "$STUB_STATE/calls"
[ -f "$STUB_STATE/nginx_bad" ] && [ "$1" = -t ] && { echo "nginx: [emerg] bad" >&2; exit 1; }
[ "$1" = -t ] && echo "nginx: configuration file /etc/nginx/nginx.conf test is successful" >&2
# nginx -T: the configuration in nginx_T (retentioncheck access log format); nginx_T_fail = unreadable
if [ "$1" = -T ]; then [ -f "$STUB_STATE/nginx_T_fail" ] && { echo "nginx: [emerg] open() failed" >&2; exit 1; }; cat "$STUB_STATE/nginx_T" 2>/dev/null; fi
exit 0
' > "$T/bin/nginx"
  printf '#!/usr/bin/env bash
echo "certbot $*" >> "$STUB_STATE/calls"
case "$*" in *--dry-run*certonly*|*certonly*--dry-run*) [ -f "$STUB_STATE/cert_dry_fail" ] && { echo "Challenge failed" ; exit 1; } ;; esac
[ "$1" = --version ] && echo "certbot 2.9.0"
exit 0
' > "$T/bin/certbot"
  printf '#!/usr/bin/env bash
echo "52.78.152.24    STREAM $2"
' > "$T/bin/getent"
  # flock: busy when lock_busy exists, otherwise runs the command after the lock file argument
  cat > "$T/bin/flock" <<'EOF'
#!/usr/bin/env bash
[ -f "$STUB_STATE/lock_busy" ] && exit 1
while [ $# -gt 0 ]; do case "$1" in -w) shift 2 ;; -o|-n) shift ;; *) break ;; esac; done
shift
echo flock >> "$STUB_STATE/calls"
exec "$@"
EOF
  printf '#!/usr/bin/env bash\nexit 1\n' > "$T/bin/pgrep"
  printf '#!/usr/bin/env bash\nexec %q "$@"\n' "$(command -v "$PYTHON")" > "$T/bin/python3"
  cat > "$T/bin/f104-compose" <<'EOF'
#!/usr/bin/env bash
S=$STUB_STATE
if [ "$1" = config ]; then
  [ "${2:-}" = --quiet ] && exit 0
  ai=${AI_IMAGE:-ssabangpalbang-ai:prod}; [ -f "$S/pins_fixed_ai" ] && ai=ssabangpalbang-ai:prod
  # app environment: rendered from the files the app was created from (app.files), like Compose
  appenv='{"SPRING_PROFILES_ACTIVE":"prod"}'
  [ -f "$S/app.files" ] && appenv=$(python3 "$STUB_RENDER" "$F104_ENV_FILE" $(tr ',' ' ' < "$S/app.files"))
  printf '{"services":{"app":{"image":"%s","environment":%s},"ai":{"image":"%s","environment":{"AI_PORT":"8000","GMS_KEY":"%s"}}}}\n' \
    "${BACKEND_IMAGE:-ssabangpalbang-backend:prod}" "$appenv" "$ai" "$(cat "$S/compose_gms_key" 2>/dev/null || echo hidden)"
  exit 0
fi
# __sync (fixtures) and up app: the app container takes the rendered environment
sync_app_env() {
  python3 "$STUB_RENDER" "$F104_ENV_FILE" $(tr ',' ' ' < "$S/app.files") | python3 -c '
import json, sys
r = json.load(sys.stdin)
old = [l.rstrip("\n") for l in open(sys.argv[1]) if "=" in l]
keep = [l for l in old if l.split("=", 1)[0] not in r]
open(sys.argv[1], "w").write("".join(x + "\n" for x in keep + [k + "=" + v for k, v in r.items()]))' "$S/app.env"
}
if [ "$1" = __sync ]; then sync_app_env; exit 0; fi
echo "BACKEND_IMAGE=${BACKEND_IMAGE:-} AI_IMAGE=${AI_IMAGE:-} $*" >> "$S/compose_calls"
svc=${!#}; tag=${BACKEND_IMAGE:-$AI_IMAGE}; [ "$svc" = ai ] && tag=$AI_IMAGE
id=$(cat "$S/tags/$(echo "$tag" | tr ':/' '__')")
echo "$id" > "$S/$svc.image"; echo healthy > "$S/$svc.health"; echo up > "$S/$svc.internal"
if [ "$svc" = app ] && [ -f "$S/app.files" ]; then
  sync_app_env
  if [ -f "$S/unhealthy_once" ]; then rm -f "$S/unhealthy_once"; echo unhealthy > "$S/app.health"; fi
fi
exit 0
EOF
  chmod +x "$T/bin/"*
}

# Git Bash (MSYS) cannot add group/other bits under umask 077. Linux must test the
# actual production contract (root 644), not the Windows-only fixture adaptation.
REVIEW_FIXTURE_MODE=644
case "$(uname -s)" in MINGW*|MSYS*) REVIEW_FIXTURE_MODE=600 ;; esac
run_step() {
  (
    export PATH="$T/bin:$PATH" STUB_STATE=$S STUB_REPO=$T/repo STUB_RENDER=$HERE/compose_render.py F104_OPS_TMP=$T/tmp F104_OPS_STATE=$T/ops \
      F104_COMPOSE=$T/bin/f104-compose F104_VERIFY_WAIT_SECONDS=0 F104_TARGET_SHA='' F104_TIMER_FORCE='' \
      F104_CI_WAIT_MINUTES=${CI_WAIT_MINUTES:-0} F104_CI_POLL_SECONDS=0 F104_WATCH_MINUTES=1 F104_WATCH_POLL_SECONDS=0 \
      F104_CONTROLLER=$T/controller F104_DEPLOY_APP=$T/deploy-app F104_PINS_FILE=$T/pins.yml F104_CD_STATUS=$T/status \
      F104_ENV_FILE=$T/env.prod F104_COMPOSE_FILE=$T/compose.yml F104_RELEASE_LOCK=$T/lock F104_LOCK_SECONDS=60 \
      F104_LOCK_WAIT_SECONDS=2 F104_HEALTH_TRIES=2 F104_REVIEWED_MIGRATIONS=$T/reviewed-migrations \
      F104_REVIEW_FILE_MODE=$REVIEW_FIXTURE_MODE \
      F104_DOMAIN_SCRIPT=$T/domain-script.sh F104_DOMAIN_SCRIPT_SHA256="${F104_DOMAIN_SCRIPT_SHA256:-$(sha256sum "$T/domain-script.sh" 2>/dev/null | cut -d' ' -f1)}" \
      F104_PIN_DIR=$T/pin F104_NGINX_SITE=$T/site.conf F104_DOMAIN_BACKUP_DIR=$T/bk F104_APP_LINK_ROOT=$T/assets \
      F104_NGINX_DIR=$T/repo F104_LETSENCRYPT_DIR=$T/repo \
      F104_REVIEWED_CONTROLLER_SHA256="$(cat "$S/reviewed" 2>/dev/null)"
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

# 28. AI recreated through f104-compose now lists the image-pins override: not a config change
new_env; add_marker; deploys_new_images
echo "echo '/apps/infra/docker-compose.prod.yml,/cfg/firebase.override.yml,/cfg/oauth.override.yml,/cfg/stt-paused.override.yml,$T/pins.yml' > \"$S/ai.files\"" >> "$S/on_start"
run_step deploy
check "deploy: image-pins override in the AI compose files is not drift (2026-10-27 COMPOSE_OVERRIDES)" '^F104_OPS_RESULT=PASS$' '^PINS_FILE=IMAGES_ONLY$' '!CONFIG_DRIFT'

# 29. a real compose change next to the pins file is still drift
new_env; add_marker; deploys_new_images
echo "echo '/apps/infra/docker-compose.prod.yml,/cfg/firebase.override.yml,/cfg/other.yml,$T/pins.yml' > \"$S/ai.files\"" >> "$S/on_start"
run_step deploy
check "deploy: another override file is still reported as drift" 'VERIFY_FAIL=CONFIG_DRIFT +COMPOSE_OVERRIDES' '!^F104_OPS_RESULT=PASS$'

# 30. the AI GMS_KEY value changes during the release: protected env drift, value never printed
new_env; add_marker; deploys_new_images; echo "sed -i 's/GMS_KEY=hidden/GMS_KEY=rotated/' \"$S/ai.env\"" >> "$S/on_start"; run_step deploy
check "deploy: AI secret change after the release is drift" 'VERIFY_FAIL=CONFIG_DRIFT +AI_PROTECTED_ENV' '!hidden' '!rotated'

# 31. patch release 3 not on the host: nothing runs
new_env; add_marker; deploys_new_images; printf '#!/usr/bin/env bash\necho old\n' > "$T/deploy-app"; run_step deploy
check "deploy: refuses without the installed image-id fix" 'F104_OPS_FAIL_REASON=RELEASE_FIX_NOT_INSTALLED' '!CONTROLLER_EXIT'

# 32. image-pins override with more than images
new_env; add_marker; deploys_new_images; printf '    environment:\n      X: y\n' >> "$T/pins.yml"; run_step deploy
check "deploy: pins override with other settings is refused" 'F104_OPS_FAIL_REASON=PINS_FILE_NOT_IMAGES_ONLY' 'PINS_FILE=HAS_NON_IMAGE_SETTINGS' '!CONTROLLER_EXIT'

# 33. Compose would keep a fixed AI image whatever AI_IMAGE says
new_env; add_marker; deploys_new_images; touch "$S/pins_fixed_ai"; run_step deploy
check "deploy: Compose ignoring AI_IMAGE stops before the controller" 'F104_OPS_FAIL_REASON=COMPOSE_IGNORES_IMAGE_OVERRIDE' 'COMPOSE_RESOLVES=app=ssabangpalbang-backend:f104-111111111111 ai=ssabangpalbang-ai:prod' '!CONTROLLER_EXIT'

# 34. failed sha without a diagnosed cause is not retried
new_env; add_marker; deploys_new_images; touch "$T/status/$SHA.auto.release.failed"; run_step deploy
check "deploy: failed sha needs a diagnosed cause" 'F104_OPS_FAIL_REASON=RELEASE_FAILED_BEFORE_CAUSE_NOT_ADDRESSED' '!CONTROLLER_EXIT'

# 35. failed sha whose cause the installed patch fixes: --retry-failed in a transient unit
new_env; add_marker; deploys_new_images; touch "$T/status/$SHA.auto.release.failed"
mkdir -p "$T/ops/diagnosis"; printf 'sha=%s\nCAUSE=APP_IMAGE_REBUILT_BY_DEPLOY_APP\n' "$SHA" > "$T/ops/diagnosis/$SHA.cause"; run_step deploy
check "deploy: diagnosed failed sha is retried with --retry-failed" '^FAILED_MARKER=' 'CONTROLLER_UNIT=f104-auto-deploy-retry-.* --retry-failed' '^F104_OPS_RESULT=PASS$'

# 36. controller failure: the failed condition, deploy-app verdict and kept container errors are printed
new_env; add_marker; printf 'exit 1\n' > "$S/on_start"
printf 'CI_SUCCESS_SHA=%s\nHEALTH_CHECK_FAILED=ssabangpalbang-prod-app-1 REASON=CONTAINER_EXITED EXIT_CODE=1\nSTOP=APP_AUTO_RELEASE_FAILED\n' "$SHA" > "$S/journal"
printf 'APP_HEALTH_FAILED_STATE config_image=x health=unhealthy status=exited exit=1\n' > "$T/status/$SHA.auto-app.log"
printf 'Caused by: org.flywaydb.core.api.exception.FlywayValidateException: Validate failed\n' > "$T/status/$SHA.app-failed-container.log"
run_step deploy
check "deploy: controller failure shows the failed condition" 'CONTROLLER_EVIDENCE HEALTH_CHECK_FAILED=.*REASON=CONTAINER_EXITED' \
  'DEPLOY_APP APP_HEALTH_FAILED_STATE' 'CONTAINER_ERROR app-failed-container .*FlywayValidateException' 'F104_OPS_FAIL_REASON=DEPLOY_NOT_APPLIED'

diag_evidence() {  # $1 controller build id hex, $2 deploy-app build id hex, $3 deploy-app verdict
  touch "$T/status/$SHA.auto.release.failed"
  printf '#12 exporting manifest list sha256:%s done\n' "$1" > "$T/status/$SHA.auto-backend-build.log"
  printf '#9 exporting manifest list sha256:%s done\n#9 naming to docker.io/library/ssabangpalbang-backend:f104-%s done\n%s\n' "$2" "${SHA:0:12}" "$3" > "$T/status/$SHA.auto-app.log"
  printf 'CI_SUCCESS_SHA=%s\nBACKEND_IMAGE_BUILD=PASS\nSTOP=APP_AUTO_RELEASE_IMAGE_OR_HEALTH_FAILED\nSTOP=APP_AUTO_RELEASE_FAILED\n' "$SHA" > "$S/journal"
}
A64=$(printf 'a%.0s' $(seq 64)); B64=$(printf 'b%.0s' $(seq 64))

# 37. the 2026-10-27 evidence: deploy-app healthy, its build id differs from the controller's
new_env; diag_evidence "$A64" "$B64" APP_DEPLOY_AND_HEALTH=PASS; run_step diagnose
check "diagnose: proves the image rebuilt by f104-deploy-app" 'CAUSE=APP_IMAGE_REBUILT_BY_DEPLOY_APP' \
  'PROOF=controller recorded aaaaaaaaaaaa, f104-deploy-app rebuilt the tag as bbbbbbbbbbbb' 'backend builds in that log: 1' '^F104_OPS_RESULT=PASS$'

# 38. same symptom, same ids: not proven, so no release
new_env; diag_evidence "$A64" "$A64" APP_DEPLOY_AND_HEALTH=PASS; run_step diagnose
check "diagnose: unproven cause stops the release" 'CAUSE=UNPROVEN_APP_HEALTHY_BUT_CONTROLLER_CHECK_FAILED' 'F104_OPS_FAIL_REASON=APP_FAILURE_CAUSE_NOT_ADDRESSED'

# 39. the new app really did not become healthy: reported with its exception classes
new_env; diag_evidence "$A64" "$B64" 'APP_HEALTH_FAILED_STATE config_image=x health=unhealthy'
printf 'java.lang.OutOfMemoryError: Java heap space\n' > "$T/status/$SHA.app-failed-container.log"; run_step diagnose
check "diagnose: unhealthy new app is a different, unfixed cause" 'CAUSE=APP_NOT_HEALTHY_IN_DEPLOY_APP' 'CONTAINER_ERROR .*OutOfMemoryError' 'F104_OPS_FAIL_REASON=APP_FAILURE_CAUSE_NOT_ADDRESSED'

# 40. an older marker from a selection stop (fixed earlier) does not block
new_env; touch "$T/status/$SHA.auto.release.failed"; printf 'CI_SUCCESS_SHA=%s\nSTOP=CI_REVISION_MOVED_DURING_BOOTSTRAP\n' "$SHA" > "$S/journal"; run_step diagnose
check "diagnose: non-app failure marker is reported, not blocking" 'CAUSE=NOT_AN_APP_RELEASE_FAILURE' '^F104_OPS_RESULT=PASS$'

# 41. Compose would not start the AI image the controller passes
new_env; touch "$S/pins_fixed_ai"; run_step diagnose
check "diagnose: Compose image resolution is a release-path condition" 'F104_OPS_FAIL_REASON=RELEASE_PATH_CONDITION_FAILED' 'COMPOSE_IGNORES_IMAGE_OVERRIDE'

# watch: baseline = last ops-verified deploy (golive put $OLD into production)
snap_env() {  # protected keys of a stub env file, values hashed like protected_env
  grep -E '^(SSABANGPALBANG_MEMBER_PURGE_ENABLED|MEDIA_GATEWAY_ENABLED|SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL|SPRING_PROFILES_ACTIVE|GMS_KEY)=' "$1" \
    | sort | while IFS='=' read -r k v; do echo "$k=$(printf %s "$v" | sha256sum | cut -c1-12)"; done
}
watch_env() {  # golive baseline, then the timer released $SHA before watch started
  new_env; echo active > "$S/timer.state"
  B=20261027T042734Z; mkdir -p "$T/ops/deploy-$B" "$T/ops/deployments"
  snap_env "$S/app.env" > "$T/ops/deploy-$B/env-app-before"; snap_env "$S/ai.env" > "$T/ops/deploy-$B/env-ai-before"
  touch -d '2 minutes ago' "$T/ops/deploy-$B"
  printf 'sha=%s\nat=%s\n' "$OLD" "$B" > "$T/ops/deployments/$B.env"
  printf '2026-10-27T14:41:02+00:00 host f104-auto-deploy[1]: CI_SUCCESS_SHA=%s\n2026-10-27T14:43:40+00:00 host f104-auto-deploy[1]: APP_LIVE_AUTO_DEPLOY=PASS\n2026-10-27T14:44:10+00:00 host f104-auto-deploy[1]: AUTO_LIVE_RELEASE=PASS SHA=%s\n' "$SHA" "$SHA" > "$S/journal"
}

# 42. production moved to the new success before watch started: still proven, no manual deploy
watch_env; set_container app sha256:x "$SHA" healthy up; set_container ai sha256:y "$SHA" healthy up; echo 1 > "$S/top"; run_step watch
check "watch: automatic release proven against the golive baseline" "^AUTO_DEPLOYED_SHA=$SHA$" 'MANUAL_OPS_DEPLOYS_SINCE_BASELINE=0' \
  'PROTECTED_SETTINGS=UNCHANGED since 20261027T042734Z' 'CD_EVIDENCE .*APP_LIVE_AUTO_DEPLOY=PASS' 'FLYWAY=top=1 failed_rows=0' '^F104_OPS_RESULT=PASS$' '!hidden'

# 43. an ops deploy ran after the baseline: not evidence of automatic CD
watch_env; set_container app sha256:x "$SHA" healthy up; set_container ai sha256:y "$SHA" healthy up
# Separate timestamps explicitly: fast filesystems may otherwise give both the
# baseline manifest and the new deployment directory the same timestamp.
touch -d '1 minute ago' "$T/ops/deployments/$B.env"
mkdir -p "$T/ops/deploy-20261027T050000Z"; run_step watch
check "watch: a later ops deploy is not automatic CD" 'F104_OPS_FAIL_REASON=AUTO_DEPLOY_NOT_PROVEN' 'MANUAL_OPS_DEPLOYS_SINCE_BASELINE=1'

# 44. the timer's release of the new success failed and rolled back: reason shown at once
watch_env; touch "$T/status/$SHA.auto.release.failed"
printf 'CI_SUCCESS_SHA=%s\nHEALTH_CHECK_FAILED=ssabangpalbang-prod-app-1 REASON=CONTAINER_EXITED EXIT_CODE=1\nSTOP=APP_AUTO_RELEASE_FAILED\n' "$SHA" > "$S/journal"; run_step watch
check "watch: failed automatic release reports the failed condition" 'F104_OPS_FAIL_REASON=AUTO_DEPLOY_FAILED' 'CD_EVIDENCE HEALTH_CHECK_FAILED=.*REASON=CONTAINER_EXITED'

# 45. a protected secret changed since the golive snapshot
watch_env; set_container app sha256:x "$SHA" healthy up; set_container ai sha256:y "$SHA" healthy up
sed -i 's/GMS_KEY=hidden/GMS_KEY=rotated/' "$S/ai.env"; run_step watch
check "watch: secret change since the baseline fails" 'F104_OPS_FAIL_REASON=PROTECTED_SETTINGS_CHANGED' '!hidden' '!rotated'

# 46. envcheck is read-only and prints counts and comparisons, never the address itself
new_env; run_step envcheck
check "envcheck: reports key sources, container state, purge preview and CD state" 'COMPOSE_RENDERS SSABANGPALBANG_MEMBER_PURGE_ENABLED=ABSENT' \
  'CONTAINER SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL=ABSENT' '^PENDING_DUE_NOW=' '^TIMER=' '^F104_OPS_RESULT=PASS$' '!dainreason'

# envapply: host Compose without the contact key (predates develop 1d38924), app on the latest success
envapply_env() {  # $1 = layout: override (production 2026-10-27, default), base, envfile, none
  new_env; set_container app sha256:preapp "$SHA" healthy up; echo sha256:preapp > "$S/tags/ssabangpalbang-backend_f104-x"
  local url='      SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL: ${SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL:-x}\n'
  printf 'services:\n  app:\n    image: ${BACKEND_IMAGE:-x}\n    environment:\n      SPRING_PROFILES_ACTIVE: prod\n%s      TZ: Asia/Seoul\n  ai:\n    environment:\n      AI_PORT: "8000"\n' \
    "$([ "${1:-override}" = base ] && printf "$url")" > "$T/compose.yml"
  case "${1:-override}" in
    override) printf 'services:\n  app:\n    environment:\n%s\n' "$(printf "$url")" > "$T/oauth.override.yml" ;;
    envfile)  printf 'services:\n  app:\n    env_file: ${HOME}/.env.prod\n' > "$T/oauth.override.yml" ;;
    *)        printf 'services:\n  app:\n    environment:\n      OAUTH_X: ${OAUTH_X:-y}\n' > "$T/oauth.override.yml" ;;
  esac
  printf 'POSTGRES_PASSWORD=pw-secret\nSSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL=https://k15f104.p.ssafy.io\n' > "$T/env.prod"
  echo "$T/compose.yml,$T/oauth.override.yml,$T/pins.yml" > "$S/app.files"
  STUB_STATE=$S STUB_RENDER=$HERE/compose_render.py F104_ENV_FILE=$T/env.prod PATH="$T/bin:$PATH" "$T/bin/f104-compose" __sync
  for f in compose.yml oauth.override.yml env.prod; do cp "$T/$f" "$T/$f.orig"; done
}
files_unchanged() { cmp -s "$T/compose.yml" "$T/compose.yml.orig" && cmp -s "$T/oauth.override.yml" "$T/oauth.override.yml.orig" && cmp -s "$T/env.prod" "$T/env.prod.orig"; }

# 47. contact e-mail applied: Compose line added once, env key appended, app recreated with the same image
envapply_env; run_step envapply
grep -c 'SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL' "$T/oauth.override.yml" | grep -qx 1 && cmp -s "$T/compose.yml" "$T/compose.yml.orig" && echo ADDED_ONCE_IN_OVERRIDE >> "$T/out"
check "envapply: base URL only in an override (2026-10-27 COMPOSE_ANCHOR_MISSING) - contact added next to it" '^RELEASE_LOCK=HELD$' \
  'ENV_FILE SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL=APPENDED' 'ADDED_NEXT_TO_BASE_URL_IN .*oauth.override.yml' 'ADDED_ONCE_IN_OVERRIDE' 'KEY_SOURCE .*oauth.override.yml' \
  'RENDERED=app SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL=expected' 'ACCOUNT_DELETE_PAGE=contact line with mailto shown' 'purge flag untouched' '^F104_OPS_RESULT=PASS$' '!pw-secret' '!dainreason'

# 48. a release is due but not running (2026-10-27: frequent develop merges): not a conflict; the
#     change holds the CD lock and the release follows afterwards with the same edited files
envapply_env; set_container app sha256:preapp "$OLD" healthy up; run_step envapply
check "envapply: a pending (not running) release does not block" 'RELEASE_STATE=.*pending' '^RELEASE_LOCK=HELD$' '^F104_OPS_RESULT=PASS$'

# 49. the CD release lock stays busy: nothing is touched
envapply_env; touch "$S/lock_busy"; run_step envapply
files_unchanged && echo FILES_UNCHANGED >> "$T/out"
check "envapply: refuses while a release holds the lock" 'F104_OPS_FAIL_REASON=RELEASE_LOCK_BUSY' 'FILES_UNCHANGED'

# 50. the recreated app is unhealthy: both files restored, app recreated again with the same image
envapply_env; touch "$S/unhealthy_once"; run_step envapply
files_unchanged && echo FILES_RESTORED >> "$T/out"
check "envapply: failed verification restores the files and the app" 'VERIFY_FAIL=' '^ROLLBACK=PASS$' 'FILES_RESTORED' 'F104_OPS_FAIL_REASON=ENVAPPLY_VERIFY_FAILED'

# 51. already applied: no second change
envapply_env; printf '      SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL: ${SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL:-x}\n' >> "$T/oauth.override.yml"
echo 'SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL=dainreason0617@gmail.com' >> "$T/env.prod"
STUB_STATE=$S STUB_RENDER=$HERE/compose_render.py F104_ENV_FILE=$T/env.prod PATH="$T/bin:$PATH" "$T/bin/f104-compose" __sync; run_step envapply
check "envapply: already applied is a no-op" '^ACCOUNT_DELETION_SETTINGS=ALREADY_APPLIED$' '^F104_OPS_RESULT=PASS$' '!RELEASE_LOCK=HELD'

# 52. new public base URL before patch release 4: every later release would fail, so refuse
envapply_env; F104_PUBLIC_BASE_URL=https://ssabangpalbang.kr F104_OAUTH_CALLBACKS_CONFIRMED=yes run_step envapply
check "envapply: base URL needs patch release 4" 'F104_OPS_FAIL_REASON=RELEASE_FIX_4_NOT_INSTALLED' '!RELEASE_LOCK=HELD'

# 53. the new domain does not answer over HTTPS yet
envapply_env; echo 'not in ("https://k15f104.p.ssafy.io", "https://ssabangpalbang.kr")' >> "$T/deploy-app"; echo 000 > "$S/new_domain_code"
F104_PUBLIC_BASE_URL=https://ssabangpalbang.kr F104_OAUTH_CALLBACKS_CONFIRMED=yes run_step envapply
check "envapply: base URL needs the new domain serving" 'F104_OPS_FAIL_REASON=NEW_DOMAIN_NOT_SERVING' '!RELEASE_LOCK=HELD'

# 54. callbacks not confirmed in the Kakao/Naver consoles
envapply_env; echo 'not in ("https://k15f104.p.ssafy.io", "https://ssabangpalbang.kr")' >> "$T/deploy-app"
F104_PUBLIC_BASE_URL=https://ssabangpalbang.kr run_step envapply
check "envapply: base URL needs confirmed OAuth callbacks" 'F104_OPS_FAIL_REASON=OAUTH_CALLBACKS_NOT_CONFIRMED' '!RELEASE_LOCK=HELD'

# 55. both settings applied together; the base URL line is replaced, nothing else changes
envapply_env; echo 'not in ("https://k15f104.p.ssafy.io", "https://ssabangpalbang.kr")' >> "$T/deploy-app"
F104_PUBLIC_BASE_URL=https://ssabangpalbang.kr F104_OAUTH_CALLBACKS_CONFIRMED=yes run_step envapply
grep -q '^SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL=https://ssabangpalbang.kr$' "$T/env.prod" && grep -q '^POSTGRES_PASSWORD=pw-secret$' "$T/env.prod" && echo ENV_FILE_OK >> "$T/out"
check "envapply: contact e-mail and new base URL applied together" 'ENV_FILE SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL=REPLACED' \
  'ACCOUNT_DELETE_PAGE=contact line with mailto shown on .* and https://ssabangpalbang.kr' 'ENV_FILE_OK' '^F104_OPS_RESULT=PASS$' '!pw-secret'

# migreview: V76-like file in the newest successful build
migreview_env() {
  new_env; printf 'CREATE TABLE t (id BIGINT);\n' > "$M/V76__add_bm_ad_photos.sql"
  MIG_SHA=$(sha256sum "$M/V76__add_bm_ad_photos.sql" | cut -d' ' -f1)
}

# 56. the reviewed bytes are recorded once, root-owned 644
migreview_env; F104_MIGRATION_NAME=V76__add_bm_ad_photos.sql F104_MIGRATION_SHA256=$MIG_SHA run_step migreview
grep -q "^$MIG_SHA  V76__add_bm_ad_photos.sql  reviewed=" "$T/reviewed-migrations" && echo RECORD_OK >> "$T/out"
check "migreview: records the reviewed sha256" 'REVIEW_RECORD=ADDED' 'RECORD_OK' 'CONTROLLER_HONORS_REVIEW=not yet' '^F104_OPS_RESULT=PASS$'

# 57. the file in the build differs from the reviewed bytes: nothing recorded
migreview_env; F104_MIGRATION_NAME=V76__add_bm_ad_photos.sql F104_MIGRATION_SHA256=$(printf 'a%.0s' $(seq 64)) run_step migreview
[ ! -e "$T/reviewed-migrations" ] && echo NOT_RECORDED >> "$T/out"
check "migreview: a changed file is not recorded" 'F104_OPS_FAIL_REASON=MIGRATION_CHANGED_SINCE_REVIEW' 'NOT_RECORDED'

# domainapply: certbot-managed site file, the reviewed patch_conf, share files in the CI commit
domain_env() {
  new_env; set_container app sha256:preapp "$SHA" healthy up
  cp "$HERE/domain_patch_conf.sh" "$T/domain-script.sh"; cp "$HERE/domain_site.conf" "$T/site.conf"; cp "$T/site.conf" "$T/site.orig"
  mkdir -p "$T/repo/infra/nginx/www/share"; echo 'js' > "$T/repo/infra/nginx/www/share/report-open.js"; echo '{}' > "$T/repo/infra/nginx/www/share/report.webmanifest"
  echo 200 > "$S/new_domain_code"
}

# 58. plan: candidate valid, snippet in the 443 block, production site file unchanged
domain_env; run_step domainapply
cmp -s "$T/site.conf" "$T/site.orig" && echo SITE_UNCHANGED >> "$T/out"
check "domainapply plan: reviewed patch_conf validated without changing nginx" '^SNIPPET_PLACEMENT=IN_443_BLOCK count=1$' \
  'SERVER_NAMES=2 of 2' 'CANDIDATE_NGINX_TEST=.*successful' '^PLAN=' 'SITE_UNCHANGED' '^F104_OPS_RESULT=PASS$' '!RELEASE_LOCK'

# 59. the script changed after review: refused before anything
domain_env; echo '# edited' >> "$T/domain-script.sh"; F104_DOMAIN_SCRIPT_SHA256=$(printf 'b%.0s' $(seq 64)) run_step domainapply
check "domainapply: refuses a script that changed since review" 'F104_OPS_FAIL_REASON=SCRIPT_CHANGED_SINCE_REVIEW'

# 60. apply: certbot dry run fails -> original site file back, no real certificate requested
domain_env; touch "$S/cert_dry_fail"; F104_DOMAIN_MODE=apply run_step domainapply
cmp -s "$T/site.conf" "$T/site.orig" && echo SITE_RESTORED >> "$T/out"
grep -q -- '--nginx --non-interactive --redirect' "$S/calls" || echo NO_REAL_CERT >> "$T/out"
check "domainapply apply: failed dry run restores nginx" 'F104_OPS_FAIL_REASON=CERT_DRY_RUN_FAILED' '^ROLLBACK=PASS' 'SITE_RESTORED' 'NO_REAL_CERT'

# 61. apply: everything answers, share files root-owned, app links reported as not complete
domain_env; F104_DOMAIN_MODE=apply run_step domainapply
[ -s "$T/assets/current/share/report-open.js" ] && echo SHARE_OK >> "$T/out"
check "domainapply apply: new domain served, old domain and /ws unchanged" 'CERTBOT_DRY_RUN=PASS' 'SHARE_OK' \
  'APP_LINKS=NOT_COMPLETE' 'RENEWAL_DRY_RUN=PASS' '^F104_OPS_RESULT=PASS$'

# 62. second run after a successful one: no second line anywhere, nothing recreated
envapply_env; run_step envapply; cp "$T/out" "$T/out.first"; run_step envapply
[ "$(cat "$T/compose.yml" "$T/oauth.override.yml" | grep -c SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL)" = 1 ] && echo ONE_LINE_TOTAL >> "$T/out"
check "envapply: repeating after success changes nothing" '^ACCOUNT_DELETION_SETTINGS=ALREADY_APPLIED$' 'ONE_LINE_TOTAL' '!RELEASE_LOCK=HELD'

# 63. Compose already passes the env file to the app (env_file): only .env.prod changes
envapply_env envfile; run_step envapply
cmp -s "$T/compose.yml" "$T/compose.yml.orig" && cmp -s "$T/oauth.override.yml" "$T/oauth.override.yml.orig" && echo COMPOSE_UNTOUCHED >> "$T/out"
check "envapply: env_file layout needs no Compose edit" 'COMPOSE_EDIT=NOT_NEEDED' 'COMPOSE_UNTOUCHED' '^F104_OPS_RESULT=PASS$'

# 64. no account-deletion line in any file: contact added at the end of the base app environment
envapply_env none; run_step envapply
grep -B1 -A1 'SSABANGPALBANG_ACCOUNT_DELETION_CONTACT_EMAIL' "$T/compose.yml" | grep -q 'TZ: Asia/Seoul' && echo IN_APP_ENVIRONMENT >> "$T/out"
check "envapply: no anchor anywhere - added to the base app environment block" 'ADDED_TO_APP_ENVIRONMENT_IN .*compose.yml' 'IN_APP_ENVIRONMENT' '^F104_OPS_RESULT=PASS$'

# 65. base URL literal in the override + new public URL: that line is replaced, nothing else
envapply_env; sed -i 's#\${SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL:-x}#https://k15f104.p.ssafy.io#' "$T/oauth.override.yml"
STUB_STATE=$S STUB_RENDER=$HERE/compose_render.py F104_ENV_FILE=$T/env.prod PATH="$T/bin:$PATH" "$T/bin/f104-compose" __sync
echo 'not in ("https://k15f104.p.ssafy.io", "https://ssabangpalbang.kr")' >> "$T/deploy-app"
F104_PUBLIC_BASE_URL=https://ssabangpalbang.kr F104_OAUTH_CALLBACKS_CONFIRMED=yes run_step envapply
grep -q 'SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL: https://ssabangpalbang.kr' "$T/oauth.override.yml" && echo LITERAL_NOW_NEW >> "$T/out"
check "envapply: literal base URL in an override is replaced on its own line" 'LITERAL_REPLACED_IN .*oauth.override.yml' 'LITERAL_NOW_NEW' '^F104_OPS_RESULT=PASS$'

# retentioncheck: host dumps (one past 30 days), f104-backup-retention cron and log, nginx logrotate, the CD config dir under $T
retention_env() {
  new_env
  mkdir -p "$T/cfg/cd/db-auto-bootstrap-20261019T000000Z" "$T/cfg/cd/ops-228/rehearsal-20261028T000000Z" "$T/nginxlog"
  touch -d '40 days ago' "$T/cfg/cd/db-auto-bootstrap-20261019T000000Z/pre-migration.dump"
  mkdir -p "$T/cfg/cd/db-rehearsal-20261020T000000Z"; touch -d '10 days ago' "$T/cfg/cd/db-rehearsal-20261020T000000Z/production.dump"
  touch -d '1 day ago' "$T/cfg/cd/ops-228/rehearsal-20261028T000000Z/prod-20261028T000000Z.dump"
  printf '#!/bin/sh\n' > "$T/cron-retention"
  printf '2026-10-29T06:25:01Z DELETE KEEP latest verified /x/cd/db-auto-bootstrap-1\n2026-10-29T06:25:02Z DELETE DONE retention_days=30 candidates=0 failed=0\n' > "$T/retention.log"
  printf '/var/log/nginx/*.log {\n  daily\n  rotate 14\n  compress\n}\n' > "$T/logrotate-nginx"
  touch -d '3 days ago' "$T/nginxlog/access.log.1.gz"; touch "$T/nginxlog/access.log"
  nginx_conf "log_format safe '\$remote_addr \"\$request_method \$uri\" \$status';" 'access_log /x.log safe;'
}
nginx_conf() {  # nginx -T output: the given directives inside http { }, after nginx's own header line
  { echo '# configuration file /etc/nginx/nginx.conf:'; echo 'http {'; printf '  %s\n' "$@"; echo '}'; } > "$S/nginx_T"
}
retention_run() { F104_CONFIG_DIR=$T/cfg F104_NGINX_LOGROTATE=$T/logrotate-nginx F104_NGINX_LOG_DIR=$T/nginxlog \
  F104_RETENTION_CRON=$T/cron-retention F104_RETENTION_LOG=$T/retention.log run_step retentioncheck; }

# 66. read-only report: flag, ledger and BE-016 target counts, dump ages, log/Kafka/Redis settings
retention_env; retention_run
check "retentioncheck: counts and settings only, every lookup answered" \
  '^COMPOSE_RENDERS SSABANGPALBANG_MEMBER_PURGE_ENABLED=ABSENT' '^CONTAINER SSABANGPALBANG_MEMBER_PURGE_ENABLED=false$' \
  '^WITHDRAWAL_COMPLETED=0$' '^WITHDRAWN_MEMBERS_WITHOUT_LEDGER=0$' '^ACTOR_NOTIFICATIONS_PENDING=0$' '^SENT_MESSAGES_COMPLETED_DELETE_CONTENTS=0$' \
  '^APPLICATION_INTROS_NO_LEDGER=0$' '^STT_AUDIO_EXPIRED_IN_STORAGE=0$' '^COMPLETED_REPURGE_DECISION=NOT_NEEDED' \
  '^DUMP=age_days=40 path=.*/pre-migration\.dump$' '^DUMP=age_days=10 path=.*/production\.dump$' '^DUMPS_TOTAL=3$' '^DUMPS_OLDER_THAN_30D=1 ' '^DUMP_NEWEST_AGE_DAYS=1$' \
  '^RETENTION_CRON=PRESENT ' '^RETENTION_LAST_RUN=2026-10-29T06:25:02Z DELETE DONE retention_days=30 candidates=0 failed=0$' '!db-auto-bootstrap-1' \
  '^LOG_CONFIG ssabangpalbang-prod-postgres-1=json-file ' '^NGINX_LOGROTATE_FREQUENCY=daily$' '^NGINX_LOGROTATE_ROTATE=14$' \
  '^NGINX_LOG_FILES=count=2 oldest_age_days=3$' '^PG_LOG_STATEMENT=none$' \
  '^KAFKA_TOPIC field-visit.stt.request.v1=retention.ms=604800000 \(days=7\)$' '^KAFKA_TOPIC field-visit.stt.result.dlt.v1=ABSENT' \
  '^REDIS_APPENDONLY=yes ' '^RESIDENCE_EVIDENCE_ENABLED=ABSENT' '^RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED=ABSENT' \
  '^RESIDENCE_EVIDENCE_STORED=0$' '^RESIDENCE_EVIDENCE_NOT_DESTROYED=0$' '^RESIDENCE_EVIDENCE_DESTROY_OVERDUE=0$' \
  '^EVIDENCE_VIEWS_LAST_31D=0$' '^EVIDENCE_VIEW_DENIALS_LAST_31D=0$' '^F104_OPS_RESULT=PASS$' '!hidden' \
  '^LOCATION_LEDGER_PURGE_ENABLED=ABSENT' '^LOCATION_LEDGER_RETENTION_DAYS=180 \(ABSENT' '^LOCATION_LEDGER_ROWS=0$' \
  '^LOCATION_LEDGER_PAST_RETENTION=0$' '^LOCATION_LEDGER_VIEW_DENIALS_LAST_31D=0$' '^START_FINGERPRINTS_PAST_30D=0$'

# 67. ledgers purged before BE-016 still have actor notifications / intros / sent messages: re-purge decision
retention_env; echo 3 > "$S/pg_count"; retention_run
check "retentioncheck: rows left by a purge before BE-016 ask for a re-purge decision" '^WITHDRAWAL_COMPLETED=3$'   'COMPLETED_REPURGE_DECISION=NEEDED \(COMPLETED=3, BE-016 targets still present=9' '^F104_OPS_RESULT=PASS$'

# 68. a query answering with row content (mask samples) and a logrotate mail address: nothing leaks, step fails
retention_env; cp "$HERE/mask_samples.txt" "$S/pg_count"; printf '  mail someone@example.org\n' >> "$T/logrotate-nginx"; retention_run
check "retentioncheck: non-count answers and logrotate contents are never printed" 'REQUIRED_FAIL=RETENTION_QUERY_NOT_A_COUNT' \
  '^NGINX_LOGROTATE_MAIL_DIRECTIVES=1$' 'F104_OPS_FAIL_REASON=REQUIRED_CHECKS_FAILED' '!s3cr3t' '!example\.org' '!F104_OPS_RESULT=PASS'

# 69. the database does not answer: FAIL, never PASS
retention_env; touch "$S/pg_fail"; retention_run
check "retentioncheck: a failed database lookup fails the step" 'REQUIRED_FAIL=RETENTION_QUERY' '^WITHDRAWAL_PENDING=QUERY_FAILED$' \
  'F104_OPS_FAIL_REASON=REQUIRED_CHECKS_FAILED' '!F104_OPS_RESULT=PASS'

# 70. Kafka topic config unreadable: FAIL
retention_env; touch "$S/kafka_fail"; retention_run
check "retentioncheck: an unreadable Kafka topic config fails the step" 'REQUIRED_FAIL=KAFKA_TOPIC_CONFIG' \
  'F104_OPS_FAIL_REASON=REQUIRED_CHECKS_FAILED' '!F104_OPS_RESULT=PASS'

# 71. sudo refuses the logrotate lookup: reported as a failure, never as an absent file (m5)
retention_env; echo logrotate-nginx > "$S/sudo_deny"; retention_run
check "retentioncheck: a sudo refusal on the logrotate file fails the step" 'REQUIRED_FAIL=NGINX_LOGROTATE_UNREADABLE' \
  '!^NGINX_LOGROTATE=ABSENT' 'F104_OPS_FAIL_REASON=REQUIRED_CHECKS_FAILED' '!F104_OPS_RESULT=PASS'

# 72. sudo refuses the nginx log directory lookup: failure, not ABSENT (m5)
retention_env; echo nginxlog > "$S/sudo_deny"; retention_run
check "retentioncheck: a sudo refusal on the nginx log directory fails the step" 'REQUIRED_FAIL=NGINX_LOG_DIR_UNREADABLE' \
  '!^NGINX_LOG_FILES=ABSENT' 'F104_OPS_FAIL_REASON=REQUIRED_CHECKS_FAILED' '!F104_OPS_RESULT=PASS'

# 73. files really absent: ABSENT and the step still passes
retention_env; rm -f "$T/logrotate-nginx"; rm -rf "$T/nginxlog"; retention_run
check "retentioncheck: absent logrotate file and log directory are reported as ABSENT" '^NGINX_LOGROTATE=ABSENT ' \
  '^NGINX_LOG_FILES=ABSENT ' '^F104_OPS_RESULT=PASS$'

# 74. f104-backup-retention not installed yet: reported, not a failure
retention_env; rm -f "$T/cron-retention" "$T/retention.log"; retention_run
check "retentioncheck: missing retention cron and log are reported as ABSENT" '^RETENTION_CRON=ABSENT ' '^RETENTION_LAST_RUN=none ' '^F104_OPS_RESULT=PASS$'

# 75. sudo refuses the retention log: failure, not "none"
retention_env; echo retention.log > "$S/sudo_deny"; retention_run
check "retentioncheck: a sudo refusal on the retention log fails the step" 'REQUIRED_FAIL=RETENTION_LOG_UNREADABLE' '!^RETENTION_LAST_RUN=none' '!F104_OPS_RESULT=PASS'

# 76. residence evidence (S15P31F104-221): before V88 the tables do not exist -> TABLE_ABSENT, no count query, PASS
retention_env; echo f > "$S/pg_regclass"; retention_run
check "retentioncheck: residence evidence tables absent (before V88) are TABLE_ABSENT" \
  '^RESIDENCE_EVIDENCE_STORED=TABLE_ABSENT$' '^RESIDENCE_EVIDENCE_NOT_DESTROYED=TABLE_ABSENT$' '^RESIDENCE_EVIDENCE_DESTROY_OVERDUE=TABLE_ABSENT$' \
  '^EVIDENCE_VIEWS_LAST_31D=TABLE_ABSENT$' '^EVIDENCE_VIEW_DENIALS_LAST_31D=TABLE_ABSENT$' '^WITHDRAWAL_PENDING=0$' '^F104_OPS_RESULT=PASS$' \
  '^LOCATION_LEDGER_ROWS=TABLE_ABSENT$' '^LOCATION_LEDGER_PAST_RETENTION=TABLE_ABSENT$' '^LOCATION_LEDGER_VIEW_DENIALS_LAST_31D=TABLE_ABSENT$'

# 77. tables present with rows, flags set in the app container: counts and true/false/OTHER only (no value)
retention_env; echo 4 > "$S/pg_count"
printf '%s\n' SSABANGPALBANG_RESIDENCE_EVIDENCE_ENABLED=true SSABANGPALBANG_RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED=yes-please \
  RESIDENCE_EVIDENCE_GATEWAY_TOKEN=evidence-secret >> "$S/app.env"
retention_run
check "retentioncheck: residence evidence counts and flags (values never printed)" '^RESIDENCE_EVIDENCE_ENABLED=true$' \
  '^RESIDENCE_EVIDENCE_DESTRUCTION_ENABLED=OTHER$' '^RESIDENCE_EVIDENCE_STORED=4$' '^RESIDENCE_EVIDENCE_NOT_DESTROYED=4$' '^RESIDENCE_EVIDENCE_DESTROY_OVERDUE=4$' \
  '^EVIDENCE_VIEWS_LAST_31D=4$' '^F104_OPS_RESULT=PASS$' '!yes-please' '!evidence-secret'

# 78. the table guard answers something other than t/f: required failure, never PASS
retention_env; cp "$HERE/mask_samples.txt" "$S/pg_regclass"; retention_run
check "retentioncheck: an unexpected table guard answer fails the step" 'REQUIRED_FAIL=RETENTION_QUERY_UNEXPECTED' \
  '^RESIDENCE_EVIDENCE_STORED=UNEXPECTED$' '!s3cr3t' '!F104_OPS_RESULT=PASS'

# 79. S15P31F104-98 -RehearsalFresh: a reusable marker exists, yet a new dump is taken and the marker rewritten
new_env; add_marker; F104_REHEARSAL_FRESH=yes run_step rehearsal
[ "$(grep -c '^pg_dump$' "$S/calls" 2>/dev/null)" = 1 ] && echo PG_DUMP_CALLS=1 >> "$T/out"
grep -q '^backup_sha256=[0-9a-f]\{64\}$' "$T/ops/rehearsal/$SHA.pass" && echo MARKER_REWRITTEN >> "$T/out"
check "rehearsal: -RehearsalFresh takes a new dump even when a passed rehearsal is reusable" '^REHEARSAL_FRESH=yes$' \
  '^BACKUP_SHA256=[0-9a-f]{64}$' '^BACKUP_TOC_ENTRIES=2$' '^PRESERVED_TABLES=1$' '^REHEARSAL_TOP_VERSION=2$' 'PG_DUMP_CALLS=1' \
  'MARKER_REWRITTEN' '!REHEARSAL_REUSED' '^F104_OPS_RESULT=PASS$'

# 80. without the option the passed rehearsal is still reused: no pg_dump at all
new_env; add_marker; run_step rehearsal
grep -q '^pg_dump$' "$S/calls" 2>/dev/null || echo PG_DUMP_CALLS=0 >> "$T/out"
check "rehearsal: default reuse is unchanged (no dump)" "^REHEARSAL_REUSED=.*$SHA.pass" 'PG_DUMP_CALLS=0' '!REHEARSAL_FRESH' '!BACKUP_SHA256' '^F104_OPS_RESULT=PASS$'

# 81. access log format with $uri only (the reference ssabang_safe style): no query string written
retention_env; retention_run
check "retentioncheck: \$uri-only access log format writes no query string" '^NGINX_ACCESS_LOG_FORMATS=safe$' \
  '^NGINX_ACCESS_LOG_QUERY=no$' '!remote_addr' '^F104_OPS_RESULT=PASS$'

# 82. the format uses $request (method, URI with query string, protocol): yes
retention_env; nginx_conf "log_format main '\$remote_addr \"\$request\" \$status';" 'access_log /x.log main buffer=32k;' 'access_log off;'
retention_run
check "retentioncheck: \$request in the access log format writes the query string" '^NGINX_ACCESS_LOG_FORMATS=main$' \
  '^NGINX_ACCESS_LOG_QUERY=yes$' '^F104_OPS_RESULT=PASS$'

# 83. access_log without a format name: nginx's built-in combined ("$request") -> yes
retention_env; nginx_conf "log_format safe '\$uri';" 'access_log /x.log;'; retention_run
check "retentioncheck: access_log without a format is combined (query string written)" '^NGINX_ACCESS_LOG_FORMATS=default$' \
  '^NGINX_ACCESS_LOG_QUERY=yes$' '^F104_OPS_RESULT=PASS$'

# 84. nginx -T fails: UNKNOWN and a required failure
retention_env; touch "$S/nginx_T_fail"; retention_run
check "retentioncheck: unreadable nginx configuration is UNKNOWN and fails the step" '^NGINX_ACCESS_LOG_QUERY=UNKNOWN$' \
  'REQUIRED_FAIL=NGINX_CONFIG_UNREADABLE' 'F104_OPS_FAIL_REASON=REQUIRED_CHECKS_FAILED' '!F104_OPS_RESULT=PASS'

# 85. personal-data-like log lines (fake values) are counted, never printed
retention_env
printf '%s\n' 'INFO started' 'WARN contact user1@example.test' 'WARN contact user2@example.test' 'INFO phone 010-0000-0000' \
  'INFO phone 01000000000' 'GET /x?X-Amz-Signature=abc' > "$S/app.logs"
printf '%s\n' 'INFO Authorization: Bearer abcdefghijklmnop' 'ERROR password=hunter2' > "$S/ai.logs"
retention_run
check "retentioncheck: log personal-data patterns are counts only" \
  '^LOG_PII_LIKE ssabangpalbang-prod-app-1=email=2 phone=2 bearer=0 signed_url=1 password_kv=0$' \
  '^LOG_PII_LIKE ssabangpalbang-prod-ai-1=email=0 phone=0 bearer=1 signed_url=0 password_kv=1$' \
  '!example\.test' '!0000-0000' '!01000000000' '!abcdefghijklmnop' '!hunter2' '^F104_OPS_RESULT=PASS$'

# 86. the app log cannot be read: UNREADABLE and a required failure, never a count of 0
retention_env; touch "$S/logs_fail_app"; retention_run
check "retentioncheck: unreadable container log fails the step" \
  '^LOG_PII_LIKE ssabangpalbang-prod-app-1=email=UNREADABLE phone=UNREADABLE bearer=UNREADABLE signed_url=UNREADABLE password_kv=UNREADABLE$' \
  'REQUIRED_FAIL=LOG_SAMPLE ssabangpalbang-prod-app-1' '!F104_OPS_RESULT=PASS'

# 87. daily backup dumps (infra/backup/f104-daily-backup) are listed with the other dumps
retention_env; mkdir -p "$T/cfg/cd/daily-backup-20261102T062501Z"; touch "$T/cfg/cd/daily-backup-20261102T062501Z/prod.dump"
retention_run
check "retentioncheck: daily backup dumps count as dumps" '^DUMP=age_days=0 path=.*/daily-backup-20261102T062501Z/prod\.dump$' \
  '^DUMPS_TOTAL=4$' '^DUMP_NEWEST_AGE_DAYS=0$' '^F104_OPS_RESULT=PASS$'

# 88. location usage ledger (S15P31F104-127): flags and retention days from the app, counts only
retention_env; echo 4 > "$S/pg_count"
printf '%s\n' SSABANGPALBANG_LOCATION_LEDGER_PURGE_ENABLED=true SSABANGPALBANG_LOCATION_LEDGER_RETENTION_DAYS=365 \
  SSABANGPALBANG_LOCATION_LEDGER_VIEWER_ADMIN_IDS=7,9 >> "$S/app.env"
retention_run
check "retentioncheck: location ledger flag, retention days and counts (admin IDs never printed)" \
  '^LOCATION_LEDGER_PURGE_ENABLED=true$' '^LOCATION_LEDGER_RETENTION_DAYS=365$' '^LOCATION_LEDGER_ROWS=4$' \
  '^LOCATION_LEDGER_PAST_RETENTION=4$' '^LOCATION_LEDGER_VIEW_DENIALS_LAST_31D=4$' '^START_FINGERPRINTS_PAST_30D=4$' \
  '!7,9' '^F104_OPS_RESULT=PASS$'

# 89. a retention days value that is not an integer 1-3650 is never put into SQL or printed: required failure
retention_env
printf '%s\n' "SSABANGPALBANG_LOCATION_LEDGER_RETENTION_DAYS=1;drop-s3cr3t" SSABANGPALBANG_LOCATION_LEDGER_PURGE_ENABLED=yes-please >> "$S/app.env"
retention_run
check "retentioncheck: an invalid location ledger retention value fails the step" \
  'REQUIRED_FAIL=LOCATION_LEDGER_RETENTION_DAYS_INVALID' '^LOCATION_LEDGER_RETENTION_DAYS=OTHER$' \
  '^LOCATION_LEDGER_PAST_RETENTION=NOT_CHECKED$' '^LOCATION_LEDGER_PURGE_ENABLED=OTHER$' '!s3cr3t' '!yes-please' '!F104_OPS_RESULT=PASS'

echo "stub tests: $PASSED passed, $FAILED failed"
[ "$FAILED" = 0 ]
