#!/bin/sh
# shellcheck disable=SC2034  # 변수는 check의 eval 문자열 안에서 쓴다
# f104-daily-backup 동작 확인(S15P31F104-98). 가짜 docker(pg_dump·psql·pg_restore --list)로 돌린다. 실제 DB 없음.
# docker run --rm -v "$PWD/infra/backup:/work:ro" --entrypoint sh pgvector/pgvector:0.8.5-pg17-trixie /work/f104-daily-backup.test.sh
# (Git Bash에서도 sh infra/backup/f104-daily-backup.test.sh로 돈다.)
set -u
S=$(cd "$(dirname "$0")" && pwd)/f104-daily-backup
W=$(mktemp -d)
export F104_CD_DIR=$W/cd F104_DAILY_BACKUP_LOG=$W/daily.log STUB=$W/stub PATH="$W/bin:$PATH"
fail=0
check() { if eval "$2"; then echo "PASS $1"; else echo "FAIL $1"; fail=1; sed 's/^/     | /' "$F104_DAILY_BACKUP_LOG" 2>/dev/null | tail -5; fi; }

mkdir -p "$W/bin"
cat > "$W/bin/docker" <<'EOF'
#!/bin/sh
S=$STUB
case "$1" in
  inspect) cat "$S/pg_status" 2>/dev/null || echo running ;;
  exec)
    case "$*" in
      *pg_database_size*) cat "$S/db_size" 2>/dev/null || echo 1000 ;;
      *pg_dump*) case "$*" in *--exclude-table-data=public.identity_verification_request*) ;; *) echo 'identity data exclusion missing' >&2; exit 1 ;; esac
                 echo pg_dump >> "$S/calls"
                 [ -f "$S/dump_fail" ] && { echo "pg_dump: error: query failed: ERROR: permission denied (user1@example.test)" >&2; exit 1; }
                 printf 'PGDMP fake custom dump\n' ;;
      *"pg_restore --list"*) cat > /dev/null
                 [ -f "$S/list_fail" ] && { echo "pg_restore: error: input file does not appear to be a valid archive" >&2; exit 1; }
                 printf ';\n; Archive created at fake\n1; 2615 2200 SCHEMA - public\n2; 1259 16385 TABLE public a\n' ;;
    esac ;;
esac
exit 0
EOF
chmod +x "$W/bin/docker"

reset() { rm -rf "$F104_CD_DIR" "$STUB" "$F104_DAILY_BACKUP_LOG"; mkdir -p "$F104_CD_DIR" "$STUB"; }
dirs() { find "$F104_CD_DIR" -mindepth 1 -maxdepth 1 -type d -name 'daily-backup-*' | wc -l | tr -d ' '; }
newest() { find "$F104_CD_DIR" -mindepth 1 -maxdepth 1 -type d -name 'daily-backup-*' | sort | tail -1; }

# 1. 평소: daily-backup-<UTC>/prod.dump + .sha256(맞음), mode 600, 반쯤 쓴 파일 없음, 로그는 요약만
reset; sh "$S" >/dev/null; rc=$?
D=$(newest)
check "1 exit 0 and one folder" '[ "$rc" = 0 ] && [ "$(dirs)" = 1 ]'
check "1 folder name is daily-backup-<UTC>" 'basename "$D" | grep -q -E "^daily-backup-[0-9]{8}T[0-9]{6}Z$"'
check "1 dump and sha256 match" '[ -s "$D/prod.dump" ] && sha256sum -c --status "$D/prod.dump.sha256"'
# Git Bash(NTFS)는 POSIX mode를 보여 주지 못해 리눅스에서만 확인한다.
case "$(uname -s)" in
  MINGW*|MSYS*|CYGWIN*) echo "SKIP 1 files mode 600, folder 700 (Git Bash on NTFS cannot show POSIX modes; runs on Linux)" ;;
  *) check "1 files mode 600, folder 700" '[ "$(stat -c %a "$D/prod.dump")" = 600 ] && [ "$(stat -c %a "$D/prod.dump.sha256")" = 600 ] && [ "$(stat -c %a "$D")" = 700 ]' ;;
esac
check "1 no partial file left" '[ ! -e "$D/prod.dump.partial" ]'
check "1 log has the summary only" 'grep -q -E "DONE dir=$D bytes=[0-9]+ sha256_12=[0-9a-f]{12} toc_entries=2 db_bytes=1000$" "$F104_DAILY_BACKUP_LOG" && ! grep -q PGDMP "$F104_DAILY_BACKUP_LOG"'

