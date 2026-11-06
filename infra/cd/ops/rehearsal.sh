# shellcheck shell=bash
# Step "rehearsal": prove that the release's pending Flyway migrations apply cleanly to a copy of
# production data. Production is only read (pg_dump, read-only SELECT). Everything else happens in
# a temporary PostgreSQL container with --network none that this step creates and removes.
#   1. target = F104_TARGET_SHA or the newest SUCCESS build of the Jenkins CI job
#   2. history gate: applied migrations unchanged in the release, pending ones additive only
#   3. pg_dump -Fc + sha256 + pg_restore --list (kept under $OPS_STATE, mode 600)
#   4. restore into the temporary DB, exact row counts of every table
#   5. Flyway 11.7.2 (the version Spring Boot 3.5.16 manages for the app) migrate + validate with the
#      settings application-prod.yaml sets (validate-on-migrate true, baseline-on-migrate false;
#      everything else is the Flyway default there too)
#   6. every pre-existing table keeps its row count; new tables listed
# On PASS writes $OPS_STATE/rehearsal/<sha>.pass, which the deploy step requires. A passed marker of
# the same sha and production Flyway state is reused (no new dump) unless F104_REHEARSAL_FRESH=yes.

umask 077
export LC_ALL=C
TS=$(date -u +%Y%m%dT%H%M%SZ)
WORK=$OPS_STATE/rehearsal-$TS
TMP_PG=f104-rehearsal-$TS
mkdir -p "$WORK/migration" "$OPS_STATE/rehearsal" || fail WORKDIR_CREATE_FAILED "$WORK"
kv REHEARSAL_WORKDIR "$WORK"

# The temporary container holds a copy of production data: remove it on any exit, and remove
# leftovers of earlier runs that were cut off (e.g. ssh dropped before the EXIT trap ran).
cleanup_tmp() {
  case "$TMP_PG" in f104-rehearsal-*) docker rm -f -v "$TMP_PG" >/dev/null 2>&1 || true ;; esac
  rm -f "$WORK/tmp-pg.env" "$WORK/tmp-flyway.env"
}
trap cleanup_tmp EXIT
trap 'exit 130' INT TERM HUP PIPE
for stale in $(docker ps -a --format '{{.Names}}' | grep -E '^f104-rehearsal-[0-9]{8}T[0-9]{6}Z$'); do
  docker rm -f -v "$stale" >/dev/null 2>&1 && kv REMOVED_STALE_REHEARSAL_CONTAINER "$stale"
done

sec "1. target"
wait_for_ci_idle
if [ -n "${F104_TARGET_SHA:-}" ]; then
  SHA=$F104_TARGET_SHA; BUILD=given
else
  read -r BUILD SHA <<<"$(latest_success_build)"
fi
[[ "${SHA:-}" =~ ^[0-9a-f]{40}$ ]] || fail NO_SUCCESSFUL_CI_BUILD "$(jenkins_builds 5 | tr '\n' ';')"
on_develop "$SHA" || fail TARGET_NOT_ON_DEVELOP "$SHA"
kv TARGET_BUILD "$BUILD"; kv TARGET_SHA "$SHA"

sec "2. migrations at target"
release_migrations "$SHA" "$WORK/migration" "$WORK/archive.err" \
  || fail MIGRATION_SOURCE_UNAVAILABLE "$(tail -3 "$WORK/archive.err" | tr '\n' ' ')"
count=$(ls "$WORK/migration"/V*.sql 2>/dev/null | wc -l)
[ "$count" -gt 0 ] || fail MIGRATION_SOURCE_EMPTY "$WORK/migration"
kv RELEASE_MIGRATION_FILES "$count"

sec "3. history gate"
history_gate "$WORK/migration" "$WORK/gate.out"; gate_ok=$?
cat "$WORK/gate.out"
[ "$gate_ok" = 0 ] || fail FLYWAY_HISTORY_GATE_BLOCKED "$(grep -v '^PENDING\|^APPLIED_TOP\|^RELEASE_TOP\|^FLYWAY_GATE=PASS' "$WORK/gate.out" | head -5 | mask | tr '\n' ' ')"
PROD_TOP=$(gate_value "$WORK/gate.out" APPLIED_TOP_VERSION)
RELEASE_TOP=$(gate_value "$WORK/gate.out" RELEASE_TOP_VERSION)
PENDING=$(gate_value "$WORK/gate.out" PENDING_COUNT)

# Reuse a passed rehearsal of the same sha while production's Flyway state is unchanged: the gate
# above just re-validated the applied history, and the sha's migration files cannot change.
# F104_REHEARSAL_FRESH=yes (-RehearsalFresh, S15P31F104-98) skips the reuse and takes a new dump,
# e.g. as backup/restore evidence; the marker is rewritten only when this run passes.
MARKER=$OPS_STATE/rehearsal/$SHA.pass
if [ "${F104_REHEARSAL_FRESH:-}" = yes ]; then
  kv REHEARSAL_FRESH yes
