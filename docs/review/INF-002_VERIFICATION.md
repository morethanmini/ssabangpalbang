# INF-002 (S15P31F104-98) 백업·복원·가동/장애·로그 제한 증빙 장부

- 작성: 2026-11-02, 기준 develop `d818b66`. 스펙: [spec-s15p31f104-98.md](spec-s15p31f104-98.md)(승인 2026-11-02). 절차: [F104_BACKUP_RESTORE_RUNBOOK.md](../ops/F104_BACKUP_RESTORE_RUNBOOK.md).
- 98 상태: **진행 중 유지**(Q8). 이 장부는 core 단계 판정과 남은 범위를 기록한다. 98을 Done으로 바꾸지 않는다.
- 인용 출처의 정본은 Jira S15P31F104-98·228 댓글(작성자·날짜를 각 행에 적음)이다. 2026-11-02에 조회한 사본이 로컬 실행 폴더 `_workspace/2026-11-02-002-s15p31f104-98/`(git 제외)의 `00_input_request.md`(98 댓글 요약)와 `00_related_jira.md`(228 등 댓글 전문)에 있고, 아래 `00_input_request.md:N`·`00_related_jira.md:N`은 그 사본의 행이다.

## 1. 판정 기준과 표기

| 표기 | 뜻 |
|---|---|
| `PASS` | 기준을 충족한 증빙이 있다 |
| `PARTIAL` | 일부 증빙만 있거나 남은 조건이 있다 |
| `FAIL` | 기준을 충족하지 못한 결과가 있다 |
| `NOT_VERIFIED` | 운영에서만 확인할 수 있고 아직 확인하지 않았다 |
| `NOT_RUN` | 이번에 실행하지 않았다 |
| `NOT_REQUIRED` | 이 범위에서 필요하지 않다 |

- 단계: `core` = GPS 없는 최소 버전의 백업·복원·가동/장애·로그 제한. `gps·후속` = 임장·미디어·리포트, 광고·문의·매물·계약/청구.
- **인용, 재확인 안 함**: 이전 기록을 출처·시각과 함께 옮긴 값이다. 98에서 다시 실행하지 않았고 다시 만들었다고 보지 않는다.
- 운영 결과는 건수·버전·해시 앞 12자·HTTP 코드·PASS/FAIL만 적는다. 이메일·닉네임·전화·좌표·토큰·서명 URL·비밀값 원문은 적지 않는다.

## 2. Jira 인수 조건 × 증빙

### 2-1. 인수 조건 판정

| AC | 단계 | 판정 | 근거(2-2 행) | 빠진 것 |
|---|---|---|---|---|
| AC1 core 기반의 실제 백업·복원·가동/장애 절차 증빙 | core | `PARTIAL` | E1~E9, E11~E14, Runbook | 98 이름의 새 백업·격리 복원(U3), 최신 백업 나이(U2), 장애 알림(T8·U4, 채널 미정), 가동 주 담당 실명(Q6), 앱 롤백 리허설(228 AC3 인용 대기, Q5), 로그 제한 운영 실측(U2) |
| AC2 후속 활성 기능별 마이그레이션·재처리·중복 전달/청구 방지 회귀 별도 기록 | gps·후속 | `PARTIAL` | E10, 4-2절 F표(T7 로컬 회귀) | 운영 활성 기능별 운영 회귀(남은 범위), Jenkins(Linux) 결과(NOT_VERIFIED), V97 계약/청구는 174 운영 반영 뒤 |
| AC3 단계별 완료와 남은 범위 구분(완료를 앞당겨 표시하지 않음) | core · gps·후속 | `PARTIAL` | 4절 | 98 댓글 게시(U6) 전 |

### 2-2. 증빙 행