# 2. 하루 뒤 다시 돌면 새 폴더가 하나 더 생긴다(이틀 연속 새 폴더, U5)
sleep 1; sh "$S" >/dev/null
check "2 a second run adds a new folder" '[ "$(dirs)" = 2 ]'

# 3. pg_dump 실패: 폴더를 남기지 않고, 오류 줄의 이메일은 가린다
reset; touch "$STUB/dump_fail"; sh "$S" >/dev/null; rc=$?
check "3 pg_dump failure leaves no folder" '[ "$rc" = 1 ] && [ "$(dirs)" = 0 ] && grep -q "FAILED PG_DUMP_FAILED" "$F104_DAILY_BACKUP_LOG"'
check "3 error line is masked" '! grep -q "example.test" "$F104_DAILY_BACKUP_LOG" && grep -q "EMAIL" "$F104_DAILY_BACKUP_LOG"'

# 4. pg_restore --list 실패: 덤프가 있어도 폴더를 지운다
reset; touch "$STUB/list_fail"; sh "$S" >/dev/null; rc=$?
check "4 unreadable dump leaves no folder" '[ "$rc" = 1 ] && [ "$(dirs)" = 0 ] && grep -q "FAILED PG_RESTORE_LIST_FAILED" "$F104_DAILY_BACKUP_LOG"'

# 5. 디스크 여유 부족(DB 크기×2+1GiB): pg_dump를 부르지 않는다
reset; echo 999999999999999 > "$STUB/db_size"; sh "$S" >/dev/null; rc=$?
check "5 insufficient disk: no dump, no folder" '[ "$rc" = 1 ] && [ "$(dirs)" = 0 ] && [ ! -e "$STUB/calls" ] && grep -q "FAILED INSUFFICIENT_DISK" "$F104_DAILY_BACKUP_LOG"'

# 6. postgres 컨테이너가 떠 있지 않음
reset; echo exited > "$STUB/pg_status"; sh "$S" >/dev/null; rc=$?
check "6 postgres not running" '[ "$rc" = 1 ] && [ "$(dirs)" = 0 ] && grep -q "FAILED PG_NOT_RUNNING" "$F104_DAILY_BACKUP_LOG"'

# 7. DB 크기 조회가 숫자가 아니면 멈춘다(조회 결과를 그대로 로그에 쓰지 않음)
reset; echo 'ERROR: something' > "$STUB/db_size"; sh "$S" >/dev/null; rc=$?
check "7 non-numeric DB size stops" '[ "$rc" = 1 ] && [ "$(dirs)" = 0 ] && grep -q "FAILED DB_SIZE_READ_FAILED" "$F104_DAILY_BACKUP_LOG" && ! grep -q something "$F104_DAILY_BACKUP_LOG"'

# 8. df가 실패(빈 출력)하거나 여유 칸이 숫자가 아니면 FAILED DISK_CHECK_FAILED로 멈추고 pg_dump를 부르지 않는다
mkdir -p "$W/bin-df"
printf '#!/bin/sh\n[ -f "$STUB/df_garbage" ] && { echo "Filesystem 1024-blocks Used Available Capacity Mounted on"; echo "/dev/root 100 50 - 50%% /"; exit 0; }\nexit 1\n' > "$W/bin-df/df"
chmod +x "$W/bin-df/df"
reset; PATH="$W/bin-df:$PATH" sh "$S" >/dev/null 2>&1; rc=$?
check "8 empty df output stops with DISK_CHECK_FAILED" '[ "$rc" = 1 ] && [ "$(dirs)" = 0 ] && [ ! -e "$STUB/calls" ] && grep -q "FAILED DISK_CHECK_FAILED" "$F104_DAILY_BACKUP_LOG"'
reset; touch "$STUB/df_garbage"; PATH="$W/bin-df:$PATH" sh "$S" >/dev/null 2>&1; rc=$?
check "8 non-numeric df value stops with DISK_CHECK_FAILED" '[ "$rc" = 1 ] && [ "$(dirs)" = 0 ] && [ ! -e "$STUB/calls" ] && grep -q "FAILED DISK_CHECK_FAILED" "$F104_DAILY_BACKUP_LOG"'

rm -rf "$W"
exit $fail