elif [ -f "$MARKER" ] && grep -qx "prod_top=$PROD_TOP" "$MARKER" && grep -qx "release_top=$RELEASE_TOP" "$MARKER"; then
  kv REHEARSAL_REUSED "$MARKER"
  grep -E '^(at|backup|backup_sha256)=' "$MARKER"
  kv F104_OPS_RESULT PASS
  exit 0
fi

sec "4. production backup (pg_dump -Fc, read-only)"
# The dump and the temporary database both land on this host: require 3x the live DB size + 2 GiB.
DB_BYTES=$(pg_ro "SELECT pg_database_size(current_database())") || fail DB_SIZE_READ_FAILED
FREE_BYTES=$(( $(df -Pk "$WORK" | awk 'NR==2 {print $4}') * 1024 ))
NEED_BYTES=$(( DB_BYTES * 3 + 2 * 1024 * 1024 * 1024 ))
kv DB_BYTES "$DB_BYTES"; kv HOST_FREE_BYTES "$FREE_BYTES"
[ "$FREE_BYTES" -ge "$NEED_BYTES" ] || fail INSUFFICIENT_DISK "free=$FREE_BYTES need=$NEED_BYTES"
DUMP=$WORK/prod-$TS.dump
docker exec "$PG" sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc --no-owner --no-acl --exclude-table-data=public.identity_verification_request' > "$DUMP" 2>"$WORK/dump.err" \
  || fail PG_DUMP_FAILED "$(tail -3 "$WORK/dump.err" | mask | tr '\n' ' ')"
[ -s "$DUMP" ] || fail PG_DUMP_EMPTY "$DUMP"
sha256sum "$DUMP" > "$DUMP.sha256"
DUMP_SHA=$(cut -d' ' -f1 "$DUMP.sha256")
entries=$(docker exec -i "$PG" pg_restore --list < "$DUMP" 2>"$WORK/list.err" | grep -c -v '^;') \
  || fail PG_RESTORE_LIST_FAILED "$(tail -3 "$WORK/list.err" | tr '\n' ' ')"
kv BACKUP_FILE "$DUMP"; kv BACKUP_BYTES "$(stat -c %s "$DUMP")"; kv BACKUP_SHA256 "$DUMP_SHA"; kv BACKUP_TOC_ENTRIES "$entries"
# Dumps contain member data. Retention is a team decision, so nothing is deleted here; the count
# is reported so old copies can be removed under the agreed policy.
kv REHEARSAL_DUMPS_ON_HOST "$(ls "$OPS_STATE"/rehearsal-*/prod-*.dump 2>/dev/null | wc -l)"

sec "5. isolated restore"
PG_IMAGE=$(docker inspect -f '{{.Config.Image}}' "$PG")
TMP_PASS=$(head -c 24 /dev/urandom | od -An -tx1 | tr -d ' \n')
# Passwords go through mode-600 env files, never the argument list (sudo resets the environment,
# so "-e NAME" without a value would arrive empty).
printf 'POSTGRES_USER=postgres\nPOSTGRES_DB=rehearsal\nPOSTGRES_PASSWORD=%s\n' "$TMP_PASS" > "$WORK/tmp-pg.env"
printf 'FLYWAY_URL=jdbc:postgresql://127.0.0.1:5432/rehearsal\nFLYWAY_USER=postgres\nFLYWAY_PASSWORD=%s\n' "$TMP_PASS" > "$WORK/tmp-flyway.env"
docker run -d --name "$TMP_PG" --network none --env-file "$WORK/tmp-pg.env" \
  "$PG_IMAGE" >/dev/null 2>"$WORK/tmp.err" || fail TEMP_PG_START_FAILED "$(tail -3 "$WORK/tmp.err" | tr '\n' ' ')"
for _ in $(seq 1 60); do
  docker exec "$TMP_PG" pg_isready -U postgres -d rehearsal -q 2>/dev/null && break; sleep 2
done
sleep 3  # the official entrypoint restarts the server once after init
docker exec "$TMP_PG" pg_isready -U postgres -d rehearsal -q || fail TEMP_PG_NOT_READY "$(docker logs --tail 5 "$TMP_PG" 2>&1 | tr '\n' ' ')"
# Raw restore/Flyway errors can quote production rows; they stay in $WORK, only a summary prints.
docker exec -i "$TMP_PG" pg_restore -U postgres -d rehearsal --no-owner --no-acl --exit-on-error < "$DUMP" 2>"$WORK/restore.err" \
  || fail PG_RESTORE_FAILED "$(error_summary 5 < "$WORK/restore.err" | tr '\n' ' ') (full: $WORK/restore.err)"
