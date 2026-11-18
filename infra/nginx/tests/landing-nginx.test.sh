#!/bin/sh
# nginx rehearsal of the landing page snippet (S15P31F104-292). Runs as root in a throwaway nginx
# container; never on a real host:
#   docker run --rm -v "$PWD:/repo:ro" nginx:stable sh /repo/infra/nginx/tests/landing-nginx.test.sh
# The live site structure (tests/fixtures/live-site.conf, admin web include already present) is served
# with TLS (self-signed) in front of a stub "Spring" on 127.0.0.1:8080. First as it is today (before),
# then with the landing include added right before the admin web include (after): "/" and /landing/*
# on both host names, existing paths unchanged, install -> second install -> rollback without reload,
# and the install script's check rules.
# Checks are strings evaluated by check(), so variables used only there look unused to shellcheck.
# shellcheck disable=SC2016,SC2034,SC2329
set -u
R=${REPO:-/repo}
SNIPPET=$R/infra/nginx/snippets/ssabangpalbang-landing.conf
ADMIN_SNIPPET=$R/infra/nginx/snippets/ssabangpalbang-admin-web.conf
FIXTURE=$R/infra/nginx/tests/fixtures/live-site.conf
INSTALL=$R/infra/nginx/install-landing.sh
PAGE=$R/infra/nginx/www/landing
LIVE=/etc/nginx/conf.d/live-site.conf
CERT_DIR=/etc/letsencrypt/live/k15f104.p.ssafy.io
W=$(mktemp -d)
fail=0
check() { if eval "$2"; then echo "PASS $1"; else echo "FAIL $1"; fail=1; fi; }

for f in "$SNIPPET" "$ADMIN_SNIPPET" "$FIXTURE" "$INSTALL" "$PAGE/index.html"; do
    [ -f "$f" ] || { echo "missing $f"; echo 'LANDING_NGINX_TEST=FAIL'; exit 1; }
done

# 0. the snippet defines locations only, and only "/" and "/landing/"
check "0 snippet defines no upstream/map/log_format/ssl_session_cache" \
    '[ "$(grep -c -E "upstream|map |log_format|ssl_session_cache" "$SNIPPET")" = 0 ]'
check "0 snippet top level is exactly: location = / and location ^~ /landing/" \
    '[ "$(grep -E "^[^[:space:]#}]" "$SNIPPET" | tr "\n" "|")" = "location = / {|location ^~ /landing/ {|" ]'

# 1. install script check rules on the real page and on broken copies
sh "$INSTALL" check > "$W/c0" 2>&1
check "1 check: repository page PASS" 'grep -q "^LANDING_RESULT=PASS$" "$W/c0"'
bad() {  # NAME: copy of the page to break
    rm -rf "$W/bad-$1"; cp -R "$PAGE" "$W/bad-$1"; echo "$W/bad-$1"
}
B=$(bad script); printf '<script>alert(1)</script>\n' >> "$B/index.html"
sh "$INSTALL" check --src "$B" > "$W/c1" 2>&1
check "1 check: inline script FAIL" 'grep -q "^LANDING_CHECK_FAILED: inline-script index.html$" "$W/c1" && grep -q "^LANDING_RESULT=FAIL$" "$W/c1"'
B=$(bad missing); rm -f "$B/landing.js"
sh "$INSTALL" check --src "$B" > "$W/c2" 2>&1
check "1 check: referenced file missing FAIL" 'grep -q "^LANDING_CHECK_FAILED: referenced-file-missing landing.js$" "$W/c2"'
B=$(bad font); rm -f "$B/fonts/wanted-sans.woff2"
sh "$INSTALL" check --src "$B" > "$W/c-font" 2>&1
check "1 check: missing preloaded font FAIL" 'grep -q "^LANDING_CHECK_FAILED: referenced-file-missing fonts/wanted-sans.woff2$" "$W/c-font"'
B=$(bad fontname); touch "$B/fonts/not-in-release.woff2"
sh "$INSTALL" check --src "$B" > "$W/c-fontname" 2>&1
check "1 check: unlisted font FAIL" 'grep -q "^LANDING_CHECK_FAILED: file-type-not-allowed fonts/not-in-release.woff2$" "$W/c-fontname"'
B=$(bad external); sed -i 's|src="/landing/landing.js"|src="https://example.test/x.js"|' "$B/index.html"
sh "$INSTALL" check --src "$B" > "$W/c3" 2>&1
check "1 check: external script FAIL" 'grep -q "^LANDING_CHECK_FAILED: src-outside-landing index.html$" "$W/c3"'
B=$(bad link); ln -s /etc/passwd "$B/passwd.png"
sh "$INSTALL" check --src "$B" > "$W/c4" 2>&1
check "1 check: symlink FAIL" 'grep -q "^LANDING_CHECK_FAILED: not-regular-file passwd.png$" "$W/c4"'
B=$(bad env); printf 'X=1\n' > "$B/.env"
sh "$INSTALL" check --src "$B" > "$W/c5" 2>&1
check "1 check: dotfile FAIL" 'grep -q "^LANDING_CHECK_FAILED: dotfile .env$" "$W/c5"'
sh "$INSTALL" install --revision nothex > "$W/c6" 2>&1
check "1 install: bad revision FAIL" 'grep -q "^LANDING_FAIL_REASON=REVISION_INVALID$" "$W/c6"'
LANDING_ROOT=/tmp/elsewhere sh "$INSTALL" install --revision "$(printf '%040d' 0)" > "$W/c7" 2>&1
check "1 install: root not ending with /landing FAIL" 'grep -q "^LANDING_FAIL_REASON=ROOT_INVALID$" "$W/c7"'

