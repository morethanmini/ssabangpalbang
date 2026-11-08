#!/usr/bin/env bash
# S15P31F104-278: resource gate, merge and isolated checks for one MR (called by infra/ci/mr-verify/Jenkinsfile).
#
# MR code only runs inside throwaway containers that receive a tar of the merged tree (git archive | docker cp -):
# no bind mount, so no Jenkins home, no Docker socket and no host path inside. The only mounts are the
# verify-only dependency caches, and the containers sit on their own bridge network (the host blocks it from
# the metadata service and host/private addresses, docs/ops/F104_MR_VERIFY.md 3-1). Nothing here writes the CD
# queue (f104-cd/requests) or the develop job's folder; the develop job's builds are only read to see whether
# it is running.
#
#   run_checks.sh gate                         exit 0 = go, 3 = busy (develop CI running or too little free memory)
#   run_checks.sh gitlab <mr_verify.py args>   mr_verify.py via python3, or in a python container with no mounts
#   run_checks.sh prepare <dir> <iid> <sha>    merge the MR head into develop inside <dir>
#                                              exit 10 = merge conflict, 11 = MR head moved since selection
#   run_checks.sh check <dir>                  run the checks the changed paths need
#                                              exit 0 = pass, 1 = a check failed, 2 = infrastructure error/abort
#   run_checks.sh cleanup                      remove leftover verify containers
set -uo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
MEM=${MR_VERIFY_MEMORY:-3072m}
CPUS=${MR_VERIFY_CPUS:-1.5}
PIDS=${MR_VERIFY_PIDS:-2048}
NETWORK=${MR_VERIFY_NETWORK:-f104-mr-verify}
MIN_AVAILABLE_MIB=${MR_VERIFY_MIN_AVAILABLE_MIB:-4096}
ABORT_AVAILABLE_MIB=${MR_VERIFY_ABORT_AVAILABLE_MIB:-1536}
DEVELOP_BUILDS=${F104_JENKINS_JOB_DIR:-/var/jenkins_home/jobs/F104-backend-ci}/builds
MEMINFO=${MR_VERIFY_MEMINFO:-/proc/meminfo}
HEALTH_CONTAINERS=${MR_VERIFY_HEALTH_CONTAINERS:-}
SAMPLE_SECONDS=${MR_VERIFY_SAMPLE_SECONDS:-30}
BACKEND_IMAGE=${MR_VERIFY_BACKEND_IMAGE:-eclipse-temurin:17-jdk}
FRONTEND_IMAGE=${MR_VERIFY_FRONTEND_IMAGE:-node:22-bookworm-slim}
PYTHON_IMAGE=${MR_VERIFY_PYTHON_IMAGE:-python:3.12.7-alpine3.20}
LABEL=com.ssabangpalbang.mr-verify
ABORT_FILE=

# Same rule as infra/cd/ops/lib.sh jenkins_builds: a build is finished only when its log ends with
# "Finished: X" (build.xml already says SUCCESS while a Pipeline build runs).
develop_ci_running() {
  local newest
  newest=$(ls -1 "$DEVELOP_BUILDS" 2>/dev/null | grep -E '^[0-9]+$' | sort -n | tail -n 1)
  [ -n "$newest" ] || return 1
  ! tail -n 5 "$DEVELOP_BUILDS/$newest/log" 2>/dev/null | grep -aq 'Finished: [A-Z_]*'
}

available_mib() {
  awk '/^MemAvailable:/ { print int($2 / 1024) }' "$MEMINFO" 2>/dev/null
}

gate() {
  if develop_ci_running; then
    echo 'GATE=BUSY REASON=DEVELOP_CI_RUNNING'
    return 3
  fi
  local avail
  avail=$(available_mib)
  if [ -z "$avail" ]; then
    echo 'GATE=ERROR REASON=MEMINFO_UNREADABLE'
    return 2
  fi
  if [ "$avail" -lt "$MIN_AVAILABLE_MIB" ]; then
    echo "GATE=BUSY REASON=LOW_MEMORY AVAILABLE_MIB=$avail MIN_MIB=$MIN_AVAILABLE_MIB"
    return 3
  fi
  echo "GATE=OPEN AVAILABLE_MIB=$avail"
}

gitlab() {
  if command -v python3 >/dev/null 2>&1; then
    python3 "$HERE/mr_verify.py" "$@"
    return
  fi
  # -e NAME without a value forwards the variable only from this environment, so the token is never on a command line.
  docker run --rm -i -e GITLAB_STATUS_TOKEN -e GITLAB_API -e GITLAB_PROJECT_ID -e MR_VERIFY_STATUS_NAME \
    -e MR_VERIFY_TARGET_BRANCH -e MR_VERIFY_STALE_MINUTES -e MR_VERIFY_MAX_ATTEMPTS \
    -e FLYWAY_GUARD_STATUS_NAME -e FLYWAY_GUARD_AUTHOR_ID \
    "$PYTHON_IMAGE" python - "$@" < "$HERE/mr_verify.py"
}

