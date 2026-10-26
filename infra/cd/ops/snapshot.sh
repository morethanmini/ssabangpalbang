# shellcheck shell=bash
# Step "snapshot": READ-ONLY state of production CD. Changes nothing (no docker/systemctl/nginx
# writes; the DB is read through a read-only session). Prints the CD controller sources and the
# Jenkins job definition (masked) so they can be reviewed and versioned in infra/cd.

sec "0. time/host"; date -Is; hostname; uptime; df -h / | tail -1; free -m | sed -n 2p

sec "1. deploy activity"
deploy_activity || echo NONE

sec "2. systemd units"
for u in f104-auto-deploy.timer f104-auto-deploy.service f104-cd-services-worker.timer f104-cd-services-worker.service; do
  printf '%s active=%s enabled=%s\n' "$u" "$(systemctl is-active "$u" 2>&1)" "$(systemctl is-enabled "$u" 2>&1)"
done
systemctl list-timers --all 2>/dev/null | grep -i f104 || true
for u in f104-auto-deploy.timer f104-auto-deploy.service f104-cd-services-worker.timer f104-cd-services-worker.service; do
  sec "2a. unit $u"; systemctl cat "$u" 2>&1 | mask
done
sec "2b. journal f104-auto-deploy.service (last 200)"
sudo journalctl -u f104-auto-deploy.service -n 200 --no-pager 2>&1 | mask
sec "2c. journal f104-cd-services-worker.service (last 60)"
sudo journalctl -u f104-cd-services-worker.service -n 60 --no-pager 2>&1 | mask

sec "3. CD controller sources (masked)"
for f in /usr/local/sbin/f104-auto-deploy /usr/local/sbin/f104-deploy-app /usr/local/sbin/f104-cd-services-worker \
         /home/ubuntu/.local/bin/f104-compose; do
  echo "----- FILE $f"; sudo stat -c '%U:%G %a %s bytes %y' "$f" 2>&1; sudo sha256sum "$f" 2>&1
  echo "----- BEGIN $f"; sudo cat "$f" 2>&1 | mask; echo "----- END $f"
done
sec "3a. other f104 helpers"; sudo ls -la /usr/local/sbin /usr/local/lib /etc/sudoers.d 2>/dev/null | grep -i f104 || true
for f in $(sudo ls /etc/sudoers.d 2>/dev/null | grep -i f104); do echo "----- /etc/sudoers.d/$f"; sudo cat "/etc/sudoers.d/$f" | mask; done
sec "3b. CD state dir (names only, rehearsal dirs pruned)"
sudo find "$CFG" -maxdepth 3 \( -path "$CFG/cd/db-rehearsal-*" -prune \) -o -print 2>/dev/null | head -100
sudo ls -la "$CFG/cd/approved" 2>&1 | head
for f in $(sudo find "$CFG/cd" -maxdepth 2 -type f \( -name '*.json' -o -name '*manifest*' -o -name '*.state' -o -name 'last*' \) 2>/dev/null | head -20); do
  echo "----- $f"; sudo head -c 3000 "$f" | mask; echo
done

sec "4. containers"
docker ps -a --format '{{.Names}}|{{.Image}}|{{.Status}}' | sort
for c in "$APP" "$AI"; do
  echo "--- $c"
  docker inspect -f 'image_id={{.Image}} config_image={{.Config.Image}} started={{.State.StartedAt}} health={{if .State.Health}}{{.State.Health.Status}}{{end}} restarts={{.RestartCount}}' "$c" 2>&1
  echo "revision=$(image_revision "$(image_id_of "$c")")"
  docker inspect -f '{{index .Config.Labels "com.docker.compose.project.config_files"}}' "$c" 2>&1
  docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$c" 2>/dev/null \
    | grep -E '^(SPRING_PROFILES_ACTIVE|SSABANGPALBANG_MEMBER_PURGE_ENABLED|MEDIA_GATEWAY_ENABLED|SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL)='
done
sec "4a. images"
docker images --format '{{.Repository}}:{{.Tag}}|{{.ID}}|{{.CreatedSince}}' | grep -E 'ssabangpalbang-(backend|ai)|flyway' | head -30
sec "4b. app log (startup/Flyway lines and exception classes only; raw log may hold personal data)"
docker logs --tail 400 "$APP" 2>&1 | grep -a -o -E 'Started [A-Za-z]+ in [0-9.]+ seconds|Current version of schema "[a-z_]+": [0-9.]+|Successfully applied [0-9]+ migrations?|Schema "[a-z_]+" is up to date|Migrating schema "[a-z_]+" to version "[^"]*"|newer than (the )?latest available migration[^.]*' | tail -10
docker logs --tail 400 "$APP" 2>&1 | error_summary 10 | sed 's/^/APP_ERROR /'

sec "5. health"
for u in /actuator/health /account/delete /.well-known/assetlinks.json /v3/api-docs; do
  printf 'public %-30s %s\n' "$u" "$(http_code "$PUBLIC_URL$u")"
done
app_internal_health && echo "APP_INTERNAL_HEALTH=UP" || echo "APP_INTERNAL_HEALTH=NOT_UP"
ai_internal_health && echo "AI_INTERNAL_HEALTH=UP" || echo "AI_INTERNAL_HEALTH=NOT_UP"

sec "6. flyway history (read-only)"
echo "----- BEGIN FLYWAY_TSV"
pg_ro "SELECT version, script, checksum, success FROM flyway_schema_history WHERE version IS NOT NULL ORDER BY installed_rank"
echo "----- END FLYWAY_TSV"

sec "7. jenkins container memory"
docker inspect -f 'mem_limit={{.HostConfig.Memory}} oomkilled={{.State.OOMKilled}} restarts={{.RestartCount}} started={{.State.StartedAt}}' "$JK"
cid=$(docker inspect -f '{{.Id}}' "$JK")
for p in "/sys/fs/cgroup/system.slice/docker-$cid.scope" "/sys/fs/cgroup/docker/$cid"; do
  [ -f "$p/memory.events" ] && { echo "$p"; cat "$p/memory.events"; sed 's/^/memory.peak=/' "$p/memory.peak" 2>/dev/null; }
done
docker stats --no-stream --format '{{.Name}} {{.MemUsage}}' "$JK"

sec "8. jenkins job"
jenkins_builds 10
echo "latest_success=$(latest_success_build)"
sec "8a. job config (masked)"; docker exec "$JK" cat "$JOB/config.xml" 2>&1 | mask
sec "8b. jenkins gradle memory profile"
docker exec "$JK" sh -c 'cat /var/jenkins_home/.gradle/gradle.properties 2>/dev/null; for f in /var/jenkins_home/.gradle/init.d/*; do echo "--- $f"; cat "$f"; done' 2>&1 | mask
for n in $(jenkins_builds 3 | awk '{print $1}'); do
  sec "8c. build #$n key log lines"
  docker exec "$JK" sh -c 'grep -a -n -E "Started by|Checking out Revision|F104_|OutOfMemory|tests completed|FAILED|BUILD (SUCCESSFUL|FAILED)|Finished:|Killed|exit code" "$1/builds/$2/log" | tail -60' sh "$JOB" "$n" 2>&1 | mask
done

sec "9. nginx routes (read-only)"
sudo nginx -T 2>/dev/null | grep -n -E 'server_name|listen|location|proxy_pass|well-known|account|auth_request|alias|root ' | head -80

sec "10. source checkout"
git -C "$SRC" log -1 --format='%H %cI %s' 2>&1
git -C "$SRC" status --short 2>&1 | head -20
kv F104_OPS_RESULT PASS
