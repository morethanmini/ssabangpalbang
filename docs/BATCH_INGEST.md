# 아파트·실거래 배치 적재 규칙

S15P31F104-157(BATCH-001)에서 확정한 적재 스키마와 키·카운터·재적재 규칙이다.
스키마 정본은 Flyway `V38__add_batch_ingest_schema.sql`,
`V39__add_spring_batch_metadata.sql`이다. Job·Matcher·Writer 구현은 158~161에서
이 문서를 기준으로 한다. 규칙이 바뀌면 이 문서를 같은 변경에서 갱신한다.

## 1. 스키마 구성

| 대상 | 마이그레이션 | 역할 |
| --- | --- | --- |
| `apartment_transaction` 추가 컬럼 | V38 | `apt_seq`, `apt_dong`, `canceled_date`, `match_method`, `matcher_version`, `updated_at` |
| `apartment_ingest_task` | V38 | 아파트(K-apt) 적재 작업 원장. `(run_key, lawd_code)`당 1행 |
| `transaction_ingest_task` | V38 | 실거래 적재 작업 원장. `(run_key, lawd_code, deal_ym)`당 1행 |
| `ingest_gap` | V38 | 결손 원장. 저장하지 못한 원본과 사유 |
| `apartment_match_rule` | V38 | 관리자 수동 매칭 규칙 `(apt_seq, apt_dong) → apartment_id`. `created_by`(관리자 `member.id`)는 FK 없음(아래) |
| `batch_*` 테이블 6개, 시퀀스 3개 | V39 | Spring Batch 5.2.6 JobRepository 메타데이터(원본 스크립트 그대로) |

`apartment_match_rule.created_by`에는 member FK를 두지 않는다. 데모 리셋(`TRUNCATE member CASCADE`)에 규칙이
함께 지워지지 않도록 하기 위해서이며, `ingest_gap.resolved_by`와 같은 방식이다. 데모 리셋은 V38의 원장·결손·규칙
테이블 4개를 보존한다(`batch_*` 메타는 비워져도 시퀀스가 초기화되지 않아 보존하지 않는다).
단, 데모 리셋은 member id를 1부터 다시 매기므로 보존된 `created_by`·`resolved_by='ADMIN:{id}'`가 리셋 후 다른
회원을 가리킬 수 있다. 데모 환경에서만 생기는 일이며, 리셋 후 이 값은 감사 근거로 쓰지 않는다.

설정:

- `spring.batch.job.enabled=false`: 애플리케이션 기동 시 Job을 실행하지 않는다.
  Job은 스케줄러·관리 API 등에서 명시적으로 실행한다.
- `spring.batch.jdbc.initialize-schema=never`(기본·로컬·운영): `batch_*` 스키마는 Flyway만 관리한다.
  `test` 프로필(H2, Flyway 꺼짐)만 `embedded`로 Batch가 H2 스키마를 만든다.
- `@EnableBatchProcessing`은 쓰지 않는다(Spring Boot 자동 구성이 꺼진다).
- spring-batch 버전을 올려 메타 스키마가 바뀌면 V39를 고치지 않고 새 버전 마이그레이션을 추가한다.

## 2. 단위와 형식

| 항목 | 컬럼 | 단위·형식 | 원본(국토부 실거래 API) |
| --- | --- | --- | --- |
| 거래금액 | `price BIGINT` | 만 원. 쉼표·공백 제거 후 정수 | `dealAmount`(예: `"125,000"` → `125000`) |
| 전용면적 | `exclusive_area NUMERIC(8,2)` | ㎡, 소수 2자리 반올림(HALF_UP) | `excluUseAr` |
| 계약일 | `deal_date DATE` | `yyyy-MM-dd` | `dealYear`·`dealMonth`·`dealDay` |
| 층 | `floor INT` | 정수(지하는 음수) | `floor` |
| 해제 여부 | `is_canceled BOOLEAN` | `cdealType`이 비어 있지 않으면 `true` | `cdealType` |
| 해제일 | `canceled_date DATE` | `yyyy-MM-dd`. 해제가 아니면 NULL | `cdealDay` |
| 계약년월 | `transaction_ingest_task.deal_ym` | `yyyyMM` | 요청 파라미터 `DEAL_YMD` |
| 지역 | `*_ingest_task.lawd_code` | 시군구 코드 5자리 | 요청 파라미터 `LAWD_CD` |
| 실행 식별자 | `*_ingest_task.run_key` | `yyyyMMdd_NNN`(하루 999회까지) | 배치가 생성 |
| 시각 | 모든 `*_at` | `TIMESTAMPTZ`. 날짜 경계는 Asia/Seoul 기준 | — |

