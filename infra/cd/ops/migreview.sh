# shellcheck shell=bash
# Step "migreview": record that a person reviewed one migration file of the newest successful CI
# build, by its exact sha256, in /etc/f104-reviewed-migrations.sha256 (root-owned, mode 644).
# The CD controller (patch release 4) then lets that exact file carry body-only trigger functions
# and plain triggers; the rest of the file still meets every rule, and the backup / isolated
# restore / Flyway / row-count rehearsal still runs before production. Changing one byte of the
# file needs a new review. Nothing else is changed.
export LC_ALL=C
NAME=${F104_MIGRATION_NAME:-}
WANT=${F104_MIGRATION_SHA256:-}
REVIEW_FILE=${F104_REVIEWED_MIGRATIONS:-/etc/f104-reviewed-migrations.sha256}
[[ "$NAME" =~ ^V[0-9]+__[A-Za-z0-9_]+\.sql$ ]] || fail INVALID_MIGRATION_NAME "-MigrationName V76__add_bm_ad_photos.sql"
[[ "$WANT" =~ ^[0-9a-f]{64}$ ]] || fail INVALID_SHA256 "-MigrationSha256 <64 hex>"
read -r BUILD SHA <<<"$(latest_success_build)"
[[ "${SHA:-}" =~ ^[0-9a-f]{40}$ ]] || fail NO_SUCCESSFUL_CI_BUILD
kv CI_SUCCESS "#$BUILD $SHA"
TMP=$(mktemp)
docker exec "$JK" git -C "$WORKSPACE" show "$SHA:$MIGRATION_PATH/$NAME" > "$TMP" 2>>"$ERRLOG" \
  || { rm -f "$TMP"; fail MIGRATION_NOT_IN_CI_BUILD "$NAME at $SHA"; }
GOT=$(sha256sum "$TMP" | cut -d' ' -f1)
kv FILE_SHA256 "$GOT"
[ "$GOT" = "$WANT" ] || { rm -f "$TMP"; fail MIGRATION_CHANGED_SINCE_REVIEW "reviewed $WANT, the CI build has $GOT"; }
echo "----- BEGIN $NAME (the reviewed bytes)"
mask < "$TMP"
echo "----- END $NAME"
rm -f "$TMP"
if sudo -n grep -q "^$WANT " "$REVIEW_FILE" 2>/dev/null; then
  kv REVIEW_RECORD "ALREADY_PRESENT in $REVIEW_FILE"
else
  sudo -n sh -c 'test -e "$1" || install -o root -g root -m 0644 /dev/null "$1"; printf "%s  %s  reviewed=%s ci=%s\n" "$2" "$3" "$4" "$5" >> "$1"' \
    sh "$REVIEW_FILE" "$WANT" "$NAME" "$(date -u +%Y-%m-%dT%H:%M:%SZ)" "${SHA:0:12}" || fail REVIEW_RECORD_WRITE_FAILED
  kv REVIEW_RECORD "ADDED to $REVIEW_FILE"
fi
kv REVIEW_FILE "$(sudo -n stat -c 'owner=%U mode=%a lines=' "$REVIEW_FILE")$(sudo -n grep -c . "$REVIEW_FILE")"
[ "$(sudo -n stat -c '%U %a' "$REVIEW_FILE")" = "root ${F104_REVIEW_FILE_MODE:-644}" ] || fail REVIEW_FILE_NOT_ROOT_644
if sudo -n grep -q -F 'def reviewed_migration_hashes():' "$CONTROLLER" 2>/dev/null; then
  kv CONTROLLER_HONORS_REVIEW yes
else
  kv CONTROLLER_HONORS_REVIEW "not yet: run step controller (patch release 4)"
fi
kv F104_OPS_RESULT PASS
