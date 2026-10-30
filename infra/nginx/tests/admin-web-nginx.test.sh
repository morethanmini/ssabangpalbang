#!/bin/sh
# nginx rehearsal of the admin web snippet (S15P31F104-221 A3, A4). Runs as root in a throwaway
# nginx container; never on a real host:
#   docker run --rm -v "$PWD:/repo:ro" nginx:stable sh /repo/infra/nginx/tests/admin-web-nginx.test.sh
# The live site structure (tests/fixtures/live-site.conf) is served with TLS (self-signed) in front of
# a stub "Spring" on 127.0.0.1:8080 that answers with markers. First without the include line
# (before), then with it (after): I/O matrix A-1..A-7 of the spec, existing paths unchanged, smoke
# script FAIL before / PASS after, install -> rollback without reload.
# Checks are strings evaluated by check(), so variables used only there look unused to shellcheck.
# shellcheck disable=SC2016,SC2034,SC2329
set -u
R=${REPO:-/repo}
SNIPPET=$R/infra/nginx/snippets/ssabangpalbang-admin-web.conf
FIXTURE=$R/infra/nginx/tests/fixtures/live-site.conf
INSTALL=$R/infra/nginx/install-admin-web.sh
SMOKE=$R/infra/scripts/admin-web-smoke.sh
LIVE=/etc/nginx/conf.d/live-site.conf
CERT_DIR=/etc/letsencrypt/live/k15f104.p.ssafy.io
W=$(mktemp -d)
fail=0
check() { if eval "$2"; then echo "PASS $1"; else echo "FAIL $1"; fail=1; fi; }

for f in "$SNIPPET" "$FIXTURE" "$INSTALL" "$SMOKE"; do
    [ -f "$f" ] || { echo "missing $f"; echo 'ADMIN_WEB_NGINX_TEST=FAIL'; exit 1; }
done

# 0. the snippet defines locations only (no global names that could collide with the live file)
check "0 snippet defines no upstream/map/log_format/ssl_session_cache" \
    '[ "$(grep -c -E "upstream|map |log_format|ssl_session_cache" "$SNIPPET")" = 0 ]'
check "0 snippet top level is location blocks only" \
    '[ -z "$(grep -E "^[^[:space:]#}]" "$SNIPPET" | grep -v -E "^location ")" ]'

# --- environment: certificate, certbot options, stub upstream, static files ---------------------
mkdir -p "$CERT_DIR" /etc/nginx/snippets
openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj '/CN=ssabangpalbang.kr' \
    -addext 'subjectAltName=DNS:ssabangpalbang.kr,DNS:k15f104.p.ssafy.io' \
    -keyout "$CERT_DIR/privkey.pem" -out "$CERT_DIR/fullchain.pem" >/dev/null 2>&1 \
    || { echo 'openssl failed'; echo 'ADMIN_WEB_NGINX_TEST=FAIL'; exit 1; }
