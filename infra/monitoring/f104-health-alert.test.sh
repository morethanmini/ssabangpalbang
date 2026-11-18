#!/bin/sh
# shellcheck disable=SC2034  # 변수는 check의 eval 문자열 안에서 쓴다
# f104-health-alert 동작 확인(S15P31F104-98). curl·docker·df·systemctl을 가짜로 바꿔 돌린다.
# 네트워크에 나가지 않는다: 웹훅 호출은 가짜 curl이 받아 횟수와 본문만 기록한다(URL은 .invalid 가짜 값).
#   sh infra/monitoring/f104-health-alert.test.sh
#   docker run --rm -v "$PWD/infra/monitoring:/work:ro" --entrypoint sh pgvector/pgvector:0.8.5-pg17-trixie /work/f104-health-alert.test.sh
set -u
S=$(cd "$(dirname "$0")" && pwd)/f104-health-alert
W=$(mktemp -d)
FAKE_URL='https://hooks.invalid/f104/FAKE-WEBHOOK-TOKEN-0000'
export STUB=$W/stub PATH="$W/bin:$PATH" F104_CD_DIR=$W/cd F104_ALERT_STATE_DIR=$W/state F104_ALERT_LOG=$W/alert.log \
  F104_ALERT_WEBHOOK_FILE=$W/secret/webhook.url F104_ALERT_RETRY_SECONDS=0 F104_PUBLIC_URL=https://public.invalid
fail=0
check() {  # description, condition
  if eval "$2"; then echo "PASS $1"; else echo "FAIL $1"; fail=1; sed 's/^/     | /' "$W/out" | tail -12; fi
}

mkdir -p "$W/bin"
# curl: -K(웹훅)이면 표준 입력의 설정에서 URL을 받아 기록하고 본문을 남긴다. 아니면 공개 health 코드.
cat > "$W/bin/curl" <<'EOF'
#!/bin/sh
S=$STUB
case " $* " in
  *" -K "*)
    cat > "$S/last_config"
    body=; prev=
    for a in "$@"; do [ "$prev" = --data-binary ] && body=${a#@}; prev=$a; done
    n=$(( $(cat "$S/sent" 2>/dev/null || echo 0) + 1 )); echo "$n" > "$S/sent"
    cp "$body" "$S/body.$n"
    if [ -f "$S/webhook_fail" ]; then printf 500; exit 22; fi
    printf 200 ;;
  *) cat "$S/public_code" ;;
esac
exit 0
EOF
cat > "$W/bin/docker" <<'EOF'
#!/bin/sh
case "$*" in
  *app-1*) cat "$STUB/app.health" ;;
  *ai-1*) cat "$STUB/ai.health" ;;
esac
EOF
cat > "$W/bin/df" <<'EOF'
#!/bin/sh
echo 'Filesystem 1024-blocks Used Available Capacity Mounted on'
echo "/dev/root 100 $(cat "$STUB/disk") 1 $(cat "$STUB/disk")% /"
EOF
printf '#!/bin/sh\ncat "$STUB/deploy" 2>/dev/null || echo inactive\n' > "$W/bin/systemctl"
chmod +x "$W/bin/"*

reset() {
  rm -rf "$STUB" "$F104_ALERT_STATE_DIR" "$F104_ALERT_LOG" "$F104_CD_DIR" "$W/secret"
  mkdir -p "$STUB" "$F104_CD_DIR/daily-backup-20261102T062501Z" "$W/secret"
  echo 200 > "$STUB/public_code"; echo healthy > "$STUB/app.health"; echo healthy > "$STUB/ai.health"; echo 40 > "$STUB/disk"
  touch "$F104_CD_DIR/daily-backup-20261102T062501Z/prod.dump"
  (umask 077; echo "$FAKE_URL" > "$F104_ALERT_WEBHOOK_FILE")
  F104_ALERT_SECRET_OWNER=$(stat -c %U "$F104_ALERT_WEBHOOK_FILE"); export F104_ALERT_SECRET_OWNER
}
# Git Bash(NTFS)는 POSIX mode를 일정하게 보여 주지 못한다(같은 파일이 600·644로 번갈아 보임). 거기서만 가짜 stat이
# 비밀 파일을 "<소유자> 600"으로 답하고, 권한 거부 케이스(11)는 리눅스에서만 돈다.
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) ON_MSYS=1 ;; *) ON_MSYS= ;; esac
if [ -n "$ON_MSYS" ]; then
  REAL_STAT=$(command -v stat)
  cat > "$W/bin/stat" <<EOF
