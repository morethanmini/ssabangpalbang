# shellcheck shell=bash
# Step "snapshot": READ-ONLY state of production CD. Changes nothing (no docker/systemctl/nginx
# writes; the DB is read through a read-only session). Every lookup the later steps depend on is
# required: if one fails the step FAILS with the reason (raw stderr stays in $ERRLOG on the host).

sec "0. time/host"; date -Is; hostname; uptime; df -h / | tail -1; free -m | sed -n 2p

sec "1. deploy activity"
deploy_activity || echo NONE

sec "2. systemd units"
for u in f104-auto-deploy.timer f104-auto-deploy.service f104-cd-services-worker.timer f104-cd-services-worker.service; do
  printf '%s active=%s enabled=%s\n' "$u" "$(systemctl is-active "$u" 2>&1)" "$(systemctl is-enabled "$u" 2>&1)"
done
systemctl list-timers --all 2>/dev/null | grep -i f104 || true
sec "2b. journal f104-auto-deploy.service (last 80)"
req journal_auto_deploy sudo -n journalctl -u f104-auto-deploy.service -n 80 --no-pager -o cat | mask

sec "3. CD controller files (sha256; sources reviewed separately)"
for f in /usr/local/sbin/f104-auto-deploy /usr/local/sbin/f104-deploy-app /usr/local/sbin/f104-cd-services-worker \
         /home/ubuntu/.local/bin/f104-compose; do
  req "controller_hash_$(basename "$f")" sudo -n sha256sum "$f"
done
sec "3a. controller read-only check (f104-auto-deploy --check)"
req controller_check sudo -n /usr/local/sbin/f104-auto-deploy --check | mask
sec "3b. CD queue and status markers"
JVOL=$(docker inspect -f '{{range .Mounts}}{{if eq .Destination "/var/jenkins_home"}}{{.Source}}{{end}}{{end}}' "$JK" 2>>"$ERRLOG")
kv JENKINS_HOME_VOLUME "${JVOL:--}"
req ci_ready_queue sudo -n sh -c 'ls -t "$1"/f104-cd/requests/*.ready | head -5' sh "$JVOL"
sudo -n ls -t "$CFG/cd/status" 2>/dev/null | grep -E '\.(auto\.release\.(success|failed)|app\.manifest)$' | head -8
sudo -n ls -A "$CFG/cd/approved" 2>/dev/null | sed 's/^/APPROVAL_FILE_PRESENT=/'

sec "4. containers"
req containers docker ps -a --format '{{.Names}}|{{.Image}}|{{.Status}}' | sort
for c in "$APP" "$AI"; do
  echo "--- $c"
  req "inspect_$c" docker inspect -f 'image_id={{.Image}} config_image={{.Config.Image}} started={{.State.StartedAt}} health={{if .State.Health}}{{.State.Health.Status}}{{end}} restarts={{.RestartCount}}' "$c"
  echo "revision=$(image_revision "$(image_id_of "$c")")"
  docker inspect -f '{{index .Config.Labels "com.docker.compose.project.config_files"}}' "$c" 2>>"$ERRLOG"
  docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$c" 2>>"$ERRLOG" \
    | grep -E '^(SPRING_PROFILES_ACTIVE|SSABANGPALBANG_MEMBER_PURGE_ENABLED|MEDIA_GATEWAY_ENABLED|SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL)='
done
sec "4a. images"
req images docker images --format '{{.Repository}}:{{.Tag}}|{{.ID}}|{{.CreatedSince}}' | grep -E 'ssabangpalbang-(backend|ai)|flyway' | head -30
sec "4b. app log (startup/Flyway lines and exception classes only; raw log may hold personal data)"
docker logs --tail 400 "$APP" 2>&1 | grep -a -o -E 'Started [A-Za-z]+ in [0-9.]+ seconds|Current version of schema "[a-z_]+": [0-9.]+|Successfully applied [0-9]+ migrations?|Schema "[a-z_]+" is up to date|Migrating schema "[a-z_]+" to version "[^"]*"|newer than (the )?latest available migration[^.]*' | tail -10
docker logs --tail 400 "$APP" 2>&1 | error_summary 10 | sed 's/^/APP_ERROR /'

sec "5. health"
for u in /actuator/health /account/delete /.well-known/assetlinks.json /v3/api-docs; do
  printf 'public %-30s %s\n' "$u" "$(http_code "$PUBLIC_URL$u")"
done
if app_internal_health; then echo "APP_INTERNAL_HEALTH=UP"; else echo "APP_INTERNAL_HEALTH=NOT_UP"; req_fail app_internal_health; fi
if ai_internal_health; then echo "AI_INTERNAL_HEALTH=UP"; else echo "AI_INTERNAL_HEALTH=NOT_UP"; req_fail ai_internal_health; fi

sec "6. flyway history (read-only)"
echo "----- BEGIN FLYWAY_TSV"
req flyway_history pg_ro "SELECT version, script, checksum, success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank"
echo "----- END FLYWAY_TSV"

sec "7. jenkins container memory"
req jenkins_inspect docker inspect -f 'mem_limit={{.HostConfig.Memory}} oomkilled={{.State.OOMKilled}} restarts={{.RestartCount}} started={{.State.StartedAt}}' "$JK"
cid=$(docker inspect -f '{{.Id}}' "$JK" 2>>"$ERRLOG")
for p in "/sys/fs/cgroup/system.slice/docker-$cid.scope" "/sys/fs/cgroup/docker/$cid"; do
  [ -f "$p/memory.events" ] && { echo "$p"; cat "$p/memory.events"; sed 's/^/memory.peak=/' "$p/memory.peak" 2>/dev/null; }
done

sec "8. jenkins job"
req jenkins_builds jenkins_builds 10
echo "latest_success=$(latest_success_build)"
sec "8a. job pipeline steps (masked)"
docker exec "$JK" cat "$JOB/config.xml" 2>>"$ERRLOG" | mask | grep -E 'sh |gradlew|f104-cd|ready|archive|pollSCM|branch|stage\(' | head -40
sec "8b. jenkins gradle memory profile"
docker exec "$JK" sh -c 'cat /var/jenkins_home/.gradle/gradle.properties 2>/dev/null; ls /var/jenkins_home/.gradle/init.d 2>/dev/null' 2>>"$ERRLOG" | mask
for n in $(jenkins_builds 3 | awk '{print $1}'); do
  sec "8c. build #$n key log lines"
  docker exec "$JK" sh -c 'grep -a -n -E "Started by|Checking out Revision|F104_|OutOfMemory|tests completed|FAILED|BUILD (SUCCESSFUL|FAILED)|Finished:|Killed|exit code" "$1/builds/$2/log" | tail -40' sh "$JOB" "$n" 2>>"$ERRLOG" | mask
done

sec "9. nginx routes (read-only)"
sudo -n nginx -T 2>/dev/null | grep -n -E 'server_name|location|proxy_pass|well-known|alias|root ' | grep -v '^\s*[0-9]*:\s*#' | head -40

sec "10. Jenkins workspace revision (the host's $SRC is not a git repository)"
req workspace_head docker exec "$JK" git -C "$WORKSPACE" log -1 --format='%H %cI %s'
finish_step