# like certbot's options-ssl-nginx.conf: its global session cache name must not clash with the snippet
cat > /etc/letsencrypt/options-ssl-nginx.conf <<'EOF'
ssl_session_cache shared:le_nginx_SSL:10m;
ssl_session_timeout 1440m;
ssl_session_tickets off;
ssl_protocols TLSv1.2 TLSv1.3;
ssl_prefer_server_ciphers off;
EOF
install -o root -g root -m 0644 "$SNIPPET" /etc/nginx/snippets/ssabangpalbang-admin-web.conf
rm -f /etc/nginx/conf.d/default.conf
# the image links the logs to the container output; keep them as files so the test output stays readable
rm -f /var/log/nginx/error.log /var/log/nginx/access.log
cat > /etc/nginx/conf.d/stub-spring.conf <<'EOF'
# stand-in for Spring on 127.0.0.1:8080 (markers only)
server {
    listen 127.0.0.1:8080;
    default_type application/json;
    location = /actuator/health { return 200 '{"status":"UP"}'; }
    # like Spring STOMP: a WebSocket handshake is answered 101 and the connection stays open (perl stub below)
    location /ws {
        proxy_pass http://127.0.0.1:8081;
        proxy_http_version 1.1;
        proxy_set_header Upgrade $http_upgrade;
        proxy_set_header Connection "upgrade";
    }
    location ^~ /api/v1/admin/ {
        add_header X-Stub-Real-Ip $http_x_real_ip always;
        add_header X-Stub-Forwarded-For $http_x_forwarded_for always;
        add_header X-Stub-Forwarded-Proto $http_x_forwarded_proto always;
        return 401 '{"code":"AUTH_ACCESS_TOKEN_INVALID","stub":"spring-admin-api"}';
    }
    location /api/ { return 200 '{"stub":"spring-api"}'; }
    location / { return 401 '{"stub":"spring-default"}'; }
}
EOF
mkdir -p /var/www/ssabangpalbang/apartment-images /var/www/ssabangpalbang/app-link-assets/current/.well-known \
    /var/www/ssabangpalbang/app-link-assets/current/share
printf '\211PNG\r\n\032\n' > /var/www/ssabangpalbang/apartment-images/x.png
printf '[]\n' > /var/www/ssabangpalbang/app-link-assets/current/.well-known/assetlinks.json
printf '// stub\n' > /var/www/ssabangpalbang/app-link-assets/current/share/report-open.js
# WebSocket stand-in on 127.0.0.1:8081: answers every handshake 101 and keeps the connection open,
# so curl ends with exit 28 after printing 101 (review m4).
cat > "$W/ws101.pl" <<'EOF'
use strict; use IO::Socket::INET;
$SIG{CHLD} = 'IGNORE';
my $s = IO::Socket::INET->new(LocalAddr => '127.0.0.1', LocalPort => 8081, Listen => 16, ReuseAddr => 1) or die "listen: $!";
while (my $c = $s->accept) {
  if (fork) { close $c; next; }
  while (my $l = <$c>) { last if $l =~ /^\r?\n$/; }
  print $c "HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: s3pPLMBiTxaQ9kYGzzhZRbK+xOo=\r\n\r\n";
  sleep 30; exit 0;
}
EOF
perl "$W/ws101.pl" &
WS_STUB=$!

CA=$CERT_DIR/fullchain.pem
WS_WAIT=2
c() { curl -sS -m 10 --cacert "$CA" --resolve ssabangpalbang.kr:443:127.0.0.1 --resolve k15f104.p.ssafy.io:443:127.0.0.1 "$@"; }
# status code; a failed curl counts as 000 except an accepted upgrade (101, then the time limit)
code() {
    out=$(c -o /dev/null -w '%{http_code}' "$@" 2>/dev/null); rc=$?
    if [ "$rc" != 0 ] && [ "$out" != 101 ]; then out=000; fi
    echo "${out:-000}"
}
fetch() { : > "$W/h"; : > "$W/b"; CODE=$(c -o "$W/b" -D "$W/h" -w '%{http_code}' "$@" 2>/dev/null) || CODE=000; }
hdr() { grep -i "^$1:" "$W/h" | tail -n 1 | cut -d: -f2- | tr -d '\r' | sed 's/^[[:space:]]*//'; }
ws_code() {
    code -H 'Connection: Upgrade' -H 'Upgrade: websocket' -H 'Sec-WebSocket-Version: 13' \
        -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' -m "$WS_WAIT" "$1/ws"
}
K=https://ssabangpalbang.kr
O=https://k15f104.p.ssafy.io
existing_paths() {  # status codes of the paths the change must not touch, both host names
    for h in "$K" "$O"; do
        printf '%s ws=%s health=%s image=%s assetlinks=%s share=%s api=%s account=%s oauth=%s apiadmin=%s other=%s\n' "$h" \
            "$(ws_code "$h")" "$(code "$h/actuator/health")" "$(code "$h/apartment-images/x.png")" \
            "$(code "$h/.well-known/assetlinks.json")" "$(code "$h/share/report-open.js")" \
            "$(code "$h/api/v1/members/me")" "$(code "$h/account/delete")" "$(code "$h/oauth/kakao/callback")" \
            "$(code "$h/api/v1/admin/auth/me")" "$(code "$h/administrator")"
    done
}
worker_pids() {
    for p in /proc/[0-9]*; do
        if tr '\0' ' ' < "$p/cmdline" 2>/dev/null | grep -q '^nginx: worker process'; then echo "${p#/proc/}"; fi
    done | sort | tr '\n' ' '
}
wait_up() { i=0; while [ "$(code "$K/actuator/health")" != 200 ] && [ "$i" -lt 50 ]; do sleep 0.2; i=$((i + 1)); done; }
smoke() {
    ADMIN_WEB_SMOKE_WS_TIMEOUT=$WS_WAIT ADMIN_WEB_SMOKE_CACERT=$CA ADMIN_WEB_SMOKE_RESOLVE='ssabangpalbang.kr:443:127.0.0.1 k15f104.p.ssafy.io:443:127.0.0.1' \
        sh "$SMOKE" "$K" > "$W/smoke" 2>&1
    echo $? > "$W/smoke.rc"
}