#!/bin/sh
if [ "\$1 \$2" = "-c %U %a" ] && [ "\$3" = "$F104_ALERT_WEBHOOK_FILE" ]; then echo "\$($REAL_STAT -c %U "\$3") 600"; exit 0; fi
exec $REAL_STAT "\$@"
EOF
  chmod +x "$W/bin/stat"
fi
run() { sh "$S" "$@" > "$W/out" 2>&1; echo $? > "$W/rc"; }
sent() { cat "$STUB/sent" 2>/dev/null || echo 0; }
no_secret() { ! grep -q 'FAKE-WEBHOOK-TOKEN' "$W/out" "$F104_ALERT_LOG" 2>/dev/null; }

# 1. 첫 실행, 모두 정상: 보내지 않고 상태만 남긴다
reset; run
check "1 all OK on the first run sends nothing" '[ "$(sent)" = 0 ] && grep -q "^RESULT=NO_CHANGE$" "$W/out" && [ -f "$F104_ALERT_STATE_DIR/state" ]'

# 2. 공개 health 200 -> 502: 1회 보낸다(웹훅 URL은 stdin 설정으로만 전달)
echo 502 > "$STUB/public_code"; run
check "2 OK -> FAIL sends once" '[ "$(sent)" = 1 ] && grep -q "^RESULT=SENT$" "$W/out" && grep -q "장애 public_health: http=502" "$STUB/body.1"'
check "2 body is one JSON object with the text key" 'grep -q "^{\"text\":\"\[F104 운영\] 장애 1건, 회복 0건" "$STUB/body.1" && [ "$(wc -l < "$STUB/body.1" | tr -d " ")" = 0 ]'
check "2 URL reached curl through stdin only" 'grep -q -F "url = \"$FAKE_URL\"" "$STUB/last_config"'

# 3. 같은 상태 반복: 보내지 않는다
run
check "3 same state again sends nothing" '[ "$(sent)" = 1 ] && grep -q "^RESULT=NO_CHANGE$" "$W/out"'

# 4. 회복: 1회 보낸다
echo 200 > "$STUB/public_code"; run
check "4 FAIL -> OK sends the recovery once" '[ "$(sent)" = 2 ] && grep -q "회복 public_health: http=200" "$STUB/body.2"'
run
check "4 recovered state repeated sends nothing" '[ "$(sent)" = 2 ]'

# 5. 웹훅 실패: 상태를 바꾸지 않아 다음 주기에 다시 보내고, 성공한 뒤에는 멈춘다
reset; run; echo unhealthy > "$STUB/app.health"; touch "$STUB/webhook_fail"; run
check "5 failed webhook is logged and the run fails" '[ "$(cat "$W/rc")" = 1 ] && grep -q "SEND_FAILED changes=1 http=500" "$F104_ALERT_LOG" && grep -q "^app OK" "$F104_ALERT_STATE_DIR/state"'
rm -f "$STUB/webhook_fail"; run
check "5 next run retries and succeeds" '[ "$(sent)" = 2 ] && grep -q "^RESULT=SENT$" "$W/out" && grep -q "장애 app: health=unhealthy" "$STUB/body.2"'
run
check "5 after the retry nothing more is sent" '[ "$(sent)" = 2 ]'

# 6. 디스크 85% 이상, 덤프 나이 26시간 초과: 두 항목 장애를 한 메시지로
reset; run; echo 91 > "$STUB/disk"; touch -d '30 hours ago' "$F104_CD_DIR/daily-backup-20261102T062501Z/prod.dump"; run
check "6 disk and old backup in one message" '[ "$(sent)" = 1 ] && grep -q "장애 disk: used=91% limit=85%" "$STUB/body.1" && grep -q "장애 backup: newest_dump_age_h=30 limit_h=26" "$STUB/body.1"'

# 7. 덤프가 하나도 없으면 backup 장애
reset; rm -rf "$F104_CD_DIR/daily-backup-20261102T062501Z"; run
check "7 no dump at all is a backup failure" '[ "$(sent)" = 1 ] && grep -q "장애 backup: newest_dump=none" "$STUB/body.1"'

# 8. CD 배포 중: app이 잠깐 unhealthy여도 보내지 않고, 배포가 끝난 뒤에도 비정상이면 그때 보낸다
reset; run; echo activating > "$STUB/deploy"; echo starting > "$STUB/app.health"; echo 502 > "$STUB/public_code"; run
check "8 deploy running holds health items" '[ "$(sent)" = 0 ] && grep -q "^DEPLOY_RUNNING=yes$" "$W/out" && grep -q "^CHECK app=OK held_during_deploy$" "$W/out"'
echo inactive > "$STUB/deploy"; echo unhealthy > "$STUB/app.health"; run
check "8 still unhealthy after the deploy is sent" '[ "$(sent)" = 1 ] && grep -q "장애 app: health=unhealthy" "$STUB/body.1"'