`cdealDay`의 원문 형식(예: `yy.MM.dd`)은 160에서 XML 픽스처로 확정해 파서에 반영한다.
해제일을 파싱하지 못해도 `is_canceled`는 `cdealType` 기준으로 정한다.

## 3. 키 규칙

### 3.1 실거래 `dedup_key`

```text
aptSeq|계약일(yyyy-MM-dd)|전용면적(소수 2자리)|층|aptDong
```

- 각 값은 앞뒤 공백을 제거한다. 값이 없는 필드는 빈 문자열로 둔다(구분자 `|`는 유지).
- 전용면적은 2절의 정규화(소수 2자리) 결과 문자열을 쓴다(`84.9` → `84.90`).
- 거래금액·해제 여부·등기일(`rgstDate`)은 키에 넣지 않는다.
- 예: `11680-4220|2026-09-15|84.97|12|101`, 동이 없으면 `11680-4220|2026-09-15|84.97|12|`.
- `apartment_transaction.dedup_key`는 `VARCHAR(200) UNIQUE`다. 200자를 넘으면 저장하지 않고
  `INVALID_FIELD` 결손으로 기록한다.
- `aptSeq`가 비었거나(trim 후) 컬럼 길이를 넘으면(`apt_seq` 20자, `apt_dong` 30자) 저장하지 않고
  `INVALID_FIELD` 결손으로 기록하며, `gap_key`는 `RAW:` 키를 쓴다(3.3). 빈 `aptSeq`로 키를 만들면 서로 다른
  단지의 거래가 같은 키로 덮어써지고, `apartment_match_rule.apt_seq`도 NOT NULL이라 수동 규칙으로 연결할 수 없다.
- 계약일이 없거나 날짜로 바꿀 수 없으면 키를 만들 수 없으므로 결손으로 기록한다(3.3).

같은 키가 다시 오면(정정·해제) 새 행을 만들지 않고 같은 행을 갱신한다.

| 변경 | 처리 |
| --- | --- |
| 가격 정정 | `price` 갱신 |
| 해제(`cdealType` 값 생김) | `is_canceled=true`, `canceled_date` 갱신 |
| 매칭 결과 변경 | `apartment_id`, `match_method`, `matcher_version` 갱신 |
| 값이 모두 같음 | 갱신하지 않음(`updated_count`에 세지 않음) |

값이 바뀐 행은 `updated_at`을 갱신한다. 구현은 `INSERT ... ON CONFLICT (dedup_key) DO UPDATE ... WHERE`
(값이 다를 때만)로 한다.

알려진 한계:

- 같은 날 같은 단지·동·층·전용면적의 거래가 2건이면 1행으로 합쳐진다(가격을 키에서 뺀 대가).
- API 응답에서 거래가 사라진 경우(삭제)는 반영하지 않는다. 해제는 `cdealType`으로만 반영한다.

### 3.2 단지 매칭 키(참고)

```text
lawd_code|도로명|건물본번|건물부번
```

- 건물번호는 숫자로 바꿔 선행 0을 없애고, 부번이 없으면 `0`이다(`역삼로|314|0`).
- 후보가 여러 개면 단지명으로 비교한다. 단지명 기반 2·3순위 규칙은 9절(S15P31F104-159)이다.
- 매칭 순서: `apartment_match_rule`(`apt_seq`+`apt_dong` 일치 → `apt_seq`+`''`(단지 전체)) →
  도로명 주소 키 → 법정동+단지명 → 같은 법정동 단지명 부분일치(9절). 사용한 방식은 `match_method`
  (`MANUAL_RULE`, `ROAD_ADDRESS`, `NAME`, `NAME_PARTIAL`)에 남긴다.
- 자동 aptSeq→apartment 매핑 테이블은 두지 않는다. 미매칭은 억지로 매칭하지 않고 결손으로 남긴다.

### 3.3 결손 `gap_key`

| `data_type` | 키를 계산할 수 있을 때 | 계산할 수 없을 때 |
| --- | --- | --- |
| `TRANSACTION` | 3.1의 `dedup_key` | `RAW:` + sha256(정규화 payload JSON) |
| `APARTMENT` | 단지코드(`kaptCode` = `apartment.complex_code`) | `RAW:` + sha256(정규화 payload JSON) |

실거래에서 "계산할 수 없을 때"는 계약일이 없거나 날짜로 바꿀 수 없을 때, `aptSeq`가 비었을 때,
`aptSeq`(20자)·`aptDong`(30자)·`dedup_key`(200자)가 길이를 넘을 때다. 이때 `reason_code`는 `INVALID_FIELD`다.
아파트에서 "계산할 수 없을 때"는 단지목록 항목에 `kaptCode`가 없을 때이며, `reason_code`는 `INVALID_FIELD`다(8.5).
`RAW:` 키는 68자라 `gap_key VARCHAR(200)`을 넘지 않는다.

