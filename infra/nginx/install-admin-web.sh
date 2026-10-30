#!/bin/sh
# S15P31F104-221 (INF-007) admin web static releases for https://ssabangpalbang.kr/admin/.
#
#   sh install-admin-web.sh check    --dist DIR                  read-only build output check (CI, operator)
#   sudo sh install-admin-web.sh install  --dist DIR --revision SHA40
#   sudo sh install-admin-web.sh rollback                         current <-> previous
#   sh install-admin-web.sh status                                read-only
#
# DIR is the admin/dist directory of `npm run build` as delivered (where Jenkins puts it is decided
# by the delivery, so it is always an argument). SHA40 is the commit the build was made from.
# Layout under ADMIN_WEB_ROOT (default /var/www/ssabangpalbang/admin-web, must end with /admin-web):
#   releases/<UTC yyyymmddThhmmssZ>-<sha12>/admin/...   served by the nginx snippet (root .../current)
#   releases/<id>/RELEASE                               revision, install time, sha256 list (not served)
#   current -> releases/<id>, previous -> releases/<id before>, .install.lock
# A release is completed in a staging directory, re-checked, renamed into releases/ and only then
# made current with a symlink rename (mv -T), like install-app-link-assets.sh. Existing release
# directories are never overwritten; the 5 newest releases plus current and previous are kept.
# Switching needs no nginx reload. Contract and procedure: docs/ops/ADMIN_WEB_RELEASE.md.
#
# Output is KEY=VALUE (ADMIN_WEB_RESULT=PASS|FAIL, ADMIN_WEB_CURRENT, ADMIN_WEB_PREVIOUS,
# ADMIN_WEB_REVISION; ADMIN_WEB_WARNING=CURRENT_EQUALS_PREVIOUS after an interrupted rollback, which
# rollback then refuses until the next install). A check failure prints
# "ADMIN_WEB_CHECK_FAILED: <rule> <relative path>" and never the matched text. Exit 0 PASS, 1 FAIL, 2 usage.
set -eu
umask 022
export LC_ALL=C

ROOT=${ADMIN_WEB_ROOT:-/var/www/ssabangpalbang/admin-web}
KEEP_RELEASES=5
# Browser-public build values only (A-1). Anything else named VITE_* in the bundle fails the check.
ALLOWED_VITE_NAMES='^(VITE_KAKAO_MAP_APP_KEY|VITE_FIELD_VISIT_OVERVIEW)$'
RELEASE_ID_RE='^[0-9]{8}T[0-9]{6}Z-[0-9a-f]{12}$'
TMP_LINKS=
STAGING=

usage() {
    printf 'Usage: %s check --dist DIR | install --dist DIR --revision SHA40 | rollback | status\n' "$0" >&2
    exit 2
}

fail() {  # CODE
    printf 'ADMIN_WEB_FAIL_REASON=%s\n' "$1"
    printf 'ADMIN_WEB_RESULT=FAIL\n'
    exit 1
}

cleanup() {
    if [ -n "$STAGING" ]; then rm -rf -- "$STAGING"; fi
    for link in $TMP_LINKS; do rm -f -- "$link"; done
}

require_root() {
    [ "$(id -u)" = 0 ] || fail NOT_ROOT
}

validate_root() {
    case "$ROOT" in
        /*) ;;
        *) fail ROOT_INVALID ;;
    esac
    case "$ROOT" in
        */../*|*/..|*/./*|*//*) fail ROOT_INVALID ;;
        */admin-web) ;;
        *) fail ROOT_INVALID ;;
    esac
}

lock() {
    command -v flock >/dev/null 2>&1 || fail FLOCK_MISSING
    exec 9>"$ROOT/.install.lock"
    flock -n 9 || fail LOCK_BUSY
}