# 9. --dry-run: 판정만 출력, 보내지 않고 상태도 그대로
reset; run; echo 502 > "$STUB/public_code"; run --dry-run
check "9 dry run prints the verdict only" '[ "$(sent)" = 0 ] && grep -q "^WOULD_SEND 장애 public_health: http=502$" "$W/out" && grep -q "^RESULT=DRY_RUN" "$W/out" && grep -q "^public_health OK" "$F104_ALERT_STATE_DIR/state"'

# 10. --test: 테스트 메시지 1회, 호스트 로그 SENT test, 상태 파일 안 만듦
reset; run --test
check "10 --test sends one message and logs SENT test" '[ "$(sent)" = 1 ] && grep -q "SENT test http=200" "$F104_ALERT_LOG" && grep -q "알림 테스트" "$STUB/body.1" && [ ! -e "$F104_ALERT_STATE_DIR/state" ]'

# 11. 비밀 파일 권한이 600이 아니면 읽지 않고 보내지 않는다(다음 주기에 다시 시도)
reset; run; rm -f "$F104_ALERT_WEBHOOK_FILE"; (umask 022; echo "$FAKE_URL" > "$F104_ALERT_WEBHOOK_FILE"); echo 502 > "$STUB/public_code"
if [ -n "$ON_MSYS" ]; then
  echo "SKIP 11 insecure webhook file is refused (Git Bash on NTFS cannot show POSIX modes; runs on Linux)"
else
  run
  check "11 insecure webhook file is refused" '[ "$(sent)" = 0 ] && [ "$(cat "$W/rc")" = 1 ] && grep -q "CONFIG_ERROR WEBHOOK_FILE_INSECURE" "$F104_ALERT_LOG" && grep -q "^public_health OK" "$F104_ALERT_STATE_DIR/state"'
fi

# 12. URL이 아닌 내용은 쓰지 않는다
reset; run; (umask 077; echo 'not-a-url FAKE-WEBHOOK-TOKEN-0000' > "$F104_ALERT_WEBHOOK_FILE"); echo 502 > "$STUB/public_code"; run
check "12 invalid webhook content is refused without printing it" '[ "$(sent)" = 0 ] && grep -q "CONFIG_ERROR WEBHOOK_URL_INVALID" "$F104_ALERT_LOG"'

# 13. Discord처럼 content 키를 쓰는 채널
reset; run; echo 502 > "$STUB/public_code"; F104_ALERT_PAYLOAD_KEY=content run
check "13 payload key is configurable" 'grep -q "^{\"content\":" "$STUB/body.1"'

# 14. 어떤 실행에서도 출력·호스트 로그에 웹훅 URL이 나오지 않는다(위 케이스의 마지막 출력 + 전체 재실행)
reset; run --test; t1=$(no_secret && echo ok); echo 502 > "$STUB/public_code"; run; t2=$(no_secret && echo ok); touch "$STUB/webhook_fail"; echo 200 > "$STUB/public_code"; run
check "14 webhook URL never printed or logged" '[ "$t1" = ok ] && [ "$t2" = ok ] && no_secret'

# 15. 실패한 리허설이 남긴 덤프 조각(.sha256 없음)은 최신 백업으로 세지 않는다. pg_dump가 끝나 .sha256이 있으면 센다
reset; run; touch -d '30 hours ago' "$F104_CD_DIR/daily-backup-20261102T062501Z/prod.dump"
mkdir -p "$F104_CD_DIR/ops-228/rehearsal-20261102T100000Z"; touch "$F104_CD_DIR/ops-228/rehearsal-20261102T100000Z/prod-20261102T100000Z.dump"
run --dry-run
check "15 rehearsal fragment without .sha256 is not a backup" 'grep -q "^CHECK backup=FAIL newest_dump_age_h=30 limit_h=26$" "$W/out"'
touch "$F104_CD_DIR/ops-228/rehearsal-20261102T100000Z/prod-20261102T100000Z.dump.sha256"; run --dry-run
check "15 finished rehearsal dump with .sha256 counts" 'grep -q "^CHECK backup=OK newest_dump_age_h=0$" "$W/out"'

rm -rf "$W"
exit $fail
