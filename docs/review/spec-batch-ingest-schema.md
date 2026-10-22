---
title: '배치 적재 스키마·중복 방지 설계 (BATCH-001)'
type: 'feature'
created: '2026-10-20'
status: 'done'
baseline_commit: 'e5bfbfba815d504507ea52bb0285dc7569204b31'
jira: 'S15P31F104-157'
context: ['docs/BATCH_INGEST.md', 'docs/ERD.md', 'docs/API.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 아파트·실거래 적재는 프로필 실행 `ApplicationRunner`가 행 단위로 저장할 뿐, 어느 범위를 언제 처리했는지(작업 원장)와 어떤 데이터가 왜 빠졌는지(결손 원장)를 남기지 않는다. 실거래 `dedup_key`에 거래금액이 들어 있어 정정 거래가 중복 행으로 쌓이고, 같은 키면 건너뛰므로 해제(취소)가 반영되지 않는다. Spring Batch 의존성과 메타데이터 테이블도 없다.

**Approach:** Flyway V38로 실거래 컬럼 추가와 작업 원장 2개·결손 원장·수동 매칭 규칙 테이블을 만들고, V39로 Spring Batch 5.2 공식 PostgreSQL 메타데이터 스키마를 추가한다. Spring Batch 의존성과 "기동 시 Job 미실행·스키마 자동 생성 금지" 설정을 넣고, 키·카운터·재적재 규칙을 문서로 남긴다. Job·Matcher·Writer 구현은 158~161에서 한다.

## Boundaries & Constraints

**Always:**
- `apartment.id`와 이를 참조하는 데이터(study·apartment_favorite·apartment_image·apartment_rag_document 등)를 그대로 보존한다. `apartment` 테이블은 이 스펙에서 변경하지 않는다.
- 새 dedup_key 규칙은 `aptSeq|계약일(yyyy-MM-dd)|전용면적(소수 2자리)|층|aptDong`이다(값 없는 필드는 빈 문자열). 거래금액·해제 여부·등기일은 키에 넣지 않는다. 기존 `apartment_transaction.dedup_key` UNIQUE·`VARCHAR(200)`은 유지한다.
- V38은 컬럼·테이블·제약·인덱스 추가만 한다. 기존 행은 삭제·변환하지 않는다(새 컬럼은 NULL 또는 DEFAULT).
- 작업 원장 지역 컬럼 이름은 두 원장 모두 `lawd_code`(시군구 5자리)다.
- 상태값: 작업 원장 `PENDING/RUNNING/DONE/FAILED`, 결손 `PENDING/RESOLVED/IGNORED`. 모두 CHECK 제약으로 막는다.
- 결손 중복 방지는 `UNIQUE (data_type, gap_key) WHERE status = 'PENDING'` 부분 인덱스로 한다.
- 시각 컬럼은 `TIMESTAMPTZ`, 원장 `job_execution_id`는 FK 없이 `BIGINT`로 둔다.
- V39는 Gradle이 해석한 spring-batch-core 버전의 `org/springframework/batch/core/schema-postgresql.sql`을 그대로 옮긴다.
- `spring.batch.job.enabled=false`, `spring.batch.jdbc.initialize-schema=never`(운영·로컬). 기존 dataload 프로필 실행과 실거래 조회 API 동작을 깨지 않는다.

**Ask First:**
- V38/V39 번호가 작업 시점에 이미 다른 마이그레이션에 쓰였을 때.
- Gradle이 해석한 spring-batch-core가 5.2.x가 아닐 때.
- 의존성 추가로 기존 `./gradlew test`가 깨지고 yaml 설정만으로 해결되지 않을 때.
- `apartment_rag_document`(또는 다른 테이블)가 `apartment_transaction.id`를 참조하는 데이터를 실제로 갖고 있을 때(재적재 절차가 이를 깨뜨림).
- 이 스펙에 없는 컬럼·테이블을 추가하거나 기존 컬럼의 타입·제약을 바꿔야 할 때.

**Never:**
- 마이그레이션에서 `apartment_transaction`을 TRUNCATE/DELETE하지 않는다(정리는 배포 후 수동 절차).
- `apartment`의 PK·`complex_code` UNIQUE·기존 컬럼을 바꾸지 않는다.
- `spring.batch.jdbc.initialize-schema=always`로 메타데이터를 만들지 않는다. 애플리케이션 기동 시 Job을 실행하지 않는다.
- `@EnableBatchProcessing`을 붙이지 않는다(Boot 자동 구성이 꺼진다).
- 테스트에서 실제 공공데이터/카카오 API를 호출하지 않는다. 서비스 키를 로그·문서·픽스처에 넣지 않는다.
- 자동 aptSeq→apartment 매핑 테이블을 만들지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 기존 데이터 DB에 V38 적용 | V37까지 적용, apartment·apartment_transaction 행 존재 | apartment 행·id 불변. 실거래 행 유지, 새 컬럼 NULL, `updated_at`은 적용 시각 | 마이그레이션 실패 시 Flyway 롤백, 데이터 변경 없음 |
| 빈 DB 전체 적용 | V1~V39 | 업무 테이블 4개 + `batch_job_instance` 등 메타 테이블 생성 | — |
| 작업 원장 중복 | 같은 `(run_key, lawd_code)` 아파트 원장 2행 | 두 번째 INSERT 실패 | UNIQUE 위반 |
| 실거래 원장 재수집 | 다른 run_key, 같은 `(lawd_code, deal_ym)` | 허용 | — |
| 잘못된 형식 | `run_key='2026-10-20'`, `lawd_code='1168'`, `deal_ym='202613'`, status `'DONE2'` | INSERT 실패 | CHECK 위반 |
| 음수 카운터 | `fetched_count=-1` | INSERT 실패 | CHECK 위반 |
| PENDING 결손 중복 | 같은 `(data_type, gap_key)` PENDING 2행 | 두 번째 INSERT 실패(구현은 `ON CONFLICT`로 갱신) | 부분 UNIQUE 위반 |
| 해결 후 재발 | RESOLVED 1행 + 같은 키 PENDING 1행 | 허용 | — |
| 해결 정보 누락 | `status='RESOLVED'`, `resolved_at` 또는 `resolved_by` NULL | INSERT 실패 | CHECK 위반 |
| 해결자 형식 | `resolved_by='admin'` | INSERT 실패 (`BATCH` 또는 `ADMIN:{숫자}`만 허용) | CHECK 위반 |
| 키 계산 불가 결손 | 계약일 누락 등으로 dedup_key 미생성 | `gap_key = 'RAW:' + sha256(payload 정규화 JSON)` 규칙을 문서화(구현은 161) | — |
| aptSeq 빈 값·길이 초과 | `aptSeq=''` 또는 apt_seq 20자·apt_dong 30자 초과 | 저장하지 않고 `INVALID_FIELD` 결손, `gap_key`는 `RAW:` 키 규칙을 문서화(구현은 160·161) | — |
| 수동 규칙 중복 | 같은 `(apt_seq, apt_dong)` 2행 | 두 번째 INSERT 실패 | UNIQUE 위반 |
| 수동 규칙 동 구분 | `apt_dong=''`(단지 전체)과 `'101'` 공존 | 허용 | — |
| 없는 아파트 규칙 | `apartment_id` 미존재 | INSERT 실패 | FK 위반 |
| 매칭 방식 오류 | `match_method='FOO'` | UPDATE/INSERT 실패 | CHECK 위반 |
| 애플리케이션 기동 | 배치 의존성 포함 | Job 미실행, 메타 테이블 자동 생성 없음 | — |

</frozen-after-approval>

## Code Map

- `backend/build.gradle` -- `spring-boot-starter-batch` 추가(+ `spring-batch-test` 테스트 의존성)
- `backend/src/main/resources/application.yaml` -- `spring.batch.job.enabled=false`, `spring.batch.jdbc.initialize-schema=never`
- `backend/src/main/resources/application-test.yaml` -- H2 테스트용 `spring.batch.jdbc.initialize-schema=embedded`(Flyway 꺼진 H2에서 이후 Job 테스트가 메타 테이블을 쓰도록)
- `backend/src/main/resources/db/migration/V38__add_batch_ingest_schema.sql` (신규) -- 실거래 컬럼 추가, 원장 2개, `ingest_gap`, `apartment_match_rule`
- `backend/src/main/resources/db/migration/V39__add_spring_batch_metadata.sql` (신규) -- Spring Batch 5.2 PostgreSQL 메타 스키마
- `backend/src/test/java/com/ssafy/ssabangpalbang/batch/BatchIngestSchemaPostgresTest.java` (신규) -- `@Tag("postgres")` 마이그레이션·제약 검증
- `docs/ERD.md` -- 신규 테이블·컬럼 반영
- `backend/src/main/java/com/ssafy/ssabangpalbang/demoseed/DemoSeedResetService.java` -- 보존 목록에 V38 테이블 4개 추가(데모 리셋이 원장·결손·수동 규칙을 비우지 않도록)
- `backend/src/test/java/com/ssafy/ssabangpalbang/quality/Be033ErdV7ConstraintPostgresTest.java` -- 제약 매니페스트에 V38·V39 제약 추가(+ V32 `member_review_tag` 누락 3줄 보완)
- `backend/src/test/java/com/ssafy/ssabangpalbang/batch/BatchStartupConfigurationTest.java` (신규) -- 기동 시 Job 미실행·메타 스키마 자동 생성 금지 확인
- `docs/BATCH_INGEST.md` (신규) -- 키·단위·취소/정정·카운터·결손 키 규칙, 원장과 Batch 메타 역할 구분, 기존 실거래 정리·재적재 절차
- `.claude/skills/ssbp-backend/references/batch-ingest.md` -- 스키마 확정 내용 링크(로컬 하네스 문서, git 미추적)

엔티티(`ApartmentTransaction` 신규 필드, 원장·결손·규칙 엔티티)는 사용하는 이슈(158~161)에서 추가한다. 157에서는 DDL만 만든다. 새 컬럼은 NULL 허용 또는 DEFAULT가 있어 기존 JPA INSERT가 깨지지 않는다.

## Contracts

- REST: 변경 없음. `docs/API.md` 실거래 목록 조회의 중복·정정 처리 문구는 새 키·갱신 동작이 실제로 적용되는 160·재적재 이후에 갱신한다.
- Kafka/내부 HTTP: 변경 없음.
- DB `V38__add_batch_ingest_schema.sql`:
  - `apartment_transaction` 추가: `apt_seq VARCHAR(20)`, `apt_dong VARCHAR(30)`, `canceled_date DATE`, `match_method VARCHAR(20)` CHECK(`MANUAL_RULE`,`ROAD_ADDRESS`,`NAME`,`NAME_PARTIAL` 또는 NULL), `matcher_version VARCHAR(20)`, `updated_at TIMESTAMPTZ NOT NULL DEFAULT now()`. 인덱스 `(apt_seq)`. 기존 행: 새 컬럼 NULL(재적재 후 채워짐).
  - `apartment_ingest_task`: `id BIGSERIAL PK`, `run_key VARCHAR(12) NOT NULL` CHECK `^[0-9]{8}_[0-9]{3}$`, `lawd_code VARCHAR(5) NOT NULL` CHECK `^[0-9]{5}$`, `job_execution_id BIGINT`, `status VARCHAR(10) NOT NULL DEFAULT 'PENDING'`, `fetched_count/inserted_count/updated_count/gap_count INT NOT NULL DEFAULT 0` (≥0), `retry_count INT NOT NULL DEFAULT 0` (≥0), `started_at`, `finished_at`, `last_error_code VARCHAR(50)`, `last_error_message VARCHAR(1000)`, `created_at`, `updated_at`. `UNIQUE (run_key, lawd_code)`.
  - `transaction_ingest_task`: 위와 같은 공통 컬럼 + `deal_ym VARCHAR(6) NOT NULL` CHECK `^[0-9]{4}(0[1-9]|1[0-2])$`, `matched_count`, `page_count`. `UNIQUE (run_key, lawd_code, deal_ym)`. 인덱스 `(lawd_code, deal_ym, status, finished_at DESC)`(BE-005 마지막 성공 조회용).
  - `ingest_gap`: `id BIGSERIAL PK`, `data_type VARCHAR(20) NOT NULL` CHECK(`APARTMENT`,`TRANSACTION`), `task_type VARCHAR(30)` CHECK(`APARTMENT_INGEST`,`TRANSACTION_INGEST`,`GAP_REPROCESS`), `task_id BIGINT`(FK 없음), `gap_key VARCHAR(200) NOT NULL`, `payload JSONB NOT NULL`, `reason_code VARCHAR(50) NOT NULL`, `reason_detail VARCHAR(1000)`, `matcher_version VARCHAR(20)`, `status VARCHAR(10) NOT NULL DEFAULT 'PENDING'`, `retry_count INT NOT NULL DEFAULT 0`, `created_at`, `last_seen_at TIMESTAMPTZ NOT NULL DEFAULT now()`, `last_retried_at`, `resolved_at`, `resolved_by VARCHAR(30)` CHECK `^(BATCH|ADMIN:[0-9]+)$`. CHECK: PENDING이면 `resolved_at`/`resolved_by` NULL, 아니면 둘 다 NOT NULL. 부분 UNIQUE `uq_ingest_gap_pending (data_type, gap_key) WHERE status='PENDING'`. 인덱스 `(status, data_type, reason_code)`.
  - `apartment_match_rule`: `id BIGSERIAL PK`, `apt_seq VARCHAR(20) NOT NULL`, `apt_dong VARCHAR(30) NOT NULL DEFAULT ''`, `apartment_id BIGINT NOT NULL REFERENCES apartment(id)`, `created_by BIGINT`(FK 없음, 운영 SQL 입력 대비 NULL 허용. 데모 리셋의 `TRUNCATE member CASCADE`에 규칙이 지워지지 않도록 `ingest_gap.resolved_by`와 같은 방식), `created_at`, `updated_at`. `UNIQUE (apt_seq, apt_dong)`.
  - `reason_code`는 CHECK 없이 VARCHAR(Java enum으로 관리): 실거래 `APARTMENT_NOT_FOUND`(K-apt 미등록 단지 포함 모든 미매칭), `AMBIGUOUS_MATCH`(후보 여럿, 확정 불가), `INVALID_FIELD`, `PARSE_ERROR` / 아파트 `BASIC_INFO_NOT_FOUND`, `GEOCODING_FAILED`.
- DB `V39__add_spring_batch_metadata.sql`: Spring Batch 공식 `BATCH_*` 테이블·시퀀스 6+3개. 기존 테이블 영향 없음.
- 레이어별: backend-dev만 해당. frontend/ai 변경 없음.

## Tasks & Acceptance

**Execution:**
- [x] [backend] `backend/build.gradle` -- `spring-boot-starter-batch`, `testImplementation 'org.springframework.batch:spring-batch-test'` 추가 후 해석된 spring-batch-core 버전 확인(5.2.x)
- [x] [backend] `application.yaml`, `application-test.yaml` -- batch 설정 추가(위 Code Map)
- [x] [backend] `V38__add_batch_ingest_schema.sql` -- Contracts의 DDL·CHECK·인덱스·`COMMENT ON`(카운터 의미 포함) 작성
- [x] [backend] `V39__add_spring_batch_metadata.sql` -- 해석된 버전의 `schema-postgresql.sql` 복사(출처 버전 주석)
- [x] [backend] `BatchIngestSchemaPostgresTest.java` -- Flyway `target=37`로 시드 후 최신까지 마이그레이션하는 보존 테스트 + I/O 매트릭스 제약 테스트
- [x] [docs] `docs/BATCH_INGEST.md` -- dedup_key·gap_key 규칙, 단위(만원·㎡·yyyy-MM-dd), 해제·정정 식별(cdealType·cdealDay → `is_canceled`·`canceled_date`), 카운터 관계식, 원장 vs Batch 메타 역할, 정리·재적재 절차(정리 SQL 포함, 정리 전 배치 금지)
- [x] [docs] `docs/ERD.md` -- 신규 스키마 반영(로컬 하네스 문서 `batch-ingest.md`도 갱신했으나 git 미추적이라 MR에 없음)

**Acceptance Criteria:**
- Given V37 상태 DB에 apartment 2행(id 10, 11)과 실거래 3행, when V38·V39를 적용하면, then apartment id 10·11과 모든 컬럼 값이 같고 실거래 3행이 남으며 `apt_seq`·`match_method`는 NULL, `updated_at`은 NOT NULL이다.
- Given 빈 DB, when 전체 마이그레이션하면, then `apartment_ingest_task`, `transaction_ingest_task`, `ingest_gap`, `apartment_match_rule`, `batch_job_instance`, `batch_step_execution`이 존재한다.
- Given `('20261020_001','11680')` 아파트 원장 1행, when 같은 키로 INSERT하면, then `DataIntegrityViolationException`이 발생한다.
- Given 실거래 원장 `('20261020_001','11680','202609')`, when `('20261021_001','11680','202609')`를 INSERT하면, then 성공한다.
- Given `deal_ym='202613'` 또는 `run_key='2026-10-20'` 또는 `fetched_count=-1`, when INSERT하면, then CHECK 위반으로 실패한다.
- Given `('TRANSACTION','K1')` PENDING 1행, when 같은 키 PENDING을 INSERT하면 실패하고, 기존 행을 `RESOLVED`(resolved_at·resolved_by='BATCH')로 바꾼 뒤 INSERT하면 성공한다.
- Given `status='RESOLVED'`이고 `resolved_by` NULL, 또는 `resolved_by='admin'`, when INSERT하면, then 실패한다.
- Given `apartment_match_rule('11680-4220','',id)`, when 같은 `(apt_seq, apt_dong)` INSERT하면 실패하고 `apt_dong='101'`은 성공하며, 없는 `apartment_id`는 FK로 실패한다.
- Given 배치 의존성 추가 후, when `./gradlew test`(H2)를 실행하면, then 기존 테스트가 모두 통과하고 기동 시 Job이 실행되지 않는다.

## Spec Change Log

- 2026-10-20 (리뷰 반영, 사용자 승인): ① `apartment_match_rule.created_by`의 member FK 제거(Ask First "기존 제약 변경" 승인) — `DemoSeedResetService`가 `TRUNCATE member CASCADE`로 수동 규칙을 지우던 문제(M1). 보존 목록에 V38 테이블 4개 추가. ② aptSeq 빈 값·길이 초과 시 `INVALID_FIELD` 결손 + `RAW:` 키 규칙 추가(M3, m1). ③ `APARTMENT_NOT_REGISTERED` 폐지 — 미매칭은 모두 `APARTMENT_NOT_FOUND`(Jira 156·157·159·161·164 변경). K-apt 미등록 단지는 207에서 수동 등록 후 수동 규칙으로 연결. ④ `docs/API.md` 문구 변경은 미구현 동작을 현재형으로 적어 되돌림(m3) → 160으로 이월. ⑤ Be033 매니페스트에 V32 `member_review_tag` 누락 3줄 보완(157 범위 밖, 같은 파일이라 함께 처리).

- 2026-10-21 (MINOR 정리): 하네스 문서 참조를 git 추적 문서로 정리(rm3). V38 dedup_key COMMENT에 aptSeq 필수 예외 추가(rm1). 데모 리셋 후 `created_by`·`ADMIN:n`이 다른 회원을 가리킬 수 있음을 ERD에 기록(rm2).

## Design Notes

- **원장 job_execution_id에 FK를 두지 않는 이유:** Batch 메타 테이블은 보존 기간 후 정리될 수 있지만 업무 원장은 "마지막 성공 수집 시각"(BE-005) 근거로 계속 남아야 한다.
- **ingest_gap.task_id에 FK를 두지 않는 이유:** 아파트·실거래 두 원장을 가리키는 다형 참조라 `task_type`으로 구분한다.
- **부분 UNIQUE를 쓰는 이유:** 같은 실패가 해결된 뒤 다시 발생하면 새 PENDING 행이 필요하다. 전체 UNIQUE면 이력이 덮인다.
- **기존 실거래를 마이그레이션에서 지우지 않는 이유:** 운영 데이터 삭제 시점을 사람이 정하기로 했다(2026-10-20). 기존 행은 aptDong이 없어 새 키를 계산할 수 없으므로 정리 SQL 후 전체 재적재한다. 이 사이 기존 `dataload-tx` 또는 새 Job을 실행하면 옛 키 행과 새 키 행이 공존하므로 절차 문서에 금지로 적는다.
- **재적재 정리 SQL(문서에 넣을 초안):** `apartment_rag_document`에 실거래 참조 행이 없는지 확인 → `BEGIN; DELETE FROM ingest_gap WHERE data_type='TRANSACTION'; TRUNCATE apartment_transaction; COMMIT;` → ApartmentSyncJob → TransactionSyncJob(전체 기간). `RESTART IDENTITY`는 쓰지 않는다(외부 로그·캐시의 id 충돌 방지).
- `run_key VARCHAR(12)`는 `yyyyMMdd_NNN` 형식(하루 999회까지)이다.

## Verification

**Commands:**
- `cd backend && ./gradlew test` -- 기존 H2 테스트 전체 통과
- `cd backend && ./gradlew postgresTest --tests '*BatchIngestSchemaPostgresTest*'` -- Docker 필요. 마이그레이션 보존·제약 테스트 통과
- `cd backend && ./gradlew dependencies --configuration runtimeClasspath | grep spring-batch-core` -- 5.2.x 확인

**Manual checks (if no CLI):**
- 로컬 Postgres(`ssabangpalbang-postgres`) 복제본 또는 덤프에 V38·V39 적용 후 `SELECT count(*) FROM apartment`(3,381)·`apartment_transaction`(198,501) 불변 확인. 원본 로컬 DB에 바로 적용하지 않는다.

## Deferred

- `ApartmentTransaction` 엔티티 신규 필드 매핑과 새 dedup_key 계산(`TransactionFieldMapper`) 변경 → 160.
- 원장·결손·수동 규칙 JPA 엔티티/리포지토리 → 158·160·161·207.
- `match_method` NOT NULL 전환 → 재적재 완료 후 별도 마이그레이션.
- 관리자 화면에서 aptSeq별 결손 묶음 조회 성능(payload 내 aptSeq 인덱스) → 207.
- 기존 `dataload`/`dataload-tx` 프로필 적재기 제거 → 163.
- `docs/API.md` 실거래 목록의 중복 방지·정정 반영 문구를 새 dedup_key·UPDATE 동작 기준으로 갱신 → 160(재적재 이후).
- 수동 등록 아파트(complex_code 예: `MANUAL-{aptSeq}`)를 아파트 동기화 배치가 수정·삭제하지 않도록 구분하는 방식 → 158·207.