# --- environment: certificate, certbot options, stub upstream, static files ---------------------
mkdir -p "$CERT_DIR" /etc/nginx/snippets
openssl req -x509 -newkey rsa:2048 -nodes -days 2 -subj '/CN=ssabangpalbang.kr' \
    -addext 'subjectAltName=DNS:ssabangpalbang.kr,DNS:k15f104.p.ssafy.io' \
    -keyout "$CERT_DIR/privkey.pem" -out "$CERT_DIR/fullchain.pem" >/dev/null 2>&1 \
    || { echo 'openssl failed'; echo 'LANDING_NGINX_TEST=FAIL'; exit 1; }
cat > /etc/letsencrypt/options-ssl-nginx.conf <<'EOF'
ssl_session_cache shared:le_nginx_SSL:10m;
ssl_session_timeout 1440m;
ssl_session_tickets off;
ssl_protocols TLSv1.2 TLSv1.3;
ssl_prefer_server_ciphers off;
EOF
install -o root -g root -m 0644 "$ADMIN_SNIPPET" /etc/nginx/snippets/ssabangpalbang-admin-web.conf
install -o root -g root -m 0644 "$SNIPPET" /etc/nginx/snippets/ssabangpalbang-landing.conf
rm -f /etc/nginx/conf.d/default.conf /var/log/nginx/error.log /var/log/nginx/access.log
cat > /etc/nginx/conf.d/stub-spring.conf <<'EOF'
# stand-in for Spring on 127.0.0.1:8080 (markers only)
server {
    listen 127.0.0.1:8080;
    default_type application/json;
    location = /actuator/health { return 200 '{"status":"UP"}'; }
    location ^~ /api/v1/admin/ { return 401 '{"stub":"spring-admin-api"}'; }
    location /api/ { return 200 '{"stub":"spring-api"}'; }
    location / { return 401 '{"stub":"spring-default"}'; }
}
EOF
mkdir -p /var/www/ssabangpalbang/apartment-images /var/www/ssabangpalbang/app-link-assets/current/.well-known \
    /var/www/ssabangpalbang/app-link-assets/current/share
printf '\211PNG\r\n\032\n' > /var/www/ssabangpalbang/apartment-images/x.png
printf '[]\n' > /var/www/ssabangpalbang/app-link-assets/current/.well-known/assetlinks.json
printf '// stub\n' > /var/www/ssabangpalbang/app-link-assets/current/share/report-open.js