| # | 단계 | 판정 | 내용 | 출처 | 측정 시각 | 비고 |
|---|---|---|---|---|---|---|
| E1 | core | `PASS` | 운영 PG17 custom `pg_dump` 11,549,968 bytes, SHA256 앞 `1f3c42…`(원문에 앞 6자만 기록) | 98 Dani 댓글(`00_input_request.md:37`) | 2026-10-23(작업 폴더 `db-rehearsal-20261023-061806`) | 인용, 재확인 안 함 |
| E2 | core | `PARTIAL` | E1 덤프를 `--network none` 임시 PG에 `pg_restore` PASS(V37, apartment 2,873건) → 격리 Flyway migrate V47 PASS. 아파트 건수만 확인, 전체 테이블·정합성은 미검증 | 98 Dani 댓글(`00_input_request.md:37`) | 2026-10-23 | 인용, 재확인 안 함 |
| E3 | core | `PASS` | 컨트롤러가 V73 적용 전 운영 백업 → 격리 복원 → 기존 **83개 테이블** 행 수 보존 확인 → `PRODUCTION_FLYWAY_MIGRATION=PASS VERSION=73` | 228 Dani 2026-10-27 댓글(`00_related_jira.md:57`), [F104_CD_RECOVERY_STATUS.md](../ops/F104_CD_RECOVERY_STATUS.md):27, 운영 로그 `20261027-132726-diagnose.log` 등 | 2026-10-27 11:09 KST | 인용, 재확인 안 함 |
| E4 | core | `PASS` | 덤프 30일 보존 cron 운영 적용, 최신 검증본 `db-auto-bootstrap-20261029-035150-4108df`(V81→V82 격리 복원·운영 적용 성공) | [BE-031.md](../requirements/BE-031.md):105-106 | 2026-10-29 | 인용, 재확인 안 함 |
| E5 | core | `PASS` | 격리 DB 복원·이행 리허설 PASS | 228 2026-11-02 "인수 조건 최종 판정" 댓글(`00_related_jira.md:245`, 원 증빙 #273777·#280298) | #273777 2026-10-23 15:20 KST, #280298 2026-10-27 13:50 KST(원 댓글 작성 시각, Jira에서 확인) | 인용, 재확인 안 함 |
| E6 | core | `PASS` | watch: `PRESERVED_TABLES_WITH_EXACT_COUNTS=95`, #61 SCM → timer → `AUTO_LIVE_RELEASE=PASS c271ad8`, `MANUAL_OPS_DEPLOYS_SINCE_BASELINE=0`, Flyway 77, 공개 health 200 | 228 2026-11-02 댓글(`00_related_jira.md:245`) | 2026-10-27(watch) | 인용, 재확인 안 함 |
| E7 | core | `PASS` | `snapshot`·`diagnose` 모두 `F104_OPS_RESULT=PASS`, app·ai Healthy, 내부 health UP, 공개 health 200, 운영 Flyway **V96**, app·ai `503b19b`(사람 배포 명령 없이 실행 중), `f104-auto-deploy.timer` active/enabled | 228 2026-11-02 댓글(`00_related_jira.md:222-228`) | 2026-11-02(사용자 실행) | 인용, 재확인 안 함 |
| E8 | core | `PASS` | V97(달러 인용 SQL)이 `DOLLAR_QUOTED_SQL_REQUIRES_REVIEW`로 배포 차단, 운영은 직전 버전 Healthy 유지, 실패 SHA 재시도 안 함(의도된 안전장치) | 228 2026-11-02 댓글(`00_related_jira.md:230-235`) | 2026-11-02 | 인용, 재확인 안 함 |
| E9 | core | `PARTIAL` | 앱 롤백: 10-26 자동 롤백 `PASS` 출력 직후 공개 502 관찰(#277108·#277191). 앱 롤백 시뮬레이션 12건은 서버 원본이 없어 건너뜀. 관리자 웹 롤백 리허설 PASS(#274036), 설정·앱 복원 stub 78/78 | 228 2026-11-02 댓글(`00_related_jira.md:245`) | 롤백 2026-10-26(#277108 13:39, #277191 13:55 KST), 관리자 웹 롤백 리허설 #274036 2026-10-23 16:07 KST, 판정 2026-11-02 | 인용, 재확인 안 함. Q5: 98에서 따로 하지 않고 228 AC3 결과를 인용(결과 대기) |
| E10 | gps·후속 | `PASS` | Flyway 이력 게이트(적용분 체크섬·이름·out-of-order·비추가형 차단, MR !73), V51 사고 복구(MR !48, 운영 checksum 415702483 = 저장소 V51) | 228 2026-10-26·10-27 댓글(`00_related_jira.md:8-21`, `:57-60`), [F104_CD_RECOVERY_STATUS.md](../ops/F104_CD_RECOVERY_STATUS.md):41-42 | 2026-10-26~27 | 인용, 재확인 안 함 |
| E11 | core | `PASS` | 장애 원인표(`F104_OPS_FAIL_REASON`별 대응), DB 자동 롤백 안 함 원칙, 복원 뒤 재파기 절차 | [F104_CD_RECOVERY_STATUS.md](../ops/F104_CD_RECOVERY_STATUS.md) §4·§5, [BE-031.md](../requirements/BE-031.md) "복원 뒤 다시 파기", [INF-007](../INF-007_OPERATIONS.md) "After restoring a database dump" | 문서(2026-10-27~10-30) | 문서 인용 |
| E12 | core | `PASS` | 로그 정적 점검 T6(`infra/scripts/tests/test_log_privacy_scan.py`): backend 로그 호출 251개(`log.`·`LOG.`)·ai 94개(`logger.`·`LOGGER.`·`logging.`) 검사, 일치 14건 모두 허용 목록(이유 포함, 운영 프로필 실제 값 노출 0건), 6 tests OK | 이번 실행(로컬 Windows, `python -m unittest`) | 2026-11-02 | 이번 실행 결과. 운영 로그 실측은 U2 |
| E13 | core | `PASS` | 백업·격리 복원 단독 스크립트 가드 테스트 `test_backup_restore_guards.py` 24 tests OK(가짜 실행 파일, 실제 DB 없음) | 이번 실행(로컬 Windows, Git Bash) | 2026-11-02 | 이번 실행 결과. 스크립트 자체는 운영 실행 기록 없음 |
| E14 | core | `NOT_VERIFIED` | 운영 app·ai 로그 개인정보 실측, nginx 접근 로그 쿼리 기록 여부 | [BE-016_VERIFICATION.md](BE-016_VERIFICATION.md) 3절 NOT_VERIFIED | — | U2(이 MR이 운영에 반영된 뒤 `LOG_PII_LIKE`·`NGINX_ACCESS_LOG_QUERY`) |

## 3. Dani 2026-10-23 긴급 인수 요청 4항목

| # | 요청 | 단계 | 판정 | 회신 내용 | 남은 것 |
|---|---|---|---|---|---|
| 1 | 마이그레이션 SQL·checksum/이력·정합성·배포 영향 | core · gps·후속 | `PARTIAL` | 이력 게이트가 적용분 체크섬·이름·out-of-order·비추가형 SQL을 막고(E10), 컨트롤러가 새 migration마다 백업 → 격리 복원 → Flyway → 행 수 보존 확인 뒤 운영에 적용한다(E3·E6). 운영 V96까지 이 경로로 반영됐다(E7). V97은 달러 인용 SQL이라 차단 중(E8), 검토·승인은 174 소관. V98(149)은 같은 릴리즈 대기 | V97 영향 정리(174), V98 대기 상태는 U1 출력으로 확인 |
| 2 | 최신 백업·격리 복원·실패 시 복구 범위/절차/복구 지점 | core | `PARTIAL` | 백업·복원 증빙 E1~E6. DB 자동 롤백 안 함. 복구 결정 절차·복구 지점 선택·승인 경로·재파기는 Runbook ④, RPO 24시간·RTO 앱 30분/DB 4시간은 Runbook ⑤ | 최신 백업 시각·나이(U2), 98 기록용 새 덤프·격리 복원(U3), 정기 백업 설치(U5) |
| 3 | 적용 영향·유지보수 창·실행자·승인자 | core | `PARTIAL` | 추가형 migration은 timer 자동 배포(실행자 컨트롤러, 승인 MR 병합). 달러 인용·비추가형은 `migreview` 기록이 승인(해당 이슈 담당 기록 + Dani 확인). 발표 전 동결(11/17 18:00~11/18 발표 종료) 권장, 실행 여부·실행은 228/Dani(Runbook ⑦) | 98 댓글 회신 게시(U6) |
| 4 | 완료 증빙/잔여 위험과 "DB 릴리즈 가능/보류" 결론을 98 댓글로 | core · gps·후속 | `PARTIAL` | 6절 초안 | 사용자 검토 후 게시(U6) |

## 4. 단계별 완료와 남은 범위

### 4-1. core 체크리스트

| # | 항목 | 단계 | 판정 | 근거 | 남은 것 |
|---|---|---|---|---|---|
| C1 | 백업 실측 | core | `PARTIAL` | E1·E3·E4(인용) | U3 새 덤프(`REHEARSAL_FRESH=yes`, `BACKUP_SHA256`; 이 MR이 운영에 반영된 뒤), U2 `DUMP_NEWEST_AGE_DAYS` |
| C2 | 격리 복원 | core | `PARTIAL` | E2·E3·E5·E6(인용) | U3 `PRESERVED_TABLES`=`RESTORED_TABLES`, `REHEARSAL_TOP_VERSION`=운영 최상위 |
| C3 | 가동 절차·담당 | core | `PARTIAL` | Runbook ①(하루 1회 `snapshot`, 주 1회 `retentioncheck`, 부 담당 mandy9766), E7(인용) | 주 담당 실명 미정(Q6), 98 기록용 U1 |
| C4 | 장애 절차 | core | `PARTIAL` | Runbook ③④, INF-006 §6~§8 현행 경로 안내, E11 | 앱 롤백 리허설은 228 AC3 결과 인용 대기(Q5, E9) |
| C5 | 장애 알림 | core | `NOT_VERIFIED` | 현행 알림 연동 없음(수동 점검으로 탐지). 결정 Q1: 웹훅 + 5분 점검, 스크립트 T8은 이 MR에 포함(덤프 기준: 정기 덤프 포함 최신 덤프 26시간 = RPO 24h + 여유 2h, [infra/monitoring/README.md](../../infra/monitoring/README.md)) | 채널·수신자 미정(Q1), 이 MR 운영 반영, U5 다음 U4 테스트 수신 |
| C6 | 개인정보 로그 제한 | core | `PARTIAL` | E12(T6 PASS) | U2 `LOG_PII_LIKE` 0(또는 원인 설명), `NGINX_ACCESS_LOG_QUERY` 기록(이 MR이 운영에 반영된 뒤). FCM 실패 로그의 예외 메시지 운영 확인은 BE-016 L5 NOT_VERIFIED |
| C7 | Dani 4항목 회신 + DB 릴리즈 결론 | core | `PARTIAL` | 3절, 6절 초안 | U6 게시 |

core 7항목 중 PASS는 아직 없다. U1~U3·U6이 끝나면 C1~C3·C7을 다시 판정한다(T10).

### 4-2. gps·후속 기능별 기록(F표)

운영 적용은 운영 Flyway V96(E7, 2026-11-02, 인용) 기준이다. 운영 활성 여부는 Q8 기준(실사용자·사업자에게 노출되어 운영 데이터가 생기는 시점)으로 기능이 활성화될 때마다 행을 채운다.

| 기능 | 단계 | 관련 V | 운영 적용 | 리허설 증빙 | 저장소 회귀(T7, 로컬) | 운영 활성 | 재처리 | 판정 | 남은 일 |
|---|---|---|---|---|---|---|---|---|---|
| 임장·STT | gps·후속 | V52, V66, V83, V89 | 적용(≤V96) | 컨트롤러 자동(개별 기록 없음) | 이번 대상 아님(`NOT_RUN`) | 확인 필요 | 추가형만 → 없음 | `PARTIAL` | 운영 회귀(남은 범위) |
| 미디어·사진 | gps·후속 | V46, V76, V77 | 적용 | V76 `migreview`(228 10-27, `00_related_jira.md:62-63`) | `BmPhotoUploadServiceTest` 12/12 PASS | 확인 필요 | V77 cleanup intent(재시도 구조) 확인 | `PARTIAL` | 운영 회귀(남은 범위) |
| 리포트·공개 | gps·후속 | V79, V80, V91 | 적용 | 컨트롤러 자동 | 이번 대상 아님(`NOT_RUN`) | 확인 필요 | 없음 | `PARTIAL` | 운영 회귀(남은 범위) |
| 광고(분양) | gps·후속 | V54, V55, V95 | 적용 | 컨트롤러 자동 | `PresaleCampaignPostgresTest` 10/10, `CampaignFeedPostgresTest` 15/15, `BusinessPerformancePostgresTest` 12/12 PASS | 확인 필요 | 없음 | `PARTIAL` | 운영 회귀(남은 범위) |
| 문의 | gps·후속 | V94, V96 | 적용 | 컨트롤러 자동 | `InquiryWorkflowPostgresTest` 26/26, `InquiryWorkflowHttpTest` 3/3, `InquiryQualificationJdbcTest` 4/4 PASS | 확인 필요 | 없음 | `PARTIAL` | 운영 회귀(남은 범위) |
| 매물 | gps·후속 | V60 | 적용 | 228 V60 정적 판단 + 컨트롤러 | `PropertyListingPostgresTest` 18/18 PASS | 확인 필요 | 없음 | `PARTIAL` | 운영 회귀(남은 범위) |
| 사업자·중개 | gps·후속 | V49~V51, V56, V58 | 적용 | V51 복구(MR !48) | `BusinessMigrationVersionTest` 1/1, `AdminBusinessPostgresTest` 14/14 PASS | 확인 필요 | 없음 | `PARTIAL` | 운영 회귀(남은 범위) |
| 계약/청구 | gps·후속 | V97 | **미적용**(174 검토 대기) | — | `BillingPostgresTest` 23/23 PASS(로컬 V98 스키마) | 아니오(test_only CHECK) | V97 반영 시 174에서 기록 | `NOT_REQUIRED`(98 현재 범위) | 174 운영 반영 뒤 행 갱신 |

T7 실행 결과(로컬 Windows 11, Docker Desktop 29.9.1, Testcontainers PostgreSQL. Jenkins(Linux) 판정은 모두 `NOT_VERIFIED`):

| 명령 | 테스트 클래스 | 태그 | 실행 | 통과 | 실패 | 건너뜀 | 환경 | Jenkins |
|---|---|---|---|---|---|---|---|---|
| `postgresTest` | `BillingPostgresTest` | postgres | 23 | 23 | 0 | 0 | 로컬 Windows, Testcontainers | `NOT_VERIFIED` |
| `postgresTest` | `InquiryWorkflowPostgresTest` | postgres | 26 | 26 | 0 | 0 | 로컬 Windows, Testcontainers | `NOT_VERIFIED` |
| `postgresTest` | `BusinessPerformancePostgresTest` | postgres | 12 | 12 | 0 | 0 | 로컬 Windows, Testcontainers | `NOT_VERIFIED` |
| `postgresTest` | `PresaleCampaignPostgresTest` | postgres | 10 | 10 | 0 | 0 | 로컬 Windows, Testcontainers | `NOT_VERIFIED` |
| `postgresTest` | `CampaignFeedPostgresTest` | postgres | 15 | 15 | 0 | 0 | 로컬 Windows, Testcontainers | `NOT_VERIFIED` |
| `postgresTest` | `PropertyListingPostgresTest` | postgres | 18 | 18 | 0 | 0 | 로컬 Windows, Testcontainers | `NOT_VERIFIED` |
| `postgresTest` | `AdminBusinessPostgresTest` | postgres | 14 | 14 | 0 | 0 | 로컬 Windows, Testcontainers | `NOT_VERIFIED` |
| `postgresTest` | `BmPhotoUploadServiceTest` | postgres | 12 | 12 | 0 | 0 | 로컬 Windows, Testcontainers | `NOT_VERIFIED` |
| `test` | `BusinessMigrationVersionTest` | — | 1 | 1 | 0 | 0 | 로컬 Windows(JVM만) | `NOT_VERIFIED` |
| `test` | `InquiryWorkflowHttpTest` | — | 3 | 3 | 0 | 0 | 로컬 Windows(JVM만) | `NOT_VERIFIED` |
| `test` | `InquiryQualificationJdbcTest` | — | 4 | 4 | 0 | 0 | 로컬 Windows(JVM만) | `NOT_VERIFIED` |
| 합계 | 11개 클래스 | | 138 | 138 | 0 | 0 | | |

- 실행 시각: `postgresTest` 2026-11-02 15:46~15:50 KST(BUILD SUCCESSFUL 3m 49s), `test` 15:51 KST(19s). 기준 develop `d818b66`, 코드 변경 없음.
- Testcontainers는 빈 PostgreSQL에 V1~V98을 적용했다(`Successfully applied 89 migrations … now at version v98`). 운영 데이터 사본이 아니므로 운영 재처리·중복 방지 판정이 아니다.
- Windows 소켓 오류(`Bad address`)는 이번 실행에서 0건이라 단독 재실행은 하지 않았다.
- 중복 방지 회귀 포함 범위(스펙 A절): 청구 재요청 멱등·기간 중복·동시 청구 1건(`BillingPostgresTest`), 문의 중복 전달 1건(`InquiryWorkflowPostgresTest`), 성과 중복 ID 제외(`BusinessPerformancePostgresTest`), V51 체크섬(`BusinessMigrationVersionTest`).

### 4-3. 남은 범위(98 진행 중 유지 사유)

- core: U1~U3·U6 실행·게시, 이 MR 운영 반영 뒤 정기 백업(U5, 보존 스크립트 재설치 포함) → 장애 알림(채널·수신자 결정 → U4) 순서, 가동 주 담당 실명(Q6), 앱 롤백 리허설 228 AC3 결과 인용(Q5)
- gps·후속: F표 기능별 운영 회귀(운영 활성 시점마다 행 추가), V97 운영 반영 뒤 계약/청구 이행 기록(174)
- 잔여 위험: 모든 덤프가 같은 EC2 디스크에 있다(다른 저장소 사본 Deferred, Q10). 복원본 대상 앱 기동 스모크 절차 없음(Deferred). Redis·Kafka 데이터 백업 범위 미판단(Deferred)

## 5. 사용자 실행 결과 기입란

명령은 모두 `infra\cd\ops`에서 `powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 …`. 로그 원문은 커밋하지 않고(`infra/cd/ops/out/`은 git 제외) 키 값만 옮긴다(T10).

| # | 명령 | 단계 | 실행 시각(KST) | 로그 파일명 | 주요 키 값 | PASS/FAIL |
|---|---|---|---|---|---|---|
| U1 | `-Step snapshot` | core | | | `F104_OPS_RESULT`, app/ai `revision=`(U3 대상), 공개 health, Flyway 최상위, deploy activity | `NOT_VERIFIED` |
| U2 | `-Step retentioncheck` | core | | | `DUMPS_TOTAL`, `DUMP_NEWEST_AGE_DAYS`, `DUMPS_OLDER_THAN_30D`, `RETENTION_CRON`, `RETENTION_LAST_RUN`, `LOG_CONFIG <c>`, `NGINX_LOGROTATE_*`, (이 MR이 운영에 반영된 뒤) `NGINX_ACCESS_LOG_FORMATS`, `NGINX_ACCESS_LOG_QUERY`, `LOG_PII_LIKE <c>` | `NOT_VERIFIED` |
| U3 | `-Step rehearsal -TargetSha <U1 app revision> -RehearsalFresh` | core | | | `REHEARSAL_FRESH`, `BACKUP_BYTES`, `BACKUP_SHA256`(앞 12자), `BACKUP_TOC_ENTRIES`, `RESTORED_TABLES`, `RESTORED_TOP_VERSION`, `REHEARSAL_TOP_VERSION`, `PRESERVED_TABLES`, `NEW_TABLES` | `NOT_VERIFIED` |
| U4 | 알림 스크립트 설치 → `--test`(채널 결정 뒤, **U5 다음에**: 먼저 하면 첫 실행에 `장애 backup`이 한 번 감. 절차 [infra/monitoring/README.md](../../infra/monitoring/README.md)) | core | | | 테스트 메시지 수신, 호스트 로그 `SENT test`, 다음 주기 `--dry-run` 판정 | `NOT_VERIFIED` |
| U5 | 일일 백업 설치 + **보존 스크립트 `f104-backup-retention` 재설치 필수**(운영 10-29판은 `daily-backup-*`를 지우지 않음) → 다음 날 U2. 절차 [infra/backup/README.md](../../infra/backup/README.md). U4보다 먼저. 설치 뒤 BE-031 "백업" 목록 갱신 | core | | | `DUMP_NEWEST_AGE_DAYS` ≤ 1, `daily-backup-*` 이틀 연속, `.sha256` 일치 | `NOT_VERIFIED` |

- `F104_OPS_RESULT=FAIL` 또는 ssh 255면 FAIL과 `F104_OPS_FAIL_REASON`을 그대로 적고 판정을 보류한다. 우회 재시도는 하지 않는다.
- U3에서 `REHEARSAL_REUSED`가 나오면 "재사용(at=…)"으로 적고 새 백업 증빙으로 세지 않는다.
- U2 `NGINX_ACCESS_LOG_QUERY=yes`면 C6을 PARTIAL로 두고 Deferred(운영 nginx 형식 변경, INF-003/Dani)로 넘긴다.

## 6. 98 Jira 댓글 초안 (사용자 검토 후 게시, U6)

> **[2026-11-0X INF-002 core 단계 판정 — 진행 중 유지]**
>
> 장부: `docs/review/INF-002_VERIFICATION.md`, 절차: `docs/ops/F104_BACKUP_RESTORE_RUNBOOK.md`. 이전 운영 기록은 출처·시각을 붙여 인용했고, 98에서 다시 실행하지 않았습니다.
>
> **1. 단계 판정**
>
> | 단계 | 판정 | 요약 |
> |---|---|---|
> | core 백업·복원 | PARTIAL | 10-23 pg_dump 11,549,968 bytes + 격리 복원·Flyway V47, 10-27 V73 적용 전 백업·격리 복원 83테이블 보존, 10-27 watch `PRESERVED_TABLES_WITH_EXACT_COUNTS=95`(모두 인용). 98 기록용 새 덤프·격리 복원(U3)과 최신 백업 나이(U2) 대기 |
> | core 가동 | PARTIAL | 11-02 snapshot·diagnose PASS, V96, app·ai `503b19b`, 공개 health 200(228 인용). 점검 주기 결정(하루 1회 snapshot, 주 1회 retentioncheck), 주 담당 실명 미정 |
> | core 장애 절차 | PARTIAL | Runbook ③④(원인표·DB 복구 결정·승인 경로·재파기). 앱 롤백 리허설은 228 AC3 결과 인용 대기 |
> | core 장애 알림 | NOT_VERIFIED | 현재 알림 연동 없음(수동 점검). 웹훅 + 5분 점검으로 결정, 채널·수신자 미정 |
> | core 로그 제한 | PARTIAL | 로그 호출 정적 점검 PASS(운영 프로필 노출 0건). 운영 로그 건수 실측(U2) 대기 |
> | gps·후속 | PARTIAL | 저장소 회귀 로컬 실행 기록(F표). 기능별 운영 회귀는 남은 범위 |
>
> **2. Dani 10-23 요청 회신**
>
> 1. 마이그레이션: 이력 게이트(적용분 체크섬·이름·순서·비추가형 차단)와 컨트롤러 자동 리허설(백업 → 격리 복원 → Flyway → 행 수 보존) 뒤 운영 적용. V51 사고는 MR !48로 원본 복구.
> 2. 백업·복원·복구 지점: 위 증빙. DB는 자동 롤백하지 않음. 복구 결정 절차·복구 지점 선택·승인(제안: 사고 이슈 담당 + Dani 확인, 실행은 EC2 권한자. 확정 대기)·복원 뒤 재파기는 Runbook ④. RPO 24시간(일 1회 정기 덤프 설치 뒤), RTO 앱 30분·DB 4시간. 현재 백업은 새 마이그레이션 때만 생기고 모든 덤프가 같은 EC2 디스크에 있음(잔여 위험).
> 3. 유지보수 창·실행자·승인자: 추가형은 timer 자동 배포(실행자 컨트롤러, 승인 MR 병합). 달러 인용·비추가형은 `migreview` 기록이 승인(해당 이슈 담당 + Dani 확인). 발표 전 동결(11/17 18:00~11/18 발표 종료)은 권장으로 기록, 실행 여부·실행은 228/Dani.
> 4. DB 릴리즈 결론:
>    - 운영 **V96까지**: 백업 → 격리 복원 → Flyway → 행 수 보존 경로로 반영됨(인용).
>    - **V97**(174, 달러 인용 SQL): 174 검토 전까지 **보류**. 98은 V97 승인 판정을 하지 않음.
>    - **V98**(149): 같은 릴리즈 대기(U1 출력으로 확인).
>
> **3. 남은 범위**: U1~U3 실행 결과 기록, 정기 백업 설치(U5, 보존 스크립트 재설치 포함), 알림 채널·수신자 결정 → 설치·테스트(U4), 주 담당 실명, 228 AC3 앱 롤백 결과 인용, gps·후속 기능별 운영 회귀, V97 운영 반영 뒤 계약/청구 기록(174).
>
> **4. 사용자 결정 대기**: 알림 채널·수신자(Q1), 가동 주 담당 실명(Q6), DB 복원 승인자(제안: 사고 이슈 담당 + Dani 확인, 실행 EC2 권한자).
>
> 상태: 진행 중 유지. core 단계 남은 항목과 gps·후속 운영 회귀가 끝나기 전에는 완료로 바꾸지 않습니다.
