# F104 운영 가동·백업·복원·장애 대응 Runbook (S15P31F104-98, INF-002)

- 작성: 2026-11-02, 기준 develop `d818b66`. 결정값은 [스펙](../review/spec-s15p31f104-98.md) Spec Change Log "승인"(2026-11-02)을 따른다.
- 증빙 장부: [INF-002_VERIFICATION.md](../review/INF-002_VERIFICATION.md). 이 Runbook의 점검·리허설 결과는 장부 5절 칸에 적는다.
- 기존 절차는 복사하지 않고 링크한다. CD 단계·원인표는 [F104_CD_RECOVERY_STATUS.md](F104_CD_RECOVERY_STATUS.md), 보존·재파기는 [BE-031.md](../requirements/BE-031.md) "백업"·"복원 뒤 다시 파기"와 [INF-007_OPERATIONS.md](../INF-007_OPERATIONS.md)를 본다.
- 운영 명령은 모두 EC2 키를 가진 사람이 Windows PowerShell에서 실행한다(`infra\cd\ops`에서 `powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 …`). Claude는 운영 SSH·DB·Jenkins에 접속하지 않는다.
- 비밀값, 덤프 해시 전체, 이메일·전화·좌표·토큰·서명 URL은 이 문서와 장부에 적지 않는다. 해시는 앞 12자만 적는다.

## ① 가동 담당·일상 점검

| 역할 | 담당 | 비고 |
|---|---|---|
| 주 | **Dani**(EC2 접근·운영 승인 권한자, 2026-11-09 확정, Q6) | 운영 명령 실행, 장애 1차 대응 |
| 부 | 98 담당(mandy9766) | 점검 결과를 장부에 기록, 주 담당에게 요청 |

테스트 기간 점검 주기(Q6 결정):

| 주기 | 명령 | 볼 키 | 정상 |
|---|---|---|---|
| 하루 1회 | `-Step snapshot` | `F104_OPS_RESULT`, 1절 deploy activity, 4절 app·ai `health=`·`revision=`, 5절 `public /actuator/health`·`APP_INTERNAL_HEALTH`·`AI_INTERNAL_HEALTH`, 6절 Flyway 최상위 버전 | `PASS`, 1절 `NONE`(또는 진행 중 배포가 끝남), `healthy`, app·ai revision 같음, 공개 health `200`, 내부 `UP`, Flyway 최상위가 직전 기록과 같거나 새 릴리즈와 일치 |
| 주 1회 | `-Step retentioncheck` | `F104_OPS_RESULT`, `DUMPS_TOTAL`, `DUMP_NEWEST_AGE_DAYS`, `DUMPS_OLDER_THAN_30D`, `RETENTION_CRON`, `RETENTION_LAST_RUN`, `LOG_CONFIG <c>`, `NGINX_LOGROTATE_*`, (이 MR이 운영에 반영된 뒤) `NGINX_ACCESS_LOG_FORMATS`, `NGINX_ACCESS_LOG_QUERY`, `LOG_PII_LIKE <container>` | `PASS`, `RETENTION_CRON` 설치됨, `DUMP_NEWEST_AGE_DAYS` ≤ 1(정기 백업 설치 뒤, ⑤), `DUMPS_OLDER_THAN_30D`는 최신 검증본 1개 이하, `LOG_PII_LIKE`는 모두 0이거나 항목마다 원인 설명 |