# release_of NAME: the release id a link (current|previous) points to, empty when the link is absent.
# A link that exists but does not point to a complete release under releases/ prints INVALID.
release_of() {
    link="$ROOT/$1"
    if [ ! -L "$link" ]; then
        if [ -e "$link" ]; then echo INVALID; fi
        return 0
    fi
    target=$(readlink "$link")
    id=${target#releases/}
    if [ "$target" = "releases/$id" ] && printf '%s\n' "$id" | grep -Eq "$RELEASE_ID_RE" \
        && [ -f "$ROOT/releases/$id/admin/index.html" ]; then
        echo "$id"
    else
        echo INVALID
    fi
}

revision_of() {  # ID: first 12 hex of the recorded revision
    rev=$(sed -n 's/^revision=//p' "$ROOT/releases/$1/RELEASE" 2>/dev/null | head -n 1)
    if printf '%s\n' "$rev" | grep -Eq '^[0-9a-f]{40}$'; then
        printf '%.12s\n' "$rev"
    else
        echo unknown
    fi
}

# check_rules DIR: one "<rule> <relative path>" line per finding, nothing when the tree is fine.
check_rules() (
    set +e
    cd "$1" || { echo 'dist-unreadable -'; exit 0; }
    # Names are checked first: every later loop relies on plain file names.
    if [ -n "$(find . -name '*[!A-Za-z0-9._-]*' | head -n 1)" ]; then
        echo 'unsafe-file-name -'
        exit 0
    fi
    # Symlinks, devices, FIFOs: a symlink would let nginx serve a file outside the release.
    find . -mindepth 1 ! -type f ! -type d | sed 's|^\./||; s|^|not-regular-file |'
    find . -mindepth 1 -name '.*' | sed 's|^\./||' | while read -r p; do
        case "${p##*/}" in
            .env*) echo "env-file $p" ;;
            *) echo "dotfile $p" ;;
        esac
    done
    find . -type f -name '*.map' | sed 's|^\./||; s|^|source-map-file |'
    find . -type f | sed 's|^\./||' | while read -r p; do
        [ -r "$p" ] || echo "unreadable-file $p"
    done
    find . -type f -exec grep -l -F -e 'sourceMappingURL' {} + | sed 's|^\./||; s|^|source-mapping-url |'
    find . -type f -exec grep -l -E \
        -e '-----BEGIN [A-Z ]*PRIVATE KEY-----' \
        -e 'AKIA[0-9A-Z]{16}' \
        -e 'MEDIA_GATEWAY_INTERNAL_TOKEN' \
        -e 'RESIDENCE_EVIDENCE_GATEWAY_TOKEN' \
        -e 'JWT_SECRET' \
        -e 'POSTGRES_PASSWORD' \
        -e 'SSABANGPALBANG_ADMIN_BOOTSTRAP' \
        -e 'VITE_DEV_API_TARGET' \
        -e 'localhost:8080' \
        {} + | sed 's|^\./||; s|^|forbidden-pattern |'
    find . -type f -exec grep -l -E 'VITE_[A-Z0-9_]+' {} + | sed 's|^\./||' | while read -r p; do
        if grep -o -E 'VITE_[A-Z0-9_]+' "$p" | grep -v -E "$ALLOWED_VITE_NAMES" | grep -q .; then
            echo "vite-name-not-allowed $p"
        fi
    done
    if [ ! -f index.html ] || [ -L index.html ]; then
        echo 'index-html-missing index.html'
        exit 0
    fi
    html=$(tr '\r\n\t' '   ' < index.html)
    printf '%s\n' "$html" | grep -q -F '<meta name="robots" content="noindex' || echo 'noindex-missing index.html'
    # Every <script src> must be a built asset; every <link href> is /admin/... or an https:// URL.
    printf '%s\n' "$html" | grep -o -E '<script[^>]*>' | while read -r tag; do
        case "$tag" in *src=*) ;; *) continue ;; esac
        src=$(printf '%s\n' "$tag" | sed -n -E 's/.*[[:space:]]src="([^"]*)".*/\1/p')
        case "$src" in
            *..*|'') echo 'script-src-outside-assets index.html' ;;
            /admin/assets/*) ;;
            *) echo 'script-src-outside-assets index.html' ;;
        esac
    done
    printf '%s\n' "$html" | grep -o -E '<link[^>]*>' | while read -r tag; do
        href=$(printf '%s\n' "$tag" | sed -n -E 's/.*[[:space:]]href="([^"]*)".*/\1/p')
        case "$href" in
            *..*|'') echo 'link-href-outside-base index.html' ;;
            /admin/*|https://*) ;;
            *) echo 'link-href-outside-base index.html' ;;
        esac
    done
    exit 0
)

run_check() {  # DIR: prints findings, returns 1 when there is any
    findings=$(check_rules "$1")
    if [ -n "$findings" ]; then
        printf '%s\n' "$findings" | sort -u | sed 's/^/ADMIN_WEB_CHECK_FAILED: /'
        return 1
    fi
    echo 'ADMIN_WEB_CHECK=PASS'
    return 0
}

parse_args() {
    DIST=
    REVISION=
    while [ "$#" -gt 0 ]; do
        case "$1" in
            --dist) [ "$#" -ge 2 ] || usage; DIST=$2; shift 2 ;;
            --revision) [ "$#" -ge 2 ] || usage; REVISION=$2; shift 2 ;;
            *) usage ;;
        esac
    done
}

require_dist() {
    [ -n "$DIST" ] || usage
    [ -d "$DIST" ] || fail DIST_NOT_A_DIRECTORY
    [ ! -L "$DIST" ] || fail DIST_IS_A_SYMLINK
}

print_links() {
    cur=$(release_of current)
    prev=$(release_of previous)
    printf 'ADMIN_WEB_CURRENT=%s\n' "${cur:-none}"
    printf 'ADMIN_WEB_PREVIOUS=%s\n' "${prev:-none}"
    if [ -n "$cur" ] && [ "$cur" != INVALID ]; then
        printf 'ADMIN_WEB_REVISION=%s\n' "$(revision_of "$cur")"
    else
        printf 'ADMIN_WEB_REVISION=none\n'
    fi
    # Left by a rollback interrupted between its two renames: there is nothing to roll back to.
    if [ -n "$cur" ] && [ "$cur" != INVALID ] && [ "$cur" = "$prev" ]; then
        printf 'ADMIN_WEB_WARNING=CURRENT_EQUALS_PREVIOUS\n'
    fi
}

# swap_link NAME ID: point ROOT/NAME at releases/ID with one rename.
swap_link() {
    tmp="$ROOT/.$1.$$"
    TMP_LINKS="$TMP_LINKS $tmp"
    rm -f -- "$tmp"
    ln -s "releases/$2" "$tmp"
    mv -Tf -- "$tmp" "$ROOT/$1"
}

release_ids() {  # complete release directories (no staging), one name per line
    for dir in "$ROOT"/releases/*; do
        [ -d "$dir" ] || continue
        if printf '%s\n' "${dir##*/}" | grep -Eq "$RELEASE_ID_RE"; then echo "${dir##*/}"; fi
    done
}

