# shellcheck shell=bash
# Step "domaincheck" (read-only): review material for the INF-003 (S15P31F104-130) admin script
# before anyone runs it with sudo, and the nginx / certificate / DNS state it would change.
#   1. the script: owner, mode, sha256, who can still change it, full text (masked), every path
#      it names, risky commands
#   2. nginx now: config test, loaded files, server names, global names that the repo's
#      ssabangpalbang.conf also defines (a duplicate fails nginx -t)
#   3. certificates, renewal, DNS of the new domain vs the current one, what answers today
# Changes nothing; does not read dot-directories (.ssh etc.) of the home directory.
export LC_ALL=C
SCRIPT=${F104_DOMAIN_SCRIPT:-/home/sangmin-f104/130-apply-ssabangpalbang-kr.sh}
DOMAIN=${F104_NEW_DOMAIN:-ssabangpalbang.kr}
CURRENT=${PUBLIC_URL#https://}

sec "1. the script"
if ! sudo -n test -e "$SCRIPT"; then
  kv SCRIPT_PRESENT "no ($SCRIPT)"
else
  kv SCRIPT_PRESENT yes
  sudo -n test -L "$SCRIPT" && kv SCRIPT_IS_SYMLINK "yes -> $(sudo -n readlink -f "$SCRIPT")"
  kv SCRIPT_FILE "$(sudo -n stat -c 'owner=%U group=%G mode=%a size=%s mtime=%y' "$SCRIPT" | cut -d. -f1)"
  kv SCRIPT_SHA256 "$(sudo -n sha256sum "$SCRIPT" | cut -d' ' -f1)"
  d=$(dirname "$SCRIPT")
  while [ "$d" != / ]; do kv "DIR $d" "$(sudo -n stat -c 'owner=%U group=%G mode=%a' "$d")"; d=$(dirname "$d"); done
  echo "----- BEGIN $SCRIPT (masked, numbered)"
  sudo -n cat "$SCRIPT" | mask | cat -n
  echo "----- END $SCRIPT"
  echo "paths the script names (owner, mode, sha256 of existing files):"
  sudo -n cat "$SCRIPT" | grep -o -E '(/[A-Za-z0-9._@%+-]+)+/?' | grep -v -E '^/(dev|proc)/' | sort -u | head -60 \
    | while read -r p; do
        if sudo -n test -f "$p"; then kv "PATH $p" "file $(sudo -n stat -c 'owner=%U mode=%a size=%s' "$p") sha256=$(sudo -n sha256sum "$p" | cut -c1-16)"
        elif sudo -n test -d "$p"; then kv "PATH $p" "dir $(sudo -n stat -c 'owner=%U mode=%a' "$p")"
        else kv "PATH $p" absent; fi
      done
  echo "commands to review (line: text):"
  sudo -n cat "$SCRIPT" | grep -n -E '\b(curl|wget|eval|source|bash|sh -c|rm|mv|cp|install|ln|chmod|chown|tee|sed -i|systemctl|service|nginx|certbot|docker|crontab|ssh|scp|base64|python3?|perl|git)\b|\.env|letsencrypt|>>?[[:space:]]*/' \
    | mask | sed 's/^/CMD /'
fi
echo "other files next to it (not dot-directories):"
sudo -n find "$(dirname "$SCRIPT")" -maxdepth 2 -not -path '*/.*' -type f 2>/dev/null | head -40 \
  | while read -r f; do kv "FILE $f" "$(sudo -n stat -c 'owner=%U mode=%a size=%s mtime=%y' "$f" | cut -d. -f1) sha256=$(sudo -n sha256sum "$f" | cut -c1-16)"; done

sec "2. nginx now"
kv NGINX_TEST "$(sudo -n nginx -t 2>&1 | tail -1)"
NGINX_T=$(sudo -n nginx -T 2>/dev/null) || req_fail NGINX_T_UNREADABLE "nginx -T"
printf '%s\n' "$NGINX_T" | grep '^# configuration file' | sed 's/^# configuration file /NGINX_FILE /; s/:$//'
ls -l /etc/nginx/sites-enabled/ /etc/nginx/conf.d/ 2>/dev/null | sed 's/^/ENABLED /'
printf '%s\n' "$NGINX_T" | awk '/^# configuration file/ { f = $4 } /^[[:space:]]*(server_name|listen|ssl_certificate)[[:space:]]/ { sub(/^[[:space:]]+/, ""); print "SERVER " f " " $0 }' | sort -u
# Global names the repo's infra/nginx/ssabangpalbang.conf defines: present already = duplicate.
for pat in 'upstream[[:space:]]+ssabangpalbang_backend' 'log_format[[:space:]]+ssabang_safe' 'map[[:space:]].*\$ssabang_connection_upgrade' 'ssl_session_cache[[:space:]]+shared:SSABANG_SSL' "server_name[[:space:]].*\\b${DOMAIN//./\\.}\\b"; do
  n=$(printf '%s\n' "$NGINX_T" | grep -c -E "^[[:space:]]*$pat")
  kv "ALREADY_DEFINED $pat" "$n"
done

sec "3. certificates, DNS, what answers today"
sudo -n certbot certificates 2>/dev/null | grep -E 'Certificate Name|Domains|Expiry' | sed 's/^ */CERT /'
sudo -n ls -1 /etc/letsencrypt/renewal/ 2>/dev/null | sed 's/^/RENEWAL_CONF /'
kv CERTBOT_TIMER "$(systemctl is-enabled certbot.timer 2>/dev/null || systemctl is-enabled snap.certbot.renew.timer 2>/dev/null || echo none)"
systemctl list-timers --all 2>/dev/null | grep -i certbot | sed 's/^/TIMER /'
sudo -n test -d /var/www/certbot && kv ACME_WEBROOT "/var/www/certbot $(sudo -n stat -c 'owner=%U mode=%a' /var/www/certbot)" || kv ACME_WEBROOT absent
kv DNS_NEW "$DOMAIN -> $(getent ahostsv4 "$DOMAIN" | awk '{print $1}' | sort -u | paste -sd, -)"
kv DNS_CURRENT "$CURRENT -> $(getent ahostsv4 "$CURRENT" | awk '{print $1}' | sort -u | paste -sd, -)"
for u in "http://$DOMAIN/.well-known/acme-challenge/f104-probe" "https://$DOMAIN/actuator/health" "$PUBLIC_URL/actuator/health" \
         "$PUBLIC_URL/.well-known/assetlinks.json" "$PUBLIC_URL/account/delete"; do
  kv "HTTP $u" "$(http_code "$u" 10)"
done
kv ACCOUNT_DELETION_PUBLIC_BASE_URL_CONTAINER "$(docker inspect -f '{{range .Config.Env}}{{println .}}{{end}}' "$APP" 2>/dev/null | sed -n 's/^SSABANGPALBANG_ACCOUNT_DELETION_PUBLIC_BASE_URL=//p')"
finish_step
