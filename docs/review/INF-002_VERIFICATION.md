# INF-002 (S15P31F104-98) 백업·복원·가동/장애·로그 제한 증빙 장부

- 작성: 2026-11-02, 기준 develop `d818b66`. 스펙: [spec-s15p31f104-98.md](spec-s15p31f104-98.md)(승인 2026-11-02). 절차: [F104_BACKUP_RESTORE_RUNBOOK.md](../ops/F104_BACKUP_RESTORE_RUNBOOK.md).
- 98 상태: **core 기준 완료**(2026-11-09 사용자 결정, Q8 개정). core 7항목은 PASS로 닫고, gps·후속 기능별 운영 회귀와 postgres 컨테이너 로그 제한은 [deferred-work.md](../deferred-work.md) "S15P31F104-98 core 완료 뒤 남은 범위"로 넘긴다(4-3절). 2026-11-02~11-05 동안은 진행 중 유지였다.
- 갱신: 2026-11-09. 11-05 운영 실행 결과(U1~U5, 98 댓글 #306762·#307227)와 11-09 읽기 전용 확인(E15~E19), 운영 nginx 접근 로그 형식 변경(E20)을 반영했다.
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
| AC1 core 기반의 실제 백업·복원·가동/장애 절차 증빙 | core | `PASS` | E1~E21, Runbook, 5절 U1~U5 | 없음(postgres 컨테이너 로그 제한은 잔여 위험으로 Deferred, 4-3절) |
| AC2 후속 활성 기능별 마이그레이션·재처리·중복 전달/청구 방지 회귀 별도 기록 | gps·후속 | `PARTIAL`(기록은 있음, 운영 회귀는 Deferred) | E10, 4-2절 F표(T7 로컬 회귀) | 운영 활성 기능별 운영 회귀, Jenkins(Linux) 결과(NOT_VERIFIED). 2026-11-09 결정으로 98 완료 조건에서 빼고 Deferred로 넘김 |
| AC3 단계별 완료와 남은 범위 구분(완료를 앞당겨 표시하지 않음) | core · gps·후속 | `PASS` | 4절, 98 댓글 #306762·#307227, 11-09 완료 댓글 | core 완료와 gps·후속 남은 범위를 나눠 적음 |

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
| E9 | core | `PARTIAL`(E19로 대체) | 앱 롤백: 10-26 자동 롤백 `PASS` 출력 직후 공개 502 관찰(#277108·#277191). 앱 롤백 시뮬레이션 12건은 서버 원본이 없어 건너뜀. 관리자 웹 롤백 리허설 PASS(#274036), 설정·앱 복원 stub 78/78 | 228 2026-11-02 댓글(`00_related_jira.md:245`) | 롤백 2026-10-26(#277108 13:39, #277191 13:55 KST), 관리자 웹 롤백 리허설 #274036 2026-10-23 16:07 KST, 판정 2026-11-02 | 인용, 재확인 안 함. Q5: 98에서 따로 하지 않고 228 AC3 결과를 인용(결과 대기) |
| E10 | gps·후속 | `PASS` | Flyway 이력 게이트(적용분 체크섬·이름·out-of-order·비추가형 차단, MR !73), V51 사고 복구(MR !48, 운영 checksum 415702483 = 저장소 V51) | 228 2026-10-26·10-27 댓글(`00_related_jira.md:8-21`, `:57-60`), [F104_CD_RECOVERY_STATUS.md](../ops/F104_CD_RECOVERY_STATUS.md):41-42 | 2026-10-26~27 | 인용, 재확인 안 함 |
| E11 | core | `PASS` | 장애 원인표(`F104_OPS_FAIL_REASON`별 대응), DB 자동 롤백 안 함 원칙, 복원 뒤 재파기 절차 | [F104_CD_RECOVERY_STATUS.md](../ops/F104_CD_RECOVERY_STATUS.md) §4·§5, [BE-031.md](../requirements/BE-031.md) "복원 뒤 다시 파기", [INF-007](../INF-007_OPERATIONS.md) "After restoring a database dump" | 문서(2026-10-27~10-30) | 문서 인용 |
| E12 | core | `PASS` | 로그 정적 점검 T6(`infra/scripts/tests/test_log_privacy_scan.py`): backend 로그 호출 251개(`log.`·`LOG.`)·ai 94개(`logger.`·`LOGGER.`·`logging.`) 검사, 일치 14건 모두 허용 목록(이유 포함, 운영 프로필 실제 값 노출 0건), 6 tests OK | 이번 실행(로컬 Windows, `python -m unittest`) | 2026-11-02 | 이번 실행 결과. 운영 로그 실측은 U2 |
| E13 | core | `PASS` | 백업·격리 복원 단독 스크립트 가드 테스트 `test_backup_restore_guards.py` 24 tests OK(가짜 실행 파일, 실제 DB 없음) | 이번 실행(로컬 Windows, Git Bash) | 2026-11-02 | 이번 실행 결과. 스크립트 자체는 운영 실행 기록 없음 |
| E14 | core | `PASS` | 운영 app·ai 로그 개인정보 패턴 5종 0건(U2). nginx 접근 로그는 쿼리 문자열을 기록하고 있었음(combined) → E20에서 고침 | U2(98 댓글 #306762), E20 | 2026-11-05, 2026-11-09 | 11-05 운영 실행 |
| E15 | core | `PASS` | 11-05 U1~U3·U5: app·ai `dde9ecfd`, 운영 Flyway V100, 덤프 124개·최신 0일·30일 초과 0, 새 덤프 41,200,355 bytes `7e13e8fbd868`, 격리 복원 테이블 124 = 보존 124, 복원 최상위 V100, 정기 덤프 설치(첫 덤프 41,200,410 bytes `79800f2fecfa`) | 98 mandy9766 댓글 #306762 | 2026-11-05 | 5절 U1~U3·U5 |
| E16 | core | `PASS` | 11-05 U4: 장애 알림 설치(팀 MM 비공개 채널 `F104 운영알림`, 5분 주기, 상태 변화 때만 1회), dry-run 5항목 OK, 테스트 발송 `http=200`, 첫 주기(14:10 KST) 5항목 OK | 98 mandy9766 댓글 #307227 | 2026-11-05 14:10 KST | 5절 U4 |
| E17 | core | `PASS` | 정기 덤프 연속 생성: `daily-backup-` 20261105T032916Z(설치 직후 수동)·20261105T062501Z·20261106T062501Z·20261107T062501Z·20261108T062501Z, 크기 41,200,410~41,568,771 bytes, 5개 모두 `sha256sum -c` OK, 로그 `DONE` 5줄(sha256 앞 12자 `79800f2fecfa`·`bd70ae3f7363`·`fc8fa9971149`·`16cba6d41da4`·`67005b81025d`) | 운영 읽기 전용 확인(ssh, `ls`·`sha256sum -c`·로그 tail) | 2026-11-09 10:30 KST | U5 "이틀 연속" 조건 충족(4일 연속) |
| E18 | core | `PASS` | 가동 확인: 공개 health 200(두 호스트), app·ai `aea64cddde8a` healthy, kafka·redis·postgres·media-gateway healthy, 운영 Flyway 최상위 V108(2026-11-06 적용, success), 루트 디스크 69%, 알림 상태 파일 5분 주기 갱신(마지막 01:30Z), 알림 로그에 테스트 외 발송 없음(11-05 이후 상태 변화 없음) | 운영 읽기 전용 확인(ssh) | 2026-11-09 10:30 KST | `Invoke-F104Ops -Step snapshot`은 이번 세션 권한 정책상 실행하지 못해 같은 항목을 개별 읽기 명령으로 확인 |
| E19 | core | `PASS` | 앱 롤백 리허설: 228 AC3 **PASS(격리 시뮬레이션 기준)**. 현재 운영 컨트롤러와 바이트 단위로 같은 코드(재구성 해시 = 운영 해시)로 `test_release_simulation.py` 14건 통과(앱 기동 실패 3종·AI secret 변경 롤백 등 12개 시나리오), `test_migration_review.py` 8건 통과·1건 건너뜀. 실제 운영 롤백은 하지 않음. 228은 완료 | 228 Dani 댓글 #296467 | 2026-11-02 15:16 KST | 인용, 재확인 안 함(Q5) |
| E20 | core | `PASS` | 운영 nginx 접근 로그 형식 변경: `/etc/nginx/nginx.conf`의 http 수준 `access_log`를 저장소와 같은 `ssabang_safe`(`$request_method $uri`, 쿼리·referer 없음)로 바꿈. `nginx -t` OK → reload. 확인: 공개 health 200(두 호스트), `/admin/` 200, smoke `ADMIN_WEB_SMOKE=PASS`·`WS_UPGRADE_CODE=101`, `?f104probe=1` 요청이 경로만 기록됨, reload 뒤 `?` 포함 줄 0. 백업 `/root/f104-nginx-logformat-20261109T020618Z/`(nginx.conf.orig, etc-nginx.tgz) | 운영 실행(사용자 승인) | 2026-11-09 11:06 KST | 되돌리기: 백업의 `nginx.conf.orig`를 `/etc/nginx/nginx.conf`로 복사 → `nginx -t` → reload |
| E21 | core | `PARTIAL`(Deferred) | postgres 컨테이너 로그 크기 제한 없음(`json-file {}`, 2주 216,135 bytes). app·ai·kafka·redis·media-gateway는 `max-size 10m`·`max-file 5`. 바꾸려면 postgres 컨테이너를 다시 만들어야 해서(DB 재시작) 이번에는 하지 않음 | 운영 읽기 전용 확인(`docker inspect`) | 2026-11-09 10:30 KST | 증가 속도가 작아 잔여 위험으로 기록, Deferred |

## 3. Dani 2026-10-23 긴급 인수 요청 4항목

| # | 요청 | 단계 | 판정 | 회신 내용 | 남은 것 |
|---|---|---|---|---|---|
| 1 | 마이그레이션 SQL·checksum/이력·정합성·배포 영향 | core · gps·후속 | `PASS` | 이력 게이트가 적용분 체크섬·이름·out-of-order·비추가형 SQL을 막고(E10), 컨트롤러가 새 migration마다 백업 → 격리 복원 → Flyway → 행 수 보존 확인 뒤 운영에 적용한다(E3·E6). 운영 V100(11-05, E15) → V108(11-09, E18)까지 이 경로로 반영됐다. V97(174)도 검토 뒤 반영됨 | 없음 |
| 2 | 최신 백업·격리 복원·실패 시 복구 범위/절차/복구 지점 | core | `PASS` | 새 덤프·격리 복원 124 = 124(E15), 정기 덤프 4일 연속·sha256 일치(E17). DB 자동 롤백 안 함. 복구 결정·복구 지점·재파기는 Runbook ④, 승인 Dani(2026-11-09 확정), RPO 24시간·RTO 앱 30분/DB 4시간은 Runbook ⑤ | 다른 저장소 사본은 Deferred(Q10) |
| 3 | 적용 영향·유지보수 창·실행자·승인자 | core | `PASS` | 추가형 migration은 timer 자동 배포(실행자 컨트롤러, 승인 MR 병합). 달러 인용·비추가형은 `migreview` 기록이 승인(해당 이슈 담당 기록 + Dani 확인). 발표 전 동결(11/17 18:00~11/18 발표 종료) 권장, 실행 여부·실행은 228/Dani(Runbook ⑦) | 없음 |
| 4 | 완료 증빙/잔여 위험과 "DB 릴리즈 가능/보류" 결론을 98 댓글로 | core · gps·후속 | `PASS` | 98 댓글 #306762(11-05, "릴리즈 가능"), 11-09 완료 댓글(6절) | 없음 |

## 4. 단계별 완료와 남은 범위

### 4-1. core 체크리스트

| # | 항목 | 단계 | 판정 | 근거 | 남은 것 |
|---|---|---|---|---|---|
| C1 | 백업 실측 | core | `PASS` | E1·E3·E4(인용), E15(U3 새 덤프), E17(정기 덤프 4일 연속·sha256 일치) | 없음 |
| C2 | 격리 복원 | core | `PASS` | E2·E3·E5·E6(인용), E15(복원 124 = 보존 124, 복원 최상위 V100 = 운영) | 없음 |
| C3 | 가동 절차·담당 | core | `PASS` | Runbook ①(하루 1회 `snapshot`, 주 1회 `retentioncheck`), 주 담당 **Dani**·부 담당 mandy9766(2026-11-09 확정, Q6), E15·E18 | 없음 |
| C4 | 장애 절차 | core | `PASS` | Runbook ③④, INF-006 §6~§8 현행 경로 안내, E11, 앱 롤백은 228 AC3 인용(E19, Q5), DB 복원 승인자 Dani 확정 | 없음 |
| C5 | 장애 알림 | core | `PASS` | E16(설치·테스트 수신·첫 주기 OK), E18(5분 주기 동작 중) | 없음 |
| C6 | 개인정보 로그 제한 | core | `PASS` | E12(T6 PASS), E14(운영 app·ai 개인정보 패턴 0건), E20(nginx 접근 로그 쿼리 기록 제거) | postgres 컨테이너 로그 크기 제한(E21)은 Deferred. FCM 실패 로그의 예외 메시지 운영 확인은 BE-016 L5 소관 |
| C7 | Dani 4항목 회신 + DB 릴리즈 결론 | core | `PASS` | 3절, 98 댓글 #306762 | 없음 |

core 7항목 모두 PASS(2026-11-09).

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

### 4-3. 98 완료 뒤 남은 범위(Deferred)

2026-11-09 사용자 결정으로 98은 core 기준으로 닫는다. 아래는 [deferred-work.md](../deferred-work.md) "S15P31F104-98 core 완료 뒤 남은 범위"로 옮겼다.

- gps·후속: F표 기능별 운영 회귀(운영 활성 시점마다 행 추가), 계약/청구 운영 활성 시 기록(174)
- postgres 컨테이너 로그 크기 제한(E21): compose `logging` 추가 + postgres 재생성(DB 재시작)이라 유지보수 창에 한다
- 운영 서버의 격리 복원 잔여물 `ssabang-f104-restore-check` 컨테이너(2026-10-22 생성, `--network none`)와 볼륨 `ssabang-f104-restore-check-pgdata`: 운영 데이터 사본이라 정리 대상. 만든 사람·용도를 Dani에게 확인한 뒤 지운다(2026-11-09 발견, 손대지 않음)
- 잔여 위험: 모든 덤프가 같은 EC2 디스크에 있다(다른 저장소 사본 Deferred, Q10). 복원본 대상 앱 기동 스모크 절차 없음(Deferred). Redis·Kafka 데이터 백업 범위 미판단(Deferred)

## 5. 사용자 실행 결과 기입란

명령은 모두 `infra\cd\ops`에서 `powershell -ExecutionPolicy Bypass -File .\Invoke-F104Ops.ps1 …`. 로그 원문은 커밋하지 않고(`infra/cd/ops/out/`은 git 제외) 키 값만 옮긴다(T10).

| # | 명령 | 단계 | 실행 시각(KST) | 로그 파일명 | 주요 키 값 | PASS/FAIL |
|---|---|---|---|---|---|---|
| U1 | `-Step snapshot` | core | 2026-11-05 | 98 댓글 #306762 | `PASS`, app·ai `dde9ecfd`, 내부 health UP, 공개 health 200, 운영 Flyway V100(V97~V100 success), 자동 배포 timer active | `PASS` |
| U2 | `-Step retentioncheck` | core | 2026-11-05 | 98 댓글 #306762 | `DUMPS_TOTAL=124`, `DUMP_NEWEST_AGE_DAYS=0`, 30일 초과 0, 보존 cron 정상(11-04 실행 failed=0), `LOG_PII_LIKE` app·ai 5종 0, `NGINX_ACCESS_LOG_QUERY=yes`(→ E20에서 고침) | `PASS` |
| U3 | `-Step rehearsal -TargetSha <U1 app revision> -RehearsalFresh` | core | 2026-11-05 | 98 댓글 #306762 | 새 덤프 41,200,355 bytes, `BACKUP_SHA256` `7e13e8fbd868`, `RESTORED_TABLES`=`PRESERVED_TABLES`=124, `REHEARSAL_TOP_VERSION`=V100 = 운영 | `PASS` |
| U4 | 알림 스크립트 설치 → `--test` | core | 2026-11-05 14:10 | 98 댓글 #307227 | 채널 팀 MM 비공개 `F104 운영알림`, dry-run 5항목 OK, 테스트 발송 `http=200`, 호스트 로그 `SENT test`, 첫 주기 5항목 OK | `PASS` |
| U5 | 일일 백업 설치 + 보존 스크립트 재설치 → 다음 날부터 연속 확인 | core | 설치 2026-11-05, 확인 2026-11-09 10:30 | 98 댓글 #306762, E17 | 첫 덤프 41,200,410 bytes `79800f2fecfa`, root 700/600. 11-05~11-08 `daily-backup-*` 5개 모두 `sha256sum -c` OK | `PASS` |
| U7 | 운영 nginx 접근 로그 형식 변경(쿼리 문자열 제거) | core | 2026-11-09 11:06 | E20 | `nginx -t` OK, reload, 공개 health 200, smoke PASS, 쿼리 포함 줄 0 | `PASS` |

- `F104_OPS_RESULT=FAIL` 또는 ssh 255면 FAIL과 `F104_OPS_FAIL_REASON`을 그대로 적고 판정을 보류한다. 우회 재시도는 하지 않는다.
- U3에서 `REHEARSAL_REUSED`가 나오면 "재사용(at=…)"으로 적고 새 백업 증빙으로 세지 않는다.
- U2 `NGINX_ACCESS_LOG_QUERY=yes`였고, 2026-11-09 사용자 승인으로 운영 nginx 형식을 바꿨다(U7·E20). 다음 `retentioncheck`의 기대값은 `NGINX_ACCESS_LOG_FORMATS=ssabang_safe`, `NGINX_ACCESS_LOG_QUERY=no`다.

## 6. 98 완료 댓글 (2026-11-09 게시)

이전 초안(11-02, 진행 중 유지)은 98 댓글 #306762로 게시됐고, 아래가 완료 댓글이다. Jira 게시본이 정본이다.

> **[2026-11-09 INF-002 core 단계 완료]**
>
> 장부: `docs/review/INF-002_VERIFICATION.md`(이번 갱신 MR 포함), 절차: `docs/ops/F104_BACKUP_RESTORE_RUNBOOK.md`.
>
> **1. 11-05 이후 확인·조치**
>
> | # | 내용 | 결과 |
> |---|---|---|
> | 정기 덤프 연속 생성 | `daily-backup-*` 11-05·11-06·11-07·11-08 생성, 5개 모두 sha256 일치, 41.2~41.6MB | PASS |
> | 가동 확인 | 공개 health 200(두 호스트), app·ai `aea64cddde8a` healthy, 운영 Flyway V108, 디스크 69%, 장애 알림 5분 주기 동작(11-05 이후 상태 변화 없음) | PASS |
> | 앱 롤백 리허설 | 228 AC3 PASS(격리 시뮬레이션 기준, #296467) 인용. 실제 운영 롤백은 하지 않음 | PASS(인용) |
> | 가동 주 담당·DB 복원 승인 | 주 담당 Dani, 부 담당 mandy9766. DB 복원 승인 Dani(실행 EC2 권한자) | 확정 |
> | nginx 접근 로그 쿼리 기록 | `nginx.conf` http 수준 `access_log`를 `ssabang_safe`(경로만, 쿼리·referer 없음)로 변경 → `nginx -t` OK·reload, health 200·smoke PASS·쿼리 포함 줄 0. 백업 `/root/f104-nginx-logformat-20261109T020618Z/` | PASS |
>
> **2. core 판정**: 백업·격리 복원·가동·장애 절차·장애 알림·로그 제한·Dani 4항목 회신 7항목 모두 PASS.
>
> **3. 98에서 빼고 Deferred로 넘긴 것** (`docs/deferred-work.md`)
>
> - gps·후속 기능별 운영 회귀(F표, 로컬 회귀 기록은 있음), 계약/청구 운영 활성 시 기록(174)
> - postgres 컨테이너 로그 크기 제한(현재 제한 없음, 2주 216KB). 컨테이너 재생성(DB 재시작)이 필요해 유지보수 창에
> - 덤프 다른 저장소 사본, 복원본 앱 스모크, Redis·Kafka 백업 범위(기존 잔여 위험)
>
> **4. Dani 확인 요청**: 운영 서버에 2026-10-22 만든 격리 복원 컨테이너 `ssabang-f104-restore-check`(`--network none`)와 볼륨 `ssabang-f104-restore-check-pgdata`가 2주째 남아 있습니다. 운영 데이터 사본이라 정리 대상으로 보이는데, 만드신 용도가 끝났으면 지워도 될지 알려 주세요(손대지 않았습니다).
>
> 상태: core 기준 완료로 전환합니다.