prune() {
    cur=$1
    prev=$2
    n=0
    for id in $(release_ids | sort -r); do
        n=$((n + 1))
        if [ "$n" -le "$KEEP_RELEASES" ] || [ "$id" = "$cur" ] || [ "$id" = "$prev" ]; then
            continue
        fi
        rm -rf -- "$ROOT/releases/$id"
    done
    # Leftovers of an interrupted run; nobody else can be installing while the lock is held.
    for left in "$ROOT"/releases/.*.staging; do
        if [ -d "$left" ] && [ "$left" != "$STAGING" ]; then rm -rf -- "$left"; fi
    done
}

cmd_check() {
    parse_args "$@"
    [ -z "$REVISION" ] || usage
    require_dist
    run_check "$DIST" || fail CHECK_FAILED
    echo 'ADMIN_WEB_RESULT=PASS'
}

cmd_install() {
    parse_args "$@"
    printf '%s\n' "$REVISION" | grep -Eq '^[0-9a-f]{40}$' || fail REVISION_INVALID
    require_root
    validate_root
    require_dist
    run_check "$DIST" || fail CHECK_FAILED

    install -d -m 0755 "$ROOT" "$ROOT/releases"
    lock
    trap cleanup EXIT
    trap 'exit 130' INT
    trap 'exit 143' TERM

    old=$(release_of current)
    [ "$old" != INVALID ] || fail CURRENT_LINK_INVALID
    [ "$(release_of previous)" != INVALID ] || fail PREVIOUS_LINK_INVALID

    id="$(date -u '+%Y%m%dT%H%M%SZ')-$(printf '%.12s' "$REVISION")"
    [ ! -e "$ROOT/releases/$id" ] || fail RELEASE_EXISTS
    STAGING="$ROOT/releases/.$id.staging"
    rm -rf -- "$STAGING"
    install -d -m 0755 "$STAGING/admin"
    cp -R -- "$DIST/." "$STAGING/admin/" || fail COPY_FAILED
    chown -R 0:0 "$STAGING"
    find "$STAGING" -type d -exec chmod 0755 {} +
    find "$STAGING" -type f -exec chmod 0644 {} +
    # The copy is what nginx will serve: check it again (the source may have changed meanwhile).
    run_check "$STAGING/admin" || fail CHECK_FAILED_AFTER_COPY
    {
        printf 'revision=%s\n' "$REVISION"
        printf 'installed_at=%s\n' "$(date -u '+%Y-%m-%dT%H:%M:%SZ')"
        printf 'release_id=%s\n' "$id"
        echo 'sha256:'
        (cd "$STAGING/admin" && find . -type f | sed 's|^\./||' | sort | while read -r f; do sha256sum "$f"; done)
    } > "$STAGING/RELEASE"
    chmod 0644 "$STAGING/RELEASE"

    mv -- "$STAGING" "$ROOT/releases/$id"
    STAGING=
    if [ -n "$old" ]; then
        swap_link previous "$old"
    fi
    swap_link current "$id"
    prune "$id" "$old"
    print_links
    echo 'ADMIN_WEB_RESULT=PASS'
}

