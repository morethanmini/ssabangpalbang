# 운영 DB 덤프 도구

| 파일 | 하는 일 | 운영 설치 위치 |
|---|---|---|
| `f104-backup-retention` | 덤프 폴더 30일 보존. 복원 검증된 최신 덤프 1개는 보호(BE-031, S15P31F104-230) | `/etc/cron.daily/f104-backup-retention` (2026-10-29 설치) |
| `f104-daily-backup` | 일 1회 정기 덤프 `daily-backup-<UTC>/prod.dump`(+`.sha256`, mode 600). RPO 24시간(S15P31F104-98 Q2·Q3=B) | `/etc/cron.daily/f104-daily-backup` (U5) |

정기 덤프는 만들 때 `sha256`과 `pg_restore --list`만 확인한다. 격리 복원을 하지 않으므로 보존 스크립트의
"복원 검증" 기준에 들지 않고(마지막 복구본 보호 대상이 아님) 30일이 지나면 지워진다. 복구에 쓰려면 먼저 격리
복원으로 검증한다(`docs/ops/F104_BACKUP_RESTORE_RUNBOOK.md`).

동작 확인(가짜 docker, 실제 DB 없음):

```sh
docker run --rm -v "$PWD/infra/backup:/work:ro" --entrypoint sh pgvector/pgvector:0.8.5-pg17-trixie /work/f104-backup-retention.test.sh
docker run --rm -v "$PWD/infra/backup:/work:ro" --entrypoint sh pgvector/pgvector:0.8.5-pg17-trixie /work/f104-daily-backup.test.sh
```

## 정기 덤프 설치 (사용자 단계 U5)

위험도: 중간. 매일 운영 DB를 `pg_dump`한다(읽기만, 약 12MB 기준 수 초의 읽기 부하). 덤프 30개(약 12MB×30)가
같은 EC2 디스크에 쌓인다(회원 데이터 포함, 다른 저장소 사본은 Q10 Deferred). 운영 DB·컨테이너·CD timer는 바꾸지 않는다.

**보존 스크립트도 같이 바꿔야 한다.** 운영에 설치된 `f104-backup-retention`은 `daily-backup-*`를 모르는 이전 판이라
그대로 두면 정기 덤프가 지워지지 않는다.

1. 운영자 PC(Windows PowerShell, 저장소 루트, develop 병합본)에서 파일을 올린다.

   ```powershell
   $key = "$HOME\.ssh\ssafy-f104\K15F104T.pem"
   scp -i $key infra\backup\f104-daily-backup infra\backup\f104-backup-retention ubuntu@k15f104.p.ssafy.io:/tmp/
   Get-FileHash infra\backup\f104-daily-backup, infra\backup\f104-backup-retention | Format-Table Hash, Path
   ```

2. 호스트에서 해시를 비교하고, 바꾸기 전 보존 스크립트를 남긴 뒤 설치한다.

   ```sh
   sha256sum /tmp/f104-daily-backup /tmp/f104-backup-retention   # 1의 Hash와 같아야 한다
   sudo cp -p /etc/cron.daily/f104-backup-retention /root/f104-backup-retention.before-98
   sudo install -o root -g root -m 755 /tmp/f104-backup-retention /etc/cron.daily/f104-backup-retention
   sudo install -o root -g root -m 755 /tmp/f104-daily-backup /etc/cron.daily/f104-daily-backup
   rm -f /tmp/f104-daily-backup /tmp/f104-backup-retention
   ```

3. 보존 스크립트를 dry-run으로 확인한다(지우지 않음).

   ```sh
   sudo DRY_RUN=1 /etc/cron.daily/f104-backup-retention
   ```

   기대: `KEEP latest verified ...`, `DRY_RUN DONE retention_days=30 candidates=<N> failed=0`. 설치 전과 같은 날의
   대상 수와 비교해 갑자기 늘지 않았는지 본다(정기 덤프는 처음 30일 동안 대상이 아니다).

4. 첫 정기 덤프를 지금 한 번 만든다(디스크 여유 DB 크기×2+1GiB 확인 포함).

   ```sh
   sudo /etc/cron.daily/f104-daily-backup
   sudo tail -1 /var/log/f104-daily-backup.log
   sudo sh -c 'd=$(ls -d /home/ubuntu/.config/ssabangpalbang-f104/cd/daily-backup-* | tail -1); sha256sum -c "$d/prod.dump.sha256"; stat -c "%U %a %n" "$d" "$d/prod.dump"'
   ```

   PASS: 로그 `DONE dir=... bytes=<N> sha256_12=<12자> toc_entries=<N> db_bytes=<N>`, `sha256sum -c`가 `OK`,
   폴더 `root 700`, 덤프 `root 600`. FAIL: `FAILED <단계>`(예: `INSUFFICIENT_DISK free=… need=…`, `PG_DUMP_FAILED`).
   실패하면 폴더는 남지 않는다. 재시도 전에 원인을 해결한다.

5. 다음 날과 그다음 날 `Invoke-F104Ops.ps1 -Step retentioncheck`(U2)에서 `DUMP_NEWEST_AGE_DAYS` ≤ 1과
   `DUMP=... daily-backup-<UTC>/prod.dump` 줄이 이틀 연속 새로 생긴 것을 확인한다. 장부에는 폴더 이름의 UTC 시각,
   `sha256_12`, `bytes`만 옮긴다.

cron.daily는 Ubuntu 기본 06:25(호스트 시간대, anacron이 있으면 그 일정)에 이름 순서로 돌기 때문에
`f104-backup-retention`이 `f104-daily-backup`보다 먼저 실행된다.

## 끄기·되돌리기

```sh
sudo rm -f /etc/cron.daily/f104-daily-backup
sudo install -o root -g root -m 755 /root/f104-backup-retention.before-98 /etc/cron.daily/f104-backup-retention   # 보존 스크립트를 이전 판으로
```

이미 만든 `daily-backup-*` 폴더는 손으로 지우지 않는다. 새 보존 스크립트가 남아 있으면 30일 뒤 지워지고, 이전 판으로
되돌렸다면 그 폴더의 처리는 팀 결정(BE-031)을 따른다.