# dist NAME: fake build (index.html with noindex, hashed entry script, favicon)
dist() {
    d=$W/dist-$1
    mkdir -p "$d/assets"
    printf '<!doctype html><html><head><meta name="robots" content="noindex, nofollow" />\n<link rel="icon" href="/admin/favicon.png" />\n<script type="module" crossorigin src="/admin/assets/index-%s.js"></script></head><body>release-%s</body></html>\n' "$1" "$1" > "$d/index.html"
    printf 'console.log("release-%s");\n' "$1" > "$d/assets/index-$1.js"
    printf '\211PNG\r\n\032\n' > "$d/favicon.png"
    echo "$d"
}

# --- before: live structure without the include ---------------------------------------------
sed '/ssabangpalbang-admin-web\.conf/d' "$FIXTURE" > "$LIVE"
check "before: nginx -t" 'nginx -t >/dev/null 2>&1'
nginx
wait_up
existing_paths > "$W/before"
fetch "$K/api/v1/admin/auth/me" -H 'X-Real-IP: 203.0.113.9' -H 'X-Forwarded-For: 203.0.113.10'
check "before: live location / passes a client X-Real-IP through (the risk Q3 fixes)" '[ "$(hdr X-Stub-Real-Ip)" = 203.0.113.9 ]'
fetch "$K/admin/"
check "before: /admin/ is Spring's answer" '[ "$CODE" = 401 ] && grep -q spring-default "$W/b"'
smoke
check "A4 smoke without the snippet: FAIL reason=ADMIN_INDEX_STATUS" '[ "$(cat "$W/smoke.rc")" = 1 ] && grep -q "^ADMIN_WEB_SMOKE=FAIL reason=ADMIN_INDEX_STATUS$" "$W/smoke"'

# --- releases R1 then R2 (install script as root), then the include + reload ------------------
D1=$(dist R1); D2=$(dist R2)
sh "$INSTALL" install --dist "$D1" --revision "$(printf '%040d' 0 | tr 0 1)" > "$W/i1" 2>&1
sleep 1
sh "$INSTALL" install --dist "$D2" --revision "$(printf '%040d' 0 | tr 0 2)" > "$W/i2" 2>&1
check "install R1, R2" 'grep -q "^ADMIN_WEB_RESULT=PASS$" "$W/i1" && grep -q "^ADMIN_WEB_RESULT=PASS$" "$W/i2"'

cp "$FIXTURE" "$LIVE"
check "after: nginx -t with the include" 'nginx -t >/dev/null 2>&1'
check "after: nginx -T shows the snippet inside the live file" 'nginx -T 2>/dev/null | grep -q "^location \^~ /admin/assets/ {"'
nginx -s reload
sleep 1
wait_up