prepare() {
  local dir=$1 iid=$2 sha=$3 head
  head=$(git -C "$dir" rev-parse "refs/remotes/origin/mr-$iid" 2>/dev/null)
  if [ "$head" != "$sha" ]; then
    echo "PREPARE=MR_MOVED EXPECTED=$sha GOT=${head:-none}"
    return 11
  fi
  git -C "$dir" checkout -q --detach refs/remotes/origin/develop || return 2
  git -C "$dir" rev-parse HEAD > "$dir/.git/mr-verify-base" || return 2
  if ! git -C "$dir" -c user.name=f104-mr-verify -c user.email=f104-mr-verify@localhost \
      merge -q --no-ff --no-edit "$sha" >/dev/null 2>&1; then
    git -C "$dir" merge --abort >/dev/null 2>&1
    echo "PREPARE=MERGE_CONFLICT BASE=$(cat "$dir/.git/mr-verify-base")"
    return 10
  fi
  echo "PREPARE=MERGED BASE=$(cat "$dir/.git/mr-verify-base") MR_HEAD=$sha"
}

health_line() {
  local out c
  out="AVAILABLE_MIB=$(available_mib)"
  for c in $HEALTH_CONTAINERS; do
    out="$out $c=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}' "$c" 2>/dev/null || echo missing)"
  done
  echo "$out"
}

# Records health while checks run, and stops them when the develop CI starts or free memory gets low:
# production and the develop CI come first. The abort makes the run an infrastructure error (retried later).
sampler() {
  local ids avail reason
  while sleep "$SAMPLE_SECONDS"; do
    ids=$(docker ps -q --filter "label=$LABEL" 2>/dev/null)
    echo "HEALTH_SAMPLE $(date -u +%H:%M:%S) $(health_line) VERIFY_MEM=$( [ -n "$ids" ] && docker stats --no-stream --format '{{.MemUsage}}' $ids 2>/dev/null | tr -s ' \n' ' ' )"
    reason=
    develop_ci_running && reason=DEVELOP_CI_STARTED
    avail=$(available_mib)
    [ -n "$avail" ] && [ "$avail" -lt "$ABORT_AVAILABLE_MIB" ] && reason="LOW_MEMORY AVAILABLE_MIB=$avail"
    if [ -n "$reason" ]; then
      echo "ABORT REASON=$reason"
      echo "$reason" > "$ABORT_FILE"
      [ -z "$ids" ] || docker stop -t 10 $ids >/dev/null 2>&1
    fi
  done
}

ensure_network() {
  docker network inspect "$NETWORK" >/dev/null 2>&1 && return 0
  docker network create --driver bridge --label "$LABEL=network" \
    -o com.docker.network.bridge.enable_icc=false "$NETWORK" >/dev/null
}

# run_isolated <part> <image> <cache volume> <cache path> <workdir> <command> <dir> <paths...>
# returns 0 pass, 1 the check failed, 2 infrastructure error (create/copy failed, OOM kill, abort)
run_isolated() {
  local part=$1 image=$2 cache=$3 cache_dst=$4 workdir=$5 cmd=$6 dir=$7 p
  shift 7
  local cid rc oom paths=()
  for p in "$@"; do
    [ -n "$(git -C "$dir" ls-tree --name-only HEAD -- "$p")" ] && paths+=("$p")
  done
  cid=$(docker create --name "f104-mr-verify-$part-$$" --label "$LABEL=$part" --network "$NETWORK" \
      --memory "$MEM" --memory-swap "$MEM" --cpus "$CPUS" --pids-limit "$PIDS" \
      --cap-drop ALL --security-opt no-new-privileges \
      --mount "type=volume,src=$cache,dst=$cache_dst" \
      -e CI=true -w "/src/$workdir" "$image" sh -c "$cmd") || { echo "CHECK_$part=INFRA_ERROR STEP=create"; return 2; }
  if ! git -C "$dir" archive --prefix=src/ HEAD "${paths[@]}" | docker cp - "$cid:/"; then
    docker rm -f "$cid" >/dev/null 2>&1
    echo "CHECK_$part=INFRA_ERROR STEP=copy"
    return 2
  fi
  if [ "$part" = backend ] && ! docker cp "$HERE/gradle-memory.init.gradle" "$cid:/tmp/mr-verify-init.gradle" >/dev/null; then
    docker rm -f "$cid" >/dev/null 2>&1
    echo "CHECK_$part=INFRA_ERROR STEP=copy-init"
    return 2
  fi
  docker start -a "$cid"
  rc=$?
  oom=$(docker inspect -f '{{.State.OOMKilled}}' "$cid" 2>/dev/null)
  docker rm -f "$cid" >/dev/null 2>&1
  if [ -s "$ABORT_FILE" ]; then
    echo "CHECK_$part=ABORTED EXIT=$rc REASON=$(cat "$ABORT_FILE")"
    return 2
  fi
  if [ "$oom" = true ] || [ "$rc" = 137 ]; then
    echo "CHECK_$part=INFRA_ERROR STEP=memory EXIT=$rc OOM_KILLED=${oom:-unknown}"
    return 2
  fi
  echo "CHECK_$part=$([ "$rc" = 0 ] && echo PASS || echo FAIL) EXIT=$rc OOM_KILLED=${oom:-unknown}"
  [ "$rc" = 0 ] && return 0
  return 1
}

