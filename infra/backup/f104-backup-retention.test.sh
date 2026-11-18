#!/bin/sh
# f104-backup-retention 동작 확인. GNU find가 있는 리눅스에서 가짜 백업 트리로 돌린다.
# docker run --rm -v "$PWD/infra/backup:/work:ro" --entrypoint sh pgvector/pgvector:0.8.5-pg17-trixie /work/f104-backup-retention.test.sh
# (Git Bash에서도 sh infra/backup/f104-backup-retention.test.sh로 돈다. logger가 없다는 경고는 무시한다.)
set -u
S=$(cd "$(dirname "$0")" && pwd)/f104-backup-retention
export F104_CD_DIR=/tmp/cd F104_RETENTION_LOG=/tmp/retention.log
fail=0
check() { if eval "$2"; then echo "PASS $1"; else echo "FAIL $1"; fail=1; fi; }

boot() { # name days ok|bad
  d=$F104_CD_DIR/db-auto-bootstrap-$1; mkdir -p "$d"; echo PGDMP > "$d/pre-migration.dump"
  if [ "$3" = ok ]; then printf 'Successfully validated 74 migrations\n' > "$d/isolated-flyway.log"
  else printf 'ERROR: Validate failed\n' > "$d/isolated-flyway.log"; fi
  touch -d "$2 days ago" "$d"
}
reh() { # name days
  d=$F104_CD_DIR/ops-228/rehearsal-$1; mkdir -p "$d"; echo PGDMP > "$d/prod-$1.dump"
  (cd "$d" && sha256sum "$d/prod-$1.dump" > "$d/prod-$1.dump.sha256"); echo ok > "$d/flyway-validate.log"
  touch -d "$2 days ago" "$d"
}
daily() { # name days: f104-daily-backup 폴더(sha256·pg_restore --list만 확인, 격리 복원 없음)
  d=$F104_CD_DIR/daily-backup-$1; mkdir -p "$d"; echo PGDMP > "$d/prod.dump"; sha256sum "$d/prod.dump" > "$d/prod.dump.sha256"
  touch -d "$2 days ago" "$d"
}
old_db_rehearsal() { d=$F104_CD_DIR/db-rehearsal-$1; mkdir -p "$d"; echo PGDMP > "$d/production.dump"; touch -d "$2 days ago" "$d"; }
reset() { rm -rf "$F104_CD_DIR" /tmp/retention.log; mkdir -p "$F104_CD_DIR/ops-228" "$F104_CD_DIR/status"; }
exists() { [ -d "$F104_CD_DIR/$1" ]; }

# 1. 평소: 30일 지난 것만 지우고 새 것·다른 폴더는 남긴다
reset; boot A 40 ok; boot B 40 bad; old_db_rehearsal C 40; reh D 35; boot E 1 ok; boot F 1 bad
sh "$S" >/dev/null
check "1 old deleted" '! exists db-auto-bootstrap-A && ! exists db-auto-bootstrap-B && ! exists db-rehearsal-C && ! exists ops-228/rehearsal-D'
check "1 recent kept" 'exists db-auto-bootstrap-E && exists db-auto-bootstrap-F && exists status'
check "1 log has paths" 'grep -q "DELETED $F104_CD_DIR/db-auto-bootstrap-A" /tmp/retention.log && grep -q "KEEP latest verified $F104_CD_DIR/db-auto-bootstrap-E" /tmp/retention.log'

# 2. 백업이 멈춤: 전부 30일이 지나도 복원 검증된 가장 최신(D)은 남긴다
reset; boot A 40 ok; boot B 33 bad; old_db_rehearsal C 40; reh D 35
sh "$S" >/dev/null
check "2 latest verified kept even if old" 'exists ops-228/rehearsal-D'
check "2 others deleted" '! exists db-auto-bootstrap-A && ! exists db-auto-bootstrap-B && ! exists db-rehearsal-C'

# 3. 검증된 덤프가 없으면 아무것도 안 지운다
reset; boot B 40 bad; old_db_rehearsal C 40
sh "$S" >/dev/null
check "3 nothing deleted without verified backup" 'exists db-auto-bootstrap-B && exists db-rehearsal-C && grep -q SKIP /tmp/retention.log'

# 4. sha256이 깨진 리허설은 검증된 것으로 치지 않는다
reset; reh D 35; echo broken >> "$F104_CD_DIR/ops-228/rehearsal-D/prod-D.dump"; touch -d "35 days ago" "$F104_CD_DIR/ops-228/rehearsal-D"; boot A 40 ok
sh "$S" >/dev/null
check "4 corrupted dump not protected" '! exists ops-228/rehearsal-D && exists db-auto-bootstrap-A'

# 5. DRY_RUN은 지우지 않고 대상만 남긴다
reset; boot A 40 ok; boot B 40 bad; boot E 1 ok
DRY_RUN=1 sh "$S" >/dev/null
check "5 dry run deletes nothing" 'exists db-auto-bootstrap-A && exists db-auto-bootstrap-B'
check "5 dry run logs targets" 'grep -q "DRY_RUN WOULD_DELETE $F104_CD_DIR/db-auto-bootstrap-B" /tmp/retention.log'

# 6. 정기 덤프(S15P31F104-98): 30일 지난 daily는 지우고, daily는 검증본이 아니라서 오래된 검증본(A)을 계속 보호한다
reset; boot A 40 ok; daily X 40; daily Y 1
sh "$S" >/dev/null
check "6 old daily deleted, recent daily kept" '! exists daily-backup-X && exists daily-backup-Y'
check "6 daily is never the protected verified backup" 'exists db-auto-bootstrap-A && grep -q "KEEP latest verified $F104_CD_DIR/db-auto-bootstrap-A" /tmp/retention.log'

# 7. daily만 있고 복원 검증본이 없으면 아무것도 지우지 않는다
reset; daily X 40; daily Y 1
sh "$S" >/dev/null
check "7 daily only, no verified backup: nothing deleted" 'exists daily-backup-X && exists daily-backup-Y && grep -q SKIP /tmp/retention.log'

exit $fail
