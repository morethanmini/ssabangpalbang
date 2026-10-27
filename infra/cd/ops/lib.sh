# shellcheck shell=bash
# Shared helpers for infra/cd/ops step scripts. Runs on the production host as ubuntu
# (piped through ssh by Invoke-F104Ops.ps1). Never prints secret values.

APP=${F104_APP_CONTAINER:-ssabangpalbang-prod-app-1}
AI=${F104_AI_CONTAINER:-ssabangpalbang-prod-ai-1}
PG=${F104_PG_CONTAINER:-ssabangpalbang-prod-postgres-1}
JK=${F104_JENKINS_CONTAINER:-f104-jenkins-v2}
JOB=${F104_JENKINS_JOB_DIR:-/var/jenkins_home/jobs/F104-backend-ci}
SRC=${F104_SOURCE_DIR:-/home/ubuntu/apps/S15P31F104}
CFG=${F104_CONFIG_DIR:-/home/ubuntu/.config/ssabangpalbang-f104}
OPS_STATE=${F104_OPS_STATE:-$CFG/cd/ops-228}
PUBLIC_URL=${F104_PUBLIC_URL:-https://k15f104.p.ssafy.io}
MIGRATION_PATH=backend/src/main/resources/db/migration
FLYWAY_IMAGE=${F104_FLYWAY_IMAGE:-flyway/flyway:11.7.2}
CONTROLLER=${F104_CONTROLLER:-/usr/local/sbin/f104-auto-deploy}
DEPLOY_APP=${F104_DEPLOY_APP:-/usr/local/sbin/f104-deploy-app}
COMPOSE=${F104_COMPOSE:-/home/ubuntu/.local/bin/f104-compose}
CD_STATUS=${F104_CD_STATUS:-$CFG/cd/status}
# Override file added to f104-compose on 2026-10-26; it only chooses the app/ai images.
PINS_FILE=${F104_PINS_FILE:-$CFG/cd/f104-image-pins.compose.yml}

# Masks secrets and personal data in anything printed (output is saved on the operator's PC):
# PEM private keys, Jenkins encrypted values, XML elements and KEY=/KEY: assignments whose name
# contains PASS/SECRET/TOKEN/KEY/CREDENTIAL (quoted, JSON or bare values), URL userinfo,
# curl -u credentials and e-mail addresses. Over-masking is accepted.
MASK_SED=$(cat <<'SED'
/-----BEGIN [A-Z ]*PRIVATE KEY-----/,/-----END [A-Z ]*PRIVATE KEY-----/c\
***MASKED_PRIVATE_KEY***
s#\{AQA[A-Za-z0-9+/=]+\}#{***JENKINS_SECRET***}#g
s#<([A-Za-z_]*(pass|token|secret|key|credential)[A-Za-z_]*)>[^<]*</#<\1>***MASKED***</#Ig
s#://[^/@[:space:]"']+@#://***MASKED***@#g
s#(curl[^|;]*[[:space:]])(-u|--user)([[:space:]]+)[^[:space:]]+#\1\2\3***MASKED***#g
s#("?[A-Za-z0-9_.-]*(pass|secret|token|key|credential)[A-Za-z0-9_.-]*"?[[:space:]]*[=:][[:space:]]*)("[^"]*"|'[^']*'|[^[:space:],;]+)#\1***MASKED***#Ig
s#[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}#***EMAIL***#g
SED
)
mask() { sed -E -e "$MASK_SED"; }

# Exception class names and SQLSTATEs only: application and database error text can carry
# personal data (duplicate-key values, COPY rows), so raw text stays in files on the host.
error_summary() {
  grep -a -o -E '([a-z0-9_]+\.)*[A-Z][A-Za-z0-9_]*(Exception|Error)\b|SQL ?State:? *[0-9A-Z]{5}|ERROR: +[a-z ]+(violat|exist|denied|not found|syntax)[a-z ]*' \
    | sort | uniq -c | sort -rn | head -"${1:-15}"
}
sec() { echo; echo "===== $* ====="; }
kv() { echo "$1=$2"; }

# The ssh user is not in the docker group: every docker call goes through non-interactive sudo
# (the same way the CD controller runs as root). sudo -n fails instead of prompting.
docker() { sudo -n docker "$@"; }

# Raw stderr of failed commands stays on the host (mode 600); output shows a masked summary.
ERRLOG=${F104_OPS_ERRLOG:-$OPS_STATE/errors-$(date -u +%Y%m%dT%H%M%SZ).log}
# Failures are recorded in a file because req usually runs inside a pipeline (a subshell).
REQ_FAILED_FILE=$(mktemp)

req_fail() {
  echo "$1" >> "$REQ_FAILED_FILE"
  echo "REQUIRED_FAIL=$1${2:+ $2}" >&2
}

# Run a command whose success is required for the step to PASS. stdout passes through; stderr is
# appended to ERRLOG and its last line is shown masked (on stderr, so output filters keep it).
req() {
  local name=$1 rc err; shift
  err=$(mktemp)
  "$@" 2>"$err"; rc=$?
  if [ "$rc" != 0 ]; then
    { echo "--- $(date -Is) $name rc=$rc"; cat "$err"; } >> "$ERRLOG"
    req_fail "$name" "rc=$rc $(tail -1 "$err" | mask | cut -c1-200)"
  fi
  rm -f "$err"
  return "$rc"
}

# Access needed by every step: non-interactive sudo, Docker API, the Jenkins and production
# containers. Fails the step with a precise reason instead of producing empty results.
access_preflight() {
  umask 077
  mkdir -p "$OPS_STATE" 2>/dev/null || fail OPS_STATE_NOT_WRITABLE "$OPS_STATE"
  sudo -n true 2>/dev/null || fail SUDO_NONINTERACTIVE_UNAVAILABLE "ubuntu needs passwordless sudo (used by the CD controller setup)"
  docker version --format '{{.Server.Version}}' >/dev/null 2>>"$ERRLOG" \
    || fail DOCKER_API_UNAVAILABLE "$(tail -1 "$ERRLOG" | mask | cut -c1-200)"
  local c
  for c in "$JK" "$APP" "$AI" "$PG"; do
    [ "$(docker inspect -f '{{.State.Status}}' "$c" 2>>"$ERRLOG")" = running ] || fail CONTAINER_NOT_RUNNING "$c"
  done
  kv ACCESS_PREFLIGHT PASS
}

# End of a step that collected required failures with req.
finish_step() {
  local failed
  failed=$(sort -u "$REQ_FAILED_FILE" | tr '\n' ' ')
  rm -f "$REQ_FAILED_FILE"
  if [ -n "$failed" ]; then
    kv RAW_ERROR_LOG "$ERRLOG"
    fail REQUIRED_CHECKS_FAILED "$failed"
  fi
  kv F104_OPS_RESULT PASS
}
fail() {
  kv F104_OPS_FAIL_REASON "$1"
  [ $# -gt 1 ] && kv F104_OPS_FAIL_DETAIL "$2"
  kv F104_OPS_RESULT FAIL
  exit 1
}

# Read-only SQL on production: the session defaults to read-only, the statement is passed as an
# argument (never interpolated into the shell), and psql stops on the first error. The default can
# be overridden inside SQL, so callers pass constant SQL only — never external input.
pg_ro() {
  docker exec -e PGOPTIONS='-c default_transaction_read_only=on' "$PG" \
    sh -c 'psql -X -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1 -At -F "	" -c "$1"' sh "$1"
}

# "number result sha ready" for the newest builds first.
# - result comes from the log's final "Finished: X" line. A running Pipeline build already has
#   <result>SUCCESS</result> in build.xml (2026-10-27: #45 was taken as SUCCESS mid-run), so
#   build.xml is not trusted; no Finished line means RUNNING.
# - sha is the git plugin's own log line for the develop checkout (the revision this build tested).
# - ready mirrors the CD controller's selection: f104-cd/requests/<sha>.ready and the build's
#   archived .f104-ci-sha both contain the sha (written by the last pipeline stage).
jenkins_builds() {
  docker exec "$JK" sh -c '
    cd "$1/builds" 2>/dev/null || exit 0
    for b in $(ls -d [0-9]* 2>/dev/null | sort -rn | head -"$2"); do
      r=$(tail -n 5 "$b/log" 2>/dev/null | grep -a -o "Finished: [A-Z_]*" | tail -1 | cut -d" " -f2)
      s=$(grep -a -o -m1 "Checking out Revision [0-9a-f]\{40\} (refs/remotes/origin/develop)" "$b/log" 2>/dev/null | cut -d" " -f4)
      ready=NOT_READY
      if [ -n "$s" ] && [ "$(cat "/var/jenkins_home/f104-cd/requests/$s.ready" 2>/dev/null)" = "$s" ] \
         && [ "$(cat "$b/archive/.f104-ci-sha" 2>/dev/null)" = "$s" ]; then ready=READY; fi
      echo "$b ${r:-RUNNING} ${s:--} $ready"
    done' sh "$JOB" "${1:-10}"
}

# Deploy target "number sha": the newest FINISHED SUCCESS build, and only if it is deploy-ready.
# If the newest success is not ready, nothing is returned: never fall back to an older sha.
latest_success_build() {
  jenkins_builds 20 | awk '$2 == "SUCCESS" { if ($3 ~ /^[0-9a-f]{40}$/ && $4 == "READY") print $1, $3; exit }'
}

WORKSPACE=/var/jenkins_home/workspace/F104-backend-ci

# Extract db/migration of a commit into DIR from the Jenkins workspace clone, which holds every
# built sha (the host's $SRC is a plain copy, not a git repository). Non-zero on failure.
release_migrations() {
  local sha=$1 dir=$2 err=$3
  mkdir -p "$dir"
  docker exec "$JK" git -C "$WORKSPACE" archive "$sha" "$MIGRATION_PATH" 2>"$err" \
    | tar -x -C "$dir" --strip-components=6 2>>"$err"
}

# The CI sha must be on develop (Jenkins' last fetched origin/develop), not an unreviewed branch.
on_develop() {
  docker exec "$JK" git -C "$WORKSPACE" merge-base --is-ancestor "$1" refs/remotes/origin/develop 2>/dev/null
}

# A build that is still running may turn SUCCESS while a deploy runs and change the target.
ci_build_running() { jenkins_builds 3 | awk '$2 == "RUNNING" { found = 1 } END { exit !found }'; }

# develop merges arrive often, so a running build is waited for instead of failing at once
# (F104_CI_WAIT_MINUTES, default 40). The controller's AI image staging also skips while Gradle
# runs, so starting a release mid-build would only fail later. Running builds are never targets.
wait_for_ci_idle() {
  local max=${F104_CI_WAIT_MINUTES:-40} poll=${F104_CI_POLL_SECONDS:-30} deadline
  deadline=$(( $(date +%s) + max * 60 ))
  while ci_build_running; do
    if [ "$(date +%s)" -ge "$deadline" ]; then
      fail CI_BUILD_IN_PROGRESS "still running after ${max}m: $(jenkins_builds 3 | tr '\n' ';')"
    fi
    echo "CI_BUILD_RUNNING_WAIT $(date -Is) $(jenkins_builds 1)"
    sleep "$poll"
  done
}

# Production history vs DIR through flyway_history_gate.py; KEY=VALUE output in OUT.
history_gate() {
  local dir=$1 out=$2
  pg_ro "SELECT version, script, checksum, success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank" \
    > "$out.history.tsv" 2>"$out.history.err" || { echo "FLYWAY_GATE=ERROR_PROD_HISTORY_READ" > "$out"; return 1; }
  python3 "$F104_OPS_TMP/flyway_history_gate.py" --history "$out.history.tsv" --migrations "$dir" > "$out" 2>&1
  grep -q '^FLYWAY_GATE=PASS$' "$out"
}
gate_value() { sed -n "s/^$2=//p" "$1" | head -1; }

image_id_of() { docker inspect -f '{{.Image}}' "$1" 2>/dev/null; }

# Git revision an image was built from: OCI label, F104 label, or a tag containing the sha12.
image_revision() {
  local ref=$1 rev
  rev=$(docker image inspect -f '{{with index .Config.Labels "org.opencontainers.image.revision"}}{{.}}{{end}}' "$ref" 2>/dev/null)
  [ -n "$rev" ] || rev=$(docker image inspect -f '{{with index .Config.Labels "f104.git.sha"}}{{.}}{{end}}' "$ref" 2>/dev/null)
  if [ -z "$rev" ]; then
    rev=$(docker image inspect -f '{{join .RepoTags " "}}' "$ref" 2>/dev/null | grep -o -E '[0-9a-f]{12,40}' | head -1)
  fi
  echo "${rev:--}"
}

# True when the revision (full sha or 12+ char prefix) belongs to sha.
revision_matches() { [ "$1" != "-" ] && [ "${2#"$1"}" != "$2" ]; }

deploy_activity() {
  local state
  state=$(systemctl is-active f104-auto-deploy.service 2>/dev/null)
  if [ "$state" = "activating" ] || [ "$state" = "active" ]; then
    echo "f104-auto-deploy.service=$state"
    return 0
  fi
  pgrep -af 'f104-(auto-deploy|deploy-app)|docker build|pg_restore|flyway' 2>/dev/null | grep -v pgrep | head -5 | grep . && return 0
  return 1
}

# curl prints 000 itself when it cannot connect; "|| echo 000" made that 000000 (2026-10-27).
http_code() { local c; c=$(curl -s -o /dev/null -m "${2:-15}" -w '%{http_code}' "$1" 2>/dev/null); echo "${c:-000}"; }

app_internal_health() {
  docker exec "$APP" sh -c 'wget -qO- -T 10 http://127.0.0.1:8080/actuator/health 2>/dev/null || curl -s -m 10 http://127.0.0.1:8080/actuator/health' 2>/dev/null \
    | grep -q '"status":"UP"'
}

ai_internal_health() {
  docker exec "$AI" python -c 'import sys, urllib.request
for path in ("/health", "/api/health"):
    try:
        if urllib.request.urlopen("http://127.0.0.1:8000" + path, timeout=10).status == 200:
            sys.exit(0)
    except Exception:
        pass
sys.exit(1)' 2>/dev/null
}

container_healthy() {
  [ "$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$1" 2>/dev/null)" \
    = "${2:-healthy}" ]
}

PROTECTED_ENV='SSABANGPALBANG_MEMBER_PURGE_ENABLED|MEDIA_GATEWAY_ENABLED|SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL|SPRING_PROFILES_ACTIVE|GMS_KEY'

# name=value for the protected keys, values hashed so nothing secret is printed. A container with
# none of the keys yields empty output and success; only a failed inspect fails.
# (grep's "no match" exit under pipefail made the AI container look changed: 2026-10-27 false drift.)
protected_env() {
  local env
  env=$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$1" 2>/dev/null) || return 1
  printf '%s\n' "$env" | { grep -E "^($PROTECTED_ENV)=" || true; } | sort \
    | while IFS='=' read -r k v; do echo "$k=$(printf %s "$v" | sha256sum | cut -c1-12)"; done
}

# Compose files a container was created from, without the image-pins override: that file only
# chooses images (pins_file_check), so a container recreated through f104-compose after
# 2026-10-26 lists it without any configuration having changed (2026-10-27 COMPOSE_OVERRIDES).
compose_files() {
  docker inspect -f '{{index .Config.Labels "com.docker.compose.project.config_files"}}' "$1" 2>/dev/null \
    | tr ',' '\n' | { grep -v -x -F "$PINS_FILE" || true; } | paste -sd, -
}

# Every Compose file a container was created from, in Compose's order (later files win).
compose_files_all() {
  docker inspect -f '{{index .Config.Labels "com.docker.compose.project.config_files"}}' "$1" 2>/dev/null | tr ',' '\n' | grep .
}

# The image-pins override may hold nothing but services.<name>.image entries.
pins_file_check() {
  local body
  body=$(sudo -n cat "$PINS_FILE" 2>/dev/null) || { kv PINS_FILE "UNREADABLE $PINS_FILE"; return 1; }
  printf '%s\n' "$body" | grep -E '^[[:space:]]+image:' | sed -E 's/^[[:space:]]+/PINS_IMAGE_LINE=/'
  if printf '%s\n' "$body" \
     | grep -v -E '^[[:space:]]*(#.*)?$|^services:[[:space:]]*$|^  [a-z][a-z0-9_-]*:[[:space:]]*$|^    image:[[:space:]]*[^[:space:]].*$' \
     | grep -q .; then
    kv PINS_FILE "HAS_NON_IMAGE_SETTINGS $PINS_FILE"; return 1
  fi
  kv PINS_FILE IMAGES_ONLY
}

# The images Compose would really start for app and ai when the controller passes BACKEND_IMAGE
# and AI_IMAGE (an override pinning a fixed image would silently keep the old one).
compose_image_check() {
  local got
  got=$(BACKEND_IMAGE=$1 AI_IMAGE=$2 HOME=/home/ubuntu "$COMPOSE" config --format json 2>>"$ERRLOG" | python3 -c '
import json, sys
s = json.load(sys.stdin)["services"]
print(s.get("app", {}).get("image", "-"), s.get("ai", {}).get("image", "-"))' 2>>"$ERRLOG")
  kv COMPOSE_RESOLVES "app=${got%% *} ai=${got#* } (requested app=$1 ai=$2)"
  [ "$got" = "$1 $2" ]
}

# Patch release 3 (2026-10-27 image-id fix and failure evidence) is installed on the host.
release_fix_installed() {
  sudo -n grep -q -F 'def health_failure(name, expected_imgid, x):' "$CONTROLLER" 2>/dev/null \
    && sudo -n grep -q -F 'echo "BACKEND_IMAGE_REUSED=$TAG"' "$DEPLOY_APP" 2>/dev/null
}

# Lines the controller printed while releasing sha $1 (journal of the timer unit and of
# step deploy's retry units), filtered by the ERE $2.
controller_lines() {
  sudo -n journalctl -u f104-auto-deploy.service -u 'f104-auto-deploy-retry-*' --since "-4 days" --no-pager -o cat 2>/dev/null \
    | awk -v s="$1" '/^CI_SUCCESS_SHA=/ { cur = substr($0, 16) } cur == s' | grep -E "$2" | mask
}

# Production is behind the newest successful CI build, i.e. the timer is about to recreate the app.
# Sets BUILD, SHA and APP_REV.
# A newest success whose automatic release already failed is skipped by the timer (failure marker)
# until a newer success, so it is not pending.
release_pending() {
  read -r BUILD SHA <<<"$(latest_success_build)"
  APP_REV=$(image_revision "$(image_id_of "$APP")")
  revision_matches "$APP_REV" "${SHA:--}" && return 1
  if sudo -n test -e "$CD_STATUS/$SHA.auto.release.failed" 2>/dev/null; then
    kv NEWEST_SUCCESS_RELEASE_FAILED "#$BUILD $SHA (skipped by the timer until a newer success; production stays on $APP_REV)"
    return 1
  fi
  return 0
}

# Hold the CD controller's own release lock (the timer's minute run skips while it is held; the
# timer stays enabled). Waits up to F104_LOCK_WAIT_SECONDS for a short timer run to finish.
# flock -o: the lock belongs to flock itself, so killing it releases the lock; it also ends by
# itself after F104_LOCK_SECONDS if the step dies. $1 = marker file written once the lock is held.
RELEASE_LOCK_FILE=${F104_RELEASE_LOCK:-/run/lock/f104-unified-autodeploy.lock}
hold_release_lock() {
  sudo -n flock -w "${F104_LOCK_WAIT_SECONDS:-300}" -o "$RELEASE_LOCK_FILE" sh -c 'echo held > "$1"; exec sleep "$2"' sh "$1" "${F104_LOCK_SECONDS:-1800}" &
  LOCK_PID=$!
  local _
  for _ in $(seq 1 "${F104_LOCK_WAIT_SECONDS:-300}"); do
    [ -s "$1" ] && return 0
    kill -0 "$LOCK_PID" 2>/dev/null || break
    sleep 1
  done
  [ -s "$1" ] || { unlock_release; return 1; }
}
unlock_release() { [ -n "${LOCK_PID:-}" ] && { sudo -n kill "$LOCK_PID" 2>/dev/null; wait "$LOCK_PID" 2>/dev/null; LOCK_PID=; }; return 0; }
