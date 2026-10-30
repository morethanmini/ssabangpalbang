#!/bin/sh
# S15P31F104-221 (INF-007) admin web smoke test. Read-only: GET requests, plus one POST to /admin/
# that nginx must refuse (403) and that is only sent once /admin/ is known to be the static site.
# Sends no cookie or token and prints no header value, cookie or body: KEY=VALUE lines only.
#
#   sh infra/scripts/admin-web-smoke.sh https://ssabangpalbang.kr
#
# Optional environment:
#   ADMIN_WEB_SMOKE_OTHER_HOST_URL   e.g. https://k15f104.p.ssafy.io: its /admin/ must be 308 to BASE_URL/admin/
#   ADMIN_WEB_SMOKE_EXPECT_WS        /ws upgrade status recorded before the change; must be the same now
#   ADMIN_WEB_SMOKE_APARTMENT_IMAGE  path of an existing apartment image (e.g. /apartment-images/<file>.png): must be 200
#   ADMIN_WEB_SMOKE_CACERT           CA file for curl (test containers with a self-signed certificate)
#   ADMIN_WEB_SMOKE_RESOLVE          space-separated curl --resolve entries HOST:PORT:ADDR (test containers)
#   ADMIN_WEB_SMOKE_WS_TIMEOUT       seconds to wait on /ws (default 10). An accepted upgrade (101) holds the
#                                    connection until then; the 101 is still reported
# Stops at the first failed check: ADMIN_WEB_SMOKE=FAIL reason=<CHECK>. All passed: ADMIN_WEB_SMOKE=PASS.
# Procedure: docs/ops/ADMIN_WEB_RELEASE.md.
set -u
export LC_ALL=C

BASE=${1:-}
case "$BASE" in
    https://*|http://*) ;;
    *) printf 'Usage: %s https://HOST\n' "$0" >&2; exit 2 ;;
esac
BASE=${BASE%/}
case "${BASE#*://}" in
    */*|*\?*|*'#'*|'') printf 'BASE_URL must be scheme://host[:port] without a path\n' >&2; exit 2 ;;
esac
OTHER=${ADMIN_WEB_SMOKE_OTHER_HOST_URL:-}
OTHER=${OTHER%/}
EXPECT_WS=${ADMIN_WEB_SMOKE_EXPECT_WS:-}
IMAGE=${ADMIN_WEB_SMOKE_APARTMENT_IMAGE:-}
CACERT=${ADMIN_WEB_SMOKE_CACERT:-}
RESOLVE=${ADMIN_WEB_SMOKE_RESOLVE:-}
WS_TIMEOUT=${ADMIN_WEB_SMOKE_WS_TIMEOUT:-10}
case "$WS_TIMEOUT" in ''|*[!0-9]*) printf 'ADMIN_WEB_SMOKE_WS_TIMEOUT must be whole seconds\n' >&2; exit 2 ;; esac

command -v curl >/dev/null 2>&1 || { echo 'ADMIN_WEB_SMOKE=FAIL reason=CURL_MISSING'; exit 1; }
T=$(mktemp -d) || exit 1
trap 'rm -rf "$T"' EXIT
chmod 700 "$T"

# req URL [curl args]: status in CODE, headers in $T/h, body in $T/b (deleted on exit, never printed)
req() {
    url=$1
    shift
    if [ -n "$CACERT" ]; then set -- --cacert "$CACERT" "$@"; fi
    for entry in $RESOLVE; do set -- --resolve "$entry" "$@"; done
    : > "$T/h"
    : > "$T/b"
    CODE=$(curl -sS -m 15 -o "$T/b" -D "$T/h" -w '%{http_code}' "$@" "$url" 2>/dev/null)
    rc=$?
    # A successful WebSocket upgrade (101) keeps the connection open until the time limit, so curl
    # ends with exit 28 after printing 101. Only that case keeps the status of a failed curl.
    if [ "$rc" != 0 ] && [ "$CODE" != 101 ]; then CODE=000; fi
    case "$CODE" in
        [0-9][0-9][0-9]) ;;
        *) CODE=000 ;;
    esac
}
header() {  # NAME: value of the last such response header
    grep -i "^$1:" "$T/h" | tail -n 1 | cut -d: -f2- | tr -d '\r' | sed 's/^[[:space:]]*//'
}
pass() { printf '%s=PASS\n' "$1"; }
stop() {  # CHECK OBSERVED
    printf '%s=FAIL observed=%s\n' "$1" "$2"
    printf 'ADMIN_WEB_SMOKE=FAIL reason=%s\n' "$1"
    exit 1
}
noindex_body() { tr '\r\n' '  ' < "$T/b" | grep -q -F '<meta name="robots" content="noindex'; }

echo "ADMIN_WEB_SMOKE_BASE=$BASE"