- `FAIL`이 나오면 `F104_OPS_FAIL_REASON`을 그대로 장부에 적고 ③으로 간다. 우회 재시도는 하지 않는다.
- 로그 원문(`infra\cd\ops\out\`)은 git 제외 경로에 두고, 장부에는 키 값만 옮긴다.

## ② 장애 판정 기준과 알림

장애로 보는 상태:

| 상태 | 확인 위치 |
|---|---|
| 공개 `/actuator/health`가 200이 아님 | `snapshot` 5절, 외부 브라우저 |
| app 또는 ai 컨테이너가 `unhealthy`·재시작 반복·종료 | `snapshot` 4절 `health=`·`restarts=` |
| ops 단계 `F104_OPS_RESULT=FAIL` | `F104_OPS_FAIL_REASON`([원인표](F104_CD_RECOVERY_STATUS.md) §4) |
| 루트 디스크 사용률 85% 초과 | `snapshot` 0절 `df -h /` |
| 최신 덤프(정기 덤프 포함) 나이가 26시간 초과(RPO 24시간 + cron 시각 여유 2시간) | 알림 스크립트 `backup` 항목([infra/monitoring/README.md](../../infra/monitoring/README.md)), `retentioncheck` `DUMP_NEWEST_AGE_DAYS`(일 단위, 정기 백업 설치 뒤 기준, ⑤) |

**현행 사실(2026-11-02):** 알림 연동이 없다. 저장소에 알림 채널 연동 코드·스크립트가 없고, Docker `healthcheck`와 `restart: unless-stopped`만 있다. CloudWatch도 도입하지 않았다. 장애는 위 점검 주기의 수동 점검으로만 탐지한다.

**결정(Q1):** 메신저 incoming webhook 1개 + 호스트 5분 주기 점검을 둔다. 스크립트는 `infra/monitoring/f104-health-alert`(T8, 이 MR에 포함, 운영 설치는 U4)이며 공개 health, app·ai health, 디스크 85%, 최신 덤프 나이(정기 덤프 포함 가장 최신 덤프, 26시간 = RPO 24시간 + 여유 2시간, 실패한 리허설 조각은 제외)를 보고 상태가 바뀔 때와 회복될 때만 1회씩 보낸다. 웹훅 URL은 호스트의 root 600 파일에서만 읽고 저장소·로그에 쓰지 않는다. 기준값·동작은 [infra/monitoring/README.md](../../infra/monitoring/README.md)가 정본이다.

- 알림 채널·수신자: **미정(Q1)**. 웹훅은 외부로 나가는 연결이므로 채널 소유자 승인이 필요하다.
- 설치 순서는 **U5(정기 백업) → U4(알림)**다. U4를 먼저 하면 마지막 덤프가 26시간보다 오래돼 첫 실행에 `장애 backup` 알림이 한 번 간다. U4는 채널이 정해지고 이 MR이 운영에 반영된 뒤 한다. 설치 절차: [infra/monitoring/README.md](../../infra/monitoring/README.md). 설치 전까지는 "알림 연동 없음, 수동 점검으로 탐지"가 현재 상태다.

## ③ 장애 대응 순서

1. `-Step snapshot`으로 현재 상태를 남긴다(읽기 전용). 배포가 진행 중이면(1절) 끝날 때까지 다른 단계를 실행하지 않는다.
2. `F104_OPS_FAIL_REASON` 또는 컨트롤러 출력이 있으면 [F104_CD_RECOVERY_STATUS.md](F104_CD_RECOVERY_STATUS.md) §4 원인표대로 대응한다. 앱 배포 실패 원인은 `-Step diagnose`(읽기 전용)로 판정한다.
3. 서비스 구성요소 점검 순서는 [INF-007 Incident check order](../INF-007_OPERATIONS.md#incident-check-order)를 따른다. 그 문서의 Jenkins 직접 배포 단계(1~2)는 현행 CD에서는 Jenkins CI 기록과 `snapshot` 3b절 큐·상태 표시로 대신한다.
4. 앱 문제면 이전 이미지 롤백을 먼저 검토한다. 현행 앱 롤백은 [F104_CD_RECOVERY_STATUS.md](F104_CD_RECOVERY_STATUS.md) §5(`deploy`의 `f104-rollback-<UTC>` 태그 + `f104-compose`, 컨트롤러 자동 롤백)이다. 롤백 출력의 PASS만으로 정상화로 보지 않고 `snapshot`으로 공개 health 200을 다시 확인한다(10-26 자동 롤백 PASS 직후 502 관찰, S15P31F104-228). 앱 롤백 리허설은 98에서 하지 않고 228 AC3 결과를 인용한다(Q5). 228 AC3은 2026-11-02 PASS(격리 시뮬레이션 기준, 운영 컨트롤러와 같은 코드로 `test_release_simulation.py` 14건 통과, 228 댓글 #296467)이며 실제 운영 롤백은 하지 않았다(장부 E19).
5. DB 문제(데이터 손상·잘못된 마이그레이션·호스트 장애)면 ④로 간다.
6. 사용자 공지·문의 대응이 필요하면 ⑦의 항목을 97 공지 담당에게 넘긴다.
7. 결과(발생·회복 시각, 판정, 원인 코드)를 장부 또는 해당 사고 이슈에 남긴다.

[INF-006](../INF-006_DEPLOYMENT_RUNBOOK.md) §6~§8은 이전 Jenkins 직접 배포 경로 기준이라 현행 호스트에서 그대로 실행하지 않는다.

## ④ DB 복구 결정 절차

DB는 자동 롤백하지 않는다. 운영 DB 덮어쓰기·초기화는 하지 않고, 복원은 별도 승인 후 격리 검증을 거친다([F104_CD_RECOVERY_STATUS.md](F104_CD_RECOVERY_STATUS.md) §5, [INF-007 Absolute production PostgreSQL protection](../INF-007_OPERATIONS.md#absolute-production-postgresql-protection)).

**1. 판단 기준**

| 상황 | 먼저 할 일 | 복원 검토 |
|---|---|---|
| 앱 오류(스키마·데이터는 정상) | ③ 앱 롤백. 게이트가 추가형 migration만 통과시키므로 이전 앱이 새 스키마에서 동작한다 | 하지 않음 |
| 잘못된 마이그레이션(게이트 통과 후 의미 오류) | 새 버전 migration으로 바로잡는 MR(적용된 파일 수정·`flyway repair` 금지) | 데이터가 손실·변형되어 새 migration으로 되돌릴 수 없을 때만 |
| 데이터 손상(앱 버그·잘못된 수동 SQL로 대량 변경·삭제) | 손상 범위(테이블·행 수·시작 시각)를 읽기 전용으로 확인 | 손상이 넓고 원장에서 재구성할 수 없을 때 |
| 호스트·볼륨 장애(postgres 기동 불가, `postgres-prod-data` 손상) | 컨테이너 상태·디스크 확인(`snapshot`) | 볼륨을 쓸 수 없을 때. 덤프가 같은 EC2 디스크에 있으므로 호스트 손실이면 덤프도 함께 잃는다(⑤ 잔여 위험) |

**2. 복구 지점 선택**

- `-Step retentioncheck`의 `DUMP=age_days=… path=…` 목록과 `DUMP_NEWEST_AGE_DAYS`로 후보를 본다.
- 손상이 시작되기 전 시각의 가장 최신 덤프를 고른다. 복원 검증 기준은 [BE-031.md](../requirements/BE-031.md) "백업"과 같다(CD 덤프는 `isolated-flyway.log`에 `Successfully validated`·`ERROR` 없음, 리허설 덤프는 `.sha256` 일치 + `flyway-validate.log`).
- 정기 백업 덤프(`daily-backup-*`, ⑤)는 만들 때 `pg_restore --list`만 확인하므로 "복원 검증"으로 치지 않는다. 고르면 아래 3의 격리 복원을 반드시 먼저 한다.
- 복구 지점 이후의 변경(가입·탈퇴·게시·문의 등)은 잃는다. 잃는 시간 범위를 승인 요청에 적는다.

**3. 격리 검증**

- 운영 DB가 아직 읽히면 먼저 현재 상태를 새로 덤프해 둔다: `-Step rehearsal -TargetSha <snapshot의 app revision 40자> -RehearsalFresh`(`-RehearsalFresh`는 이 MR이 운영에 반영된 뒤 쓸 수 있다. 그 전이라 옵션 없이 실행해 `REHEARSAL_REUSED`가 나오면 새 덤프가 아님을 기록). `BACKUP_SHA256`(앞 12자), `PRESERVED_TABLES`, `REHEARSAL_TOP_VERSION`을 기록한다.
  - 리허설은 CI 대기·이력 게이트를 거치므로 바로 끝나지 않을 수 있다. 정기 백업 설치(U5) 뒤에는 EC2에서 `sudo /etc/cron.daily/f104-daily-backup`으로 지금 상태 덤프(`daily-backup-<UTC>/prod.dump`)를 바로 만들 수 있다(격리 복원 없음, 로그 `DONE ... sha256_12=…`, [infra/backup/README.md](../../infra/backup/README.md) 4단계).
- 고른 과거 덤프의 격리 복원은 `--network none` 임시 PostgreSQL에 복원 → Flyway validate → 테이블별 행 수·핵심 테이블 확인 순서로 한다. 현재 ops 단계에는 "지정 덤프 복원" 옵션이 없으므로 사고 때 검토된 스크립트로 별도 승인받아 실행한다. 단독 도구 `infra/scripts/restore-postgres-isolated.sh`는 운영 실행 기록이 없고 사후 확인이 6개 테이블뿐이다([INF-007 Isolated restore tooling](../INF-007_OPERATIONS.md#isolated-restore-tooling)).
- 대상 앱 이미지로 복원본 기동 확인은 아직 절차가 없다(스펙 Deferred).

**4. 승인 경로**

- 판단 기록(상황, 손상 범위, 고른 덤프 경로·시각·해시 앞 12자, 잃는 변경 범위, 격리 검증 결과)을 사고 이슈 또는 98에 남긴다. 작성은 가동 담당(주 또는 부).
- 승인: **Dani**(2026-11-09 확정). 판단 기록은 해당 사고 이슈 담당이 남기고 Dani가 승인한다. 실행: EC2 권한자(가동 담당 주, Dani).
- 운영 전환 명령(복원본을 새 DB·볼륨으로 바꾸기)은 이 Runbook에 쓰지 않는다. 사고 때 검토된 스크립트로 별도 승인받는다(Q9).

**5. 복원 뒤 재파기**

복원본에는 덤프 시각 이후의 탈퇴·삭제가 반영돼 있지 않다. 앱을 사용자에게 다시 열기 전에 [BE-031.md](../requirements/BE-031.md) "복원 뒤 다시 파기"와 [INF-007 After restoring a database dump](../INF-007_OPERATIONS.md#after-restoring-a-database-dump) 단계를 끝낸다(탈퇴 원장 재적용, 삭제 콘텐츠·파일 메타 재삭제, `retentioncheck` 재확인).

**6. 금지**

- 운영 DB 초기화·덮어쓰기 복원, `flyway repair`·이력 수정, `postgres-prod-data` 변경, 운영 postgres Compose 서비스 변경
- 승인 파일 생성, `migreview`로 다른 이슈의 migration 등록, `--retry-failed`, 실패 표시 삭제, 강제 배포, timer 정지·재가동(228/Dani 소관), 덤프 수동 삭제
- 덤프 안의 회원 데이터를 복원 검증 외 목적으로 꺼내 보기, 개인 PC로 내려받기

## ⑤ RPO/RTO와 백업 방식

| 항목 | 결정(Q2·Q3) | 현행 사실(2026-11-02) |
|---|---|---|
| RPO | 24시간(일 1회 정기 덤프 전제) | 정기 백업이 아직 없어 실제 복구 지점은 "마지막 마이그레이션 직전 덤프 또는 마지막 수동 리허설 덤프"다. 최신 덤프 나이는 U2 `DUMP_NEWEST_AGE_DAYS`로 확인 |
| RTO | 앱 30분(이전 이미지 롤백), DB 4시간(격리 검증 + 승인 + 전환) | DB 4시간은 덤프 약 12MB(2026-10-23 실측 11,549,968 bytes) 기준 목표이며 전환 실측은 없다 |
| 백업 생성 | 일 1회 정기 덤프(`infra/backup/f104-daily-backup`, T9 이 MR에 포함 → 운영 반영 뒤 U5 설치) | **백업은 새 마이그레이션이 있을 때만 생성된다.** 컨트롤러가 새 migration마다 만드는 `db-auto-bootstrap-*/pre-migration.dump`와 사람이 실행한 `rehearsal` 덤프뿐이다. V97이 검토 대기로 차단된 동안은 새 백업도 생기지 않을 수 있다 |
| 보존 | 30일, 복원 검증된 최신 덤프 1개는 다음 백업이 생길 때까지 보호(BE-031) | `/etc/cron.daily/f104-backup-retention`(2026-10-29 적용판). 이 판은 `daily-backup-*`를 모른다. U5에서 보존 스크립트를 이 MR 판으로 바꾼 뒤부터 정기 덤프 폴더 `daily-backup-*`도 30일 뒤 삭제 대상이 되며, "복원 검증"으로 치지 않아 보호 대상은 아니다 |
| 보관 위치 | 다른 호스트·스토리지 사본은 잔여 위험으로 기록하고 Deferred(Q10) | **모든 덤프가 같은 EC2 디스크**(`/home/ubuntu/.config/ssabangpalbang-f104/cd/` 아래)에 있다. 호스트·디스크를 잃으면 덤프도 함께 잃는다 |

정기 백업 설치(U5)는 `f104-daily-backup` 설치와 함께 **보존 스크립트 `f104-backup-retention` 재설치가 필수**다(운영의 10-29판은 `daily-backup-*`를 지우지 않는다). 절차·확인·되돌리기는 [infra/backup/README.md](../../infra/backup/README.md) "정기 덤프 설치"를 따른다. 설치 뒤에는 다음 날 `retentioncheck`에서 `DUMP_NEWEST_AGE_DAYS` ≤ 1과 `daily-backup-*` 폴더를 확인하고, 이틀 연속 새 폴더와 `.sha256` 일치를 장부에 기록한다.

## ⑥ 복원 리허설 주기와 기록 양식

주기(Q4 결정):

| 시점 | 내용 |
|---|---|
| 2026-11-02 ~ 11-10 | 98 완료 기록용 1회(U3) |
| 2026-11-16 전후 | 발표 전 1회 |
| 이후 테스트 기간 | 주 1회 |
| 마이그레이션 배포 때 | 컨트롤러 자동 리허설(백업 → 격리 복원 → Flyway → 행 수 보존)로 갈음 |

명령: `-Step rehearsal -TargetSha <snapshot의 app revision 40자> -RehearsalFresh`. 실행 전 `snapshot`에서 배포·CI 진행이 없는지 확인하고, 호스트 디스크 여유(DB 크기×3+2GiB)를 본다. 대상 SHA를 지정하지 않으면 최신 CI 성공(V97 포함)이 이력 게이트에서 `FLYWAY_HISTORY_GATE_BLOCKED`로 막힌다. 이것은 의도된 차단이다.

기록 양식(장부 5절과 같은 칸):

| 실행 시각(KST) | 로그 파일명 | 주요 키 값 | PASS/FAIL |
|---|---|---|---|
| | `infra\cd\ops\out\<파일>` | `REHEARSAL_FRESH`, `BACKUP_BYTES`, `BACKUP_SHA256`(앞 12자), `BACKUP_TOC_ENTRIES`, `RESTORED_TABLES`, `PRESERVED_TABLES`, `RESTORED_TOP_VERSION`, `REHEARSAL_TOP_VERSION`, `NEW_TABLES` | `F104_OPS_RESULT` 값. FAIL이면 `F104_OPS_FAIL_REASON` |

- PASS 조건: `PRESERVED_TABLES` = `RESTORED_TABLES`, `REHEARSAL_TOP_VERSION` = 운영 최상위, `NEW_TABLES` 빈 값.
- `REHEARSAL_REUSED`가 나오면 "재사용(at=…)"으로 적고 새 백업 증빙으로 세지 않는다.
- `ROW_COUNT_CHANGED`·`PG_RESTORE_FAILED`·`FLYWAY_*_FAILED`는 FAIL이다. 운영 DB는 변경되지 않았다. 원인 요약만 98에 남기고 원인표 §4대로 대응한다.

## ⑦ 97(공지·문의)·199(출시 관문) 연결

- 장애로 사용자 공지·문의 대응이 필요하면 이 Runbook ③의 결과를 S15P31F104-97(PM-008) 공지 담당에게 넘긴다. 공지 문구·채널은 97이 정한다.
  - 넘기는 항목: 발생 시각·회복 시각(KST), 영향 범위(공개 API 전체/특정 기능/데이터 복구로 잃은 변경 시간대), 원인 분류(앱/DB/호스트), 수정 버전 SHA(앞 12자)와 운영 Flyway 버전, 데이터 복구 여부.
- 출시 관문 S15P31F104-199는 이 Runbook과 장부의 core 판정을 운영 준비 근거로 링크만 한다.
- 유지보수 창·실행자·승인자(Q7 결정):
  - 추가형 migration: timer 자동 배포. 실행자 = 컨트롤러, 승인 = MR 병합.
  - 달러 인용·비추가형 migration: `migreview` 기록이 승인. 기록자는 해당 이슈 담당이고 Dani가 확인한다(V97은 S15P31F104-174 소관).
  - 발표 전 배포 동결: 2026-11-17 18:00 ~ 11-18 발표 종료까지 새 배포를 멈추는 것을 권장한다. 실행 여부와 실행(timer 정지·재가동)은 228/Dani가 정한다. 98은 실행하지 않는다.