`RAW:` 키의 정규화 JSON:

1. API 항목 1건을 `필드명 → 문자열 값` 객체로 만든다. 값은 앞뒤 공백을 제거하고, null·빈 값 필드는 뺀다.
2. 필드명을 사전순으로 정렬하고 공백 없이 직렬화한다(`{"aptNm":"…","dealDay":"…"}`).
3. UTF-8 바이트의 SHA-256을 소문자 16진수 64자로 쓴다. 결과 키는 `RAW:` 포함 68자다.

서비스 키 등 요청 파라미터의 비밀값은 payload와 키 계산에 넣지 않는다.

## 4. 결손 원장 `ingest_gap`

`reason_code`는 CHECK 없이 Java enum으로 관리한다. 미매칭 사유는 두 가지뿐이다. K-apt 미등록 단지를
따로 구분하지 않고 `APARTMENT_NOT_FOUND`로 기록한다.

| `data_type` | `reason_code` | 의미 |
| --- | --- | --- |
| `TRANSACTION` | `APARTMENT_NOT_FOUND` | 단지를 찾지 못함(K-apt 미등록 단지 포함, 미매칭은 모두 이 값) |
| `TRANSACTION` | `AMBIGUOUS_MATCH` | 후보가 여러 개이고 단지명으로도 하나를 확정하지 못함 |
| `TRANSACTION` | `INVALID_FIELD` | 필수 필드 누락·형식 오류, `aptSeq` 빈 값, `aptSeq` 20자·`aptDong` 30자 초과, `dedup_key` 200자 초과(3.1) |
| `TRANSACTION` | `PARSE_ERROR` | 응답 항목을 해석하지 못함 |
| `APARTMENT` | `BASIC_INFO_NOT_FOUND` | 기본정보 API에 단지가 없음 |
| `APARTMENT` | `GEOCODING_FAILED` | 좌표를 얻지 못함 |

K-apt에 없는 단지의 거래(`APARTMENT_NOT_FOUND`)는 207 관리자 화면에서 아파트를 수동 등록(`complex_code` 예:
`MANUAL-{aptSeq}`)한 뒤 `apartment_match_rule`로 연결해 해결한다.

상태 전이:

| 상태 | `resolved_at` | `resolved_by` | 전이 |
| --- | --- | --- | --- |
| `PENDING` | NULL | NULL | 최초 기록·재관측 |
| `RESOLVED` | NOT NULL | `BATCH` 또는 `ADMIN:{member_id}` | 재처리 성공(`BATCH`), 관리자 수동 매칭(`ADMIN:n`) |
| `IGNORED` | NOT NULL | `BATCH` 또는 `ADMIN:{member_id}` | 관리자가 처리 대상에서 제외 |

- 같은 `(data_type, gap_key)`의 `PENDING`은 1건만 있다(부분 UNIQUE `uq_ingest_gap_pending`).
  다시 관측되면 `INSERT ... ON CONFLICT (data_type, gap_key) WHERE status = 'PENDING' DO UPDATE`로
  `last_seen_at`, `payload`, `reason_code`, `reason_detail`, `task_type`, `task_id`, `matcher_version`을 갱신한다.
- 해결(`RESOLVED`/`IGNORED`)된 뒤 같은 결손이 다시 나오면 새 `PENDING` 행을 만든다. 이력은 덮지 않는다.
- `task_type`/`task_id`는 마지막으로 기록한 작업을 가리킨다. `GAP_REPROCESS`는 결손 재처리 작업이다.
  다형 참조라 FK가 없다.
- `retry_count`, `last_retried_at`은 결손 재처리를 시도할 때 올린다.

## 5. 작업 원장과 카운터

원장 상태: `PENDING → RUNNING → DONE | FAILED`. 실패한 행을 다시 실행하면 같은 행을 `RUNNING`으로
돌리고 `retry_count`를 올린다. 실패 정보는 `last_error_code`, `last_error_message`(1000자 이내,
서비스 키·URL 원문 제외)에 남긴다.

실거래(`transaction_ingest_task`) 카운터 관계:

```text
fetched_count = matched_count + gap_count
matched_count >= inserted_count + updated_count   (차이 = 값이 같아 갱신하지 않은 건수)
```

- `fetched_count`: API에서 받은 원본 거래 수(모든 페이지 합).
- `matched_count`: 필드 검증과 단지 매칭을 통과해 저장 대상이 된 거래 수.
- `inserted_count`: 새 `dedup_key`로 저장한 수. `updated_count`: 같은 키 행의 값을 바꾼 수.
- `gap_count`: `ingest_gap`에 기록(신규 또는 `last_seen_at` 갱신)한 수.
- `page_count`: 호출한 API 페이지 수.

