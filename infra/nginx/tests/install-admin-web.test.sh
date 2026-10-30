#!/bin/sh
# install-admin-web.sh behaviour test (S15P31F104-221 A2). Runs as root in a throwaway Linux container
# with fake builds; never on a real host.
#   docker run --rm -v "$PWD/infra/nginx:/work:ro" alpine:3 sh /work/tests/install-admin-web.test.sh
# Optional: also check a real `npm run build` output by mounting it at /dist:
#   docker run --rm -v "$PWD/infra/nginx:/work:ro" -v "$PWD/admin/dist:/dist:ro" alpine:3 sh /work/tests/install-admin-web.test.sh
# Checks are strings evaluated by check(), so variables used only there look unused to shellcheck.
# shellcheck disable=SC2010,SC2016,SC2034,SC2329
set -u
S=${INSTALL_ADMIN_WEB:-/work/install-admin-web.sh}
W=$(mktemp -d)
export ADMIN_WEB_ROOT="$W/www/admin-web"
fail=0
check() { if eval "$2"; then echo "PASS $1"; else echo "FAIL $1"; fail=1; fi; }
run() { sh "$S" "$@" > "$W/out" 2>&1; echo $? > "$W/rc"; }
rc() { [ "$(cat "$W/rc")" = "$1" ]; }
out_has() { grep -q -E -- "$1" "$W/out"; }
link() { readlink "$ADMIN_WEB_ROOT/$1" 2>/dev/null; }
rev() { printf '%040d' "$1" | tr 0 "$2"; }  # 40 chars of one hex digit, e.g. rev 0 a

# dist NAME: a build like `npm run build` (index.html with noindex, hashed assets, public images)
dist() {
    d=$W/dist-$1
    rm -rf "$d"
    mkdir -p "$d/assets"
    cat > "$d/index.html" <<EOF
<!doctype html>
<html lang="ko">
  <head>
    <meta name="robots" content="noindex, nofollow" />
    <link rel="icon" type="image/png" href="/admin/favicon.png" />
    <link rel="preconnect" href="https://fonts.googleapis.com" />
    <link
      rel="stylesheet"
      href="https://fonts.googleapis.com/css2?family=IBM+Plex+Sans+KR&display=swap"
    />
    <script type="module" crossorigin src="/admin/assets/index-$1.js"></script>
    <link rel="stylesheet" crossorigin href="/admin/assets/index-$1.css">
  </head>
  <body><div id="root">release-$1</div></body>
</html>
EOF
    printf 'console.log("release-%s");const k={VITE_KAKAO_MAP_APP_KEY:"public-js-key"}.VITE_KAKAO_MAP_APP_KEY;\n' "$1" > "$d/assets/index-$1.js"
    printf 'body{margin:0}\n' > "$d/assets/index-$1.css"
    printf '\211PNG\r\n\032\n' > "$d/favicon.png"
    echo "$d"
}
reset() { rm -rf "$W/www"; }

# 1. a clean build passes check; check writes nothing
D1=$(dist R1)
run check --dist "$D1"
check "1 check passes a clean build" 'rc 0 && out_has "^ADMIN_WEB_RESULT=PASS$"'
check "1 check writes nothing" '[ ! -e "$ADMIN_WEB_ROOT" ]'