CA=$CERT_DIR/fullchain.pem
c() { curl -sS -m 10 --cacert "$CA" --resolve ssabangpalbang.kr:443:127.0.0.1 --resolve k15f104.p.ssafy.io:443:127.0.0.1 "$@"; }
code() { out=$(c -o /dev/null -w '%{http_code}' "$@" 2>/dev/null) || out=000; echo "${out:-000}"; }
fetch() { : > "$W/h"; : > "$W/b"; CODE=$(c -o "$W/b" -D "$W/h" -w '%{http_code}' "$@" 2>/dev/null) || CODE=000; }
hdr() { grep -i "^$1:" "$W/h" | tail -n 1 | cut -d: -f2- | tr -d '\r' | sed 's/^[[:space:]]*//'; }
K=https://ssabangpalbang.kr
O=https://k15f104.p.ssafy.io
existing_paths() {  # status codes of the paths the change must not touch, both host names
    for h in "$K" "$O"; do
        printf '%s health=%s image=%s assetlinks=%s share=%s api=%s account=%s oauth=%s apiadmin=%s report=%s open=%s rules=%s other=%s\n' "$h" \
            "$(code "$h/actuator/health")" "$(code "$h/apartment-images/x.png")" \
            "$(code "$h/.well-known/assetlinks.json")" "$(code "$h/share/report-open.js")" \
            "$(code "$h/api/v1/members/me")" "$(code "$h/account/delete")" "$(code "$h/oauth/kakao/callback")" \
            "$(code "$h/api/v1/admin/auth/me")" "$(code "$h/report/12")" "$(code "$h/open/report/12")" \
            "$(code "$h/community-rules")" "$(code "$h/landing-other")"
    done
}
worker_pids() {
    for p in /proc/[0-9]*; do
        if tr '\0' ' ' < "$p/cmdline" 2>/dev/null | grep -q '^nginx: worker process'; then echo "${p#/proc/}"; fi
    done | sort | tr '\n' ' '
}
wait_up() { i=0; while [ "$(code "$K/actuator/health")" != 200 ] && [ "$i" -lt 50 ]; do sleep 0.2; i=$((i + 1)); done; }

# --- before: the live structure as it is today (no landing include) ------------------------------
cp "$FIXTURE" "$LIVE"
check "before: nginx -t" 'nginx -t >/dev/null 2>&1'
nginx
wait_up
existing_paths > "$W/before"
fetch "$K/"
check "before: / is Spring's answer (401)" '[ "$CODE" = 401 ] && grep -q spring-default "$W/b"'
check "before: /landing/landing.css is Spring's answer (401)" '[ "$(code "$K/landing/landing.css")" = 401 ]'

# --- release R1 (the repository page), then the include + reload --------------------------------
sh "$INSTALL" install --revision "$(printf '%040d' 0 | tr 0 1)" > "$W/i1" 2>&1
check "install R1" 'grep -q "^LANDING_RESULT=PASS$" "$W/i1"'
check "install R1: files root-owned 0644, RELEASE lists sha256" \
    '[ "$(stat -c "%U %a" /var/www/ssabangpalbang/landing/current/landing/index.html)" = "root 644" ] && grep -q " index.html$" /var/www/ssabangpalbang/landing/current/RELEASE'

sed 's|^\( *\)include /etc/nginx/snippets/ssabangpalbang-admin-web.conf;.*|\1include /etc/nginx/snippets/ssabangpalbang-landing.conf;  # S15P31F104-292 landing page\n&|' "$FIXTURE" > "$LIVE"
check "after: live file has the landing include once, before location /" \
    '[ "$(grep -c "ssabangpalbang-landing.conf" "$LIVE")" = 1 ] && [ "$(grep -n "ssabangpalbang-landing.conf" "$LIVE" | cut -d: -f1)" -lt "$(grep -n "^    location / {" "$LIVE" | head -n 1 | cut -d: -f1)" ]'
check "after: nginx -t with the include" 'nginx -t >/dev/null 2>&1'
nginx -s reload
sleep 1
wait_up

fetch "$K/"
check "after: / is the landing page (200 text/html)" '[ "$CODE" = 200 ] && grep -q "<title>싸방팔방</title>" "$W/b" && hdr Content-Type | grep -q "^text/html"'
check "after: / body is the repository index.html" 'cmp -s "$W/b" "$PAGE/index.html"'
check "after: / headers (no-cache, nosniff, DENY, CSP script-src self)" \
    '[ "$(hdr Cache-Control)" = no-cache ] && [ "$(hdr X-Content-Type-Options)" = nosniff ] && [ "$(hdr X-Frame-Options)" = DENY ] && hdr Content-Security-Policy | grep -q "script-src .self.;"'