아파트(`apartment_ingest_task`) 카운터 관계(8.6):

```text
fetched_count = inserted_count + updated_count + 변경없음 + gap_count
fetched_count >= inserted_count + updated_count + gap_count   (차이 = 값이 같아 갱신하지 않은 단지 수)
```

## 6. 업무 원장과 Spring Batch 메타의 역할

| 구분 | 업무 원장(`*_ingest_task`, `ingest_gap`) | Batch 메타(`batch_*`) |
| --- | --- | --- |
| 목적 | 업무 단위(지역·월) 처리 이력, 마지막 성공 수집 시각(BE-005), 결손 검수 | Job/Step 재시작, 실행 파라미터, 실행 컨텍스트 |
| 단위 | `run_key` × `lawd_code`(× `deal_ym`) | JobInstance / JobExecution / StepExecution |
| 보존 | 계속 보존 | 보존 기간 후 정리 가능 |
| 연결 | `job_execution_id BIGINT`(FK 없음) | — |

조회 화면·API는 업무 원장만 읽는다. Batch 메타는 운영 진단용이다.

## 7. 기존 실거래 정리와 전체 재적재

V38은 컬럼을 추가하기만 한다. 기존 행은 `aptDong`이 저장돼 있지 않아 새 `dedup_key`를 다시 계산할 수
없으므로, 배포 후 아래 순서로 정리하고 전체를 다시 적재한다.

> **V38 배포 이후 기존 `dataload-tx` 프로필은 163에서 제거될 때까지 실행하지 않는다(정리·재적재가
> 끝난 뒤에도 금지).** 기존 적재기는 옛 키(`sggCd|umdCd|aptSeq|날짜|면적|층|가격`)를 만들어 새
> `dedup_key`와 겹치지 않으므로, 언제 실행하든 같은 거래가 중복 INSERT된다.
>
> **`TransactionSyncJob`은 아래 4단계 정리 SQL을 실행하기 전에는 실행하지 않는다.** 옛 키 행과 새 키 행이
> 함께 쌓여 같은 거래가 중복된다.

1. **배포**: V38·V39가 적용된 버전을 배포한다. 실거래 적재 실행(스케줄 포함)은 멈춰 두고, 기존
   `dataload-tx` 프로필은 163에서 제거될 때까지 실행하지 않는다.
2. **백업**: `apartment_transaction`을 덤프한다(예: `pg_dump -t apartment_transaction`).
3. **사전 확인**: 실거래 `id`를 참조하는 데이터가 없어야 한다.

   ```sql
   SELECT count(*) FROM apartment_transaction;
   -- 아래 결과의 source_type은 APARTMENT, REPORT만 있어야 한다.
   -- 실거래 id를 source_id로 쓰는 유형이 있으면 중단하고 재적재 절차를 다시 정한다.
   SELECT source_type, count(*) FROM apartment_rag_document GROUP BY source_type;
   -- apartment_transaction을 참조하는 FK가 없어야 한다(0행).
   SELECT conname, conrelid::regclass
   FROM pg_constraint
   WHERE contype = 'f' AND confrelid = 'apartment_transaction'::regclass;
   ```

4. **정리**: 한 트랜잭션으로 실행한다. `RESTART IDENTITY`는 쓰지 않는다(외부 로그·캐시에 남은 옛 `id`와
   새 `id`가 겹치지 않게 한다).

   ```sql
   BEGIN;
   DELETE FROM ingest_gap WHERE data_type = 'TRANSACTION';
   TRUNCATE apartment_transaction;
   COMMIT;
   ```

   정리부터 재적재 완료까지 실거래 조회 API는 빈 목록을 반환하므로 점검 시간에 진행한다.
5. **재적재**: `ApartmentSyncJob`으로 단지를 최신화한 뒤 `TransactionSyncJob`을 전체 기간으로 실행한다.
6. **사후 확인**:

   ```sql
   SELECT count(*) FROM apartment_transaction;
   SELECT count(*) FROM apartment_transaction WHERE match_method IS NULL;  -- 0이어야 한다
   SELECT reason_code, count(*) FROM ingest_gap
   WHERE data_type = 'TRANSACTION' AND status = 'PENDING'
   GROUP BY reason_code;
   ```

   매칭률·결손 건수는 실제 실행 결과로만 보고한다.
7. **후속**: 재적재가 끝나면 `match_method` NOT NULL 전환을 별도 마이그레이션으로 진행한다.

로컬에서 절차를 확인할 때는 원본 로컬 DB가 아니라 복제본이나 덤프에 적용한다.
