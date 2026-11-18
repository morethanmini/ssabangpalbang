# 운영 장애 알림 (S15P31F104-98, Q1)

`f104-health-alert`는 운영 EC2에서 5분마다 root로 실행되어 아래 다섯 항목을 보고, 상태가 바뀔 때만
웹훅 메시지를 한 번 보낸다(장애 1회, 회복 1회). 채널과 무관하게 incoming webhook URL 하나만 있으면 된다.

| 항목 | 정상 기준 | 기본값(환경 변수) |
|---|---|---|
| `public_health` | 공개 `/actuator/health` HTTP 200. 실패하면 15초 뒤 한 번 더 확인 | `F104_PUBLIC_URL`, `F104_ALERT_RETRY_SECONDS=15` |
| `app`, `ai` | 컨테이너 Docker health `healthy` | `F104_APP_CONTAINER`, `F104_AI_CONTAINER` |
| `disk` | 루트(`/`) 사용률 85% 미만 | `F104_ALERT_DISK_PATH=/`, `F104_ALERT_DISK_PERCENT=85` |
| `backup` | 가장 최신 DB 덤프(CD 자동 배포·리허설·`f104-daily-backup`)의 나이 26시간 이하. RPO 24시간(Q2) + cron 시각 여유 2시간. ops 리허설 덤프는 옆에 `.sha256`이 있는 것(pg_dump가 끝난 것)만 센다 | `F104_ALERT_MAX_DUMP_AGE_HOURS=26` |

- CD 컨트롤러(`f104-auto-deploy.service`)가 배포 중이면 `public_health`·`app`·`ai`는 이전 상태를 유지한다.
  배포가 끝난 뒤에도 비정상이면 다음 주기에 보낸다.
- 보내기에 실패하면 상태 파일을 바꾸지 않으므로 다음 주기(5분 뒤)에 같은 내용을 다시 보낸다.
- 웹훅 URL은 root 소유 mode 600 파일 `/etc/f104-health-alert/webhook.url`에서만 읽는다. 저장소·명령 인자·출력·
  로그에 넣지 않는다(curl에는 표준 입력 설정으로 넘김). 권한이 다르면 `CONFIG_ERROR WEBHOOK_FILE_INSECURE`로 멈춘다.
- 본문은 `{"text": "<메시지>"}`(Mattermost·Slack 등). Discord처럼 `content` 키를 쓰는 채널은
  `F104_ALERT_PAYLOAD_KEY=content`.
- 메시지·로그에는 항목 이름, HTTP 코드, health 상태, 사용률, 덤프 나이(시간)만 들어간다.
- 호스트 로그 `/var/log/f104-health-alert.log`: `SENT`, `SEND_FAILED`, `CONFIG_ERROR`만 남는다(평소 점검은 기록하지 않음).
  상태 파일은 `/var/lib/f104-health-alert/state`.
- 동작 확인(네트워크 없음, 가짜 curl): `sh infra/monitoring/f104-health-alert.test.sh`

## 설치 (사용자 단계 U4, 채널·수신자가 정해진 뒤)

전제: 채널 소유자가 incoming webhook 생성을 승인했다(외부로 나가는 연결). 일일 백업(U5,
`infra/backup/README.md`)을 먼저 설치하면 첫 실행에서 `backup` 장애 알림이 바로 가지 않는다. 일일 백업 없이
설치하면 마지막 덤프가 26시간보다 오래돼 첫 실행에 `장애 backup`이 한 번 간다(정상 동작).

위험도: 낮음~중간. 호스트에 스크립트 1개, cron 1줄, root 600 비밀 파일 1개를 추가한다. 운영 DB·컨테이너·
CD timer는 건드리지 않는다.

1. 운영자 PC(Windows PowerShell, 저장소 루트, develop 병합본)에서 파일을 올린다.

   ```powershell
   $key = "$HOME\.ssh\ssafy-f104\K15F104T.pem"
   scp -i $key infra\monitoring\f104-health-alert infra\monitoring\f104-health-alert.cron ubuntu@k15f104.p.ssafy.io:/tmp/
   Get-FileHash infra\monitoring\f104-health-alert, infra\monitoring\f104-health-alert.cron | Format-Table Hash, Path
   ```

2. 호스트에서 해시를 비교하고 설치한다.

   ```sh
   sha256sum /tmp/f104-health-alert /tmp/f104-health-alert.cron   # 1의 Hash와 같아야 한다(대소문자 무시)
   sudo install -o root -g root -m 755 /tmp/f104-health-alert /usr/local/sbin/f104-health-alert
   sudo install -d -o root -g root -m 700 /etc/f104-health-alert
   ```

3. 웹훅 URL을 root 600 파일에 넣는다. URL을 명령 줄에 쓰지 않도록 붙여 넣기로 입력한다.

   ```sh
   sudo sh -c 'umask 077; cat > /etc/f104-health-alert/webhook.url'
   # URL 한 줄을 붙여 넣고 Enter, Ctrl-D
   sudo chown root:root /etc/f104-health-alert/webhook.url && sudo chmod 600 /etc/f104-health-alert/webhook.url
   sudo stat -c '%U %a' /etc/f104-health-alert/webhook.url   # 기대: root 600
   ```

4. 판정만 확인한다(보내지 않음, 상태 파일 안 바뀜).

   ```sh
   sudo /usr/local/sbin/f104-health-alert --dry-run
   ```

   기대: `CHECK public_health=OK http=200`, `CHECK app=OK health=healthy`, `CHECK ai=OK health=healthy`,
   `CHECK disk=OK used=<N>%`, `CHECK backup=OK newest_dump_age_h=<N>`, `RESULT=DRY_RUN ...`.
   `FAIL`이 있으면 그 항목이 첫 실행에 알림으로 간다.

5. 테스트 메시지를 한 번 보낸다.

   ```sh
   sudo /usr/local/sbin/f104-health-alert --test
   sudo tail -1 /var/log/f104-health-alert.log
   ```

   PASS: 채널에 "알림 테스트" 메시지가 오고 로그 마지막 줄이 `SENT test http=2xx`.
   FAIL: `SEND_FAILED test http=<코드> curl_rc=<코드>`(URL·채널 설정 확인) 또는 `CONFIG_ERROR ...`(3 다시).

6. 5분 주기를 켠다.

   ```sh
   sudo install -o root -g root -m 644 /tmp/f104-health-alert.cron /etc/cron.d/f104-health-alert
   rm -f /tmp/f104-health-alert /tmp/f104-health-alert.cron
   ```

   다음 주기 뒤 `sudo cat /var/lib/f104-health-alert/state`에 다섯 항목이 `OK`로 있으면 PASS.
   장부(`docs/review/INF-002_VERIFICATION.md` U4)에는 설치 시각, `SENT test` 줄의 시각·HTTP 코드, `--dry-run`의
   `CHECK` 판정만 옮긴다. URL은 옮기지 않는다.

## 끄기·되돌리기

```sh
sudo rm -f /etc/cron.d/f104-health-alert                  # 주기 실행 중지
sudo rm -f /usr/local/sbin/f104-health-alert               # 스크립트 제거
sudo rm -rf /etc/f104-health-alert /var/lib/f104-health-alert   # 비밀 파일·상태 제거(채널 쪽 webhook도 폐기)
```