cmd_rollback() {
    [ "$#" -eq 0 ] || usage
    require_root
    validate_root
    [ -d "$ROOT/releases" ] || fail NO_RELEASES
    lock
    trap cleanup EXIT
    trap 'exit 130' INT
    trap 'exit 143' TERM
    cur=$(release_of current)
    prev=$(release_of previous)
    [ "$cur" != INVALID ] || fail CURRENT_LINK_INVALID
    [ "$prev" != INVALID ] || fail PREVIOUS_LINK_INVALID
    [ -n "$cur" ] || fail NO_CURRENT_RELEASE
    [ -n "$prev" ] || fail NO_PREVIOUS_RELEASE
    [ "$cur" != "$prev" ] || fail CURRENT_EQUALS_PREVIOUS
    swap_link current "$prev"
    swap_link previous "$cur"
    print_links
    echo 'ADMIN_WEB_RESULT=PASS'
}

cmd_status() {
    [ "$#" -eq 0 ] || usage
    validate_root
    print_links
    if [ -d "$ROOT/releases" ]; then
        printf 'ADMIN_WEB_RELEASES=%s\n' "$(release_ids | wc -l | tr -d '[:space:]')"
    else
        printf 'ADMIN_WEB_RELEASES=0\n'
    fi
    case "$(release_of current)$(release_of previous)" in
        *INVALID*) fail LINK_INVALID ;;
    esac
    echo 'ADMIN_WEB_RESULT=PASS'
}

[ "$#" -ge 1 ] || usage
COMMAND=$1
shift
case "$COMMAND" in
    check) cmd_check "$@" ;;
    install) cmd_install "$@" ;;
    rollback) cmd_rollback "$@" ;;
    status) cmd_status "$@" ;;
    *) usage ;;
esac
