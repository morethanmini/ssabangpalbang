# shellcheck shell=bash
# Step "domainapply": apply INF-003 (S15P31F104-130) ssabangpalbang.kr to production nginx with
# the reviewed admin script of 이상민, pinned and wrapped. F104_DOMAIN_MODE=plan (default) changes
# nothing lasting; F104_DOMAIN_MODE=apply changes nginx and certificates.
#
# The script is never run from the home directory. Its exact reviewed bytes (sha256) are copied to
# root-owned /usr/local/lib/f104-ops (0700) and the copy is checked again. Only its own patch_conf
# (PATCH_ONLY=1, on a copy of the site file) is used; the steps around it are done here because the
# script as reviewed (2026-10-27, sha256 8131123b...):
#   - asks Let's Encrypt for the real certificate without a dry run first, and its rollback restores
#     only the nginx file;
#   - creates the app-link directory without current/ and without the share files, owned by the
#     developer account (a non-admin account would decide what the official domain serves at
#     /.well-known/assetlinks.json and in /share/report-open.js). Here the directory is root-owned
#     and the share files come from the CI-verified commit; assetlinks.json is NOT installed: it
#     needs the release signing SHA-256 of the Play app (INF-004/EAS), never a debug or made-up one.
#   plan    pin + verify, candidate site file via patch_conf, diff, the inserted block must sit in
#           the 443 server, nginx -t with the candidate (original restored at once), current state
#   apply   under the CD release lock: back up /etc/nginx and /etc/letsencrypt (root-only), install
#           the candidate, nginx -t, reload, share files, certbot dry run, the script's own certbot
#           command (one certificate for both names: they share one server block), nginx -t,
#           reload, verify both domains, HTTP->HTTPS, /ws handshake unchanged, certificate names
#           and renewal dry run. Any failure restores the original site file and reloads nginx.
export LC_ALL=C
MODE=${F104_DOMAIN_MODE:-plan}
SCRIPT_SRC=${F104_DOMAIN_SCRIPT:-/home/sangmin-f104/130-apply-ssabangpalbang-kr.sh}
REVIEWED_SHA=${F104_DOMAIN_SCRIPT_SHA256:-8131123b0dd7c8235c19dbff6dfa63ac090a45b51beee1199cdcf59c32827da9}
PIN_DIR=${F104_PIN_DIR:-/usr/local/lib/f104-ops}
PINNED=$PIN_DIR/130-apply-ssabangpalbang-kr.sh
SITE=${F104_NGINX_SITE:-/etc/nginx/sites-available/ssabangpalbang-f104}
NEW=ssabangpalbang.kr
OLD=${PUBLIC_URL#https://}
ASSETS=${F104_APP_LINK_ROOT:-/var/www/ssabangpalbang/app-link-assets}/current
TS=$(date -u +%Y%m%dT%H%M%SZ)
BK=${F104_DOMAIN_BACKUP_DIR:-/root/f104-domain-$TS}
LOGD=$OPS_STATE/domain-$TS
mkdir -p "$LOGD" || fail WORKDIR_CREATE_FAILED "$LOGD"
case "$MODE" in plan|apply) ;; *) fail INVALID_MODE "$MODE" ;; esac
kv DOMAIN_MODE "$MODE"