# 2. first install: releases/<UTC>-<sha12>/admin, RELEASE, current; no previous yet
reset
run install --dist "$D1" --revision "$(rev 0 a)"
R1=$(link current); R1=${R1#releases/}
check "2 install passes" 'rc 0 && out_has "^ADMIN_WEB_RESULT=PASS$" && out_has "^ADMIN_WEB_REVISION=aaaaaaaaaaaa$"'
check "2 release id is UTC time and sha12" 'printf "%s\n" "$R1" | grep -Eq "^[0-9]{8}T[0-9]{6}Z-aaaaaaaaaaaa$"'
check "2 files under admin/ with RELEASE outside it" '[ -f "$ADMIN_WEB_ROOT/releases/$R1/admin/index.html" ] && [ -f "$ADMIN_WEB_ROOT/releases/$R1/admin/assets/index-R1.js" ] && grep -q "^revision=$(rev 0 a)$" "$ADMIN_WEB_ROOT/releases/$R1/RELEASE" && grep -q " assets/index-R1.js$" "$ADMIN_WEB_ROOT/releases/$R1/RELEASE"'
check "2 modes 0755/0644" '[ "$(stat -c %a "$ADMIN_WEB_ROOT/releases/$R1/admin/assets")" = 755 ] && [ "$(stat -c %a "$ADMIN_WEB_ROOT/releases/$R1/admin/index.html")" = 644 ]'
check "2 no previous after the first install" '[ ! -e "$ADMIN_WEB_ROOT/previous" ] && out_has "^ADMIN_WEB_PREVIOUS=none$"'
check "2 no staging or temporary link left" '[ -z "$(find "$ADMIN_WEB_ROOT" -name "*.staging" -o -name ".current.*" -o -name ".previous.*")" ]'

# 3. second install: current = new release, previous = the old one (acceptance 1)
sleep 1
D2=$(dist R2)
run install --dist "$D2" --revision "$(rev 0 b)"
R2=$(link current); R2=${R2#releases/}
check "3 current is the new release, previous the old one" 'rc 0 && [ "$R2" != "$R1" ] && [ "$(link previous)" = "releases/$R1" ] && out_has "^ADMIN_WEB_CURRENT=$R2$" && out_has "^ADMIN_WEB_PREVIOUS=$R1$"'
check "3 old release untouched" 'grep -q release-R1 "$ADMIN_WEB_ROOT/releases/$R1/admin/index.html"'

# 4. rollback swaps current and previous (acceptance 2), twice returns to the start
run rollback
check "4 rollback swaps current and previous" 'rc 0 && [ "$(link current)" = "releases/$R1" ] && [ "$(link previous)" = "releases/$R2" ] && out_has "^ADMIN_WEB_REVISION=aaaaaaaaaaaa$"'
run rollback
check "4 second rollback goes back" 'rc 0 && [ "$(link current)" = "releases/$R2" ] && [ "$(link previous)" = "releases/$R1" ]'

# 5. status is read-only and reports the links
run status
check "5 status" 'rc 0 && out_has "^ADMIN_WEB_CURRENT=$R2$" && out_has "^ADMIN_WEB_PREVIOUS=$R1$" && out_has "^ADMIN_WEB_REVISION=bbbbbbbbbbbb$" && out_has "^ADMIN_WEB_RELEASES=2$"'

# 6. rollback without previous: exit != 0, links unchanged (acceptance 3)
reset
run install --dist "$D1" --revision "$(rev 0 a)"
BEFORE=$(link current)
run rollback
check "6 rollback without previous fails" 'rc 1 && out_has "^ADMIN_WEB_FAIL_REASON=NO_PREVIOUS_RELEASE$" && out_has "^ADMIN_WEB_RESULT=FAIL$"'
check "6 links unchanged" '[ "$(link current)" = "$BEFORE" ] && [ ! -e "$ADMIN_WEB_ROOT/previous" ]'

# 7. check rules: each bad build fails with its rule, prints no matched text, current unchanged (acceptance 4)
bad() {  # NAME RULE MUTATION: install a mutated build, expect the rule and an unchanged current
    B=$(dist "$1"); RULE=$2
    eval "$3"
    before=$(link current)
    run install --dist "$B" --revision "$(rev 0 c)"
    check "7 $1 fails with $2" 'rc 1 && out_has "^ADMIN_WEB_CHECK_FAILED: $RULE( |$)" && out_has "^ADMIN_WEB_FAIL_REASON=CHECK_FAILED$"'
    check "7 $1 leaves current" '[ "$(link current)" = "$before" ] && [ -z "$(find "$ADMIN_WEB_ROOT/releases" -name "*cccccccccccc*")" ]'
    run check --dist "$B"
    check "7 $1 check command fails too" 'rc 1 && out_has "^ADMIN_WEB_CHECK_FAILED: $RULE( |$)"'
}
bad Map source-map-file 'printf "{}" > "$B/assets/index-Map.js.map"'
bad SrcMapUrl source-mapping-url 'printf "\n//# sourceMappingURL=index.js.map\n" >> "$B/assets/index-SrcMapUrl.js"'
bad Env env-file 'printf "VITE_KAKAO_MAP_APP_KEY=x\n" > "$B/.env"'
bad EnvLocal env-file 'printf "x=1\n" > "$B/assets/.env.local"'
bad Dot dotfile 'printf "x" > "$B/.DS_Store"'
bad ViteFoo vite-name-not-allowed 'printf "const f=\"VITE_FOO\";\n" >> "$B/assets/index-ViteFoo.js"'
bad Localhost forbidden-pattern 'printf "fetch(\"http://localhost:8080/api\");\n" >> "$B/assets/index-Localhost.js"'
bad DevTarget forbidden-pattern 'printf "const t=\"VITE_DEV_API_TARGET\";\n" >> "$B/assets/index-DevTarget.js"'
bad Aws forbidden-pattern 'printf "const a=\"AKIAABCDEFGHIJKLMNOP\";\n" >> "$B/assets/index-Aws.js"'
bad Pem forbidden-pattern 'printf -- "-----BEGIN RSA PRIVATE KEY-----\n" > "$B/assets/key.txt"'
bad Noindex noindex-missing 'sed -i "/name=\"robots\"/d" "$B/index.html"'
bad NoIndexHtml index-html-missing 'rm "$B/index.html"'
bad ScriptOut script-src-outside-assets 'sed -i "s#src=\"/admin/assets/#src=\"/assets/#" "$B/index.html"'
bad ScriptExt script-src-outside-assets 'sed -i "s#src=\"/admin/assets/#src=\"https://cdn.example.org/#" "$B/index.html"'
bad LinkOut link-href-outside-base 'sed -i "s#href=\"/admin/favicon.png\"#href=\"/favicon.png\"#" "$B/index.html"'
bad Symlink not-regular-file 'ln -s /etc/hostname "$B/assets/host.txt"'
bad Space unsafe-file-name 'printf "x" > "$B/assets/a b.js"'
# the matched text itself is never printed
B=$(dist Leak); printf 'const a="AKIAABCDEFGHIJKLMNOP";const t="VITE_DEV_API_TARGET";\n' >> "$B/assets/index-Leak.js"
run check --dist "$B"
check "7 matched values are not printed" 'rc 1 && ! out_has "AKIAABCDEFGHIJKLMNOP" && ! out_has "VITE_DEV_API_TARGET" && out_has "^ADMIN_WEB_CHECK_FAILED: forbidden-pattern assets/index-Leak.js$"'
# the allowed names pass
B=$(dist Allowed); printf 'const o={VITE_FIELD_VISIT_OVERVIEW:void 0}.VITE_FIELD_VISIT_OVERVIEW;\n' >> "$B/assets/index-Allowed.js"
run check --dist "$B"
check "7 allowed VITE names pass" 'rc 0 && out_has "^ADMIN_WEB_RESULT=PASS$"'

# 8. another install holds the lock: FAIL, current unchanged (acceptance 5)
before=$(link current)
flock "$ADMIN_WEB_ROOT/.install.lock" sleep 5 &
holder=$!
sleep 1
run install --dist "$D2" --revision "$(rev 0 d)"
check "8 lock busy fails" 'rc 1 && out_has "^ADMIN_WEB_FAIL_REASON=LOCK_BUSY$" && [ "$(link current)" = "$before" ] && [ -z "$(find "$ADMIN_WEB_ROOT/releases" -name "*dddddddddddd*")" ]'
kill "$holder" 2>/dev/null; wait "$holder" 2>/dev/null

# 9. root guard: "/", a path not ending with /admin-web, relative or with "..": refused, nothing written (acceptance 6)
for r in / /tmp/x relative/admin-web /tmp/../admin-web /tmp/x/admin-web/; do
    ADMIN_WEB_ROOT=$r run install --dist "$D1" --revision "$(rev 0 a)"
    check "9 ADMIN_WEB_ROOT=$r refused" 'rc 1 && out_has "^ADMIN_WEB_FAIL_REASON=ROOT_INVALID$"'
    ADMIN_WEB_ROOT=$r run rollback
    check "9 rollback with ADMIN_WEB_ROOT=$r refused" 'rc 1 && out_has "^ADMIN_WEB_FAIL_REASON=ROOT_INVALID$"'
done
check "9 nothing created under /tmp/x" '[ ! -e /tmp/x ]'

# 10. bad arguments
run install --dist "$D1" --revision abc
check "10 short revision refused" 'rc 1 && out_has "^ADMIN_WEB_FAIL_REASON=REVISION_INVALID$"'
run install --dist "$W/missing" --revision "$(rev 0 a)"
check "10 missing dist refused" 'rc 1 && out_has "^ADMIN_WEB_FAIL_REASON=DIST_NOT_A_DIRECTORY$"'
run check
check "10 check without --dist is a usage error" 'rc 2'
run deploy
check "10 unknown command is a usage error" 'rc 2'

# 11. seven installs (with a rollback in between): 5 newest kept, current and previous always kept (acceptance 7)
reset
for i in 1 2 3 4 5 6 7; do
    sleep 1
    run install --dist "$D1" --revision "$(rev 0 "$i")"
    [ "$(cat "$W/rc")" = 0 ] || echo "install $i failed: $(cat "$W/out")"
done
COUNT=$(ls -1 "$ADMIN_WEB_ROOT/releases" | grep -c -E '^[0-9]{8}T[0-9]{6}Z-[0-9a-f]{12}$')
check "11 seven installs keep 5 releases" '[ "$COUNT" = 5 ]'
check "11 current and previous present" '[ -f "$ADMIN_WEB_ROOT/current/admin/index.html" ] && [ -f "$ADMIN_WEB_ROOT/previous/admin/index.html" ] && [ "$(link current)" = "releases/$(ls -1 "$ADMIN_WEB_ROOT/releases" | sort | tail -n 1)" ]'
check "11 oldest two removed" '[ -z "$(ls -1 "$ADMIN_WEB_ROOT/releases" | grep -e "-111111111111$" -e "-222222222222$")" ]'
# roll back (current = 6th), then two more installs: pruning still keeps current and previous
run rollback
for i in 8 9; do sleep 1; run install --dist "$D1" --revision "$(rev 0 "$i")"; done
check "11 releases still 5 after rollback and two installs" '[ "$(ls -1 "$ADMIN_WEB_ROOT/releases" | grep -c -E "^[0-9]{8}T")" = 5 ] && [ -f "$ADMIN_WEB_ROOT/current/admin/index.html" ] && [ -f "$ADMIN_WEB_ROOT/previous/admin/index.html" ]'

# 12. a leftover staging directory of an interrupted run is removed by the next install
mkdir -p "$ADMIN_WEB_ROOT/releases/.20260101T000000Z-eeeeeeeeeeee.staging/admin"
sleep 1
run install --dist "$D1" --revision "$(rev 0 f)"
check "12 leftover staging removed" 'rc 0 && [ ! -e "$ADMIN_WEB_ROOT/releases/.20260101T000000Z-eeeeeeeeeeee.staging" ]'

# 13. a current link that does not point to a release: install refuses instead of guessing
ln -sfn /etc "$ADMIN_WEB_ROOT/current"
run install --dist "$D1" --revision "$(rev 0 a)"
check "13 invalid current link refused" 'rc 1 && out_has "^ADMIN_WEB_FAIL_REASON=CURRENT_LINK_INVALID$" && [ "$(link current)" = /etc ]'
run status
check "13 status reports the invalid link" 'rc 1 && out_has "^ADMIN_WEB_CURRENT=INVALID$"'

# 15. rollback interrupted between its two renames: current = previous (review m5)
reset
run install --dist "$D1" --revision "$(rev 0 a)"
sleep 1
run install --dist "$D2" --revision "$(rev 0 b)"
SAME=$(link current)
ln -sfn "$SAME" "$ADMIN_WEB_ROOT/.previous.sim" && mv -Tf "$ADMIN_WEB_ROOT/.previous.sim" "$ADMIN_WEB_ROOT/previous"
run status
check "15 status warns when current equals previous" 'rc 0 && out_has "^ADMIN_WEB_WARNING=CURRENT_EQUALS_PREVIOUS$"'
run rollback
check "15 rollback refuses a no-op swap, links unchanged" 'rc 1 && out_has "^ADMIN_WEB_FAIL_REASON=CURRENT_EQUALS_PREVIOUS$" && [ "$(link current)" = "$SAME" ] && [ "$(link previous)" = "$SAME" ]'
sleep 1
run install --dist "$D1" --revision "$(rev 0 c)"
check "15 the next install repairs previous" 'rc 0 && [ "$(link previous)" = "$SAME" ] && [ "$(link current)" != "$SAME" ] && ! out_has "ADMIN_WEB_WARNING"'
run status
check "15 no warning in a normal state" 'rc 0 && ! out_has "ADMIN_WEB_WARNING"'

# 14. optional: the real build output mounted at /dist (acceptance 8)
if [ -f /dist/index.html ]; then
    run check --dist /dist
    check "14 real npm run build output passes check" 'rc 0 && out_has "^ADMIN_WEB_RESULT=PASS$"'
    [ "$(cat "$W/rc")" = 0 ] || cat "$W/out"
else
    echo "SKIP 14 real build check (mount admin/dist at /dist to run it)"
fi

rm -rf "$W"
if [ "$fail" = 0 ]; then echo 'INSTALL_ADMIN_WEB_TEST=PASS'; else echo 'INSTALL_ADMIN_WEB_TEST=FAIL'; fi
exit "$fail"