tmp_sql() { docker exec "$TMP_PG" psql -X -U postgres -d rehearsal -v ON_ERROR_STOP=1 -At -F "	" -c "$1"; }
COUNT_SQL="SELECT string_agg(format('SELECT %L, count(*) FROM %I.%I', table_schema || '.' || table_name, table_schema, table_name), ' UNION ALL ' ORDER BY table_schema, table_name) FROM information_schema.tables WHERE table_type = 'BASE TABLE' AND table_schema NOT IN ('pg_catalog', 'information_schema') AND table_name <> 'flyway_schema_history'"
tmp_sql "$(tmp_sql "$COUNT_SQL")" | sort > "$WORK/counts-before.tsv" || fail ROW_COUNT_FAILED before
kv RESTORED_TABLES "$(wc -l < "$WORK/counts-before.tsv")"
kv RESTORED_TOP_VERSION "$(tmp_sql "SELECT max(version::int) FROM flyway_schema_history WHERE version ~ '^[0-9]+$' AND success")"

sec "6. flyway migrate on the copy ($FLYWAY_IMAGE)"
docker image inspect "$FLYWAY_IMAGE" >/dev/null 2>&1 || docker pull -q "$FLYWAY_IMAGE" >/dev/null 2>"$WORK/pull.err" \
  || fail FLYWAY_IMAGE_UNAVAILABLE "$(tail -2 "$WORK/pull.err" | tr '\n' ' ')"
flyway() {
  docker run --rm --network "container:$TMP_PG" -v "$WORK/migration:/flyway/sql:ro" \
    --env-file "$WORK/tmp-flyway.env" "$FLYWAY_IMAGE" -locations=filesystem:/flyway/sql -validateOnMigrate=true -baselineOnMigrate=false -outOfOrder=false "$@"
}
flyway_failure() {  # failing migration + error class/SQLSTATE, without row values
  { grep -o -E 'Migration V[0-9_.]+__[A-Za-z0-9_]+\.sql failed|Validate failed: [^.:]*' "$1" | head -3
    error_summary 5 < "$1"; } | tr '\n' ' '
  echo "(full: $1)"
}
flyway migrate > "$WORK/flyway-migrate.log" 2>&1 || fail FLYWAY_MIGRATE_FAILED "$(flyway_failure "$WORK/flyway-migrate.log")"
grep -E 'Successfully (applied|validated)|Schema .* is up to date|Migrating schema' "$WORK/flyway-migrate.log"
flyway validate > "$WORK/flyway-validate.log" 2>&1 || fail FLYWAY_VALIDATE_FAILED "$(flyway_failure "$WORK/flyway-validate.log")"
AFTER_TOP=$(tmp_sql "SELECT max(version::int) FROM flyway_schema_history WHERE version ~ '^[0-9]+$' AND success")
[ "$(tmp_sql "SELECT count(*) FROM flyway_schema_history WHERE NOT success")" = 0 ] || fail FLYWAY_FAILED_ROWS_AFTER_MIGRATE
[ "$AFTER_TOP" = "$RELEASE_TOP" ] || fail FLYWAY_TOP_MISMATCH "after=$AFTER_TOP release=$RELEASE_TOP"
kv REHEARSAL_TOP_VERSION "$AFTER_TOP"

sec "7. data preservation"
tmp_sql "$(tmp_sql "$COUNT_SQL")" | sort > "$WORK/counts-after.tsv" || fail ROW_COUNT_FAILED after
changed=$(join -t "	" "$WORK/counts-before.tsv" "$WORK/counts-after.tsv" | awk -F '\t' '$2 != $3')
[ -z "$changed" ] || fail ROW_COUNT_CHANGED "$(echo "$changed" | head -5 | tr '\n' ' ')"
missing=$(join -t "	" -v1 "$WORK/counts-before.tsv" "$WORK/counts-after.tsv")
[ -z "$missing" ] || fail TABLE_MISSING_AFTER_MIGRATE "$(echo "$missing" | head -5 | tr '\n' ' ')"
kv PRESERVED_TABLES "$(wc -l < "$WORK/counts-before.tsv")"
kv NEW_TABLES "$(join -t "	" -v2 "$WORK/counts-before.tsv" "$WORK/counts-after.tsv" | cut -f1 | tr '\n' ' ')"

{
  echo "sha=$SHA"; echo "build=$BUILD"; echo "at=$TS"; echo "prod_top=$PROD_TOP"; echo "release_top=$RELEASE_TOP"
  echo "pending=$PENDING"; echo "backup=$DUMP"; echo "backup_sha256=$DUMP_SHA"
} > "$OPS_STATE/rehearsal/$SHA.pass"
kv REHEARSAL_MARKER "$OPS_STATE/rehearsal/$SHA.pass"
kv F104_OPS_RESULT PASS