# A-1 /admin -> /admin/ keeping the query
fetch "$K/admin?x=1"
check "A-1 /admin?x=1 -> 301 /admin/?x=1" '[ "$CODE" = 301 ] && hdr Location | grep -q -E "^(https://ssabangpalbang\.kr)?/admin/\?x=1$"'
# Q1: the other host name of the same server block is sent to ssabangpalbang.kr
fetch "$O/admin/apartments/12?y=2"
check "Q1 k15f104 /admin/... -> 308 https://ssabangpalbang.kr same path" '[ "$CODE" = 308 ] && [ "$(hdr Location)" = "https://ssabangpalbang.kr/admin/apartments/12?y=2" ]'
fetch "$O/admin"
check "Q1 k15f104 /admin -> 308" '[ "$CODE" = 308 ] && [ "$(hdr Location)" = "https://ssabangpalbang.kr/admin" ]'
fetch "$O/admin/assets/index-R2.js"
check "Q1 k15f104 /admin/assets/ -> 308" '[ "$CODE" = 308 ]'
# A-2 SPA entry
fetch "$K/admin/"
check "A-2 /admin/ 200 text/html index.html with noindex" '[ "$CODE" = 200 ] && hdr Content-Type | grep -q "^text/html" && grep -q "release-R2" "$W/b" && grep -q "content=\"noindex" "$W/b"'
check "A-2 /admin/ headers" '[ "$(hdr Cache-Control)" = no-cache ] && [ "$(hdr X-Frame-Options)" = DENY ] && [ "$(hdr X-Content-Type-Options)" = nosniff ] && [ "$(hdr Referrer-Policy)" = same-origin ] && [ "$(hdr X-Robots-Tag)" = "noindex, nofollow, noarchive" ] && hdr Content-Security-Policy | grep -q "frame-ancestors '"'"'none'"'"'"'
# A-3 deep link / refresh
fetch "$K/admin/apartments/12"
check "A-3 /admin/apartments/12 -> index.html" '[ "$CODE" = 200 ] && grep -q "release-R2" "$W/b" && [ "$(hdr Cache-Control)" = no-cache ]'
fetch "$K/admin/favicon.png"
check "A-3 public file /admin/favicon.png served as is" '[ "$CODE" = 200 ] && hdr Content-Type | grep -q "^image/png"'
# A-4 hashed assets, missing asset 404
fetch "$K/admin/assets/index-R2.js"
check "A-4 asset 200 immutable" '[ "$CODE" = 200 ] && [ "$(hdr Cache-Control)" = "public, max-age=31536000, immutable" ] && grep -q "release-R2" "$W/b"'
fetch "$K/admin/assets/missing.js"
check "A-4 missing asset 404, not index.html" '[ "$CODE" = 404 ] && ! grep -q "release-" "$W/b"'
# A-5 write methods
check "A-5 POST /admin/ 403" '[ "$(code -X POST --data "" "$K/admin/")" = 403 ]'
check "A-5 POST /admin/assets/index-R2.js 403" '[ "$(code -X POST --data "" "$K/admin/assets/index-R2.js")" = 403 ]'
check "A-5 DELETE /admin/x 403" '[ "$(code -X DELETE "$K/admin/x")" = 403 ]'
# A-6 admin API reaches Spring; client address headers overwritten (Q3); not redirected by host
fetch "$K/api/v1/admin/auth/me" -H 'X-Real-IP: 203.0.113.9' -H 'X-Forwarded-For: 203.0.113.10'
check "A-6 /api/v1/admin/auth/me -> Spring 401" '[ "$CODE" = 401 ] && grep -q spring-admin-api "$W/b"'
check "Q3 X-Real-IP and X-Forwarded-For are the client address, not the sent values" '[ "$(hdr X-Stub-Real-Ip)" = 127.0.0.1 ] && [ "$(hdr X-Stub-Forwarded-For)" = 127.0.0.1 ] && [ "$(hdr X-Stub-Forwarded-Proto)" = https ]'
fetch "$O/api/v1/admin/auth/me"
check "A-6 k15f104 admin API not redirected" '[ "$CODE" = 401 ] && grep -q spring-admin-api "$W/b"'
fetch "$K/api/v1/members/me"
check "A-6 other /api/ paths still the live location /" '[ "$CODE" = 200 ] && grep -q spring-api "$W/b"'
# A-7 existing paths unchanged (both host names)
existing_paths > "$W/after"
check "A-7 existing paths unchanged" 'cmp -s "$W/before" "$W/after"'
grep -q 'ws=101 health=200 image=200 assetlinks=200 share=200 api=200 account=401 oauth=401' "$W/after" \
    || { echo "unexpected codes:"; cat "$W/after"; fail=1; }