ws_code() {  # WebSocket upgrade answer of $1/ws (compared before/after, never expected to change)
  local c
  c=$(curl -s -o /dev/null -m 10 -w '%{http_code}' -H 'Connection: Upgrade' -H 'Upgrade: websocket' \
        -H 'Sec-WebSocket-Version: 13' -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' "$1/ws" 2>/dev/null)
  echo "${c:-000}"
}
site_restore() {  # original site file back, test, reload
  sudo -n cp -p "$BK/site.orig" "$SITE" && sudo -n nginx -t >/dev/null 2>&1 && sudo -n systemctl reload nginx
}

sec "1. precheck"
# A pending app release does not conflict with nginx/certificates; only a release running at the
# same moment does, and apply holds the CD lock for that (2026-10-27: frequent develop merges kept a
# release pending, so "no release pending" almost never held).
if release_pending; then
  kv RELEASE_STATE "#$BUILD $SHA pending (apply waits for the CD lock and holds it; the release follows afterwards)"
fi
kv PRODUCTION "app=$APP_REV latest_success=#$BUILD $SHA"
[[ "$APP_REV" =~ ^[0-9a-f]{40}$ ]] || fail PRODUCTION_REVISION_UNKNOWN "$APP_REV"
sudo -n test -f "$SCRIPT_SRC" || fail SCRIPT_MISSING "$SCRIPT_SRC"
kv SCRIPT_SHA256 "$(sudo -n sha256sum "$SCRIPT_SRC" | cut -d' ' -f1)"
[ "$(sudo -n sha256sum "$SCRIPT_SRC" | cut -d' ' -f1)" = "$REVIEWED_SHA" ] \
  || fail SCRIPT_CHANGED_SINCE_REVIEW "reviewed $REVIEWED_SHA; send the new version for review"
sudo -n grep -q "server_name $OLD;" "$SITE" || fail SITE_NOT_AS_REVIEWED "$SITE has no 'server_name $OLD;'"
if sudo -n grep -q "$NEW" "$SITE"; then
  kv SITE_STATE "already mentions $NEW"
  [ "$MODE" = plan ] || fail ALREADY_APPLIED_OR_PARTIAL "$SITE already mentions $NEW: inspect before applying again"
fi
[ "$(getent ahostsv4 "$NEW" | awk '{print $1}' | sort -u | paste -sd, -)" = "$(getent ahostsv4 "$OLD" | awk '{print $1}' | sort -u | paste -sd, -)" ] \
  || fail DNS_NOT_ON_THIS_HOST "$NEW does not resolve to the address of $OLD"
kv DNS "$NEW and $OLD -> $(getent ahostsv4 "$NEW" | awk '{print $1}' | sort -u | paste -sd, -)"
WS_BEFORE=$(ws_code "$PUBLIC_URL")
kv BASELINE "$OLD health=$(http_code "$PUBLIC_URL/actuator/health") account_delete=$(http_code "$PUBLIC_URL/account/delete") ws=$WS_BEFORE"
echo "----- current $SITE"
sudo -n cat "$SITE" | mask
echo "----- end"

sec "2. pin the reviewed script and build the candidate site file"
sudo -n install -d -o root -g root -m 0700 "$PIN_DIR" "$BK" || fail PIN_DIR_FAILED
sudo -n install -o root -g root -m 0700 "$SCRIPT_SRC" "$PINNED" || fail PIN_FAILED
[ "$(sudo -n sha256sum "$PINNED" | cut -d' ' -f1)" = "$REVIEWED_SHA" ] || fail PINNED_COPY_DIFFERS "the file changed while it was copied"
kv PINNED "$PINNED $(sudo -n stat -c 'owner=%U mode=%a' "$PINNED") sha256=$REVIEWED_SHA"
sudo -n cp -p "$SITE" "$BK/site.orig" && sudo -n cp -p "$SITE" "$BK/site.candidate" || fail BACKUP_FAILED
sudo -n env PATCH_ONLY=1 CONF="$BK/site.candidate" bash "$PINNED" > "$LOGD/patch.out" 2>&1 || {
  tail -3 "$LOGD/patch.out" 2>/dev/null | mask; fail PATCH_CONF_FAILED "the script's patch_conf did not find the 443 'location / {'"; }
echo "----- diff (current -> candidate)"
sudo -n diff -u "$BK/site.orig" "$BK/site.candidate" | mask
echo "----- end"
# The inserted locations must be in the server block that listens on 443, exactly once.
PLACEMENT=$(sudo -n cat "$BK/site.candidate" | awk '
  /^[[:space:]]*server[[:space:]]*\{/ && depth == 0 { inblk = 1; has443 = 0; hasLinks = 0 }
  { line = $0; sub(/#.*/, "", line); n = gsub(/\{/, "{", line); m = gsub(/\}/, "}", line) }
  inblk && /listen[[:space:]]+443/ { has443 = 1 }
  inblk && /location = \/\.well-known\/assetlinks\.json/ { hasLinks++ }
  { depth += n - m; if (inblk && depth == 0) { if (hasLinks) print (has443 ? "IN_443_BLOCK" : "NOT_IN_443_BLOCK") " count=" hasLinks; inblk = 0 } }')
kv SNIPPET_PLACEMENT "${PLACEMENT:-NOT_FOUND}"
[ "$PLACEMENT" = "IN_443_BLOCK count=1" ] || fail SNIPPET_MISPLACED "${PLACEMENT:-NOT_FOUND}"
kv SERVER_NAMES "$(sudo -n grep -c "server_name $OLD $NEW;" "$BK/site.candidate") of $(sudo -n grep -c "server_name $OLD;" "$BK/site.orig") server_name lines extended"
# nginx -t with the candidate in place, then the original back at once (no reload in between).
sudo -n cp "$BK/site.candidate" "$SITE"
NGINX_T=$(sudo -n nginx -t 2>&1); NGINX_RC=$?
sudo -n cp -p "$BK/site.orig" "$SITE"
kv CANDIDATE_NGINX_TEST "$(printf '%s' "$NGINX_T" | tail -1)"
[ "$NGINX_RC" = 0 ] || fail CANDIDATE_NGINX_TEST_FAILED "$(printf '%s' "$NGINX_T" | grep -m1 emerg | mask)"
sudo -n cmp -s "$BK/site.orig" "$SITE" || fail SITE_RESTORE_FAILED "$SITE"
kv CERTBOT "$(sudo -n certbot --version 2>&1 | tail -1) timer=$(systemctl is-enabled certbot.timer 2>/dev/null)"
if [ "$MODE" = plan ]; then
  kv PLAN "candidate valid; production unchanged (pinned copy and backup dir $BK kept, root-only)"
  kv F104_OPS_RESULT PASS
  exit 0
fi

sec "3. apply (under the CD release lock)"
# Wait (up to 45 min) for a running release to finish, then hold the lock: the timer's runs skip
# until the change is verified; a pending release follows afterwards.
F104_LOCK_WAIT_SECONDS=${F104_LOCK_WAIT_SECONDS:-2700} hold_release_lock "$LOGD/lock-held"   || fail RELEASE_LOCK_BUSY "a release held the CD lock for ${F104_LOCK_WAIT_SECONDS:-2700}s; nothing changed"
kv RELEASE_LOCK "HELD (app=$(image_revision "$(image_id_of "$APP")"))"
abort() {  # $1 reason, $2 detail
  site_restore && kv ROLLBACK "PASS (original $SITE restored, nginx reloaded)" || kv ROLLBACK "FAIL (restore $BK/site.orig by hand)"
  kv OLD_DOMAIN_AFTER_ROLLBACK "health=$(http_code "$PUBLIC_URL/actuator/health") ws=$(ws_code "$PUBLIC_URL")"
  unlock_release
  fail "$1" "$2"
}
NGINX_DIR=${F104_NGINX_DIR:-/etc/nginx}; LE_DIR=${F104_LETSENCRYPT_DIR:-/etc/letsencrypt}
sudo -n tar -czf "$BK/etc-nginx.tgz" -C "$(dirname "$NGINX_DIR")" "$(basename "$NGINX_DIR")" \
  && sudo -n tar -czf "$BK/etc-letsencrypt.tgz" -C "$(dirname "$LE_DIR")" "$(basename "$LE_DIR")" \
  || { unlock_release; fail BACKUP_FAILED "/etc/nginx, /etc/letsencrypt"; }
kv BACKUP "$BK (root 0700: etc-nginx.tgz, etc-letsencrypt.tgz with private keys, site.orig)"
sudo -n cp "$BK/site.candidate" "$SITE" && sudo -n nginx -t >/dev/null 2>&1 && sudo -n systemctl reload nginx \
  || abort NGINX_RELOAD_FAILED "candidate"
kv NGINX_CANDIDATE RELOADED
# Share files from the CI-verified commit production runs; root-owned. assetlinks.json is left out.
STAGE=$(mktemp -d)
docker exec "$JK" git -C "$WORKSPACE" archive "$APP_REV" infra/nginx/www/share 2>>"$ERRLOG" | tar -x -C "$STAGE" 2>>"$ERRLOG" \
  && [ -s "$STAGE/infra/nginx/www/share/report-open.js" ] || { rm -rf "$STAGE"; abort SHARE_FILES_UNAVAILABLE "infra/nginx/www/share at $APP_REV"; }
sudo -n install -d -o root -g root -m 0755 "$ASSETS" "$ASSETS/share" || { rm -rf "$STAGE"; abort ASSET_DIR_FAILED "$ASSETS"; }
for f in report-open.js report.webmanifest; do
  sudo -n install -o root -g root -m 0644 "$STAGE/infra/nginx/www/share/$f" "$ASSETS/share/$f" || { rm -rf "$STAGE"; abort ASSET_INSTALL_FAILED "$f"; }
done
rm -rf "$STAGE"
kv SHARE_FILES "$ASSETS/share/{report-open.js,report.webmanifest} root 0644 from the running revision $APP_REV"
kv OLD_DOMAIN_AFTER_RELOAD "health=$(http_code "$PUBLIC_URL/actuator/health") share_js=$(http_code "$PUBLIC_URL/share/report-open.js") ws=$(ws_code "$PUBLIC_URL")"
[ "$(http_code "$PUBLIC_URL/actuator/health")" = 200 ] || abort OLD_DOMAIN_BROKEN_AFTER_RELOAD "health"
# Let's Encrypt staging first: proves the HTTP-01 challenge for both names without a real certificate.
sudo -n certbot certonly --nginx --dry-run --non-interactive --cert-name "$NEW" -d "$NEW" -d "$OLD" > "$LOGD/certbot-dry.out" 2>&1 \
  || { tail -5 "$LOGD/certbot-dry.out" | mask; abort CERT_DRY_RUN_FAILED "certbot --dry-run (no real certificate requested)"; }
kv CERTBOT_DRY_RUN PASS
# The reviewed script's own certbot command (line 124).
sudo -n certbot --nginx --non-interactive --redirect --cert-name "$NEW" -d "$NEW" -d "$OLD" > "$LOGD/certbot.out" 2>&1 \
  || { tail -5 "$LOGD/certbot.out" | mask; abort CERT_ISSUE_FAILED "certbot --nginx"; }
sudo -n nginx -t >/dev/null 2>&1 && sudo -n systemctl reload nginx || abort NGINX_AFTER_CERTBOT_FAILED "nginx -t"
kv CERTIFICATE "$(sudo -n certbot certificates --cert-name "$NEW" 2>/dev/null | grep -E 'Domains|Expiry' | sed 's/^ *//' | paste -sd' ' -)"

sec "4. verify"
verify() {
  local f=""
  [ "$(http_code "https://$NEW/actuator/health")" = 200 ] || f="$f NEW_HEALTH"
  [ "$(http_code "https://$NEW/account/delete")" = 200 ] || f="$f NEW_ACCOUNT_DELETE"
  case "$(http_code "http://$NEW/actuator/health")" in 301|302|307|308) ;; *) f="$f NEW_HTTP_REDIRECT" ;; esac
  [ "$(http_code "$PUBLIC_URL/actuator/health")" = 200 ] || f="$f OLD_HEALTH"
  [ "$(http_code "$PUBLIC_URL/account/delete")" = 200 ] || f="$f OLD_ACCOUNT_DELETE"
  [ "$(ws_code "$PUBLIC_URL")" = "$WS_BEFORE" ] || f="$f OLD_WS_CHANGED"
  [ "$(http_code "https://$NEW/share/report-open.js")" = 200 ] || f="$f NEW_SHARE_JS"
  echo "$f"
}
FAILS=$(verify)
for u in "https://$NEW/actuator/health" "https://$NEW/account/delete" "http://$NEW/actuator/health" "$PUBLIC_URL/actuator/health" \
         "https://$NEW/share/report-open.js" "https://$NEW/share/report.webmanifest" "https://$NEW/open/report/1" "https://$NEW/.well-known/assetlinks.json"; do
  kv "HTTP $u" "$(http_code "$u")"
done
kv WS "$OLD before=$WS_BEFORE after=$(ws_code "$PUBLIC_URL") $NEW=$(ws_code "https://$NEW")"
kv TLS "$(echo | openssl s_client -servername "$NEW" -connect 127.0.0.1:443 2>/dev/null | openssl x509 -noout -enddate -ext subjectAltName 2>/dev/null | tr '\n' ' ')"
[ -z "$FAILS" ] || abort DOMAIN_VERIFY_FAILED "$FAILS"
sudo -n certbot renew --dry-run --cert-name "$NEW" > "$LOGD/renew-dry.out" 2>&1 && kv RENEWAL_DRY_RUN PASS \
  || { kv RENEWAL_DRY_RUN FAIL; tail -3 "$LOGD/renew-dry.out" | mask; }
kv CERTBOT_TIMER "$(systemctl is-enabled certbot.timer 2>/dev/null)/$(systemctl is-active certbot.timer 2>/dev/null)"
unlock_release
kv APP_LINKS "NOT_COMPLETE: /.well-known/assetlinks.json is 404 until the release signing SHA-256 of the Play app is installed (infra/nginx/install-app-link-assets.sh)"
kv DOMAIN_APPLIED "https://$NEW serves HTTPS; $OLD unchanged; backups in $BK"
kv F104_OPS_RESULT PASS