# 1. the SPA entry is the static index.html (before the snippet is applied this is Spring's answer)
req "$BASE/admin/"
case "$(header Content-Type)" in text/html*) html=yes ;; *) html=no ;; esac
[ "$CODE" = 200 ] && [ "$html" = yes ] || stop ADMIN_INDEX_STATUS "$CODE html=$html"
pass ADMIN_INDEX_STATUS
noindex_body || stop ADMIN_INDEX_NOINDEX missing
pass ADMIN_INDEX_NOINDEX
missing=
case "$(header Cache-Control)" in *no-cache*) ;; *) missing="$missing,Cache-Control" ;; esac
[ "$(header X-Frame-Options)" = DENY ] || missing="$missing,X-Frame-Options"
case "$(header X-Robots-Tag)" in *noindex*) ;; *) missing="$missing,X-Robots-Tag" ;; esac
[ "$(header X-Content-Type-Options)" = nosniff ] || missing="$missing,X-Content-Type-Options"
case "$(header Content-Security-Policy)" in *"frame-ancestors 'none'"*) ;; *) missing="$missing,Content-Security-Policy" ;; esac
[ -z "$missing" ] || stop ADMIN_INDEX_HEADERS "${missing#,}"
pass ADMIN_INDEX_HEADERS
ASSET=$(tr '\r\n' '  ' < "$T/b" | grep -o -E 'src="/admin/assets/[A-Za-z0-9._-]+\.js"' | head -n 1 | sed 's/^src="//; s/"$//')

# 2. /admin without the slash goes to /admin/ and keeps the query
req "$BASE/admin?smoke=1"
case "$(header Location)" in */admin/\?smoke=1) loc=yes ;; *) loc=no ;; esac
[ "$CODE" = 301 ] && [ "$loc" = yes ] || stop ADMIN_SLASH_REDIRECT "$CODE location_ok=$loc"
pass ADMIN_SLASH_REDIRECT

# 3. a router path that is not a file: index.html (refresh, direct link)
req "$BASE/admin/__smoke__/deep/link"
if [ "$CODE" != 200 ] || ! noindex_body; then stop ADMIN_DEEP_LINK "$CODE"; fi
pass ADMIN_DEEP_LINK

# 4. the entry script of index.html: long cache; a missing asset is 404, not index.html
[ -n "$ASSET" ] || stop ADMIN_ASSET no_script_in_index
req "$BASE$ASSET"
case "$(header Cache-Control)" in *immutable*) cache=yes ;; *) cache=no ;; esac
case "$(header Content-Type)" in *javascript*) js=yes ;; *) js=no ;; esac
[ "$CODE" = 200 ] && [ "$cache" = yes ] && [ "$js" = yes ] || stop ADMIN_ASSET "$CODE immutable=$cache javascript=$js"
pass ADMIN_ASSET
req "$BASE/admin/assets/__smoke_missing__.js"
[ "$CODE" = 404 ] || stop ADMIN_ASSET_MISSING "$CODE"
pass ADMIN_ASSET_MISSING

# 5. write methods on the static paths are refused by nginx
req "$BASE/admin/" -X POST --data ''
[ "$CODE" = 403 ] || stop ADMIN_WRITE_DENIED "$CODE"
pass ADMIN_WRITE_DENIED

# 6. the admin API still reaches Spring: no session cookie -> 401
req "$BASE/api/v1/admin/auth/me"
[ "$CODE" = 401 ] || stop ADMIN_API_UNAUTHENTICATED "$CODE"
pass ADMIN_API_UNAUTHENTICATED

# 7. existing paths
req "$BASE/actuator/health"
[ "$CODE" = 200 ] || stop HEALTH "$CODE"
pass HEALTH
req "$BASE/ws" -H 'Connection: Upgrade' -H 'Upgrade: websocket' -H 'Sec-WebSocket-Version: 13' \
    -H 'Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==' -m "$WS_TIMEOUT"
echo "WS_UPGRADE_CODE=$CODE"
if [ -n "$EXPECT_WS" ]; then
    [ "$CODE" = "$EXPECT_WS" ] || stop WS_UPGRADE_UNCHANGED "$CODE expected=$EXPECT_WS"
    pass WS_UPGRADE_UNCHANGED
fi
if [ -n "$IMAGE" ]; then
    req "$BASE$IMAGE"
    [ "$CODE" = 200 ] || stop APARTMENT_IMAGE "$CODE"
    pass APARTMENT_IMAGE
fi

# 8. the other host name of the same server block sends /admin to the public address (Q1)
if [ -n "$OTHER" ]; then
    req "$OTHER/admin/"
    [ "$CODE" = 308 ] && [ "$(header Location)" = "$BASE/admin/" ] || stop OTHER_HOST_REDIRECT "$CODE"
    pass OTHER_HOST_REDIRECT
fi

echo 'ADMIN_WEB_SMOKE=PASS'