check() {
  local dir=$1 base changed backend=no frontend=no rc=0 r sampler_pid
  base=$(cat "$dir/.git/mr-verify-base" 2>/dev/null) || { echo 'CHECKS=ERROR REASON=NOT_PREPARED'; return 2; }
  changed=$(git -C "$dir" diff --name-only "$base" HEAD)
  grep -q '^backend/' <<<"$changed" && backend=yes
  grep -q '^frontend/' <<<"$changed" && frontend=yes
  echo "CHANGED_FILES=$(grep -c . <<<"$changed") BACKEND=$backend FRONTEND=$frontend"
  if [ "$backend$frontend" = nono ]; then
    echo 'CHECKS=NONE_REQUIRED (no backend/ or frontend/ change)'
    echo 'CHECKS_RESULT=PASS'
    return 0
  fi
  ensure_network || { echo 'CHECKS=ERROR REASON=NETWORK'; return 2; }
  ABORT_FILE=$(mktemp)
  echo "HEALTH_BEFORE $(health_line)"
  sampler &
  sampler_pid=$!
  # The develop-side command first clears init scripts/properties an earlier MR may have left in the shared cache.
  if [ "$backend" = yes ]; then
    run_isolated backend "$BACKEND_IMAGE" f104-mr-verify-gradle /cache backend \
      'rm -rf /cache/gradle/init.d /cache/gradle/gradle.properties; export GRADLE_USER_HOME=/cache/gradle GRADLE_OPTS="-Xmx768m -XX:MaxMetaspaceSize=384m"; chmod +x gradlew && ./gradlew --no-daemon -q -Dorg.gradle.jvmargs="$GRADLE_OPTS" --init-script /tmp/mr-verify-init.gradle test' \
      "$dir" backend
    r=$?
    [ "$r" -gt "$rc" ] && rc=$r
  fi
  if [ "$frontend" = yes ] && [ "$rc" -lt 2 ]; then
    run_isolated frontend "$FRONTEND_IMAGE" f104-mr-verify-npm /root/.npm frontend \
      'export NODE_OPTIONS=--max-old-space-size=1536; npm ci --no-audit --no-fund && npm run typecheck && npm test' \
      "$dir" frontend backend infra
    r=$?
    [ "$r" -gt "$rc" ] && rc=$r
  fi
  kill "$sampler_pid" 2>/dev/null
  wait "$sampler_pid" 2>/dev/null
  rm -f "$ABORT_FILE"
  echo "HEALTH_AFTER $(health_line)"
  echo "CHECKS_RESULT=$(case "$rc" in 0) echo PASS ;; 1) echo FAIL ;; *) echo INFRA_ERROR ;; esac)"
  return "$rc"
}

cleanup() {
  local ids
  ids=$(docker ps -aq --filter "label=$LABEL" 2>/dev/null)
  [ -z "$ids" ] || docker rm -f $ids >/dev/null 2>&1
  echo "CLEANUP_REMOVED=$(grep -c . <<<"$ids")"
}

cmd=${1:-}
shift || true
case "$cmd" in
  gate) gate ;;
  gitlab) gitlab "$@" ;;
  prepare) [ $# = 3 ] || { echo 'usage: run_checks.sh prepare <dir> <iid> <sha>' >&2; exit 2; }; prepare "$@" ;;
  check) [ $# = 1 ] || { echo 'usage: run_checks.sh check <dir>' >&2; exit 2; }; check "$1" ;;
  cleanup) cleanup ;;
  *) sed -n '11,18p' "$0" >&2; exit 2 ;;
esac