cat "$W/after" | sed 's/^/  existing: /'

# A4 smoke with the snippet
WS_BEFORE=$(sed -n 's|^https://ssabangpalbang.kr ws=\([0-9]*\) .*|\1|p' "$W/before")
ADMIN_WEB_SMOKE_OTHER_HOST_URL=$O ADMIN_WEB_SMOKE_EXPECT_WS=$WS_BEFORE ADMIN_WEB_SMOKE_APARTMENT_IMAGE=/apartment-images/x.png smoke
check "A4 smoke with the snippet: PASS" '[ "$(cat "$W/smoke.rc")" = 0 ] && grep -q "^ADMIN_WEB_SMOKE=PASS$" "$W/smoke"'
check "A4 smoke keeps the 101 of an accepted /ws upgrade (curl exit 28 after 101, review m4)" \
    '[ "$WS_BEFORE" = 101 ] && grep -q "^WS_UPGRADE_CODE=101$" "$W/smoke" && grep -q "^WS_UPGRADE_UNCHANGED=PASS$" "$W/smoke"'
check "A4 smoke prints no header or cookie values" '! grep -q -i -E "set-cookie|xsrf|cache-control:" "$W/smoke"'
sed 's/^/  smoke: /' "$W/smoke"

# rollback: previous release served at once, no reload (same worker processes)
PIDS=$(worker_pids)
sh "$INSTALL" rollback > "$W/rb" 2>&1
fetch "$K/admin/"
check "rollback: /admin/ is R1 without reload" 'grep -q "^ADMIN_WEB_RESULT=PASS$" "$W/rb" && [ "$CODE" = 200 ] && grep -q "release-R1" "$W/b" && grep -q "/admin/assets/index-R1.js" "$W/b"'
check "rollback: R1 asset 200" '[ "$(code "$K/admin/assets/index-R1.js")" = 200 ]'
check "rollback: nginx not reloaded (same workers)" '[ -n "$PIDS" ] && [ "$(worker_pids)" = "$PIDS" ]'

nginx -s quit 2>/dev/null
kill "$WS_STUB" 2>/dev/null

# the repository reference config (not installed in production) also accepts the include line
REFERENCE=$R/infra/nginx/ssabangpalbang.conf
mkdir -p /etc/letsencrypt/live/ssabangpalbang.kr
cp "$CERT_DIR/fullchain.pem" "$CERT_DIR/privkey.pem" /etc/letsencrypt/live/ssabangpalbang.kr/
rm -f "$LIVE" /etc/nginx/conf.d/stub-spring.conf
cp "$REFERENCE" /etc/nginx/conf.d/reference.conf
check "reference ssabangpalbang.conf includes the snippet once and passes nginx -t" \
    '[ "$(grep -c "include /etc/nginx/snippets/ssabangpalbang-admin-web.conf;" "$REFERENCE")" = 1 ] && nginx -t >/dev/null 2>&1'

rm -rf "$W"
if [ "$fail" = 0 ]; then echo 'ADMIN_WEB_NGINX_TEST=PASS'; else echo 'ADMIN_WEB_NGINX_TEST=FAIL'; fi
exit "$fail"