check "after: /?utm=x is the landing page too" '[ "$(code "$K/?utm=x")" = 200 ]'
check "after: font CSP is same-origin only" 'hdr Content-Security-Policy | grep -Fq "font-src '\''self'\'';" && ! hdr Content-Security-Policy | grep -Eq "googleapis|gstatic"'
check "after: POST / is refused (403)" '[ "$(code -X POST "$K/")" = 403 ]'
# every file the page references is served
refs=$(grep -o -E '(src|href)="/landing/[^"]*"' "$PAGE/index.html" | sed -E 's/^(src|href)="//; s/"$//' | sort -u)
bad_refs=
for ref in $refs; do [ "$(code "$K$ref")" = 200 ] || bad_refs="$bad_refs $ref"; done
check "after: all $(echo "$refs" | wc -l | tr -d ' ') referenced /landing/ files are 200" '[ -n "$refs" ] && [ -z "$bad_refs" ]'
fetch "$K/landing/landing.css"
check "after: css is text/css, cached 1h" 'hdr Content-Type | grep -q "^text/css" && hdr Cache-Control | grep -q "max-age=3600"'
for font in wanted-sans gmarket-sans-bold; do
    fetch "$K/landing/fonts/$font.woff2"
    check "after: $font served as WOFF2 with correct bytes" '[ "$CODE" = 200 ] && [ "$(hdr Content-Type)" = font/woff2 ] && [ "$(head -c 4 "$W/b")" = wOF2 ] && cmp -s "$W/b" "$PAGE/fonts/$font.woff2"'
done
fetch "$K/landing/img/palbang.png"
check "after: image is image/png and identical to the repository file" 'hdr Content-Type | grep -q "^image/png" && cmp -s "$W/b" "$PAGE/img/palbang.png"'
check "after: missing /landing file is 404, not the page" '[ "$(code "$K/landing/none.png")" = 404 ]'
check "after: /landing/../ traversal does not leave the release" '[ "$(code --path-as-is "$K/landing/../RELEASE")" != 200 ]'
check "after: RELEASE is not served" '[ "$(code "$K/RELEASE")" = 401 ] && [ "$(code "$K/landing/RELEASE")" = 404 ]'
fetch "$O/"
check "after: other host / goes to ssabangpalbang.kr (308)" '[ "$CODE" = 308 ] && [ "$(hdr Location)" = "https://ssabangpalbang.kr/" ]'
fetch "$O/landing/landing.css"
check "after: other host /landing/* goes to ssabangpalbang.kr (308)" '[ "$CODE" = 308 ] && [ "$(hdr Location)" = "https://ssabangpalbang.kr/landing/landing.css" ]'

existing_paths > "$W/after"
check "after: existing paths answer exactly as before on both hosts" 'cmp -s "$W/before" "$W/after"'
[ "$fail" = 0 ] || { echo '--- before'; cat "$W/before"; echo '--- after'; cat "$W/after"; }
check "after: /admin/ still handled by the admin web snippet (not Spring, not landing)" '[ "$(code "$K/admin/")" != 401 ] && [ "$(code "$K/admin/")" != 200 ]'

# --- release R2, rollback, without reload ----------------------------------------------------------
PIDS=$(worker_pids)
cp -R "$PAGE" "$W/r2"
sed -i 's|<title>싸방팔방</title>|<title>싸방팔방 R2</title>|' "$W/r2/index.html"
sleep 1
sh "$INSTALL" install --src "$W/r2" --revision "$(printf '%040d' 0 | tr 0 2)" > "$W/i2" 2>&1
fetch "$K/"
check "install R2: / is R2 without reload" 'grep -q "^LANDING_RESULT=PASS$" "$W/i2" && grep -q "<title>싸방팔방 R2</title>" "$W/b"'
sh "$INSTALL" status > "$W/st" 2>&1
check "status: current R2, previous R1, 2 releases" 'grep -q "^LANDING_REVISION=222222222222$" "$W/st" && grep -q "^LANDING_RELEASES=2$" "$W/st" && grep -q "^LANDING_RESULT=PASS$" "$W/st"'
sh "$INSTALL" rollback > "$W/rb" 2>&1
fetch "$K/"
check "rollback: / is R1 again without reload" 'grep -q "^LANDING_RESULT=PASS$" "$W/rb" && grep -q "<title>싸방팔방</title>" "$W/b"'
check "rollback: nginx not reloaded (same workers)" '[ -n "$PIDS" ] && [ "$(worker_pids)" = "$PIDS" ]'

# --- removing the include restores today's behaviour (rollback of the nginx change) ---------------
cp "$FIXTURE" "$LIVE"
nginx -t >/dev/null 2>&1 && nginx -s reload
sleep 1
wait_up
check "include removed: / is Spring's answer again (401)" '[ "$(code "$K/")" = 401 ]'

nginx -s quit 2>/dev/null
rm -rf "$W"
if [ "$fail" = 0 ]; then echo 'LANDING_NGINX_TEST=PASS'; else echo 'LANDING_NGINX_TEST=FAIL'; fi
exit "$fail"
