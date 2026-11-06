# 아파트·실거래 배치 적재 규칙

S15P31F104-157(BATCH-001)에서 확정한 적재 스키마와 키·카운터·재적재 규칙이다.
스키마 정본은 Flyway `V38__add_batch_ingest_schema.sql`,
`V39__add_spring_batch_metadata.sql`, `V40__add_apartment_match_rule_soft_delete.sql`이고, 수동 단지 보호(223)는
`V69__add_apartment_manual_registration.sql`, 분할 단지 병합(238)은 `V70__add_apartment_merge.sql`, 실거래 원문 보관·결손 제외 규칙(207)은
`V71__add_transaction_source_and_exclusion.sql`, 기존 매칭 검수·재연결(226)은 `V72__add_transaction_link_review_and_relink.sql`,
수동 단지 삭제·이관 이력(223 검토 반영)은 `V73__add_apartment_transfer_history.sql`, 미매칭 묶음 거리 추천 좌표 캐시(17절)는
`V104__create_apt_seq_geocode.sql`이다.
Job·Matcher·Writer 구현은 158~161에서
이 문서를 기준으로 한다. 규칙이 바뀌면 이 문서를 같은 변경에서 갱신한다.

## 1. 스키마 구성

| 대상 | 마이그레이션 | 역할 |
| --- | --- | --- |
| `apartment_transaction` 추가 컬럼 | V38 | `apt_seq`, `apt_dong`, `canceled_date`, `match_method`, `matcher_version`, `updated_at` |
| `apartment_ingest_task` | V38 | 아파트(K-apt) 적재 작업 원장. `(run_key, lawd_code)`당 1행 |
| `transaction_ingest_task` | V38 | 실거래 적재 작업 원장. `(run_key, lawd_code, deal_ym)`당 1행 |
| `ingest_gap` | V38 | 결손 원장. 저장하지 못한 원본과 사유 |
| `apartment_match_rule` | V38 | 관리자 수동 매칭 규칙 `(apt_seq, apt_dong) → apartment_id`. `created_by`(관리자 `member.id`)는 FK 없음(아래) |
| `apartment_match_rule.deleted_at` | V40 | 규칙 소프트 삭제. `(apt_seq, apt_dong)` UNIQUE를 살아 있는 규칙(`deleted_at IS NULL`)끼리만 막는 부분 UNIQUE 인덱스 `uq_apartment_match_rule_active_apt_seq_dong`로 바꿨다(9.7) |
| `batch_*` 테이블 6개, 시퀀스 3개 | V39 | Spring Batch 5.2.6 JobRepository 메타데이터(원본 스크립트 그대로) |
| `apartment.source`·`source_note`·`created_by`·`updated_by` | V69 | 단지 출처 `KAPT`(동기화)·`MANUAL`(관리자 수동 등록, `complex_code = MANUAL-{UUID v4}`)와 등록 기록(8.9) |
| `apartment_kapt_link_decision` | V69 | 동기화가 수동 단지 중복 의심으로 보류한 kaptCode에 대한 관리자 결정(`CONVERTED`·`DISTINCT`, 8.9) |
| `apartment_kapt_alias` | V70 | 병합된 아파트의 K-apt 단지코드 별칭(`PRIMARY`·`ABSORBED`)과 단지코드별 마지막 K-apt 값. 동기화는 별칭 단지코드를 INSERT하지 않는다(8.10) |
| `apartment_merge_history` | V70 | 관리자 병합 이력(대표·흡수 id, 흡수 스냅샷, 테이블별 이전·삭제 수, 8.10). 데모 리셋이 보존한다 |
| `transaction_source_record` | V71 | 실거래 API 원문(매칭 성공·결손·제외 모두)을 내용 해시(`content_hash`)로 보관. 같은 내용이면 마지막 관측만 갱신(15.1) |
| `ingest_exclusion_rule` | V71 | 결손 제외 규칙(거래 1건 `TRANSACTION` 또는 단지·동 `COMPLEX`). 정규 수집·재처리가 매칭 전에 본다(15.3) |
| `transaction_ingest_task.excluded_count`, `ingest_gap.exclusion_rule_id` | V71 | 제외 규칙으로 센 거래 수(`fetched = matched + gap + excluded`, 5절), 제외 규칙으로 IGNORED가 된 결손의 규칙 id |
| `transaction_link_review` | V72 | 저장 거래 연결 `(apt_seq, apt_dong, apartment_id)` 검수 상태와 확인 당시 근거(16.2) |
| `transaction_relink_history`, `transaction_relink_item` | V72 | 재연결 작업 이력(범위·목표·상태·건수·진행 위치)과 거래별 변경 전·후(16.3) |
| `apartment_transfer_history` | V73 | 수동 단지 삭제·이관 이력(2026-10-26 결정 D1, 8.9). 지운 수동 단지·대상 id(FK 없음), 규칙·재연결 단계, 테이블별 이전 수 |
| `apt_seq_geocode` | V104 | aptSeq 묶음 대표 주소의 카카오 좌표 캐시(미매칭 거리 추천, 17.4). 후보·근거는 저장하지 않는다. FK 없음, 데모 리셋이 보존한다 |

`apartment_match_rule.created_by`에는 member FK를 두지 않는다. 데모 리셋(`TRUNCATE member CASCADE`)에 규칙이
함께 지워지지 않도록 하기 위해서이며, `ingest_gap.resolved_by`와 같은 방식이다. 데모 리셋은 V38의 원장·결손·규칙
테이블 4개를 보존한다(`batch_*` 메타는 비워져도 시퀀스가 초기화되지 않아 보존하지 않는다). V69·V70·V71 테이블
(`apartment_kapt_link_decision`, `apartment_kapt_alias`, `apartment_merge_history`, `transaction_source_record`,
`ingest_exclusion_rule`)와 V72 테이블(`transaction_link_review`, `transaction_relink_history`, `transaction_relink_item`), V73
`apartment_transfer_history`도 보존한다.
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

`cdealDay`의 원문 형식은 `yy.MM.dd`(예: `26.09.20` → `2026-09-20`)로 가정해 파서에 반영했다(160).
실제 응답으로는 아직 확인하지 못했다(10.7). 해제일을 파싱하지 못해도 `is_canceled`는 `cdealType` 기준으로
정하고 `canceled_date`만 NULL로 둔다(결손 아님).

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

- 같은 날 같은 단지·동·층·전용면적의 거래가 2건이면 1행으로 합쳐진다(가격을 키에서 뺀 대가). 남는 1건의 규칙은 10.5.
- API 응답에서 거래가 사라진 경우(삭제)는 반영하지 않는다. 해제는 `cdealType`으로만 반영한다.

### 3.2 단지 매칭 키(참고)

```text
lawd_code|도로명|건물본번|건물부번
```

- 건물번호는 숫자로 바꿔 선행 0을 없애고, 부번이 없으면 `0`이다(`역삼로|314|0`).
- 전체 주소(`RoadAddressKey.fromFullAddress`)는 앞의 시도·시군구를 떼고 만든다. 시도는 정식 이름(`서울특별시`, `경기도`,
  `강원특별자치도`, `전북특별자치도`, `제주특별자치도` 등)과 카카오 주소 검색 약칭(`서울`, `부산`, `대구`, `인천`, `광주`, `대전`, `울산`,
  `세종`, `경기`, `강원`, `충북`, `충남`, `전북`, `전남`, `경북`, `경남`, `제주`)을 모두 뗀다. 약칭을 떼지 못하면 카카오 주소로 등록한
  수동 단지(223)가 중복 확인·동기화 보류(8.9)·실거래 매칭(9절)에서 모두 빠진다(2026-10-26 검토 B High). K-apt 주소는 정식 이름이라
  키가 바뀌지 않는다. `matcher_version`은 올리지 않았다(정식 주소 키 불변, 약칭 주소 키 버그 수정).
- 후보가 여러 개면 단지명으로 비교한다. 단지명 기반 2·3순위 규칙은 9절(S15P31F104-159)이다.
- 매칭 순서: `apartment_match_rule`(`apt_seq`+`apt_dong` 일치 → `apt_seq`+`''`(단지 전체)) →
  도로명 주소 키 → 법정동+단지명 → 같은 법정동 단지명 부분일치(9절). 사용한 방식은 `match_method`
  (`MANUAL_RULE`, `ROAD_ADDRESS`, `NAME`)에 남긴다. 부분일치는 match-v2(226)부터 저장하지 않고 `REVIEW_REQUIRED` 결손으로
  둔다(`NAME_PARTIAL`은 match-v1 저장분 호환·이력용, 16.1).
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

`reason_code`는 CHECK 없이 Java enum으로 관리한다. 미매칭 사유는 세 가지다(`APARTMENT_NOT_FOUND`, `AMBIGUOUS_MATCH`,
226의 `REVIEW_REQUIRED`). K-apt 미등록 단지를 따로 구분하지 않고 `APARTMENT_NOT_FOUND`로 기록한다.

| `data_type` | `reason_code` | 의미 |
| --- | --- | --- |
| `TRANSACTION` | `APARTMENT_NOT_FOUND` | 단지를 찾지 못함(K-apt 미등록 단지 포함, 미매칭은 모두 이 값) |
| `TRANSACTION` | `AMBIGUOUS_MATCH` | 후보가 여러 개이고 단지명으로도 하나를 확정하지 못함 |
| `TRANSACTION` | `REVIEW_REQUIRED` | 같은 법정동 단지명 부분일치 후보만 찾음(후보 1개여도). 관리자 확인 전에는 저장하지 않는다(match-v2, 16.1, `reason_detail`에 후보 id) |
| `TRANSACTION` | `INVALID_FIELD` | 필수 필드 누락·형식 오류, `aptSeq` 빈 값, `aptSeq` 20자·`aptDong` 30자 초과, `dedup_key` 200자 초과(3.1) |
| `TRANSACTION` | `PARSE_ERROR` | 응답 항목을 해석하지 못함 |
| `APARTMENT` | `BASIC_INFO_NOT_FOUND` | 기본정보 API에 단지가 없음 |
| `APARTMENT` | `GEOCODING_FAILED` | 좌표를 얻지 못함 |
| `APARTMENT` | `MANUAL_DUPLICATE_SUSPECTED` | 처음 보는 kaptCode가 같은 시군구 수동 단지와 같아 보여 저장을 보류함(8.9, `reason_detail`에 후보 id) |

K-apt에 없는 단지의 거래(`APARTMENT_NOT_FOUND`)는 관리자 API(S15P31F104-223)로 아파트를 수동 등록(`complex_code` =
`MANUAL-{UUID v4}`, 2026-10-21 Jira 결정. aptSeq와 독립이라 한 aptSeq가 여러 단지로 나뉘어도 겹치지 않는다)한 뒤
207의 `apartment_match_rule`로 연결해 해결한다(관리자 API, 15.4).

상태 전이:

| 상태 | `resolved_at` | `resolved_by` | 전이 |
| --- | --- | --- | --- |
| `PENDING` | NULL | NULL | 최초 기록·재관측 |
| `RESOLVED` | NOT NULL | `BATCH` 또는 `ADMIN:{member_id}` | 재처리 성공(`BATCH`), 관리자 수동 매칭·관리자 재처리(`ADMIN:n`) |
| `IGNORED` | NOT NULL | `BATCH` 또는 `ADMIN:{member_id}` | 제외 규칙(15.3) 생성 시 범위 안 PENDING(`exclusion_rule_id` 기록), 재처리가 제외 규칙 범위 결손을 만났을 때. 규칙 해제 시 PENDING으로 되돌린다 |

- 같은 `(data_type, gap_key)`의 `PENDING`은 1건만 있다(부분 UNIQUE `uq_ingest_gap_pending`).
  다시 관측되면 `INSERT ... ON CONFLICT (data_type, gap_key) WHERE status = 'PENDING' DO UPDATE`로
  `last_seen_at`, `payload`, `reason_code`, `reason_detail`, `task_type`, `task_id`, `matcher_version`을 갱신한다.
- 해결(`RESOLVED`/`IGNORED`)된 뒤 같은 결손이 다시 나오면 새 `PENDING` 행을 만든다. 이력은 덮지 않는다.
  `IGNORED` 상태만으로 영구 제외를 표현하지 않는다. 살아 있는 제외 규칙(`ingest_exclusion_rule`)이 있어야 다음 수집·재처리에서
  같은 결손이 다시 생기지 않는다(207, 15.3).
- `task_type`/`task_id`는 마지막으로 기록한 수집 작업을 가리킨다. 다형 참조라 FK가 없다.
  `GAP_REPROCESS`는 현재 미사용이다(재처리 실행 원장이 생기면 사용). 161 재처리는 `task_type`·`task_id`를 바꾸지
  않는다(11.3).
- `retry_count`, `last_retried_at`은 결손 재처리를 시도할 때 올린다(11절).

## 5. 작업 원장과 카운터

원장 상태: `PENDING → RUNNING → DONE | FAILED`. 실패한 행을 다시 실행하면 같은 행을 `RUNNING`으로
돌리고 `retry_count`를 올린다. 실패 정보는 `last_error_code`, `last_error_message`(1000자 이내,
서비스 키·URL 원문 제외)에 남긴다.

실거래(`transaction_ingest_task`) 카운터 관계:

```text
fetched_count = matched_count + gap_count + excluded_count   (207, V71 전 행은 excluded 0)
matched_count >= inserted_count + updated_count   (차이 = 값이 같아 갱신하지 않은 건수)
```

- `fetched_count`: API에서 받은 원본 거래 수(모든 페이지 합).
- `excluded_count`: 살아 있는 제외 규칙에 걸려 저장·결손 없이 센 거래 수(15.3).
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

> **옛 `dataload-tx` 프로필 적재기는 163에서 제거했다.** 163 이전 버전을 V38 이후 DB에 띄워 그 프로필로 실행하면
> 안 된다(정리·재적재가 끝난 뒤에도 금지). 옛 적재기는 옛 키(`sggCd|umdCd|aptSeq|날짜|면적|층|가격`)를 만들어 새
> `dedup_key`와 겹치지 않으므로, 언제 실행하든 같은 거래가 중복 INSERT된다.
>
> **`TransactionSyncJob`은 아래 4단계 정리 SQL을 실행하기 전에는 실행하지 않는다.** 옛 키 행과 새 키 행이
> 함께 쌓여 같은 거래가 중복된다. Job에는 이를 막는 차단 장치가 없다(2026-10-20 사용자 결정). 운영·로컬 모두
> 사람이 순서를 지킨다(10절).

1. **배포**: V38~V40·V69~V73와 match-v2 매처(226, 부분일치 보류 16.1)가 함께 들어간 버전을 배포한다(2026-10-26: 157~164·223·238·207·226을
   한 번에 배포하고 그 뒤 재적재한다. match-v1로 재적재한 뒤 226을 배포하면 16.6 전환이 필요해진다). 실거래 적재 실행(스케줄 포함)은 멈춰 두고, 기존
   정기 실행(`BATCH_SCHEDULE_ENABLED`)은 끈 채로 둔다(13.7). 옛 `dataload-tx` 프로필 적재기는 163에서 제거됐다.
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
   실행 전에 같은 `psql` 세션에서 `SELECT current_database(), inet_server_port();`로 대상 DB를 확인한다. `psql`에는
   `-h`·`-p`·`-d`를 항상 명시한다(기본 접속 대상에 실행하지 않는다).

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

로컬에서 절차를 확인할 때는 원본 로컬 DB가 아니라 복제본이나 덤프에 적용한다. 복제본 만들기·대상 확인·원본 정지·정리 절차는
[`docs/review/BATCH_INGEST_VERIFICATION.md`](review/BATCH_INGEST_VERIFICATION.md) 5.2를 따른다(로컬 DB에 다른 브랜치의
V38~V40이 있으면 정렬 방법은 사용자 승인 후 정한다).

## 8. ApartmentSyncJob (S15P31F104-158)

K-apt 단지 기준정보를 `apartment`에 반복 적재하는 Job이다. 옛 `dataload` 프로필 `ApartmentDataLoadService`는
163에서 제거됐다.

### 8.1 구성

| 요소 | 내용 |
| --- | --- |
| Job | `apartmentSyncJob`. identifying 파라미터 `runKey`(`yyyyMMdd_NNN`, 형식이 다르면 실행 전에 거부). runKey 생성·실행 경로는 163 |
| Manager Step | `apartmentSyncManagerStep`. `batch.ingest.lawd-codes`마다 Partition 1개를 만들고 원장 행을 `PENDING`으로 미리 만든다(`ON CONFLICT DO NOTHING`) |
| Worker Step | `apartmentSyncWorkerStep:lawd-{lawd_code}`. Partition은 `SyncTaskExecutor`로 **순차 실행**한다(공공데이터 호출 한도·간격 준수). 실행 순서는 보장하지 않는다 |
| Reader | 단지목록 API를 `open`에서 한 번 조회한다. 같은 `kaptCode`는 첫 항목만 남긴다(경고 로그 1회). `kaptCode`가 없는 항목도 내보내 Processor가 결손으로 남긴다. 상태를 저장하지 않아 실패한 Partition은 처음부터 다시 처리한다 |
| Processor | 기본정보 → 상세정보 → (필요 시) 좌표. 결과는 저장 대상(`Upsert`), 흡수 단지코드 별칭 갱신(`AliasUpdate`, 8.10) 또는 결손(`Gap`)이며 항목을 거르지 않는다 |
| Writer | Chunk 1개 = 트랜잭션 1개. `apartment` UPSERT, 병합 별칭 갱신·대표 합계 재계산(8.10), 결손 해결·기록, 원장 카운터 누적을 같은 트랜잭션에서 한다 |
| 원장 리스너 | Worker Step 시작 시 `RUNNING`(카운터 0, `job_execution_id`, `started_at`), 종료 시 `DONE`/`FAILED` |

외부 API(2026-10-22 교체, 158 후속): 단지목록 `AptListService4/getSigunguAptList4`, 기본정보
`AptBasisInfoServiceV5/getAphusBassInfoV5`, 상세정보 `AptBasisInfoServiceV5/getAphusDtlInfoV5`(모두 JSON). 옛
`AptListService3/getSigunguAptList3`·`AptBasisInfoServiceV4/getAphusBassInfoV4`·`getAphusDtlInfoV4`는 공공데이터포털에서
폐기돼 HTTP 400("해당 오픈API 서비스가 없거나 폐기됨")을 준다. 주소는 8.2 설정으로 바꿀 수 있다.

| API | 읽는 필드 | 응답 구조 |
| --- | --- | --- |
| 단지목록 V4 | `kaptCode`, `kaptName`, `bjdCode`, `as2`(구), `as3`(동). `as1`·`as4`는 쓰지 않는다 | `response.body.items`가 항목 배열, `totalCount`는 `response.body` 바로 아래. 옛 `items.item` 형식도 읽는다 |
| 기본정보 V5 | `doroJuso`, `kaptAddr`, `kaptdaCnt`(세대수, 숫자 `1297.0`), `kaptUsedate`(`yyyyMMdd`) | `response.body.item` 단건 객체 |
| 상세정보 V5 | `kaptdPcnt`(지상 주차), `kaptdPcntu`(지하 주차), 숫자 | 위와 같다 |

- 값이 없는 필드는 JSON `null` 또는 공백 문자열(`" "`)로 오며 둘 다 null로 읽는다. 숫자 필드는 문자열로 읽어
  `ApartmentFieldMapper`가 정수로 바꾼다(`1297.0` → 1297, 소수부가 있으면 null).
- V5는 없는 `kaptCode`에도 `resultCode=00`과 **모든 필드가 null인 item**을 준다. item의 `kaptCode`가 비어 있으면
  "단지 없음"으로 보고 `BASIC_INFO_NOT_FOUND` 결손으로 남긴다(8.5). 단, "단지 없음"은 **정상 헤더**
  (`response.header.resultCode`가 `00`이거나 NODATA `03`)일 때만이다. 결과코드가 없거나 그 밖의 값이면 오류 응답으로 본다.
- **게이트웨이 오류 봉투(2026-10-23 리허설):** 공공데이터포털은 HTTP 200으로
  `{"OpenAPI_ServiceResponse":{"cmmMsgHeader":{"errMsg":"HTTP_ERROR","returnAuthMsg":"HTTP 에러","returnReasonCode":"04"}}}`
  같은 봉투를 간헐적으로 준다(같은 `kaptCode`가 몇 초 간격으로 정상과 04를 오감). 단지목록·기본·상세 모두 이 봉투
  (`OpenAPI_ServiceResponse`·`cmmMsgHeader`·`returnReasonCode`·`returnAuthMsg` 중 하나라도 있으면)를 단지 없음이 아니라
  오류 응답(`resultCode=returnReasonCode`)으로 던진다. 재시도는 아래 결과코드 분류와 같다(01·02·04·05 재시도, 22·30 등
  즉시 실패). 재시도 후에도 봉투면 Partition `FAILED`이며 `BASIC_INFO_NOT_FOUND` 결손을 만들지 않는다.

수동 확인(로컬): 7절 정리 SQL을 마친 **로컬 DB 복제본**에서 `batch.ingest.lawd-codes=11680`으로 두고 앱을 띄운 뒤
내부 API 파이프라인(`POST /internal/v1/batch/pipelines`, 13.3·13.5)으로 실행한다. 아파트 Job만 실행하는 경로는 없고
파이프라인이 실거래 Job까지 이어서 실행하므로 7절 정리 전 DB에서는 실행하지 않는다. 실패한 Partition은 같은 runKey
`restart`(12.2)로 다시 실행한다. `JobLauncher`로 직접 실행하지 않는다(12.5 동시 실행 차단을 거치지 않는다). 운영 DB에서는
실행하지 않는다.

### 8.2 설정

| 키 | 기본값 | 설명 |
| --- | --- | --- |
| `batch.ingest.lawd-codes` | 서울 25개 구 | 5자리 숫자가 아니면 Partition을 만들기 전에 실패한다 |
| `batch.ingest.apartment.chunk-size` | `1000` | 서울은 구당 최대 약 231건이라 Partition 1개 = Chunk 1개다. Chunk 동안 외부 호출이 이어지므로 커넥션 1개를 오래 점유한다(강남구 231단지 × 기본·상세 2회 × K-apt 간격 2초 ≈ 15분). 배치는 API 서버(`app`) 안에서 돌지만(13.1) 1000을 유지한다(2026-10-22 사용자 결정, 커넥션 점유는 감수) |
| `batch.ingest.apartment.retry-limit` | `3` | 외부 API 호출 1건당 **최대 시도 횟수(첫 호출 포함)**. 일시 장애에만 적용한다(8.5) |
| `batch.ingest.apartment.retry-backoff-ms` | `1000` | 재시도 전 대기. 시도마다 2배로 늘린다(1s → 2s). `0`이면 대기하지 않는다 |
| `dataload.connect-timeout` | `5s` | 공공데이터·카카오 공용 HTTP 빈(`publicDataRestTemplate`) |
| `dataload.read-timeout` | `15s` | 위와 같음 |
| `dataload.request-delay-ms` | `120` | 실거래(RTMS)·카카오 호출마다 두는 간격. 재시도 대기와 별개로 항상 둔다. `0` 이하면 간격 없음 |
| `dataload.kapt-request-delay-ms` (`DATALOAD_KAPT_REQUEST_DELAY_MS`) | `2000` | K-apt 단지목록·기본정보·상세정보 호출마다 두는 간격(아래 참고). 재시도 대기와 별개. `0` 이하면 간격 없음. 숫자로만 지정한다(URL과 달리 빈 값 대체 없음) |
| `dataload.kapt-list-url` (`DATALOAD_KAPT_LIST_URL`) | `https://apis.data.go.kr/1613000/AptListService4/getSigunguAptList4` | K-apt 단지목록 API 전체 URL(operation 포함) |
| `dataload.kapt-basic-info-url` (`DATALOAD_KAPT_BASIC_INFO_URL`) | `https://apis.data.go.kr/1613000/AptBasisInfoServiceV5/getAphusBassInfoV5` | K-apt 기본정보 API 전체 URL |
| `dataload.kapt-detail-info-url` (`DATALOAD_KAPT_DETAIL_INFO_URL`) | `https://apis.data.go.kr/1613000/AptBasisInfoServiceV5/getAphusDtlInfoV5` | K-apt 상세정보 API 전체 URL |

- 공공데이터 API 주소(위 3개와 10.2 `dataload.apt-trade-url`)는 `application.yaml`에서 환경변수 기본값 형태로 노출한다.
  포털이 다시 버전을 올려 옛 operation을 폐기하면(HTTP 400, `returnAuthMsg` "서비스가 없거나 폐기됨"), **응답 필드가 같을 때는
  환경변수만 바꿔 재기동**하면 된다. 빈 값이면 기본값을 쓴다. 새 버전의 필드 이름·구조가 바뀌었으면 코드(`AptListClient`,
  `AptBasisInfoClient`)와 테스트 픽스처(`src/test/resources/batch/fixtures/kapt-*.json`)를 함께 고친다.
- 운영 compose(`infra/docker-compose.prod.yml`)는 `app`에 환경변수를 하나씩 전달하므로, 운영에서 주소를 바꾸려면 그 변수를
  `app` 환경에 추가해야 한다(현재는 전달하지 않아 기본값을 쓴다).
- K-apt 호출 간격(S15P31F104-158 후속, 2026-10-27): K-apt 단지목록 V4·기본정보 V5는 연속 호출이 빠르면 HTTP 200 +
  게이트웨이 봉투 `returnReasonCode=04`를 준다. 로컬 강남구 실측에서 간격 0.15초는 231건 전부 `04`, 약 1초는 약 70% 성공,
  3초는 10/10 성공이었고, 짧게 몰아 부르면 몇 분간 단지목록까지 `04`가 이어졌다. 같은 시각 실거래 API는 정상이었다.
  그래서 K-apt 간격을 실거래와 분리해 기본 2초로 둔다. 서울 전체 아파트 동기화는 기본·상세 합계 약 6,800회(13.4 호출량) × 2초
  ≈ 3~4시간(응답 시간·재시도 별도)이 걸린다. `04`가 다시 늘면 간격을 3초로 올린다(약 5.7시간).

서비스 키는 `PUBLIC_DATA_SERVICE_KEY`, `KAKAO_REST_API_KEY` 환경변수로만 주입한다(`public-data.service-key`,
`kakao.rest-api-key`).

### 8.3 좌표 재조회 조건

카카오 주소 검색은 아래 경우에만 호출한다. 그 외에는 기존 좌표를 그대로 넘긴다(8.4).

| 경우 | 좌표 조회 | 찾지 못하면 |
| --- | --- | --- |
| 신규 단지(`complex_code`가 DB에 없음) | 도로명(`doroJuso`) → 지번(`kaptAddr`, 도로명과 다를 때만) | 저장하지 않고 `GEOCODING_FAILED` 결손 |
| 기존 단지의 정규화 주소가 바뀜 | 위와 같음 | 기존 좌표 유지, 다른 필드는 갱신(결손 아님) |
| 기존 단지, 주소 동일 | 호출하지 않음 | — |

- 저장 주소는 `doroJuso`, 없으면 `kaptAddr`이다. 비교 대상은 기존 `apartment.address`다.
- 정규화(`ApartmentAddressNormalizer`): 괄호 참고항목(`(역삼동, 래미안)`)을 지우고 연속 공백을 하나로 줄인 뒤
  앞뒤 공백을 없앤다. 새 주소가 없으면 기존 주소를 유지하므로 "바뀌지 않음"으로 본다.

### 8.4 UPSERT와 null 유지 규칙

- 키는 `complex_code`다. `apartment.id`를 바꾸지 않고, 목록에서 사라진 단지를 삭제하지 않는다.
- 컬럼: `complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
  longitude, latitude, household_count, completion_year_month, parking_space_count, updated_at`.
- `name`을 제외한 모든 컬럼은 새 값이 null이면 기존 값을 유지한다(`COALESCE(EXCLUDED.x, apartment.x)`).
  좌표도 null로 덮어쓰지 않는다.
- 단, PostgreSQL은 `ON CONFLICT` 판정 전에 제안 행의 NOT NULL을 검사한다. 그래서 NOT NULL 컬럼인 좌표와
  `name`은 Processor가 항상 채운다. 다시 찾지 않았거나 찾지 못한 기존 단지는 기존 좌표를, `kaptName`이 빈
  기존 단지는 기존 이름을 넘긴다. `kaptName`이 빈 신규 단지는 저장하지 않고 결손으로 남긴다(8.5).
- 값 정규화는 기존 `ApartmentFieldMapper`를 따른다. 세대수 `kaptdaCnt=0`은 값 없음(null)이라 기존 세대수가 남는다.
  상세정보(주차) 응답이 없으면 주차 대수는 null이라 기존 값이 남는다.
- 값이 실제로 바뀐 경우에만 UPDATE한다(`WHERE (...) IS DISTINCT FROM (...)`). 이때만 `updated_at`이 바뀐다.
- `WHERE`에 `a.source = 'KAPT'`를 둬 수동 단지(`source = 'MANUAL'`)는 UPDATE하지 않는다(8.9). 수동 단지 키는 `MANUAL-…`라 K-apt
  목록과 겹치지 않지만 명시적으로 보장한다.
- `RETURNING (xmax = 0)`이 참이면 INSERT, 거짓이면 UPDATE다. 반환되지 않은 행은 변경없음이다.

### 8.5 오류 분류

| 상황 | 처리 | 원장 `last_error_code` | 결손 `reason_code` |
| --- | --- | --- | --- |
| 단지목록 0건(정상 응답, `resultCode=03` 포함) | Partition `DONE`, 카운터 0 | — | — |
| 단지목록 호출 실패·오류 응답(게이트웨이 오류 봉투, 결과코드 없음 포함) | Partition `FAILED`. 다른 Partition은 계속, Job은 `FAILED` | `LIST_FETCH_FAILED` | — |
| 기본·상세·좌표 호출 실패(재시도 후). 기본·상세의 HTTP 200 게이트웨이 오류 봉투(`OpenAPI_ServiceResponse`)와 00·03이 아닌 결과코드 포함 | Partition `FAILED`. 커밋된 Chunk는 유지 | `EXTERNAL_API_FAILED` | — |
| DB 오류 | Partition `FAILED`. 해당 Chunk 롤백 | `DB_ERROR` | — |
| 그 밖의 예외 | Partition `FAILED` | `UNKNOWN` | — |
| 기본정보 응답이 빈 본문 | 장애로 본다. Partition `FAILED`(재시도 안 함) | `EXTERNAL_API_FAILED` | — |
| 목록 항목에 `kaptCode` 없음 | 결손 기록 후 계속(`gap_key`는 `RAW:` 키, 3.3) | — | `INVALID_FIELD` |
| 신규 단지의 `kaptName` 없음 | 결손 기록 후 계속(외부 호출 없음) | — | `INVALID_FIELD` |
| 기존 단지의 `kaptName` 없음 | 기존 이름 유지, 나머지 갱신 | — | — |
| 기본정보 응답에 단지 없음(정상 헤더에서만: item 없음, `resultCode=03`, item의 `kaptCode`가 빈 응답 — V5는 없는 단지에 모든 필드 null인 item을 준다) | 결손 기록 후 계속 | — | `BASIC_INFO_NOT_FOUND` |
| 신규 단지 좌표를 도로명·지번 모두로 못 찾음 | 결손 기록 후 계속 | — | `GEOCODING_FAILED` |
| 신규 단지가 같은 시군구 수동 단지와 같아 보임(별개 확정 없음) | 저장하지 않고 결손 기록 후 계속(좌표 조회 전에 판정) | — | `MANUAL_DUPLICATE_SUSPECTED` |
| 상세정보 없음 | 실패 아님(주차 null → 기존 값 유지) | — | — |

외부 API 예외(`ExternalApiException`) 분류:

| 원인 | 재시도 |
| --- | --- |
| 타임아웃·연결 실패(`ResourceAccessException`) | 예 |
| HTTP 5xx, 429 | 예 |
| 공공데이터 `resultCode` 01·02·04·05(일시 장애). 게이트웨이 오류 봉투의 `returnReasonCode`도 같은 값으로 분류 | 예 |
| HTTP 4xx(429 제외), 그 밖의 `resultCode`·`returnReasonCode`(키 오류 30, 한도 초과 22 등), 결과코드 없음, 응답 해석 실패 | 아니오(바로 실패) |

- 재시도는 Chunk 단위가 아니라 외부 호출 1건 단위로 한다(Chunk 재시도는 Chunk 전체의 외부 호출을 다시 한다).
- 일시 장애를 결손으로 바꾸지 않는다. 결손은 "정상 응답인데 데이터가 없음"에만 쓴다.
- 실패한 Partition의 재실행(같은 runKey 재시작)은 162에서 다룬다.

### 8.6 결손과 원장 카운터

- 결손: `data_type='APARTMENT'`, `gap_key=kaptCode`(없으면 `RAW:` 키), `task_type='APARTMENT_INGEST'`, `task_id`=이번 원장 id.
  payload는 `{kaptCode, kaptName, bjdCode, as2, as3, doroJuso, kaptAddr}` 중 값이 있는 필드다(키 정렬, 서비스 키 없음).
  같은 PENDING이 있으면 4절 규칙대로 `last_seen_at` 등만 갱신한다.
- 저장(INSERT·UPDATE·변경없음 모두)에 성공한 단지의 PENDING 결손은 같은 Chunk 트랜잭션에서
  `RESOLVED`, `resolved_by='BATCH'`, `resolved_at=now()`로 닫는다.
- 카운터는 **마지막 실행 기준**이다. Worker Step 시작 시 0으로 되돌리고 Chunk 커밋과 같은 트랜잭션에서 더한다.
  - `fetched_count`: Reader가 내보낸 항목 수(중복 `kaptCode` 제외, `kaptCode` 없는 항목 포함)
  - `inserted_count` / `updated_count`: 8.4의 INSERT / 실제 값이 바뀐 UPDATE. 병합 별칭 단지코드는 별칭 값(대표 단지코드는
    아파트 값 포함)이 바뀌었으면 `updated` 1건이다(8.10). 대표 세대수·주차 합계 재계산은 세지 않는다
  - `gap_count`: 결손으로 기록(신규 또는 `last_seen_at` 갱신)한 단지 수
  - 실패한 Partition은 커밋된 Chunk까지의 값이 남는다.
- 같은 원장 행이 `PENDING`이 아닌 상태에서 다시 시작되면 `retry_count`를 1 올린다.

### 8.7 서비스 키 노출 방지

- `RestClientException.getMessage()`에는 요청 URL(공공데이터 `serviceKey` 포함)이 들어갈 수 있다. 클라이언트는
  이를 `ExternalApiException`으로 바꾸면서 **원본 예외를 cause로 붙이지 않고** API 이름, HTTP 상태, 예외 클래스 이름만
  메시지에 남긴다. Spring Batch가 실패 예외 스택을 로그와 `batch_step_execution.exit_message`에 남기기 때문이다.
- 원장 `last_error_message`(1,000자 절단)에는 위 안전한 메시지만 쓴다. DB 오류·그 밖의 예외는 예외 클래스 이름만 쓴다.
- 재시도 로그도 같은 안전한 메시지만 남긴다.

### 8.8 알려진 한계

- 기본정보 응답의 `resultCode`가 아예 없는 다른 형식 오류 응답은 정상 응답으로 해석된다(item이 없으면 결손).
- Chunk 크기(1000)가 구별 단지 수보다 커서, 처리 중 외부 API가 재시도 끝에 실패하면 그 구의 결과가 모두 롤백된다.
- 목록에서 장기간 사라진 단지의 표시 정책, 좌표 전체 재검증 주기는 정하지 않았다.

### 8.9 수동 단지 보호·중복 보류·전환 (S15P31F104-223)

관리자가 K-apt에 없는 단지를 `apartment`에 직접 등록한다(`source = 'MANUAL'`, `complex_code = MANUAL-{UUID v4}`, 등록 근거
`source_note`, 등록자 `created_by`). API는 `docs/API.md` "관리자 아파트 기준정보 API", 스키마는 V69(`docs/ERD.md`). 동기화는
다음 규칙으로 수동 단지를 보호한다.

**수동 단지 보호**

- `ApartmentSnapshotRepository.findByComplexCode`는 `source = 'KAPT'` 행만 읽고, Writer UPSERT의 `WHERE`에 `a.source = 'KAPT'`가 있다.
  수동 단지 행은 어떤 값도 바뀌지 않는다(목록에서 사라진 단지를 지우지 않는 것도 그대로다).
- 수동 단지도 일반 `apartment` 행이라 단지 매칭(9절) 스냅샷·검색·지도·찜·스터디에 그대로 쓰인다.

**신규 kaptCode 보류**(Processor, 기본정보 조회 뒤·좌표 조회 전)

- 처음 보는 kaptCode(K-apt 행 없음)이면 같은 시군구(`bjdCode` 앞 5자리)의 수동 단지를 읽어, 다음 중 하나라도 같은 단지를 후보로 본다.
  - 도로명 키(3.2, `RoadAddressKey`): K-apt 주소(`doroJuso`, 없으면 `kaptAddr`) vs 수동 단지 `address`
  - 법정동+정규화 단지명(9.3, `ApartmentNameKey`): `bjdCode`+`kaptName`(`as3`로 동 접두 정리) vs 수동 단지 `legal_dong_code`+`name`
  - 부분일치는 쓰지 않는다(자동 보류라 확실한 키만 쓴다).
- 후보가 있고 그 kaptCode에 `DISTINCT` 결정이 없으면 저장하지 않고 아파트 결손 `MANUAL_DUPLICATE_SUSPECTED`로 남긴다.
  `gap_key` = kaptCode, payload는 다른 아파트 결손과 같다(8.6), `reason_detail` = `"{기본 설명} candidateApartmentIds=12,15"`
  (후보 id 오름차순, 최대 50개). 원장 카운터는 `gap`이다. 카카오는 호출하지 않는다. Partition은 계속한다.
- 같은 kaptCode가 다음 실행에도 보류되면 4절 규칙대로 `last_seen_at`만 갱신된다.
- 보류는 관리자 결정으로만 풀린다. 주소가 같다는 이유만으로 자동 병합·전환하지 않는다.

**관리자 결정**(`apartment_kapt_link_decision`, kaptCode당 1행)

| 결정 | API | 처리(한 트랜잭션) | 다음 동기화 |
| --- | --- | --- | --- |
| 전환 `CONVERTED` | `POST /api/v1/admin/apartment/apartments/{manualId}/convert {kaptCode}` | 수동 단지의 `complex_code = kaptCode`, `source = 'KAPT'`(`id` 불변), 결정 기록, 보류 결손 `RESOLVED`(`ADMIN:{관리자 계정 id}`) | 그 행을 기존 K-apt 단지로 보고 8.4 규칙(null 유지)대로 갱신한다. 찜·스터디·실거래 참조는 그대로다 |
| 별개 확정 `DISTINCT` | `POST /api/v1/admin/apartment/apartments/kapt-duplicates/{kaptCode}/distinct` | 결정 기록(`apartment_id` NULL), 보류 결손 `RESOLVED` | 그 kaptCode를 새 행으로 INSERT한다(좌표 조회 포함). 수동 단지는 그대로다 |

- 두 결정 모두 그 kaptCode의 행이 이미 있거나 병합 별칭(8.10)에 있으면 409이고, 이 검사를 결손 검사보다 먼저 한다(동기화가 이미
  저장했으면 결손은 `BATCH`로 닫혀 없으므로 404가 아니라 충돌로 알린다, 2026-10-26 검토). 그다음 그 kaptCode의 PENDING
  `MANUAL_DUPLICATE_SUSPECTED` 결손이 있어야 한다(없으면 404). 이 보류 규칙 때문에 수동 단지와 같은 K-apt 행이 새로 생기는 경우는 없다.
- 등록·전환·별개 확정(과 아래 삭제·이관)은 `IngestJobRunner.runExclusive`(12.5) 잠금 안에서 트랜잭션을 실행·커밋한다(2026-10-26 검토).
  적재 Job·파이프라인·다른 관리자 변경이 실행 중이면 409 `ADMIN_APARTMENT_INGEST_RUNNING`이다. 그래서 결정·등록이 실행 중인 동기화와
  겹치지 않는다(아래 "결정과 동기화가 겹치면"은 잠금 이전 경로나 다중 인스턴스에서만 생긴다).
- 결정과 동기화가 겹치면: 보류 판정(Processor)과 결손 기록(Writer) 사이에 관리자가 결정하면 같은 kaptCode의 PENDING 결손이
  다시 생길 수 있다. 전환이었다면 다음 동기화가 그 행을 저장하며 결손을 `BATCH`로 닫고, 별개 확정이었다면 `DISTINCT` 결정으로
  다음 동기화가 저장하며 닫는다.

**수동 등록 쪽 규칙**(관리자 API, 요약)

- 등록 전 중복 확인은 같은 시군구에서 도로명 키·단지명 키·단지명 부분일치로 기존 단지(K-apt·수동) 후보를 찾고, K-apt 적재 실패
  결손(`BASIC_INFO_NOT_FOUND`·`GEOCODING_FAILED`, PENDING, 그 kaptCode 행 없음)과 키가 같으면 `KAPT_LOAD_FAILED`로 판정한다.
  K-apt 목록에 있는 단지이므로 수동 등록하지 않고 동기화를 다시 실행한다(등록 거부, 2026-10-22 사용자 결정 3).
- 후보가 있으면 관리자가 별개 단지임을 확인했을 때만 등록하고, 확인한 후보 id를 `source_note`에 남긴다(개포주공6·7단지처럼 같은
  주소의 다른 단지가 있다).
- `source = 'KAPT'` 단지는 관리자 API로 수정하지 않는다(동기화가 덮는다, 409).
- 수동 단지 수정(PATCH)·`confirmDistinct` 등록은 매칭 키(도로명 키·법정동+단지명 키)를 바꾸거나 같은 키 후보를 만든다. 다음 정기 수집이
  최근 3개월을 다시 매칭하며 그 단지에 붙어 있던 거래를 떼어낼 수 있으므로(D2), 응답에 "매칭이 바뀔 수 있는 저장 거래 N건" 경고
  (`matchingWarning`)를 붙인다. 막지는 않는다(2026-10-26 결정 D1). 계산은 변경 전·후 스냅샷으로 자동 매칭 저장 거래를 원문(207)으로 다시
  매칭해 연결 아파트가 달라지는 거래를 센다(원문이 없으면 이 단지의 해당 매칭 키 변경으로 센다).

**수동 단지 삭제·이관**(2026-10-26 결정 D1, `POST /api/v1/admin/apartment/apartments/{manualId}/transfer[/preview]`)

수동 단지를 정리할 때 병합(8.10)은 쓰지 않는다. 수동 단지를 흡수하거나 키를 바꾸면 매칭 키가 사라져, 다음 수집이 그 단지에 붙어 있던
저장 거래를 매칭 실패(D2: 행 삭제 + 결손)로 조용히 떼어내기 때문이다. 대신 다음 순서로 거래를 수동 규칙으로 먼저 고정한 뒤 지운다.
전체를 `runExclusive` 잠금 안에서 실행한다.

1. 수동 단지에 붙은 저장 거래의 `(apt_seq, apt_dong)`마다 수동 규칙 → 대상 아파트(같은 시군구의 다른 아파트)를 저장하고, 226 재연결
   엔진(16절) `RULE_APPLY`(전체 기간)로 과거 거래까지 옮긴다. 살아 있는 규칙이 수동 단지를 가리키면 `RULE_UPDATE`다. 단지 전체 규칙
   (`apt_dong = ''`)을 만들거나 바꾸면 그 aptSeq의 동별 거래도 덮으므로 동 규칙이 없는 동은 따로 규칙을 만들지 않는다. 재연결 단계마다
   `transaction_relink_history`가 남는다.
2. 재연결이 하나라도 `SUCCEEDED`가 아니면 멈추고 수동 단지를 지우지 않는다(재연결 재시도나 이관 재실행으로 이어서 맞춘다).
3. 한 트랜잭션에서 실거래 외 참조를 8.10과 같은 이전 규칙(`ApartmentReferenceMover`, 충돌 규칙 같음)으로 옮기고, 수동 단지 행을 지우고,
   `apartment_transfer_history`(V73)를 남긴다. `apt_seq`가 없는 거래(재적재 전 행)는 규칙 없이 이 단계에서 옮긴다.
   단, 수동 단지를 가리키던 **지운 수동 매칭 규칙**(9.2 금지 표시, 1의 `RULE_UPDATE`가 남긴 옛 규칙 포함)은 옮기지 않고 먼저 지운다
   (2026-10-26 round1 N1). 수동 단지가 없어지면 뜻이 없는 표시이고, 대상으로 옮기면 그 aptSeq(+동) 거래의 대상 자동 매칭이 막혀 다음
   수집이 대상에 도로명·이름으로 붙어 있던 저장 거래를 떼어낸다(10절 D2). 지운 행은 이력 `manual_snapshot.discardedMatchRules`
   (`id`, `aptSeq`, `aptDong`, `deletedAt`)와 `deleted_counts.apartment_match_rule`에 남는다. 미리보기 경고는
   `DELETED_MATCH_RULES_DISCARDED`(건수 = `deletions.apartment_match_rule`). 살아 있는 규칙은 그대로 옮기고, 8.10 병합은 지운 규칙도 옮긴다.

이후 정기 수집은 저장한 규칙으로 그 거래를 대상 아파트에 `MANUAL_RULE`로 붙이므로 행 수와 연결이 유지된다. 정합성 점검 I9처럼
사라진 아파트 id를 빼고 비교하는 절차는 `apartment_transfer_history.manual_apartment_id`도 뺀다.

### 8.10 분할 단지 병합과 단지코드 별칭 (S15P31F104-238)

K-apt는 한 물리 단지를 단지코드 여러 개로 나눠 등록하기도 한다(동별: 등촌우성101동/102동, 분양·임대: 오금현대백조/(임대)).
동기화는 단지코드 1개를 아파트 1행으로 저장하므로 우리 DB에도 여러 행이 생긴다. 관리자가 대표 1개와 흡수 1~5개를 골라 병합하면
흡수 아파트를 가리키는 모든 행을 대표 `apartment.id`로 옮기고 흡수 행을 지운다. API는 `docs/API.md` "분할 단지 병합", 스키마는
V70(`docs/ERD.md`). 임대 단지(이름에 `임대`)는 병합하지 않는다(2026-10-22 사용자 결정). 수동 단지(`MANUAL`)는 흡수할 수 없다
(400 `APARTMENT_MERGE_MANUAL_NOT_ALLOWED`, 2026-10-26 결정 D1): 병합은 K-apt 분할 등록 단지끼리만 하고, 수동 단지는 8.9 "수동 단지
삭제·이관"으로 정리한다. 병합 후보 조회도 수동 단지를 뺀다. 자동 병합·되돌리기는 없다.

**별칭 표 `apartment_kapt_alias`**

- 병합된 아파트의 K-apt 단지코드를 1행씩 둔다. 대표 자신의 코드는 `PRIMARY`(아파트당 1개), 흡수한 코드는 `ABSORBED`다.
  각 행은 그 단지코드의 마지막 K-apt 값(`name`, `address`, `legal_dong_code`, `dong_name`, `household_count`,
  `parking_space_count`)을 보관한다. 병합 시점에는 그때 아파트 값으로 채운다.
- 수동 단지(`MANUAL-…`)는 K-apt 코드가 없어 별칭을 만들지 않는다(수동 단지 흡수 금지 뒤로 병합 대상은 모두 K-apt 단지다).
- 이전 병합의 대표를 다시 흡수하면 그 별칭을 모두 새 대표로 옮기고 `ABSORBED`로 바꾼다.

**대표 아파트 값**

- `name`·`address`·좌표·법정동·준공연월: 대표 단지코드(`PRIMARY`) 값. 동기화가 기존 방식(8.4)으로 갱신한다.
- `household_count`·`parking_space_count`: 별칭 행 합계(값이 있는 행만 더함, 모두 NULL이면 NULL). 병합 때와 동기화 때 같은 식으로 맞춘다.

**병합 후 동기화**

- Processor: 단지코드가 `ABSORBED` 별칭이면 아파트 행을 찾거나 만들지 않고, 기본·상세정보만 읽어 `AliasUpdate`로 만든다
  (좌표·수동 단지 중복 보류(8.9)는 보지 않는다. 이름이 빈 응답이면 별칭의 기존 이름). 기본정보가 없으면 다른 단지와 같이
  `BASIC_INFO_NOT_FOUND` 결손이다. `PRIMARY` 단지코드는 기존 단지와 똑같이 처리한다(`Upsert`).
- Writer(같은 Chunk 트랜잭션):
  1. 이 Chunk의 단지코드 중 별칭에 있는 것을 1회 조회한다.
  2. 별칭 단지코드는 별칭 행을 8.4와 같은 규칙(null이면 기존 값 유지, 값이 바뀐 행만 UPDATE)으로 갱신한다.
     `ABSORBED` 단지코드는 `apartment`에 INSERT하지 않는다(Processor를 거치지 않고 `Upsert`로 와도 버린다).
  3. `PRIMARY` 단지코드는 `apartment` UPSERT도 하되 세대수·주차는 넘기지 않는다(합계를 단지코드 하나의 값으로 덮지 않는다).
  4. 이 Chunk에서 건드린 병합 아파트의 세대수·주차를 별칭 합계로 다시 맞춘다(값이 달라진 경우만 UPDATE).
  5. 별칭 단지코드의 PENDING 결손도 저장 성공으로 보고 `BATCH`로 닫는다(8.6).
- 원장: 별칭 단지코드는 별칭 값(대표는 아파트 값 포함)이 바뀌었으면 `updated` 1건, 아니면 변경없음이다. INSERT는 없다.
- 결과: 흡수된 단지코드는 다음 동기화에서 새 아파트로 생기지 않는다. 별칭이 지워지면(데모 리셋은 보존한다) 다시 생긴다.
- 합계 재계산은 스펙의 "Partition 끝" 대신 **Chunk 끝**에서 한다. 같은 병합 아파트의 단지코드가 다른 Chunk로 나뉘어도 Chunk마다
  별칭 표 전체로 다시 계산하므로 Partition이 끝나면 같은 결과이고, 별칭 갱신과 합계가 한 트랜잭션에 묶인다.

**적재 Job과 배타**

- 병합은 `IngestJobRunner.runExclusive`(12.5) 잠금 안에서 트랜잭션을 실행·커밋한다. 적재 Job이 실행 중이거나 파이프라인이
  진행 중이면 병합 API가 409다. 병합 도중 동기화가 흡수 단지코드를 처리하면 별칭이 아직 없어 새 행을 INSERT할 수 있기 때문이다.

**매칭·중복 확인(9.8, 223)**

- 매칭 스냅샷과 관리자 중복 확인은 `ABSORBED` 별칭의 이름·주소도 대표 아파트 후보로 본다(9.8).
- 관리자 전환·별개 확정(8.9)과 중복 확인의 K-apt 적재 실패 결손 일치는 별칭에 있는 kaptCode를 "이미 있는 단지"로 본다.

## 9. 단지 매칭 (S15P31F104-159)

실거래 1건을 `apartment.id`에 연결하거나, 연결하지 못한 사유를 돌려주는 순수 Java 모듈이다
(`batch/matching`). TransactionSyncJob(160), 결손 재처리(161), 관리자 수동 매칭(207)이 같은 모듈을 쓴다.
옛 `dataload-tx` 적재기(`ApartmentTransactionDataLoadService`)는 163에서 제거됐다.

### 9.1 구성과 사용법

| 요소 | 역할 |
| --- | --- |
| `ApartmentMatchSnapshotLoader.load()` | 스프링 빈. `apartment`(id, name, address, dong_name, legal_dong_code, district_code) 1회 + 병합 흡수 별칭(`apartment_kapt_alias`, `ABSORBED`, 9.8) 1회 + `apartment_match_rule` 1회 조회로 스냅샷을 만든다. 규칙 조회는 지운 규칙도 함께 읽는다(`deleted_at IS NOT NULL AS deleted`, V40) |
| `ApartmentMatchSnapshot` | 불변 인덱스: 살아 있는 수동 규칙 `(aptSeq, aptDong) → id`, 지운 규칙 `(aptSeq, aptDong) → 아파트 id 집합`, 도로명 키 → 후보, `법정동\|이름키` → 후보, 법정동 → 후보. 후보는 id 오름차순 |
| `new ApartmentMatcher(snapshot).match(TradeMatchInput)` | 상태 없는 POJO. 매칭 중 DB를 조회하지 않는다 |
| `MatchResult.Matched(apartmentId, method, matcherVersion)` | `method` → `apartment_transaction.match_method`, `matcherVersion` → `matcher_version` |
| `MatchResult.Unmatched(reasonCode, detail, candidateIds, matcherVersion)` | `reasonCode`(`GapReasonCode`) → `ingest_gap.reason_code`, `detail`(1,000자 이내) → `reason_detail`, `matcherVersion` → `matcher_version` |

- 스냅샷은 Job 1회 실행 동안 한 번 만들어 쓴다. 빈 범위(`@JobScope`, `JobExecutionListener` 등)는 160에서 정한다.
  스냅샷을 Spring Batch `ExecutionContext`에 넣지 않는다(DB에 직렬화된다).
- 스냅샷을 만든 뒤 추가·변경된 아파트와 수동 규칙은 **다음 실행부터** 반영된다.
- `TradeMatchInput`은 국토부 실거래 API 원문 필드(`sggCd, umdCd, umdNm, aptNm, aptSeq, aptDong, roadNm,
  roadNmBonbun, roadNmBubun`)를 그대로 받는다. 정규화는 매처가 한다.
- 같은 입력과 같은 스냅샷이면 항상 같은 결과다. 아파트 3,381건 규모 스냅샷으로 거래 200,000건을 매칭하는
  단위 테스트가 10초 제한 안에서 돈다(합성 데이터, 인덱스 조회만 쓰는지 확인하는 용도).

### 9.2 매칭 순서

먼저 `sggCd`·`umdCd`를 검사한다(앞뒤 공백 제거 후 5자리 숫자). 아니면 다른 단계 없이 `INVALID_FIELD`다.
수동 규칙이 있어도 이 검사가 먼저다.

| 순서 | `match_method` | 키 | 비고 |
| --- | --- | --- | --- |
| 1 | `MANUAL_RULE` | `(aptSeq, aptDong)`, 없으면 `(aptSeq, '')` | 살아 있는 규칙(`deleted_at IS NULL`)만 쓴다. `aptSeq`가 비면 건너뛴다. 앞뒤 공백은 양쪽 모두 제거한다 |
| 2 | `ROAD_ADDRESS` | `sggCd\|도로명\|본번\|부번` | 실거래는 `RoadAddressKey.fromParts(roadNm, roadNmBonbun, roadNmBubun)`, 아파트는 `district_code` + `RoadAddressKey.fromFullAddress(address)`. 도로명이 `로`·`길`로 끝나지 않는 주소(지번 주소)는 인덱스에 없다 |
| 3 | `NAME` | `sggCd+umdCd(10자리)\|이름키` | 아파트는 `legal_dong_code`. 이름키가 비면 건너뛴다 |
| 4 | (부분일치) | 같은 법정동 안에서 이름키가 서로 포함 관계 | 양쪽 이름키가 모두 2자 이상일 때만 비교한다. match-v2(226)부터 후보가 있으면(1개여도) 매칭하지 않고 `REVIEW_REQUIRED`(후보 id)로 끝낸다. `NAME_PARTIAL`은 match-v1 저장분에만 있다 |

각 단계의 후보 처리:

- 후보 0개: 다음 단계로 간다.
- 후보 1개: 그 단계의 방식으로 매칭한다.
- 후보 2개 이상: 거래 이름키와 **같은** 이름키를 가진 후보만 남긴다. 1개면 그 단계의 방식으로 매칭하고,
  0개 또는 2개 이상이면 **다음 단계로 넘어가지 않고** `AMBIGUOUS_MATCH`로 끝낸다. 첫 번째·가장 가까운 후보를
  임의로 고르지 않는다.
- `aptSeq` 하나만으로는 매칭하지 않는다(수동 규칙 제외). 한 aptSeq가 두 단지에 걸린 실제 사례가 있다
  (`11500-49` 등촌우성 101동·102동, 도로명 115/103 → 도로명 단계에서 갈린다).
- 실거래로 `apartment` 행을 만들거나 aptSeq→apartment 매핑을 자동 저장하지 않는다.

**지운 수동 규칙(2026-10-21 사용자 결정 D2, V40):** 관리자가 지운 규칙은 행이 남고(`deleted_at`), "그 aptSeq(+동)
거래를 그 아파트에 자동 매칭하지 않는다"는 표시가 된다. 잘못 연결해서 지운 규칙이 도로명·단지명 자동 매칭으로 같은
아파트에 다시 붙지 않게 하기 위해서다.

- 2~3단계(자동 매칭) 결과가 거래 키 `(aptSeq, aptDong)` 또는 `(aptSeq, '')`의 지운 규칙이 가리키던 아파트면
  `APARTMENT_NOT_FOUND`로 끝낸다(`detail`에 `삭제된 수동 매칭 규칙`, 단계, apartmentId). 두 키의 지운 규칙이 모두
  있으면 금지 대상은 합집합이다. 4단계(부분일치)는 지운 규칙의 아파트를 후보에서 빼고, 남은 후보가 없으면 같은
  `APARTMENT_NOT_FOUND`다.
- 다른 아파트로의 자동 매칭, `AMBIGUOUS_MATCH`는 막지 않는다. `aptSeq`가 빈 거래와 다른 aptSeq 거래도 막지 않는다.
- 같은 키에 살아 있는 규칙이 있으면 1단계에서 그 규칙으로 매칭된다(관리자가 같은 규칙을 다시 만들면 다시 붙는다).
- 같은 키의 지운 규칙은 여러 개 쌓일 수 있다(살아 있는 규칙끼리만 부분 UNIQUE). 금지 판정은 아파트별이다.

### 9.3 단지명 정규화(이름키)

입력은 아파트 `name` + `dong_name`, 실거래 `aptNm` + `umdNm`이다. 이전 실측 스크립트 `Get-NameKey`
(`probe-matching-addr.ps1`) 규칙을 순서 그대로 옮겼다(`ApartmentNameKey`).

1. 앞뒤 공백 제거
2. `\d+\s*동\s*[~\-,][^)]*동` 제거(예: `101동~105동`)
3. `\([^)]*\)`, `（[^）]*）` 제거
4. 공백 전부 제거
5. `[·,．.\-_/]` 제거
6. 끝의 `아파트` 제거
7. `제(\d)` → `$1`, `(\d)\s*차` → `$1`, `(\d)\s*단지` → `$1`, 끝의 `단지` 제거
8. 동 이름에서 끝 `동`을 뗀 값으로 시작하고 그보다 길면 그 접두를 제거(예: 동 `역삼동`, `역삼개나리` → `개나리`)

예: `래미안대치팰리스(1단지)`와 `래미안 대치팰리스 아파트`는 모두 `래미안대치팰리스`다.
8단계 때문에 `역삼개나리푸르지오`(umdNm `역삼동`)와 `개나리푸르지오`(dong_name `역삼동`)는 같은 키가 되어
`NAME`으로 매칭된다. 동 접두가 아닌 이름 차이(예: umdNm `도곡동`의 `역삼개나리푸르지오`)만 부분일치 단계로 가고, match-v2에서는
`REVIEW_REQUIRED`가 된다.

### 9.4 실패 사유

| `reason_code` | 조건 | `candidateIds` |
| --- | --- | --- |
| `INVALID_FIELD` | `sggCd` 또는 `umdCd`가 없거나 5자리 숫자가 아님 | 빈 목록 |
| `AMBIGUOUS_MATCH` | 한 단계에서 후보가 2개 이상이고 이름키로 하나를 확정하지 못함 | 그 단계의 후보 id 오름차순 최대 5개 |
| `REVIEW_REQUIRED` | 부분일치 단계에서 후보를 찾음(1개여도, match-v2, 226) | 지운 규칙 아파트를 뺀 후보 id 오름차순 최대 5개 |
| `APARTMENT_NOT_FOUND` | 모든 단계에서 후보가 없음(K-apt 미등록 단지 포함), 또는 자동 매칭 결과가 지운 수동 규칙의 아파트(9.2) | 빈 목록 |

- `APARTMENT_NOT_REGISTERED`는 쓰지 않는다(2026-10-20 폐지). K-apt 미등록 단지도 관리자가 아파트를 수동 등록한 뒤
  `apartment_match_rule`로 연결할 대상이라 따로 구분하지 않는다(4절).
- `detail`(→ `reason_detail`)에는 검토용으로 시도한 키(`rule=`, `road=`, `name=`, `partial=`)와, `AMBIGUOUS_MATCH`면
  단계(`stage=`)·후보 수·같은 이름 후보 수·거래 이름키를 남긴다. 1,000자에서 자른다. 서비스 키는 들어가지 않는다.
- 사유 enum은 `batch/gap/GapReasonCode`(data_type `TRANSACTION`: `APARTMENT_NOT_FOUND`, `AMBIGUOUS_MATCH`, `REVIEW_REQUIRED`,
  `INVALID_FIELD`, `PARSE_ERROR`)이다. 아파트 결손 사유는 158의 `ApartmentGapReason`이다.

### 9.5 `matcher_version`

- 현재 값은 `match-v2`(`ApartmentMatcher.MATCHER_VERSION`, S15P31F104-226: 부분일치 보류)다. 모든 `Matched`·`Unmatched`에 담긴다.
  `match-v1`은 부분일치를 `NAME_PARTIAL`로 저장했다.
- 매칭 단계·후보 처리·이름키 정규화 규칙을 바꾸면 올린다(`match-v2` …, 컬럼 20자 이내).
  같은 거래가 어떤 규칙으로 연결됐는지 `apartment_transaction`·`ingest_gap`에서 구분하기 위해서다.
- 지운 규칙의 자동 매칭 금지(9.2, 2026-10-21)는 `match-v1`에 포함한다. v1이 아직 배포·재적재 전이고, 지운 규칙이
  없으면 결과가 같기 때문이다. 배포 후 규칙을 바꾸면 버전을 올린다.

### 9.6 평가 테스트

`ApartmentMatcherEvaluationTest`(`@Tag("matching-eval")`)는 실제 API 응답으로 만든 픽스처가 있을 때 단계별
매칭 건수·비율과 사유별 미매칭 건수를 출력하고, 도로명 단계 비율이 이전 실측(강남구 `11680`, 2026-06,
82.5%)과 ±1%p 안인지 확인한다. 픽스처는 공공데이터 키 사용 승인 후 수집하며, 지금은 없어 건너뛴다.

- 기본 `./gradlew test`와 `postgresTest`에서는 제외된다. 실행: `./gradlew matchingEvalTest
  [-PmatchingEvalDir=<폴더>]`(기본 `backend/src/test/resources/matching-eval`).
- 폴더 구성(JSON 배열, 필드명은 record 컴포넌트 이름):
  - `apartments.json`: `{id, name, address, dongName, legalDongCode, districtCode}` — 해당 구 `apartment` 행
  - `trades.json`: `{sggCd, umdCd, umdNm, aptNm, aptSeq, aptDong, roadNm, roadNmBonbun, roadNmBubun}` — 실거래 API 항목
  - `match-rules.json`(선택): `{aptSeq, aptDong, apartmentId, deleted}`(`deleted`는 생략하면 `false`, 살아 있는 규칙)
- 픽스처에 서비스 키·요청 URL을 넣지 않는다. 82.5%는 이전 스크립트(같은 키의 첫 단지 선택) 기준이라 이 모듈 값과
  조금 다를 수 있다. 눈에 띄게 낮으면 규칙 이식 오류를 먼저 의심한다.

### 9.7 수동 매칭 규칙 삭제 `ApartmentMatchRuleDeletionService.delete(ruleId, deletedBy)` (207 제공)

관리자 화면·API(207)가 호출할 서비스 메서드다(REST·화면은 207). 2026-10-21 사용자 결정 D2. 한 트랜잭션에서:

1. `deletedBy`가 `ADMIN:{memberId}` 형식이 아니면 `IllegalArgumentException`이고 아무것도 바꾸지 않는다.
2. 규칙 행을 `FOR UPDATE`로 잠근다. 없으면 `NOT_FOUND`, 이미 지운 규칙이면 `ALREADY_DELETED`(변경 없음).
3. 규칙을 소프트 삭제한다(`deleted_at = now()`).
4. 그 규칙으로 붙어 있던 실거래를 잠그고 단지에서 떼어낸다: `match_method = 'MANUAL_RULE'`, 같은 `apt_seq`·같은
   `apartment_id`이고, 동 규칙이면 같은 `apt_dong`, 단지 전체 규칙이면 살아 있는 동 규칙이 따로 있는 동의 거래는
   뺀다(그 거래는 동 규칙으로 붙었다). `apartment_id`가 NOT NULL이라 **행을 삭제**하고, 같은 거래를
   `ingest_gap` PENDING(`TRANSACTION`, `APARTMENT_NOT_FOUND`, `gap_key` = 저장돼 있던 `dedup_key`, `task_type`·
   `task_id`·`matcher_version` NULL, `reason_detail`에 ruleId·apartmentId·deletedBy)으로 기록한다.
5. 결과 `RuleDeletionResult(status, ruleId, detachedTransactions)`. 삭제자는 로그와 `reason_detail`에만 남는다
   (규칙 행에 삭제자 컬럼은 없다).

결손 payload는 저장돼 있던 행 값으로 다시 만든 10.4 계약 형식이다(`TradePayloadReader`가 읽는다): `aptSeq`,
`aptDong`, `dealYear`·`dealMonth`·`dealDay`, `dealAmount`(만 원 정수), `excluUseAr`(소수 2자리), `floor`, 해제면
`cdealType='O'`·`cdealDay`(`yy.MM.dd`). 매처 형식 검사(9.2)를 통과하도록 `sggCd`·`umdCd`는 붙어 있던 아파트의
`legal_dong_code`(10자리)에서 가져온다(없으면 `district_code`로 `sggCd`만). 원본 API 항목은 남아 있지 않으므로
단지명·도로명은 넣지 않는다. 그래서 다시 정규화하면 같은 `dedup_key`가 나오고,

- 결손 재처리(11절)는 같은 키에 살아 있는 수동 규칙이 새로 생기면 같은 `dedup_key`로 다시 저장하고 `RESOLVED`로 닫는다.
  규칙이 없으면 `APARTMENT_NOT_FOUND`로 남는다(`retry_count+1`). 이 결손은 `task_id`가 NULL이라 Job 마지막 Step의
  자동 재처리에서도 빠지지 않는다.
- **예외(재처리로 풀리지 않음)**: 붙어 있던 아파트의 `legal_dong_code`가 NULL이거나 10자리 숫자가 아니면 payload에
  `umdCd`가 없다(`district_code`도 5자리 숫자가 아니면 `sggCd`도 없다). 매처는 `sggCd`·`umdCd` 형식 검사를 수동 규칙보다
  먼저 하므로(9.2), 같은 키의 규칙을 다시 만들어도 재처리는 `INVALID_FIELD`로 다시 실패한다(`PENDING` 유지,
  `reason_code`가 `INVALID_FIELD`로 바뀌고 `retry_count+1`). 이 결손은 아래처럼 그 월을 다시 수집해야 풀린다(API 원문
  `umdCd`로 매칭돼 같은 `dedup_key`로 저장되면 Writer가 닫는다). 코드는 바꾸지 않았다(2026-10-22, 164 감사 N2).
- 그 월을 다시 수집하면 API 원문으로 자동 매칭을 다시 한다. 지운 규칙의 아파트로는 붙지 않고(9.2), 다른 아파트로
  매칭되면 저장되고 결손이 닫힌다.

같은 일이 관리자 서비스를 거치지 않고 생기는 경우(규칙 행을 SQL로 지움, 주소 변경으로 도로명 키가 바뀜 등)에는
재수집 Writer가 처리한다: 저장돼 있던 거래가 이번 수집에서 단지 매칭에 실패하면 같은 Chunk 트랜잭션에서 행을 지우고
같은 키로 PENDING 결손을 남긴다(10.5).

호출 조건과 한계:

- 수집 Job이 실행 중이면 그 Job의 스냅샷(Job 시작 시점)에는 지운 규칙이 아직 살아 있어, 그 Job이 같은 거래를 다시
  `MANUAL_RULE`로 붙이고 결손을 닫을 수 있다. 다음 수집에서 다시 떼어진다(9.2 금지 표시 + 10.5).
- 동 규칙을 지웠는데 같은 aptSeq의 살아 있는 단지 전체 규칙이 있으면, 떼어낸 거래는 다음 재처리·수집에서 단지 전체
  규칙으로 다시 붙는다(떼어내기는 지운 규칙으로 붙은 거래만 기준으로 한다).

### 9.8 병합 흡수 별칭 (S15P31F104-238)

- 스냅샷 로더는 `ABSORBED` 별칭 행(`name`, `address`, `dong_name`, `legal_dong_code`)을 대표 `apartment.id`의 후보로 도로명·
  단지명·법정동 인덱스에 넣는다. 시군구는 대표 아파트의 `district_code`다(병합은 같은 시군구끼리만 한다). 스냅샷 조회는 1회 늘었다.
- 그래서 흡수된 단지의 주소로 온 거래도 대표에 매칭된다. 예: 병합 후 102동 도로명(`화곡로68길 103`) 거래 → 대표(101동)
  `ROAD_ADDRESS`.
- 한 인덱스 목록에 같은 아파트가 이름키를 달리해 여러 번 있을 수 있다. 매처는 후보 수를 **아파트 id 기준**으로 센다
  (대표와 별칭이 같은 도로명이어도 모호하지 않다). `AMBIGUOUS_MATCH`의 후보 id도 중복 없이 오름차순이다.
- `PRIMARY` 별칭은 대표 아파트 행과 같은 단지코드라 인덱스에 따로 넣지 않는다.
- 병합 후 단지 전체 수동 규칙(`apt_seq`, `apt_dong=''`) 하나로 101·102동 거래가 모두 대표로 간다(207).
- 병합 때 흡수 아파트를 가리키던 수동 규칙(지운 규칙 포함)은 대표로 옮겨진다. 지운 규칙이 옮겨지면 그 aptSeq(+동) 거래는 대표에
  자동 매칭되지 않는다(9.2 금지 표시, 병합 미리보기 경고 `DELETED_MATCH_RULE_MOVED`).
- 병합으로 이미 저장된 거래의 `apartment_id`는 대표로 바뀐다. `match_method`·`matcher_version`은 바꾸지 않는다.

## 10. TransactionSyncJob (S15P31F104-160)

국토부 아파트 매매 실거래를 `apartment_transaction`에 반복 적재하는 Job이다. 옛 `dataload-tx` 프로필
`ApartmentTransactionDataLoadService`는 옛 키로 저장해 163에서 제거됐다(7절).
이 Job도 **7절 정리 SQL을 실행한 뒤에만** 실행한다. 차단 장치는 두지 않았다.

### 10.1 구성

| 요소 | 내용 |
| --- | --- |
| Job | `transactionSyncJob`. identifying 파라미터 `runKey`(`yyyyMMdd_NNN`), `fromYm`, `toYm`(`yyyyMM`), 선택 `lawdCodes`(쉼표 구분 5자리, 없으면 `batch.ingest.lawd-codes` 전체, 207 재수집 15.6). 실행 경로·runKey 생성·ApartmentSyncJob 뒤 순서 실행은 163 |
| 파라미터 검증 | 형식, `fromYm ≤ toYm`, `toYm ≤ 현재 월(Asia/Seoul)`, `fromYm ≥ 200601`, 기간(양 끝 포함) ≤ `batch.ingest.transaction.max-months`, `lawdCodes`가 있으면 `\d{5}(,\d{5})*`. 어기면 `JobParametersInvalidException`으로 시작을 거부한다(원장 행도 만들지 않는다) |
| Manager Step | `transactionSyncManagerStep`. `batch.ingest.lawd-codes`(또는 `lawdCodes` 파라미터) `× [fromYm..toYm]`마다 Partition 1개를 만들고 `transaction_ingest_task` 행을 `PENDING`으로 미리 만든다(`ON CONFLICT DO NOTHING`). 이름은 `{lawdCode}_{dealYm}` |
| Worker Step | `transactionSyncWorkerStep:{lawdCode}_{dealYm}`. Partition은 `SyncTaskExecutor`로 **순차 실행**한다. 실행 순서는 보장하지 않는다 |
| Reader | `open`에서 실거래 API를 모든 페이지(`numOfRows=1000`) 조회해 메모리에 올린다. 조회는 재시도 템플릿으로 감싼다. 호출 페이지 수를 StepExecutionContext(`pageCount`)에 남긴다. 같은 dedup_key 거래(쌍둥이)는 Partition 전체를 보고 정한 1건으로 바꿔 내보낸다(10.5, 항목 수는 그대로). 바꾸기 전 원문을 함께 내보낸다(`TradeReadItem`, 207 원문 보관). 상태를 저장하지 않아 실패한 Partition은 처음부터 다시 처리한다 |
| Processor | `TradeNormalizer`(정규화·dedup_key·필드 오류 분류) → 제외 규칙 판정(207, 매칭 전) → `TradeMatchInput` → `ApartmentMatcher`(9절). 결과는 저장 대상(`Upsert`), 결손(`Gap`), 제외(`Excluded`)이며 항목을 거르지 않는다. 원문으로 보관 값(`TransactionSourceRecord`)을 만들어 붙인다. `@JobScope` 빈이라 매칭·제외 규칙 스냅샷을 JobExecution마다 한 번 만든다 |
| Writer | Chunk 1개 = 트랜잭션 1개. Chunk 내 중복 키 합치기 → `apartment_transaction` 다중 VALUES UPSERT → 결손 해결 → 결손 기록 → 원문 보관(207) → 원장 카운터 누적(제외 건수 포함) |
| 원장 리스너 | Worker Step 시작 시 `RUNNING`(카운터·`page_count` 0, `job_execution_id`, `started_at`), 종료 시 `page_count`와 `DONE`/`FAILED` |
| 결손 재처리 Step | `transactionGapReprocessStep`(161). Manager Step이 성공(모든 Partition 성공)했을 때만 마지막에 실행한다. 11절 |

수동 확인(로컬): **로컬 DB 복제본**에서 7절 정리 SQL을 먼저 실행하고, `batch.ingest.lawd-codes=11680`으로 둔 채 앱을
띄운 뒤 내부 API 파이프라인(`POST /internal/v1/batch/pipelines` `{"fromYm":"…","toYm":"…"}`, 같은 한 달)으로 실행한다
(아파트 Job 뒤 같은 runKey로 실거래 Job, 13.3). 실패한 Partition은 같은 runKey `restart`(12.2)로 다시 실행한다. `JobLauncher`로
직접 실행하지 않는다(12.5). 운영 DB에서는 실행하지 않는다.

### 10.2 설정

| 키 | 기본값 | 설명 |
| --- | --- | --- |
| `batch.ingest.lawd-codes` | 서울 25개 구 | 8.2와 같다 |
| `batch.ingest.transaction.chunk-size` | `1000` | 서울은 구·월당 수백~2천 건이라 Partition 1개가 Chunk 1~2개다. Writer는 한 문장에 최대 1,000행씩 나눠 UPSERT한다(바인드 파라미터 한도) |
| `batch.ingest.transaction.retry-limit` | `3` | 외부 API 호출 **최대 시도 횟수(첫 호출 포함)**. 일시 장애에만 적용한다(8.5 표와 같은 분류) |
| `batch.ingest.transaction.retry-backoff-ms` | `1000` | 재시도 전 대기. 시도마다 2배. `0`이면 대기하지 않는다 |
| `batch.ingest.transaction.max-months` | `240` | 한 번에 실행할 수 있는 계약월 수(양 끝 포함) |
| `dataload.request-delay-ms` 등 | 8.2 | 공용 HTTP 빈·호출 간격 |
| `dataload.apt-trade-url` (`DATALOAD_APT_TRADE_URL`) | `https://apis.data.go.kr/1613000/RTMSDataSvcAptTradeDev/getRTMSDataSvcAptTradeDev` | 실거래 API 전체 URL(operation 포함). 교체 방법은 8.2와 같다 |

호출량: 서울 25개 구 × 월 수 × 페이지 수. 2021-07~2026-09 전체 재적재는 약 1,575 Partition이며 페이지 2개 이상인
달을 포함해도 공공데이터 일 한도(10,000회) 안이다(스펙 추정, 실측 아님).

### 10.3 실거래 API 응답 해석(`AptTradeClient.fetch`)

| 응답 | 처리 |
| --- | --- |
| `resultCode` `00`·`000`, `totalCount=0` | 빈 결과, `page_count=1`, Partition `DONE`·카운터 0 |
| `resultCode=03`(NODATA) | 위와 같다 |
| 페이지를 끝까지 읽음(빈 페이지 또는 누적 ≥ `totalCount`) 후 읽은 건수 ≠ `totalCount` | `ExternalApiException`(응답 해석 실패, 재시도 안 함). Partition `FAILED`, 결손 없음 |
| 게이트웨이 봉투(`returnAuthMsg`/`returnReasonCode`, 예: 한도 22·키 30) | `ExternalApiException`(`resultCode=사유코드`). 01·02·04·05만 재시도 |
| 그 밖의 `resultCode` | 위와 같다 |
| `resultCode` 없음, `totalCount` 없음·음수, XML 파싱 실패, 빈 본문 | `ExternalApiException`(응답 해석 실패, 재시도 안 함) |
| 타임아웃·연결 실패, HTTP 5xx·429 | `ExternalApiException`(재시도) |

- 외부 API 장애를 빈 결과로 바꾸지 않는다. 예외는 원본 예외를 cause로 붙이지 않고 서비스 키·URL을 메시지에 넣지 않는다(8.7).
- 재시도는 `fetch` 1회(그 지역·월의 전체 페이지) 단위다. 2페이지에서 일시 장애가 나 재시도하면 1페이지부터 다시 부른다.
- 파싱 필드: 8절 이전 필드 + `aptDong`, `cdealDay`, `umdNm`, 207의 `jibun`, `buildYear`(원문 보관·검수용, 정규화·매칭·dedup_key에
  쓰지 않는다). 값은 앞뒤 공백을 제거하고 빈 값은 null이다.

### 10.4 정규화와 결손 분류(`TradeNormalizer`)

먼저 키를 만들 수 있는지 보고, 다음으로 숫자 값을, 마지막으로 매처를 본다.

| 순서 | 조건 | 결과 | `gap_key` |
| --- | --- | --- | --- |
| 1 | `aptSeq` 비었거나 20자 초과, `aptDong` 30자 초과, 계약일 없음·날짜 아님 | `INVALID_FIELD` | `RAW:` 키 |
| 2 | `dedup_key` 200자 초과 | `INVALID_FIELD` | `RAW:` 키 |
| 3 | 가격 없음·숫자 아님·음수, 면적·층 값이 있는데 숫자 아님(면적은 음수·정수부 6자리 초과 포함) | `PARSE_ERROR` | dedup_key(해석하지 못한 값은 원문 그대로 키에 들어간다) |
| 4 | 매처 `Unmatched`(`APARTMENT_NOT_FOUND`, `AMBIGUOUS_MATCH`, `REVIEW_REQUIRED`(226), `sggCd`·`umdCd` 오류 `INVALID_FIELD`) | 매처 사유, `reason_detail`=매처 detail(확정하지 못한 후보가 있으면 앞에 `candidateApartmentIds=1,2 `, 207) | dedup_key |

- 면적·층이 비어 있으면 결손이 아니다. 키에는 빈 문자열, 컬럼에는 NULL이 들어간다(3.1). 가격은 NULL로 저장하지 않는다.
- 저장 값: 가격 만 원 정수, 면적 `NUMERIC(8,2)` HALF_UP, 층 정수, `is_canceled = cdealType 있음`,
  `canceled_date = 해제일 때만 cdealDay(yy.MM.dd) 파싱`(실패 시 NULL), `apt_seq`·`apt_dong`은 trim(동 없으면 빈 문자열).
- 결손 payload(`ingest_gap.payload`, 키 정렬 JSON): `{sggCd, umdCd, umdNm, aptNm, aptSeq, aptDong, dealYear, dealMonth,
  dealDay, dealAmount, excluUseAr, floor, cdealType, cdealDay, roadNm, roadNmBonbun, roadNmBubun}`과 207의 `{jibun, buildYear}` 중
  값이 있는 필드. `RAW:` 키(3.3)는 앞의 17개 필드로만 계산한다(207 배포 전후로 같은 거래의 RAW 키가 바뀌지 않게).
  API 원문 필드명·원문 값(trim)이라 161 재처리가 이 payload만으로 다시 정규화·매칭할 수 있다. 서비스 키는 없다.
- 필드 오류 결손(1~3)은 매처를 거치지 않아 `matcher_version`이 NULL이다. 매처 결손(4)은 매처 버전이 들어간다.

### 10.5 UPSERT

```sql
INSERT INTO apartment_transaction AS t (apartment_id, deal_date, exclusive_area, price, floor, is_canceled,
    canceled_date, dedup_key, apt_seq, apt_dong, match_method, matcher_version, collected_at, updated_at)
VALUES (...), (...)
ON CONFLICT (dedup_key) DO UPDATE SET apartment_id, price, is_canceled, canceled_date, apt_seq, apt_dong,
    match_method, matcher_version = EXCLUDED.*, updated_at = now()
WHERE (t.그 컬럼들) IS DISTINCT FROM (EXCLUDED.그 컬럼들)
RETURNING t.dedup_key, (t.xmax = 0) AS inserted
```

- SQL은 `TransactionUpsertRepository`에 있고 Writer와 결손 재처리(11절)가 같이 쓴다. 한 호출에 같은 dedup_key가 두 번
  들어오면 `IllegalArgumentException`이므로 호출자가 먼저 합친다.
- `collected_at`은 처음 저장할 때만 정한다. `deal_date`·`exclusive_area`·`floor`는 키의 일부라 갱신 대상이 아니다.
- 재수집 때 매칭 결과(수동 규칙 추가 등)가 바뀌면 `apartment_id`·`match_method`·`matcher_version`도 갱신한다(207 검수 반영).
- 같은 Chunk 안의 같은 dedup_key는 **마지막 1건만** UPSERT한다(한 문장에 같은 키가 두 번 있으면
  `ON CONFLICT ... cannot affect row a second time`).
- "마지막"은 API 응답 순서가 아니라 아래 안정 정렬의 마지막이다. 응답 순서는 보장되지 않아 응답 순서를 쓰면 재수집마다
  남는 값이 바뀌고 `updated`가 생긴다. Reader(`TradeDuplicateResolver`)가 Partition(구·월) 전체에서 같은 dedup_key로
  정규화되는 거래를 모아 정렬 순서상 마지막 1건을 고르고, 쌍둥이 자리마다 그 1건을 넣어 내보낸다(항목 수 유지).
  1. 해제 거래가 앞, 해제되지 않은 거래가 뒤
  2. 가격 오름차순
  3. 해제일 오름차순(없으면 앞)
  4. 원문 필드 전체 문자열 사전순(여기까지 같으면 원문이 모두 같다)

  즉 남는 1건은 **해제되지 않은 거래 중 가격이 가장 큰 거래**다(모두 해제면 가격이 가장 큰 해제 거래). 쌍둥이가 Chunk 경계에
  걸려도 두 Chunk가 같은 값을 쓰므로 두 번째 Chunk는 변경없음이고, 응답 순서가 바뀐 재수집도 변경없음이다.
  숫자 해석에 실패한 거래(`PARSE_ERROR`, `gap_key` = dedup_key) 중 같은 Partition에 dedup_key가 같은 정상 거래가 있는
  것도 쌍둥이로 보고 남는 1건으로 바꾼다(2026-10-21, 164-A). 바뀐 항목은 정상 거래로 처리돼 `matched`로 세고
  `fetched = matched + gap`은 그대로다. 결손으로 두면 같은 키가 저장 거래와 PENDING 결손에 동시에 남아(불변식 5)
  Chunk 순서에 따라 RESOLVED·PENDING이 갈리고 재수집마다 거짓 RESOLVED 이력이 쌓였다. 같은 키의 정상 거래가 없는
  `PARSE_ERROR`와 키를 만들 수 없는 거래(`INVALID_FIELD`, RAW 키)는 바꾸지 않는다. 매칭 필드가 서로 다른 쌍둥이는
  남는 1건의 매칭 결과를 함께 따른다.
- 저장(INSERT·UPDATE·변경없음 모두)한 dedup_key의 PENDING 결손은 같은 트랜잭션에서 `RESOLVED`(`BATCH`)로 닫는다.
- **저장돼 있던 거래가 이번 수집에서 단지 매칭에 실패하면 단지에서 떼어낸다**(2026-10-21 사용자 결정 D2, 164-B).
  결손 사유가 매칭 실패(`APARTMENT_NOT_FOUND`, `AMBIGUOUS_MATCH`, `REVIEW_REQUIRED`(226), 매처의 `INVALID_FIELD`: gap_key가 RAW 키가
  아닌 것)면
  같은 Chunk 트랜잭션에서 그 `dedup_key` 행을 삭제한 뒤 같은 키로 PENDING 결손을 기록한다. `apartment_id`가 NOT
  NULL이라 미매칭 거래를 행으로 둘 수 없고, 옛 연결을 남기면 같은 키가 저장 거래와 PENDING 결손에 동시에 남는다.
  수동 규칙이 SQL로 지워졌거나, 지운 규칙의 아파트로만 자동 매칭되거나(9.2), K-apt 주소가 바뀌어 도로명 키가 달라진
  경우다. 원장에는 결손(`gap`)으로만 센다(삭제 카운터는 없다). 정규화 결손(`PARSE_ERROR`, RAW 키 `INVALID_FIELD`)은
  매칭 실패가 아니라 행을 지우지 않는다(10.7, 사용자 결정 U1). 관리자가 규칙을 지우는 경로는 9.7이다.
- Writer 순서: UPSERT → 저장 키 결손 해결 → 매칭 실패 거래 행 삭제 → 결손 기록 → 원문 보관(207) → 원장 카운터. 모두 같은
  Chunk 트랜잭션이라 중간에 실패하면 전부 롤백된다. 제외(`Excluded`) 항목은 UPSERT·결손·떼어내기 대상이 아니다.
- 매칭 실패 거래로 `apartment` 행을 만들지 않는다. 거래마다 단지를 DB에서 조회하지 않는다(스냅샷만 쓴다).

### 10.6 원장 카운터와 오류 코드

- 카운터는 **마지막 실행 기준**이다(시작 시 0). Chunk 커밋과 같은 트랜잭션에서 더한다.
  - `fetched_count` = Reader가 내보낸 거래 수 = `matched_count + gap_count + excluded_count`
  - `excluded_count`: 제외 규칙에 걸린 거래 수(207). 저장·결손 없이 세기만 한다
  - `matched_count`: 저장 대상이 된 거래 수. 1건으로 합쳐진 쌍둥이 거래도 모두 센다
  - `inserted_count`/`updated_count`: `RETURNING` 기준. 합쳐진 쌍둥이 건·변경없음은 세지 않는다(Chunk 경계에 걸린 쌍둥이의 두 번째 쓰기는 변경없음)
  - `page_count`: 종료 시 Reader가 남긴 호출 페이지 수(조회 실패로 값이 없으면 0 유지)
- `last_error_code`: `EXTERNAL_API_FAILED`(실거래 API 예외), `DB_ERROR`, `UNKNOWN`. 분류·안전한 메시지 규칙은 8.5·8.7과 같다.
- 한 Partition이 실패해도 다른 Partition은 계속 실행되고 Job은 `FAILED`로 끝난다. 같은 runKey 재시작·고립 RUNNING은 162.

### 10.7 확인하지 못한 가정과 알려진 한계

- **미확인 가정**(실제 API 응답으로 확인하기 전, 공공데이터 키 승인 후 확인): `cdealDay` 형식 `yy.MM.dd`,
  실거래 API의 NODATA `resultCode=03`(K-apt API·공공데이터 공통 코드 기준), `aptDong`이 동 번호 문자열(앞뒤 공백 제거만 한다).
  다르면 `TradeNormalizer`·`AptTradeClient`를 고치고 이 절을 갱신한다. 207에서 더한 `jibun`·`buildYear` 필드명도 실제 응답으로
  확인하지 않았다(값이 없으면 원문·조회에 빠질 뿐 적재에는 영향 없음).
- 같은 단지·동·층·날짜에 면적을 소수 2자리로 반올림하면 같아지는 거래(예: 84.9612㎡·84.9588㎡)는 1건으로 합쳐진다(수용한 한계).
  남는 1건은 10.5 정렬 규칙으로 정해지며 나머지 쌍둥이의 가격·해제 정보는 저장되지 않는다.
- 한 Partition 응답을 모두 메모리에 올린다. 10,000건을 넘으면 경고 로그만 남긴다.
- 매칭 스냅샷 생성이 실패하면(예: 앞뒤 공백만 다른 수동 규칙이 서로 다른 단지를 가리킴, 9절·159 검토 m8) 거래가 있는
  Partition이 모두 `UNKNOWN`으로 실패한다.
- **저장된 거래 + 같은 키 `PARSE_ERROR`(2026-10-22 사용자 결정 U1)**: 이전에 저장된 거래가 다음 수집에서 같은 키로
  `PARSE_ERROR`(예: 가격 해석 실패)만 오면(같은 Partition에 정상 쌍둥이 없음, 10.5 흡수 대상 아님) 저장 행은 유지하고(지우지
  않는다) 같은 키의 PENDING 결손도 유지한다. 결손은 응답이 깨졌다는 신호로 남긴다. Writer·`TradeNormalizer` 동작은 바꾸지
  않았고, D2 떼어내기(10.5)는 매칭 실패에만 적용한다. 다음 수집에서 정상 값이 오면 UPSERT(변경없음 포함)와 같은 Chunk에서
  그 키의 결손이 `RESOLVED`(`BATCH`)로 닫힌다(10.5 기존 동작). 정합성 점검 I5는 이 경우(`PENDING`·`PARSE_ERROR`·같은 키
  저장 행)만 위반에서 뺀다(14.2).

## 11. 실거래 결손 재처리 (S15P31F104-161)

수동 매칭 규칙(207)이 추가되거나 매처·정규화 규칙(159·160)이 바뀌어도, 수집 범위(최근 N개월) 밖 월의 결손은 다시
수집되지 않아 PENDING으로 남는다. 재처리는 결손 `payload`만으로 다시 정규화·매칭해 이런 결손을 닫는다.
**공공데이터 API를 호출하지 않으며, 별도 수집 Job(세 번째 Job)을 만들지 않는다.**

### 11.1 실행 시점과 서비스 계약

| 실행 | 범위 | `resolved_by` |
| --- | --- | --- |
| TransactionSyncJob 마지막 Step `transactionGapReprocessStep`(Tasklet) | PENDING 실거래 결손 전체에서 같은 JobExecution의 수집 Partition이 기록·재관측한 결손을 뺀 것 | `BATCH` |
| 관리자 API(207)가 서비스 호출 | 단지(`aptSeq`), 단지+동(`aptSeq`·`aptDong`) 또는 결손 id 목록(제외 없음) | `ADMIN:{관리자 계정 id}` |

- 서비스: `TransactionGapReprocessor.reprocess(ReprocessScope scope, String resolvedBy): ReprocessResult`.
  범위는 `ReprocessScope.all()`, `byAptSeq(aptSeq)`(payload의 `aptSeq`, 앞뒤 공백 제거 후 비교),
  `byAptSeqAndDong(aptSeq, aptDong)`(207 동 규칙 적용 후, payload `aptDong`이 같은 결손만),
  `byGapIds(ids)`, `allExceptJobExecution(jobExecutionId)`(Job 마지막 Step 전용, 아래). `resolvedBy`가 `BATCH`·`ADMIN:{숫자}`(V38 CHECK 형식)가 아니면 `IllegalArgumentException`이고
  아무것도 처리하지 않는다. 관리자 REST API·화면은 207에서 만든다.
- **호출 조건: 호출자 트랜잭션 밖에서, 수동 규칙(`apartment_match_rule`)·아파트 등록을 커밋한 뒤 호출해야 한다.**
  묶음 트랜잭션은 `REQUIRES_NEW`라 별도 커넥션에서 매칭 스냅샷을 만든다. 호출자가 아직 커밋하지 않은 규칙은 보이지 않아
  오류 없이 해결 0건(대상 결손은 다시 실패로 `retry_count+1`)으로 끝난다. 호출자가 같은 트랜잭션에서 `ingest_gap` 행을
  잠갔다면 그 행은 `SKIP LOCKED`로 조용히 건너뛴다. 207은 "규칙 저장 트랜잭션 커밋 → 재처리 호출" 순서로 구현한다
  (예: 규칙 저장 서비스와 재처리 호출을 분리하거나 `@TransactionalEventListener(AFTER_COMMIT)`에서 호출).
- 호출 스레드의 활성 트랜잭션을 거부하는 가드(`TransactionSynchronizationManager.isActualTransactionActive()`)는 두지
  않았다. 마지막 Step의 Tasklet도 `ResourcelessTransactionManager` 트랜잭션 안에서 실행돼 이 값이 `true`라(확인함),
  가드를 두면 정상 경로인 Job 마지막 Step이 실패한다. 호출 조건은 문서·Javadoc 계약으로만 지킨다.
- 마지막 Step은 Manager Step(모든 Partition)이 성공했을 때만 실행된다. Partition이 하나라도 실패하면 실행되지 않고
  Job은 `FAILED`다. 재처리 Step이 실패해도 Job은 `FAILED`이며 이미 커밋된 묶음은 유지된다.
- Job 파라미터는 바뀌지 않았다. 재처리 Step은 수집 기간 밖 월의 결손도 대상으로 하므로 수집 기간과 무관하다(제외 대상은 아래).
- **자동 재처리의 제외 대상**: 마지막 Step은 `ReprocessScope.allExceptJobExecution(이 Step의 JobExecution id)`로
  호출해, 같은 실행의 수집 Partition이 방금 기록·재관측한 결손을 뺀다. SQL 조건은
  `NOT EXISTS (SELECT 1 FROM transaction_ingest_task t WHERE ingest_gap.task_type = 'TRANSACTION_INGEST' AND t.id = ingest_gap.task_id AND t.job_execution_id = :jobExecutionId)`다.
  수집이 결손을 재관측하면 `upsertPending`이 `task_id`를 그 실행 원장으로 바꾸므로 시각 비교 없이 정확하다. `task_id`가
  NULL이거나 다른 원장 유형(`APARTMENT_INGEST`·`GAP_REPROCESS`)인 결손은 빼지 않는다(`NOT IN`·`NOT (A AND B)`는
  NULL 때문에 행이 빠질 수 있어 `NOT EXISTS`를 쓴다). 이유: 그 결손은 같은 코드와 Job 시작 때 만든 매칭 스냅샷으로 방금
  매칭에 실패했으므로, 다시 돌려도 결과가 같고 `retry_count`만 오른다(재적재 후 실행마다 약 3만 건의 불필요한 UPDATE).
  관리자 호출(`all`·`byAptSeq`·`byGapIds`)은 아무것도 빼지 않는다.
- **한계**: Job 시작(매칭 스냅샷 생성) 뒤에 커밋된 수동 규칙·아파트는 이번 실행의 수집 결손에 반영되지 않고, 다음 수집
  실행(재관측 또는 그 실행의 마지막 Step)이나 관리자 재처리에서 반영된다. 실패한 JobExecution을 재시작하면 이전 실행에서
  이미 완료된 Partition의 원장은 `job_execution_id`가 이전 값이라 그 결손은 빠지지 않고 다시 시도된다(`retry_count`만 더
  오르고 정합성 문제는 없다).

### 11.2 대상

- `data_type='TRANSACTION'`이고 `status='PENDING'`인 결손. 사유(`APARTMENT_NOT_FOUND`, `AMBIGUOUS_MATCH`, `REVIEW_REQUIRED`,
  `INVALID_FIELD`, `PARSE_ERROR`)는 가리지 않는다.
- `RESOLVED`·`IGNORED`는 건드리지 않는다(IGNORED를 자동으로 되살리지 않는다). 결손 행을 삭제하지 않는다.
- 수동 규칙 삭제로 떼어낸 거래의 결손(9.7, `task_type`·`task_id` NULL)도 대상이다. payload에 단지명·도로명이 없어 같은 키의
  살아 있는 수동 규칙이 생겨야 해결된다. 붙어 있던 아파트의 `legal_dong_code`가 없어 payload에 `umdCd`가 없으면 규칙이
  있어도 `INVALID_FIELD`로 남고 그 월을 다시 수집해야 풀린다(9.7 예외).
- **아파트 결손(`data_type='APARTMENT'`)은 대상이 아니다.** payload에 기본정보·좌표가 없어 API를 다시 불러야 하므로,
  다음 ApartmentSyncJob이 그 단지를 저장하면 8.6의 자동 해결로 닫힌다.

### 11.3 처리 규칙

| 순서 | 내용 |
| --- | --- |
| 1 | 결손을 id 오름차순으로 **500건씩** 잠근다: `... WHERE data_type='TRANSACTION' AND status='PENDING' AND id > :직전 묶음 마지막 id ORDER BY id LIMIT 500 FOR UPDATE OF ingest_gap SKIP LOCKED`(Job 마지막 Step은 11.1의 제외 조건이 더 붙는다). 묶음 1개 = 트랜잭션 1개(`REQUIRES_NEW`, 호출자 트랜잭션과 무관) |
| 2 | 첫 묶음에서 매칭 스냅샷을 새로 만든다(아파트 1회 + 수동 규칙 1회 조회). 대상이 0건이면 만들지 않고 집계 0으로 끝난다 |
| 3 | payload → `AptTradeItem`(`TradePayloadReader`, 10.4의 17개 필드) → `TransactionSyncProcessor`(= 160의 `TradeNormalizer` + 159 `ApartmentMatcher`). 규칙을 복제하지 않는다 |
| 4 | 성공한 결손: 묶음 안 같은 dedup_key는 마지막 1건만 남겨 `apartment_transaction` UPSERT(10.5와 같은 SQL) → 결손을 **id로** `RESOLVED`, `resolved_at=now()`, `resolved_by` |
| 5 | 다시 실패한 결손: `PENDING` 유지, `retry_count+1`, `last_retried_at=now()`, `reason_code`·`reason_detail`·`matcher_version`을 이번 결과로 갱신(예: `APARTMENT_NOT_FOUND` → `AMBIGUOUS_MATCH`, 필드 오류는 `matcher_version` NULL) |
| 6 | 4·5를 같은 묶음 트랜잭션에서 커밋하고 다음 묶음으로 간다. 잠근 행 수가 500보다 적으면 끝낸다 |

- **id로 해결하는 이유**: `INVALID_FIELD`·`PARSE_ERROR` 결손은 `gap_key`가 `RAW:` 해시라, 정규화가 고쳐져 새
  dedup_key가 나오면 키가 달라진다. 키로 닫으면 이런 결손이 영영 닫히지 않는다.
- 다시 실패해도 `gap_key`·`payload`·`last_seen_at`·`task_type`·`task_id`는 바꾸지 않는다(관측 이력은 수집만 갱신한다).
  `RAW:` 결손이 이제는 dedup_key를 만들 수 있지만 여전히 매칭에 실패하면 `gap_key`는 `RAW:` 그대로다(11.6).
- 매칭 실패 거래로 `apartment` 행을 만들지 않는다.
- 묶음은 `id > 직전 묶음 마지막 id`로 이어 가므로 한 번의 실행에서 같은 결손을 두 번 처리하지 않는다(다시 실패해 PENDING으로
  남은 결손을 같은 실행에서 다시 집지 않는다).

### 11.4 원자성·동시성·오류

- 실거래 UPSERT와 결손 `RESOLVED`는 같은 트랜잭션이다. UPSERT가 실패하거나, UPSERT 뒤 결손 갱신(`RESOLVED`·재시도
  기록)이 실패하면 그 묶음 전체(실거래·결손 모두)가 롤백된다. UPSERT 없이 `RESOLVED`만 남는 경우는 없다.
- 묶음 처리 중 예외(DB 오류 등)가 나면 그 묶음을 롤백하고 **재처리를 멈춘다**(다음 묶음을 처리하지 않는다).
  Postgres는 오류가 난 트랜잭션을 더 쓸 수 없고, 원인을 모른 채 계속하지 않기 위해서다. 매칭 실패는 오류가 아니다.
- 잠긴 행(다른 재처리가 처리 중)은 기다리지 않고 건너뛴다(`SKIP LOCKED`). 자동·관리자 재처리가 겹쳐도 각 결손은 한 번만
  처리된다.
- **수집 Writer와 재처리가 동시에 돌면 교착(deadlock)이 날 수 있다.** 잠금 순서가 반대다: 수집 Writer는
  `apartment_transaction` UPSERT → `ingest_gap` 갱신, 재처리는 `ingest_gap` 잠금(`FOR UPDATE`) → `apartment_transaction`
  UPSERT. 같은 dedup_key·같은 결손을 서로 잡으면 PostgreSQL이 교착을 감지해 한쪽 트랜잭션을 롤백한다(SQLState `40P01`).
  롤백된 쪽은 그 Chunk·묶음 전체가 원상으로 돌아가므로 데이터는 손상되지 않는다. 다만 그 쪽 Step(수집 Partition 또는 재처리)은
  실패한다. Job 안에서는 재처리 Step이 Partition이 모두 끝난 뒤에 돌아 겹치지 않고, 겹치는 경우는 수집 Job 실행 중
  관리자 재처리(207)를 호출할 때다.
- **이월(162/207) 반영**: 207 관리자 API의 규칙 적용·삭제, 제외 생성·해제와 그 즉시 재처리는 `IngestJobRunner.runExclusive`
  잠금 안에서 실행하고, 적재 Job이 실행 중이면 `409 ADMIN_TRANSACTION_INGEST_RUNNING`으로 거부한다(15.5). 재처리 서비스 자체에는
  차단 장치가 없다.
- payload가 10.4 계약과 다르면(객체가 아님, 값이 문자열이 아님) 그 결손은 바꾸지 않고 건너뛰며 경고 로그에 결손 id만 남긴다.
- 묶음 오류 로그(`[batch-gap-reprocess] 결손 재처리 묶음 실패로 중단합니다`)에는 범위·`afterId`·묶음 크기·예외 클래스명·
  SQLState(원인 사슬에 있으면, 없으면 `-`)만 남긴다. 예외 메시지와 스택은 남기지 않는다. PostgreSQL 오류 Detail
  (`Failing row contains (...)`)에 payload·행 값이 담길 수 있어서다. 원인 분석은 SQLState와 DB 서버 로그로 한다.

### 11.5 결과 집계

`ReprocessResult(targeted, resolved, stillFailed, skipped, failedWithError, excluded)`. 별도 원장(실행 이력) 테이블은 두지 않는다.
`targeted = resolved + stillFailed + excluded + (payload를 읽지 못한 결손) + failedWithError`.

| 값 | 의미 |
| --- | --- |
| `targeted` | 잠가 처리를 시도한 결손 수(오류로 롤백된 묶음 포함) |
| `resolved` | `RESOLVED`로 닫은 수(커밋된 묶음만) |
| `stillFailed` | 다시 실패해 `retry_count`를 올린 수(커밋된 묶음만) |
| `skipped` | payload를 읽지 못한 결손 + id 범위에서 대상이 아니었던 id(없음·PENDING 아님·아파트 결손·다른 실행이 잠금 중·중단으로 도달 못함) |
| `failedWithError` | 롤백된 묶음의 결손 수. 0보다 크면 중단된 것이다. 잠금 조회 자체가 실패하면 1(`targeted`에는 더하지 않음) |
| `excluded` | 살아 있는 제외 규칙(207)에 걸려 매칭 전에 `IGNORED`(`exclusion_rule_id`, `resolved_by`=호출 처리자)로 닫은 수(커밋된 묶음만) |

- 로그: `[batch-gap-reprocess] 결손 재처리 종료: scope=…, resolvedBy=…, 대상=…, 해결=…, …`(결손 id 목록·payload는 남기지 않는다). 마지막 Step은 `scope=all(exceptJobExecution=N)`으로 남는다.
- 마지막 Step의 StepExecution: `readCount`=대상, `writeCount`=해결, `filterCount`=여전히 실패, `readSkipCount`=건너뜀,
  ExecutionContext `gapReprocess.{targeted,resolved,stillFailed,skipped,failedWithError,excluded}`. `failedWithError>0`이면
  Step은 예외로 `FAILED`(메시지에 집계만, 비밀값 없음).
- `transaction_ingest_task` 카운터는 수집분만 센다. 재처리 결과는 원장 카운터에 더하지 않는다.

### 11.6 payload 보관과 알려진 한계

- payload는 공공데이터 원문 필드만 담는다(개인정보·서비스 키 없음, 10.4). `RESOLVED`·`IGNORED` 행도 해결 이력으로 보관한다.
  보관 기간 정리는 운영 후 결정한다.
- 마지막 Step은 같은 실행이 수집한 결손을 빼므로(11.1), 매 실행 다시 관측되는 결손의 `retry_count`는 오르지 않는다.
  수집 범위 밖으로 밀려난 월의 결손처럼 이번 실행이 관측하지 않은 결손만 실행마다 재시도되어 `retry_count`가 1씩 오른다.
  `retry_count`는 "재처리 시도 횟수"이지 실패 심각도가 아니다.
- 다시 실패한 `RAW:` 결손이 이제 dedup_key를 만들 수 있게 됐다면, 다음 수집에서 같은 거래가 dedup_key `gap_key`로 새
  PENDING 행을 만들 수 있다(같은 거래의 PENDING 2행). 매칭에 성공하면 재처리가 둘 다 id로 닫는다(수집 Writer는 키가 같은
  행만 닫는다).
- `byAptSeq`는 `payload ->> 'aptSeq'`를 인덱스 없이 PENDING 실거래 결손 안에서 찾는다. 결손이 수만 건이어도
  상태 인덱스로 좁힌 뒤 비교하므로 관리자 단건 호출에는 충분하다고 보지만 실측은 하지 않았다(164).
- 결손이 수만 건일 때 마지막 Step 소요 시간은 실측 전이다(스펙 추정: 결손 4만 건 수십 초, 164에서 측정).
- 같은 묶음 안에서 두 결손이 같은 dedup_key로 해결되면 UPSERT는 마지막 값 1건이고 두 결손 모두 `RESOLVED`다.

## 12. 작업 실패·재실행 (S15P31F104-162)

- 코드: `batch/run/IngestJobRunner`(재시작·동시 실행 차단), `InterruptedExecutionRecovery`(기동 시 정리),
  `IngestTaskLedgerRepository.failRunningTasks`.
- 실행 경로(내부 API·스케줄)와 새 runKey 생성은 163이다. 163은 `IngestJobRunner`에 파이프라인 실행(`startPipeline`, 13.3)을
  추가했고 같은 잠금·검사를 쓴다. 재시작은 내부 API `POST /internal/v1/batch/jobs/{jobName}/restart`로 호출한다.

### 12.1 전제: 배치를 실행하는 인스턴스는 하나

기동 시 정리와 동시 실행 차단은 **같은 DB를 쓰며 배치를 실행하는 애플리케이션 프로세스가 하나**라는 전제다
(현재 운영 compose 기준). 두 번째 프로세스가 같은 DB로 기동하면, 그 프로세스의 기동 시 정리가 다른 프로세스에서
실행 중인 Job을 `FAILED`로 바꾸고 JVM 잠금도 서로 보지 못한다. 로컬에서 운영·공용 DB에 붙은 서버를 하나 더 띄우는 것도
같은 문제다. 인스턴스를 늘리기로 하면 DB 잠금(잠금 테이블 등)과 시간 기준 고립 판정을 먼저 만든다.
`demoseed`처럼 `ApplicationRunner`에서 컨텍스트를 닫는 단발 실행은 기동 완료 이벤트가
발생하지 않아 정리가 돌지 않는다.

### 12.2 재시작 `IngestJobRunner.restart(jobName, runKey): RunResult`

| 상황 | `status` | `jobExecutionId` |
| --- | --- | --- |
| Job 이름이 `apartmentSyncJob`·`transactionSyncJob`이 아님, runKey 없음 | `INVALID` | null |
| 그 Job 이름·runKey의 실행 기록 없음(Batch 메타를 지운 경우 포함) | `NOT_FOUND` | null |
| 같은 runKey로 파라미터(기간)가 다른 `transactionSyncJob` 실행이 둘 이상 | `INVALID` | null |
| 마지막 실행 `COMPLETED` | `ALREADY_COMPLETED`(새 runKey로 실행한다) | 완료된 실행. 등록 단계에서 Spring Batch가 거절한 경우(`JobInstanceAlreadyCompleteException`)는 null |
| 마지막 실행이 실행 중, 또는 두 적재 Job 중 하나가 실행 중 | `ALREADY_RUNNING` | 실행 중인 실행. 파이프라인이 두 Job 사이를 기다리는 중이거나 등록 단계에서 거절된 경우(`JobExecutionAlreadyRunningException`)는 **null** |
| 마지막 실행 `ABANDONED`·`UNKNOWN`, 파라미터 검증 실패 | `INVALID` | null |
| 마지막 실행 `FAILED`·`STOPPED` | `STARTED` | 새 실행 |

- 같은 JobParameters(= 같은 JobInstance)로 다시 실행한다. `transactionSyncJob`은 `fromYm`·`toYm`도 이전 값 그대로다.
- **완료 Partition 건너뛰기는 Spring Batch 재시작에 맡긴다.** Partition 이름이 결정적(`lawd-{lawdCode}`,
  `{lawdCode}_{dealYm}`)이라 이전 실행에서 `COMPLETED`인 작업자 Step은 다시 만들지 않고, 실패·미실행 Partition만 처음부터
  다시 처리한다(Reader는 상태를 저장하지 않는다. 이미 커밋된 행은 UPSERT 멱등성으로 변경없음이 된다). 원장을 보고 따로
  건너뛰지 않으며, 커밋된 실거래·아파트 행을 지우지 않는다.
- 실거래 Job의 Partition이 모두 성공하고 마지막 결손 재처리 Step(11절)만 실패했다면, 재시작은 Partition을 건너뛰고
  재처리 Step만 다시 실행한다. 이때 이전 실행의 Partition이 기록한 결손은 "이번 실행의 수집 결손"이 아니므로 재처리
  대상에 들어간다(11.1, `retry_count`만 오를 수 있다).
- `STARTED`는 실행을 등록했다는 뜻이다. Job은 전용 스레드(`ingest-job-*`)에서 진행되고 `restart`는 바로 돌아온다.
  결과는 Batch 메타와 원장으로 확인한다.
- Partition 목록은 재시작 시점의 `batch.ingest.lawd-codes`로 다시 만든다. 재시작 전에 설정을 바꾸지 않는다
  (추가한 지역은 새 Partition으로 실행되고, 뺀 지역의 실패 Partition은 다시 실행되지 않는다).

### 12.3 원장과 카운터(마지막 실행 기준)

- 다시 실행된 Partition의 원장은 리스너 규칙(5절)대로 같은 행을 `RUNNING`으로 돌리고 `retry_count+1`, 카운터·
  `page_count`를 0부터 다시 센다. `job_execution_id`는 재시작 실행 id로 바뀐다. 건너뛴 Partition의 `DONE` 원장은
  바뀌지 않는다(`updated_at` 포함).
- 카운터는 **"이 runKey가 실제로 넣은 행 수"가 아니라 "마지막 실행이 한 일"**이다. 예: 1,350건 Partition이 두 번째
  Chunk 쓰기에서 실패하면 첫 Chunk 1,000행은 커밋돼 있다. 재시작하면 1,350건을 처음부터 다시 읽어 원장은
  `fetched=1350, matched=1350, inserted=350, updated=0, retry_count=1`이다(1,000건은 변경없음). 실거래 행은 1,350행이다.
- 결손도 같은 `gap_key`로 다시 관측돼 PENDING 행이 늘지 않는다(`last_seen_at`만 갱신, 원장 `gap_count`는 재관측 수).
- **원장 종료 기록이 실패할 때**(164-D 수정): Worker Step이 끝날 때 원장 `DONE`/`FAILED` 기록이 DB 오류로 실패하면 리스너가
  StepExecution을 `FAILED`로 바꾸고(예외는 실패 목록에 넣는다) 원장을 `FAILED`·`last_error_code='DB_ERROR'`로 한 번 더
  기록해 본다. Spring Batch 5.2.6 `AbstractStep`은 afterStep 뒤 StepExecution을 저장하므로 이 상태가 남아 Manager Step·Job이
  `FAILED`가 되고, 원인을 해결한 뒤 같은 runKey로 `restart`하면 그 Partition만 다시 실행된다. 재기록까지 실패하면 원장은
  `RUNNING`으로 남지만 Job이 `FAILED`라 `restart`로 복구된다(그 사이 점검 SQL I4 위반으로 보인다). 로그는 예외 클래스와
  SQLState만 남긴다.

### 12.4 기동 시 정리 `InterruptedExecutionRecovery`

`ApplicationReadyEvent`에서 `IngestJobRunner`와 같은 잠금을 잡고 한 번 실행한다.

1. `apartmentSyncJob`·`transactionSyncJob`의 `STARTING`·`STARTED`·`STOPPING` 실행을 찾는다
   (`JobExplorer.findRunningJobExecutions`). 이 JVM이 이미 등록한 실행은 건너뛴다.
2. 그 실행의 runKey로 아파트·실거래 원장의 `RUNNING` 행을 `FAILED`, `last_error_code='INTERRUPTED'`,
   `finished_at`=정리 시각으로 바꾼다(카운터·`retry_count`는 그대로).
3. 실행 중 상태인 Step 실행과 Job 실행을 `FAILED`, ExitStatus `FAILED`(`exit_message`에 `interrupted by restart`),
   `end_time`=정리 시각으로 바꾼다.
4. 정리 건수를 남긴다: `[batch-recovery] 중단된 실행을 FAILED로 정리 · job=… · jobExecutionId=… · runKey=…`,
   `[batch-recovery] 기동 시 중단 실행 정리 · 실행 N건 · Step 실행 N건 · 원장 N건`.

- 바꾸지 않는 것: 다른 Job 이름의 실행, `COMPLETED`·`FAILED`·`STOPPED` 실행, `DONE`·`PENDING`·`FAILED` 원장,
  실행 중 실행과 runKey가 다른 `RUNNING` 원장.
- 시간 기준(예: 30분 이상 갱신 없음)은 쓰지 않는다. 아파트 Job의 Chunk(1,000건, 외부 호출 포함 최대 십수 분)와 겹쳐 오판할 수
  있고, 12.1 전제에서는 기동 시점에 실행 중인 배치가 있을 수 없다.
- 원장을 먼저, 메타를 나중에 바꾼다. 도중에 실패하면 메타가 실행 중으로 남아 다음 기동에서 다시 정리된다.
  정리 실패는 `[batch-recovery] 기동 시 중단 실행 정리 실패, 원인 해결 후 재기동이 필요합니다 · {예외 클래스} · sqlState={SQLState}`
  오류 로그만 남기고 기동은 계속한다(이때 재시작은 `ALREADY_RUNNING`으로 거절된다).
- **메타가 실행 중(`STARTING`·`STARTED`·`STOPPING`)으로 고착되면 재기동으로만 푼다.** 기동 시 정리가 실패했거나, Job의
  마지막 메타 갱신이 DB 오류로 실패해 실행이 끝났는데도 메타가 실행 중으로 남은 경우다. 이때 `restart`·새 파이프라인은
  `ALREADY_RUNNING`이고, 진행 중인 파이프라인은 그 실행이 끝나기를 계속 기다린다. 확인: `/status`의 `latestRun`이 오래
  `finishedAt=null`이고 원장 `finished_at`·`updated_at`이 더 이상 바뀌지 않으며 서버 로그에 진행 로그가 없다. 조치: DB 원인을
  해결한 뒤 애플리케이션을 재기동하면 기동 시 정리가 그 실행을 `FAILED`·원장을 `INTERRUPTED`로 바꾸고, 그 뒤 `restart`한다.
  Batch 메타를 SQL로 직접 고치지 않는다.
- 정리 후 그 runKey는 `restart`로 이어서 실행한다.
- 원장 `last_error_code` 값에 `INTERRUPTED`(서버 중단으로 정리됨)가 추가된다(10.6의 `EXTERNAL_API_FAILED`·`DB_ERROR`·`UNKNOWN`과 함께).
- 226 재연결 이력(2026-10-26): 같은 잠금 안에서 `RUNNING`으로 남은 `transaction_relink_history`를 끝낸다. 무엇이든 커밋했으면(`rule_changed`,
  `last_transaction_id > 0`, `transactions_done`) `PARTIAL`, 아니면 `FAILED`이고 `last_error='INTERRUPTED'`, `finished_at`=정리 시각이다. 재연결은
  잠금을 쥔 채 끝까지 실행하므로 잠금을 잡은 시점의 `RUNNING` 이력은 모두 중단된 것이다. 재시도(16.4)로 이어서 실행한다. 로그
  `[batch-recovery] 중단된 재연결 이력을 정리 · historyIds=[…]`, 요약 로그에 `재연결 이력 N건`.

### 12.5 동시 실행 차단

- 두 적재 Job은 **합쳐서** 한 번에 하나만 실행한다. 실거래 Job은 시작할 때 아파트 매칭 스냅샷을 만들어, 아파트 동기화가
  도는 중이면 반쯤 갱신된 아파트로 매칭하기 때문이다.
- `IngestJobRunner`는 JVM 잠금(`ReentrantLock`)을 잡고 `JobExplorer.findRunningJobExecutions`로 두 Job의 실행 중
  실행을 확인한 뒤, 없으면 실행을 등록(JobExecution 저장)하고 잠금을 푼다. 검사만으로는 두 요청이 동시에 "실행 중 없음"을
  볼 수 있어 검사부터 등록까지를 같은 잠금 안에서 한다. 실행 중이면 기다리지 않고 `ALREADY_RUNNING`을 돌려준다.
- `IngestJobRunner`를 거치지 않고 `JobLauncher`로 직접 실행하면 차단되지 않는다. 운영 실행 경로(163)는 반드시
  `IngestJobRunner`를 쓴다(테스트는 실패 실행을 만들 때만 `JobLauncher`를 직접 쓴다).
- `runExclusive(Supplier)`(238): 적재 Job과 겹치면 안 되는 작업(아파트 병합)을 같은 잠금 안에서 실행한다. 잠금을 잡은 뒤 적재 Job이
  실행 중이거나 파이프라인(두 Job 사이 대기 포함)이 진행 중이면 작업을 부르지 않고 `IngestJobRunningException`을 던진다(병합 API는
  409). 작업이 끝날 때까지(트랜잭션 커밋 포함) 새 실행·재시작은 잠금을 기다린다. 인스턴스 하나 전제(12.1)는 같다.
  207 관리자 실거래 변경 API(규칙 적용·삭제, 제외 생성·해제)와 226 재연결(16.3)도 같은 잠금을 쓴다(15.5).
  223 수동 등록·전환·별개 확정·수동 단지 삭제·이관(8.9, 2026-10-26 검토)도 같은 잠금을 쓰고 실행 중이면 409
  `ADMIN_APARTMENT_INGEST_RUNNING`이다. 이관은 잠금을 쥔 채 226 엔진을 부르므로 엔진의 `runExclusive`는 같은 스레드에서 재진입한다.
  226부터 `runExclusive`는 잠금을 기다리지 않는다(`tryLock`): 다른 스레드가 쥐고 있으면(다른 관리자 변경 실행 중, Job 등록 중) 바로
  `IngestJobRunningException`이라 관리자 변경끼리도 한 번에 하나만 실행되고 뒤 요청은 409다. 같은 스레드의 중첩 호출은 재진입한다.
  실행·재시작·파이프라인 등록(`lock()`)은 관리자 변경이 끝날 때까지 기다린다.
- `startTransactionRecollect(lawdCodes, fromYm, toYm, trigger)`(207): 새 runKey로 지정 구·기간만 실거래 Job을 같은 잠금·검사로
  등록한다(아파트 Job 없음, 15.6). 관리자 요청이라 `runExclusive`처럼 잠금을 기다리지 않는다(`tryLock`, 2026-10-26): 다른 스레드가 쥐고 있으면
  (다른 관리자 변경·실행 등록 중) 바로 `ALREADY_RUNNING`(jobExecutionId null, API 409)이다. 실패는 원인(`InvalidCause`: `PERIOD`, `LAWD_CODES`,
  `RUN_KEY_EXHAUSTED`, `JOB_NOT_REGISTERED`, `LAUNCH_REJECTED`)을 함께 돌려준다.

### 12.6 확인 절차와 알려진 한계

- 수동 확인(로컬): 실거래 Job을 2개월 범위로 실행하다 프로세스를 강제 종료하고 재기동해, 로그의 정리 건수와
  `restart` 후 원장(`retry_count`, 카운터)·실거래 행 수를 확인한다(162에서는 실행 경로가 없어 미실시. 163 이후 내부 API 파이프라인·`restart`로 할 수 있으나 아직 하지 않았다).
- Job 중지(stop) 명령은 없다. `STOPPED` 재시작 분기는 Spring Batch 상태 규칙을 따르기 위한 것이다.
- Batch 메타를 보존 기간 후 정리하면(6절) 그 runKey는 `NOT_FOUND`가 된다. 원장은 남는다.
- runKey 조회는 Batch 메타 테이블(`BATCH_JOB_EXECUTION_PARAMS`, 기본 접두사 `BATCH_`)을 직접 읽는다.
  `spring.batch.jdbc.table-prefix`를 바꾸면 `BatchMetadataQueryRepository`도 바꿔야 한다.

## 13. 실행·스케줄·갱신 상태 (S15P31F104-163)

- 코드: `batch/run/IngestJobRunner.startPipeline`(파이프라인), `RunKeyGenerator`, `IngestPipelineExecutor`,
  `IngestScheduler`, `batch/web/BatchInternalController`(+ `BatchInternalAuthenticationFilter`,
  `batch/config/BatchInternalSecurityConfiguration`), `batch/status/IngestStatusQueryService`. 설정은 `BatchRunProperties`
  (`batch.schedule.*`, `batch.internal-token`).
- 옛 `dataload`·`dataload-tx` 프로필 적재기(`ApartmentDataLoadRunner`·`ApartmentDataLoadService`·
  `ApartmentTransactionDataLoadRunner`·`ApartmentTransactionDataLoadService`)와 `dataload.sigungu-codes`·
  `deal-year-months`·`dry-run` 설정을 지웠다. 그 프로필로 기동해도 적재기가 없어 아무것도 적재하지 않는다. API 클라이언트·
  공용 매퍼와 `dataload.request-delay-ms`·타임아웃 설정은 남는다.

### 13.1 실행 위치와 전제

- 배치는 **백엔드 앱(`app` 컨테이너) 안에서** 돈다. 같은 이미지로 배치 컨테이너를 따로 띄우지 않는다. 같은 앱이라
  기존 스케줄러(FCM 테스트 푸시, STT outbox·정리·감시, 스터디 일정 알림, 챗봇 답변 복구)와 Kafka STT 리스너가 2벌로 돈다.
- API 서버(= 배치 인스턴스)는 1대라는 12.1 전제를 그대로 쓴다. 서버를 늘리기로 하면 먼저 배치 전용 진입점을 분리한다
  (Ask First).
- 기동 시 Job을 자동 실행하지 않는다(`spring.batch.job.enabled=false`). 정기 실행 시각이나 수동 호출로만 실행한다.

### 13.2 runKey 생성 `RunKeyGenerator`

- 형식 `yyyyMMdd_NNN`, 날짜는 **Asia/Seoul**. 그날 두 원장(`apartment_ingest_task`, `transaction_ingest_task`)과
  Batch 메타(`BATCH_JOB_EXECUTION_PARAMS`의 `runKey`)에서 가장 큰 번호 + 1이다. Partition 전에 실패한 실행은 메타에만
  남으므로 둘 다 본다.
- 생성은 `IngestJobRunner` 잠금 안에서 한다. 같은 날 두 번째 실행은 `_002`다. 하루 999회까지다(원장 CHECK·Job 검증과
  같음). 넘으면 `INVALID`다.
- 한 파이프라인은 두 Job에 **같은 runKey**를 쓴다. JobInstance는 Job 이름이 달라 겹치지 않는다.

### 13.3 파이프라인 `IngestJobRunner.startPipeline(fromYm, toYm, trigger): PipelineResult`

요청 스레드는 아래 판정 뒤 파이프라인 전용 단일 스레드(`ingest-pipeline-*`)에 후속 작업을 등록하고, 아파트 Job을 등록한 뒤
바로 돌아온다. 아파트 Job 종료 대기와 실거래 Job 실행은 그 스레드에서 한다. 후속 작업 등록을 아파트 Job 등록보다 먼저 해서,
실행기가 거절하면 아무것도 실행하지 않는다.

| 판정(순서대로) | `status` | 실행 |
| --- | --- | --- |
| 기간이 160 실거래 파라미터 검증(`yyyyMM`, `fromYm ≤ toYm ≤ 이번 달`, `≥ 200601`, `≤ max-months`)에 맞지 않음 | `INVALID` | 없음 |
| 적재 Job이 실행 중이거나 파이프라인이 진행 중(두 Job 사이 대기 포함) | `ALREADY_RUNNING` | 없음 |
| 파이프라인 실행기가 등록을 거절함(서버 종료 중, 163 m5) | `INVALID`(400, 메시지 "서버가 종료 중이라…") | 없음 |
| 아파트 Job 등록 거절(이미 실행 중, 파라미터 오류 등) | `ALREADY_RUNNING`·`INVALID` | 없음 |
| 아파트 Job 등록 | `STARTED`(runKey, 아파트 jobExecutionId) | 아래 순서로 진행 |

아파트 Job이 끝난 뒤:

| 아파트 Job 결과 | 실거래 Job(`runKey`, `fromYm`, `toYm`) |
| --- | --- |
| `COMPLETED` | 실행 |
| `FAILED`, 완료된 아파트 Partition이 1개 이상(일부만 실패) | 실행. 경고 로그 `[batch-pipeline] 아파트 Job 실패 Partition이 있지만 실거래 Job을 실행합니다 · runKey=… · 실패 Partition=[lawd-11650]` |
| `FAILED`, 완료된 아파트 Partition이 0개(모든 Partition 실패, Partition 단계 전 실패 포함) | 실행하지 않음(2026-10-21 사용자 결정 D3). 경고 로그 `[batch-pipeline] 아파트 Job의 모든 Partition이 실패해 실거래 Job을 실행하지 않습니다` |
| `STOPPED`·`ABANDONED`·`UNKNOWN` | 실행하지 않음(경고 로그) |

- 아파트 일부 실패여도 실거래를 갱신한다(2026-10-21 승인). 아파트는 구별로 커밋되므로 실패한 구는 이전 단지 데이터로
  매칭된다. 그 구의 신규 단지 반영만 하루 늦다. 실패한 아파트 Partition은 같은 runKey로 `restart`한다(12.2).
- 모든 아파트 Partition이 실패한 날(키 누락·K-apt 전면 장애 등)은 실거래 API 호출만 쓰지 않도록 실거래를 건너뛴다.
  **조치: 원인(키 등)을 고친 뒤 `restart` 없이 새 파이프라인만 실행한다**(`POST /internal/v1/batch/pipelines`, 아파트·실거래가
  새 runKey로 함께 돈다). 실패한 runKey의 아파트 Job을 `restart`한 뒤 새 파이프라인을 또 돌리면 아파트 Job이 두 번 돌아
  기본정보·상세 API 일 한도(10,000회, 13.4 호출량)를 넘을 수 있다. 그 runKey의 실거래 실행 기록은 없어 실거래 `restart`는
  `NOT_FOUND`다. 실패한 runKey의 아파트 원장·실행은 `FAILED`로 남는다(정상, 점검 SQL I3·I4 위반 아님).
- 대기 중 Batch 메타 조회(`jobExplorer`)가 실패하면(일시 DB 오류 등) 끝난 것으로 보지 않고 같은 간격(2초)으로 다시 조회한다
  (163 m1). 로그는 `[batch-pipeline] 실행 상태 조회 실패, 다시 조회합니다 · … · 연속 n회 · {예외 클래스} · sqlState=…`이며
  첫 실패와 이후 30회마다 1줄, 복구되면 1줄이다. DB가 계속 안 되면 파이프라인은 기다린다(12.4 메타 고착과 같은 조치).
- 실거래 Job 등록 직전에 실행 중 검사를 다시 한다. 다른 적재 Job이 실행 중이면 실거래를 건너뛰고 경고 로그를 남긴다.
- 파이프라인이 진행 중인 동안에는 `restart`도 `ALREADY_RUNNING`이다(12.2 표에 더해지는 경우).
- `trigger`(`SCHEDULE`·`MANUAL`)는 로그 구분용이며 JobParameters에 넣지 않는다.

### 13.4 정기 실행 `IngestScheduler`

- `batch.schedule.enabled=true`일 때만 빈이 생긴다(기본 `false`). `SchedulingConfigurer`로 cron 작업을 등록하며, cron은
  `BatchRunProperties`의 정규화된 `batch.schedule.cron`(빈 값이면 `0 0 4 * * *`), 시간대는 Asia/Seoul이다.
  `BATCH_SCHEDULE_CRON=`(빈 값)으로 켜도 기동이 실패하지 않는다(163 m3, 이전 `@Scheduled` placeholder 방식은 기동 실패).
  cron 형식이 틀리면 기동이 실패한다.
- 기간: `toYm` = 이번 달(Asia/Seoul), `fromYm` = 이번 달 − (`recent-months` − 1). 기본 3개월이다.
  예: 2026-10-22 04:00 → `202608~202610`, 2027-01-05 → `202611~202701`. 아파트 Job도 매일 실행한다(2026-10-21 승인).
- 이전 실행이 진행 중이면 이번 회차를 건너뛰고 `[batch-schedule] 이전 실행이 진행 중이라 이번 회차를 건너뜁니다` 경고만
  남긴다. 예외도 스케줄러 밖으로 던지지 않는다(오류 로그).
- 호출량: 아파트 Job은 매일 기본·상세 약 6,800회(`AptBasisInfoServiceV5` 일 한도 10,000. V4 기준 값이며 V5 한도는 포털에서 다시 확인한다)를 쓴다. 한도에 걸리는 것이
  실측되면 아파트 Job만 주 1회로 나누는 것을 검토한다(Ask First).

| 환경변수 | 속성 | 기본 | 설명 |
| --- | --- | --- | --- |
| `BATCH_SCHEDULE_ENABLED` | `batch.schedule.enabled` | `false` | 정기 실행. 재적재(13.7) 뒤에 켠다 |
| `BATCH_SCHEDULE_CRON` | `batch.schedule.cron` | `0 0 4 * * *` | Asia/Seoul. 빈 값이면 기본값 |
| `BATCH_SCHEDULE_RECENT_MONTHS` | `batch.schedule.recent-months` | `3` | 1 이상, 이번 달 포함 |
| `BATCH_INTERNAL_TOKEN` | `batch.internal-token` | 빈 값 | 내부 배치 API Token. 비면 모든 요청 401 |
| `PUBLIC_DATA_SERVICE_KEY` | `public-data.service-key` | 빈 값 | 운영 필수. 운영 compose `app`에 전달한다. 비면 아파트 Partition이 모두 실패하고 파이프라인은 실거래 Job을 실행하지 않는다(13.3 D3). `/status`는 `apartmentStatus=FAILED`·`transactionStatus=null`이다(13.6). 키를 채워 재기동한 뒤 `restart` 없이 새 파이프라인만 실행한다(13.3) |
| `KAKAO_REST_API_KEY` | `kakao.rest-api-key` | 빈 값 | 기존 키(좌표 조회) |

### 13.5 내부 배치 API(요약)

상세 계약은 `docs/API.md`의 "내부 배치 적재 API"다. 프론트엔드·사용자용이 아니다.

| Method | URI | 성공 | 실패 |
| --- | --- | --- | --- |
| `POST` | `/internal/v1/batch/pipelines` `{fromYm, toYm}` | 202 `{runKey, status: STARTED}` | 409 `ALREADY_RUNNING`(`jobExecutionId`는 null일 수 있다), 400(기간 오류, 그날 runKey 999개 소진, 서버 종료 중 거절), 401 |
| `POST` | `/internal/v1/batch/jobs/{jobName}/restart` `{runKey}` | 202 | 409 `ALREADY_RUNNING`·`ALREADY_COMPLETED`(`jobExecutionId`는 null일 수 있다, 12.2), 404 `NOT_FOUND`, 400 `INVALID`, 401 |
| `GET` | `/internal/v1/batch/status?lawdCode=` | 200 수집 상태(13.6) | 400, 401 |
| `POST` | `/internal/v1/batch/apt-seq-geocodes/backfill` `{target, limit, retryFailed}` | 200 처리·상태별 수·`remaining`(동기, 17.6) | 400(`target`·`limit` 1~1000), 401, 409 `BATCH_APT_SEQ_GEOCODE_ALREADY_RUNNING` |
| `GET` | `/internal/v1/batch/apt-seq-geocodes/calibration` | 200 보정 집계(주소·단지명 없음, 17.6) | 401 |

- 인증은 `Authorization: Bearer {BATCH_INTERNAL_TOKEN}`만 허용한다. 사용자 Access Token은 검증하지 않고 401이다.
  `BATCH_INTERNAL_TOKEN`이 비면 앱은 정상 기동하고(경고 로그 1회) 모든 내부 배치 요청이 401이다. Token 값과
  Authorization 헤더는 로그·응답에 남기지 않는다.
- 노출 범위(2026-10-21 확인): 운영 nginx(`infra/nginx/ssabangpalbang.conf`)는 `/api/`, OAuth 콜백, `/actuator/health`,
  `/ws`만 백엔드로 프록시하고 나머지는 404다. `app` 포트는 `127.0.0.1:8080`에만 묶여 있다. 같은 compose 네트워크의 `ai`
  컨테이너는 `app:8080`에 닿을 수 있으나 배치 Token이 없다.
- 서버에서 호출하는 예. Token은 셸 환경변수로만 넘기고 명령 기록·문서에 값을 남기지 않는다.

  ```bash
  curl -sS -X POST http://127.0.0.1:8080/internal/v1/batch/pipelines \
    -H "Authorization: Bearer ${BATCH_INTERNAL_TOKEN}" -H "Content-Type: application/json" \
    -d '{"fromYm":"202609","toYm":"202610"}'
  curl -sS http://127.0.0.1:8080/internal/v1/batch/status -H "Authorization: Bearer ${BATCH_INTERNAL_TOKEN}"
  ```

### 13.6 수집 상태 `IngestStatusQueryService.getStatus(lawdCode)` (BE-005 제공)

| 필드 | 계산 | 비고 |
| --- | --- | --- |
| `latestDealDate` | `max(apartment_transaction.deal_date)`, `is_canceled = false`만 | 없으면 null |
| `coveredFromYm`·`coveredToYm` | `DONE` 실거래 원장의 `min(deal_ym)`·`max(deal_ym)` | 지역 필터와 무관. 없으면 null |
| `lastSuccessByLawdMonth[]` | `DONE` 실거래 원장의 `(lawd_code, deal_ym)`별 `max(finished_at)` | `lawdCode`로 거른다. 지역·월 오름차순 |
| `latestRun` | 적재 Job 실행에 쓰인 **가장 큰 runKey** 기준(runKey는 문자열 순서 = 생성 순서) | 실행 기록이 없으면 null. 어제 runKey를 오늘 `restart`해도 오늘 runKey가 보인다(163 m7) |
| `latestRun.apartmentStatus`·`transactionStatus` | 그 runKey의 Job별 마지막 실행 `BatchStatus` | 실행이 없으면 null(시작 전·건너뜀) |
| `latestRun.failedPartitions` | 그 runKey의 `FAILED` 원장 수(아파트 + 실거래) | 재시작으로 `DONE`이 되면 줄어든다 |
| `latestRun.startedAt`·`finishedAt` | 그 runKey 실행들의 첫 시작 시각·마지막 종료 시각 | 실행 중인 Job이 있으면 `finishedAt` null |
| `pendingGaps` | `ingest_gap` `PENDING`의 `reason_code`별 건수(아파트·실거래) | 사유 코드 오름차순 |

- **실패한 실행은 마지막 성공 시각을 바꾸지 않는다.** `DONE` 원장만 보므로 마지막 실행이 실패해도 지역·월별 값은 이전
  성공 값이고, 실패 정보는 `latestRun`에 담긴다.
- 시각은 모두 Asia/Seoul 오프셋이다. `latestRun` 시각은 Batch 메타(`TIMESTAMP`, JVM 기본 시간대로 기록)를 JVM 기본
  시간대로 해석한다(운영 `app`은 `TZ=Asia/Seoul`).
- **`/status` 해석(운영)**:
  - `latestRun.finishedAt`이 null이면 그 runKey의 Job이 실행 중이다. 파이프라인이 두 Job 사이(아파트 종료 직후, 실거래
    등록 전 몇 초)이면 `finishedAt`은 아파트 종료 시각, `transactionStatus`는 null이다.
  - `apartmentStatus`가 `FAILED`이고 `transactionStatus`가 null이며 `finishedAt`이 채워져 있으면 아파트 Partition이 모두
    실패해 실거래를 건너뛴 것이다(13.3 D3). 원장 `apartment_ingest_task.last_error_code`로 원인을 본다.
  - 위 경우(아파트 Partition 모두 실패·실거래 건너뜀)는 `restart`하지 않고 원인을 고친 뒤 새 파이프라인만 실행한다(13.3).
  - 그 밖에 `failedPartitions` > 0이면 같은 runKey로 `restart`한다(12.2). 재시작이 성공하면 줄어든다.
  - 오래 `finishedAt=null`인데 원장 `updated_at`이 바뀌지 않으면 메타 고착을 의심한다(12.4, 재기동으로 정리).
  - `latestRun`은 가장 큰 runKey만 보여 준다. 이전 runKey의 재시작 결과는 원장(`*_ingest_task`의 그 runKey)으로 본다.
- 사용자 화면용 REST API(`/api/v1/...`)는 만들지 않았다. BE-005(S15P31F104-22)가 이 서비스를 주입해 쓴다. 다른 필드·형식이
  필요하면 Ask First다.
- BE-005(S15P31F104-22)는 아파트 상세 응답 `transactionDataStatus`로 시군구별 상태를 보여 준다
  (`apartment/service/TransactionDataStatusService`, 계약은 `docs/API.md` "아파트 상세 조회"). 수집 대상 기간은 이 절의
  `coveredFromYm~coveredToYm`을 쓰고, 지역·월별 성공·실패는 같은 원장을 시군구로 걸러 본다. 이 서비스의 응답 형식은 바꾸지 않았다.

### 13.7 재적재 운영 절차(runbook)

7절(정리 SQL)과 함께 본다. **정리 SQL 전에는 파이프라인·스케줄을 실행하지 않는다.** 정리 SQL은 사람이 실행하며
코드·마이그레이션에서 자동 실행하지 않는다.

1. **스케줄 끈 채 배포**: 서버 `.env.prod`의 `BATCH_SCHEDULE_ENABLED`를 비우거나 `false`로 두고, `BATCH_INTERNAL_TOKEN`
   (충분히 긴 임의 값), `PUBLIC_DATA_SERVICE_KEY`, `KAKAO_REST_API_KEY`를 채운 뒤 V38~V40·V69~V73와 match-v2 매처(226)가 함께 포함된 버전을
   배포한다(7절 1단계).
   기동 로그에 `[batch-schedule] 적재 정기 실행 켜짐`이 **없는지** 확인한다.
   `PUBLIC_DATA_SERVICE_KEY`가 비면 파이프라인의 아파트 Partition이 모두 실패해 실거래는 실행되지 않는다(13.3 D3). 키를 채워 재기동한 뒤 `restart` 없이 새 파이프라인만 실행한다(13.3).
2. **재적재 기간 기록**: 정리 전에 기존 범위를 남긴다(`SELECT min(deal_date), max(deal_date) FROM apartment_transaction;`).
   `fromYm`은 이 최소 계약월, `toYm`은 이번 달로 정한다(최대 240개월. 넘으면 기간을 나눠 여러 번 실행한다).
3. **백업·사전 확인·정리 SQL**: 7절 2~4단계를 그대로 실행한다.
4. **전체 기간 파이프라인 실행**: `POST /internal/v1/batch/pipelines` `{"fromYm":"…","toYm":"…"}` → 202와 runKey를 기록한다.
   409면 실행 중인 작업이 끝난 뒤 다시 요청한다.
5. **진행·결과 확인**: `GET /internal/v1/batch/status`의 `latestRun`이 그 runKey이고 `finishedAt`이 채워질 때까지 기다린다.
   `apartmentStatus`·`transactionStatus`가 `FAILED`면 `POST /internal/v1/batch/jobs/{jobName}/restart` `{"runKey":"…"}`로
   실패 Partition만 다시 실행한다. 단 `apartmentStatus=FAILED`이고 `transactionStatus=null`(아파트 Partition 모두 실패,
   13.3)이면 `restart`하지 않고 원인을 고친 뒤 4단계 파이프라인을 새로 실행한다. 이어서 7절 6단계 사후 확인 SQL을 실행하고, 매칭률·결손 수는 실제 결과로만 보고한다.
6. **스케줄 켬**: `.env.prod`에 `BATCH_SCHEDULE_ENABLED=true`를 넣고 실행 중인 Job이 없을 때 재배포(재기동)한다
   (실행 중에 재기동하면 12.4 기동 시 정리 후 `restart`가 필요하다). 기동 로그에서 `[batch-schedule] 적재 정기 실행 켜짐`을
   확인한다.
7. **다음 날 확인**: 04:00 이후 `/status`의 `latestRun`이 그날 `_001`이고 `finishedAt`이 채워졌는지 본다.

**재적재와 관리자 API(223·238·207·226, 2026-10-26):**

- **운영 조건: 관리자 API는 재적재가 끝나 점검 I7이 0행이 된 뒤에만 쓴다.** 재적재 전 옛 행은 `apt_seq`가 없어 규칙·재연결·검수 대상이 맞지 않고,
  7절 정리 SQL이 실거래 결손을 모두 지우므로 그 전에 한 결손 연결·제외 작업이 의미를 잃는다. 관리자 API는
  `/api/v1/admin/apartment/**` 아래에서 BE-071 관리자 웹 세션과 `APARTMENT` 권한으로만 호출된다(2026-10-26 develop 병합 시 임시 공개·
  `admin.apartment-api.enabled` 스위치 제거). 스위치가 없어졌으므로 운영에서는 이 조건을 절차로 지킨다(안: 재적재·I7 확인 전에는 `APARTMENT` 권한을 부여하지 않음, 확정 필요).
- **배포 시 `NAME_PARTIAL` 전환(16.6)은 운영에서 생략한다(결정 D4).** 운영은 226(match-v2) 배포 뒤 재적재하므로 `NAME_PARTIAL` 저장 거래가 0건이다.
  재적재 후 점검 I12가 0행인지만 확인한다.
- **로컬에서 이 절차를 다시 실행할 때 남는 테이블:** 7절 정리 SQL은 `apartment_transaction`과 실거래 결손만 지운다. 아래는 그대로 남는다.

  | 테이블 | 재적재에 미치는 영향 |
  | --- | --- |
  | `transaction_source_record`(V71) | 같은 원문은 `seen_count`·마지막 관측만 갱신된다. 이전 실행의 원문이 섞여 남는다 |
  | `transaction_link_review`(V72) | 같은 `(apt_seq, 연결 동, apartment_id)` 연결이 다시 생기면 검수 상태가 되살아난다(원문 최대 id가 바뀌면 `STALE`) |
  | `transaction_relink_history`·`transaction_relink_item`(V72) | 이력의 `transaction_id`는 지워진 옛 id다. 남은 `PARTIAL`·`FAILED` 이력은 재시도하지 않는다 |
  | `ingest_exclusion_rule`(V71) | 살아 있는 제외 규칙이 재적재 수집에 그대로 적용된다(`excluded`) |
  | `apartment_transfer_history`(V73) | 이력만 남는다. 이관으로 만든 수동 규칙(`apartment_match_rule`)도 남아 재적재가 대상 아파트로 저장한다 |
  | `apartment_match_rule`·`apartment_merge_history`·`apartment_kapt_alias` | 관리자 결정이라 남기는 것이 정상이다 |

  깨끗한 리허설이 필요하면 복제본에서만 정리 SQL 트랜잭션에
  `TRUNCATE transaction_relink_item, transaction_relink_history, transaction_link_review, transaction_source_record;`를 더한다(규칙·제외·병합·이관은 남긴다).

### 13.8 알려진 한계

- 배치 인스턴스 1개 전제(12.1). 다중 인스턴스는 지원하지 않는다.
- 메타가 실행 중으로 고착되면(12.4) 재기동 외 해소 방법이 없다. 그동안 파이프라인 스레드는 그 실행을 계속 기다린다.
- 파이프라인이 아파트 Job 종료를 기다리는 중에 서버가 내려가면 실거래 Job은 실행되지 않는다. 그 runKey의 실거래 실행
  기록이 없어 `restart`할 수 없으므로(`NOT_FOUND`) 새 파이프라인을 실행한다(아파트 Job도 다시 돈다).
- 아파트 Job이 끝난 뒤 실거래 Job이 등록되기 전 몇 초 동안 `latestRun.finishedAt`은 아파트 종료 시각이고
  `transactionStatus`는 null이다.
- Job 중지 API는 없다. 관리자 화면 실행·재시작 버튼은 207, 사용자 화면 표시는 BE-005다.
- 실행 결과 알림(실패 시 메신저 등)은 없다. 로그(`[batch-pipeline]`, `[batch-schedule]`)와 `/status`로 확인한다.

## 14. 정합성 점검 (S15P31F104-164)

서비스 데이터·작업 원장·결손 원장·Spring Batch 메타가 서로 맞는지 보는 SQL이다. 통합 테스트와 운영·리허설이 같은 파일을
쓴다. 검증 결과·리허설 절차·측정 항목·발견 사항은 [`docs/review/BATCH_INGEST_VERIFICATION.md`](review/BATCH_INGEST_VERIFICATION.md)에 있다.

### 14.1 파일과 실행

- 파일: `backend/src/main/resources/db/ops/batch_ingest_consistency_check.sql`(Flyway 경로 밖, 마이그레이션으로 실행되지 않음).
- **SELECT만 한다.** 쿼리 1개 = 불변식 1개이며 위반 행을 돌려준다. 모든 쿼리가 0행이면 정상이다.
- 적재 Job이 실행 중이 아닐 때 돌린다(`/internal/v1/batch/status`의 `latestRun.finishedAt`이 채워진 뒤).

  ```bash
  psql -h <host> -p <port> -U <user> -d <db> -v ON_ERROR_STOP=1 \
    -f backend/src/main/resources/db/ops/batch_ingest_consistency_check.sql
  ```

- 결과 열: `invariant`(I1~I8, I10, I11, INFO1), `subject`(위반 대상 테이블·id·runKey 등), `detail`(비교한 값). I7·I8은 행이 많을
  수 있어 요약 1행(건수·id 범위)으로 돌려준다. `INFO1`은 위반이 아닌 정보(원문 없는 저장 거래 수)라 0행이 아닐 수 있다.

### 14.2 불변식

| 번호 | 내용 | 위반이면 |
| --- | --- | --- |
| I1 | 실거래 원장 `DONE`: `fetched = matched + gap + excluded`, `matched ≥ inserted + updated`(5절, `excluded`는 207) | Writer 카운터 누적 결함. 원장 id로 해당 Partition을 확인한다 |
| I2 | 아파트 원장 `DONE`: `fetched ≥ inserted + updated + gap`(8.6) | 위와 같다 |
| I3 | 원장 `DONE` ↔ 같은 runKey·Partition의 마지막 Worker Step 실행 `COMPLETED`, `FAILED` ↔ `FAILED` | 원장과 메타가 어긋남. Job 실행 중이면 잠깐 나올 수 있어 끝난 뒤 다시 본다. 원장 `job_execution_id`가 메타에 없으면(메타 정리) 비교하지 않는다 |
| I4 | `RUNNING` 원장은 그 `job_execution_id`가 실행 중(`STARTING`·`STARTED`·`STOPPING`)일 때만 있다 | 고립 원장. 그 실행이 `FAILED`면 같은 runKey `restart`로 그 Partition이 다시 돌며 원장이 바뀐다. 원장 종료 기록 실패는 리스너가 Step을 `FAILED`로 바꾸고 원장을 `FAILED`로 다시 기록하므로(12.3, 164-D 수정) 보통 이 위반으로 남지 않는다. 재기록까지 실패한 경우만 남고 `restart`로 고친다. 강제 종료 직후에는 메타도 실행 중이라 여기서 안 나오고 기동 시 정리(12.4)가 맡는다 |
| I5 | `PENDING` 실거래 결손의 `gap_key`가 `apartment_transaction.dedup_key`에 없다 | 저장됐는데 결손이 열려 있음. 164-A(PARSE_ERROR 쌍둥이, 10.5 흡수)·164-B(저장 거래의 매칭 실패, 10.5 떼어내기)는 고쳤다. **예외**: `reason_code = PARSE_ERROR`인 PENDING은 같은 키 저장 행이 있어도 위반이 아니다(2026-10-22 사용자 결정 U1, 10.7. 저장 행 유지 + 응답 깨짐 신호, 다음 수집에서 정상 값이 오면 닫힌다). 수집 Job 실행 중 관리자 규칙 삭제(9.7)는 다음 수집에서 풀린다 |
| I6 | 같은 `(data_type, gap_key)`의 `PENDING`은 최대 1행(`uq_ingest_gap_pending`) | 인덱스가 빠졌는지 확인한다 |
| I7 | `apartment_transaction`의 모든 행은 `match_method`·`apt_seq` NOT NULL | 7절 정리·재적재 전이면 정상(기존 행). 재적재 후 0행이면 `match_method` NOT NULL 전환 근거 |
| I8 | `apartment_transaction.apartment_id`는 모두 존재하는 `apartment.id` | FK가 보장. 나오면 FK가 빠졌는지 확인한다 |
| I10 | 살아 있는 제외 규칙 범위(거래 키 또는 payload `aptSeq`·`aptDong`)에 `PENDING` 실거래 결손이 없다(207) | 규칙 생성 때 IGNORED로 바뀌고 이후 수집·재처리는 결손을 만들지 않는다. 운영 SQL로 넣은 결손이면 재처리(제외 판정)가 닫는다 |
| I11 | 살아 있는 제외 규칙 범위에 저장된 실거래(`dedup_key` 또는 `apt_seq`·`apt_dong`)가 없다(207) | 저장 거래가 있으면 규칙을 만들지 않는다(409). 나오면 규칙을 해제하고 226(기존 거래 재매칭)으로 처리한다 |
| I12 | `match_method = 'NAME_PARTIAL'` 저장 거래가 없다(226, 요약 1행) | match-v2는 부분일치를 저장하지 않는다. 배포 시 전환(16.6) 전이면 정상(옛 match-v1 저장분), 전환 후 남으면 전환을 재시도한다 |
| INFO1 | 정보: 원문(`transaction_source_record`)이 없는 저장 거래 수(위반 아님) | 207 배포 전 저장분이다. 원문 보완 재수집(15.6)으로 줄어든다 |

불변식 9(재적재 전후 `apartment.id` 집합이 줄지 않음)는 실행 전 스냅샷이 필요해 파일에 없다. 리허설·재적재 전에 대상 DB에
`CREATE TABLE verify_apartment_id_before AS SELECT id FROM apartment;`를 만들고(운영은 별도 승인 후), 끝난 뒤
`SELECT id FROM verify_apartment_id_before EXCEPT SELECT id FROM apartment;`가 0행인지 본다.
그 사이 관리자 병합(8.10)이나 수동 단지 삭제·이관(8.9)이 있었으면 흡수·이관된 id는 정상적으로 사라지므로
`... EXCEPT SELECT unnest(absorbed_apartment_ids) FROM apartment_merge_history EXCEPT SELECT manual_apartment_id FROM apartment_transfer_history`를
덧붙여 뺀다(병합·이관은 적재 Job 실행 중에는 거절된다).

### 14.3 파일 형식 규칙

`IngestConsistencyChecker`(테스트)가 이 파일을 그대로 읽어 실행한다. 쿼리를 고칠 때 아래를 지킨다.

- 각 쿼리 바로 앞 주석 줄에 `-- [I1]` 같은 표시를 둔다(정보 쿼리는 `-- [INFO1]`, 위반 검사에서 빠진다). 쿼리는 줄 끝 세미콜론으로 끝낸다.
- 결과 열은 `invariant`, `subject`, `detail` 세 개다.
- 문자열 안에 세미콜론·주석 기호(`--`)를 쓰지 않고, 줄 중간 주석을 두지 않는다.
- 불변식을 더하면 `IngestConsistencyChecker.INVARIANTS`와 `IngestConsistencyCheckerPostgresTest`(위반 주입 테스트)를 같이 고친다.

## 15. 관리자 미매칭 연결·원문 보관·제외 규칙 (S15P31F104-207)

관리자가 매칭에 실패한 실거래(PENDING 결손)를 단지별로 보고, 원문으로 근거를 확인하고, 수동 매칭 규칙으로 연결하거나 제외한다.
REST 계약은 `docs/API.md` "관리자 실거래 미매칭 연결 API"가 정본이다. 이미 저장된 거래의 `apartment_id`는 이 기능으로 바꾸지 않는다
(S15P31F104-226). 코드: `batch/source`, `batch/exclusion`, `apartment/admin/transaction`.

### 15.1 원문 보관 `transaction_source_record`

- TransactionSyncJob이 받은 **모든 항목**(매칭 성공·결손·제외)의 원문을 같은 Chunk 트랜잭션에서 보관한다. Reader가 쌍둥이로 바꾸기
  전 원문(`TradeReadItem.original`)을 쓰므로 같은 dedup_key로 합쳐진 원문도 모두 남는다.
- 원문 = 결손 payload 필드(10.4) + `jibun`, `buildYear`. 서비스 키 등 요청 값은 없다. `content_hash` = 키 사전순·공백 없는 JSON의
  sha256(소문자 64자, `RAW:` 키와 같은 정규화).
- `INSERT ... SELECT ... FROM transaction_ingest_task WHERE id = :taskId ON CONFLICT (content_hash) DO UPDATE`: 새 내용이면 1행
  (`seen_count=1`, `first_seen_run_key = last_seen_run_key = 원장 run_key`, `lawd_code`·`deal_ym`은 원장 값), 같은 내용이면
  `last_seen_run_key`·`last_seen_at`·`seen_count+1`만 갱신한다. 원문 행을 지우거나 내용을 덮어쓰지 않는다.
- 연결 키: `dedup_key`(원문으로 계산, 숫자 해석 실패·키 불가면 NULL), `gap_key`(그 원문이 결손이면 쓰였을 키, 정상이면 dedup_key와 같다),
  `lawd_code`, `deal_ym`.
- 결과: 같은 Partition을 다시 받으면 행 수는 그대로이고 `seen_count`만 오른다. 가격 정정처럼 내용이 바뀌면 같은 dedup_key의 원문이
  2행이 된다. 쌍둥이 두 원문도 각각 1행이다.
- `seen_count`는 항목 단위다. 같은 Partition에 완전히 같은 원문이 2건이면 한 실행에서 2 오른다. 실패한 Partition을 같은 runKey로
  재시작하면 이미 커밋된 Chunk의 원문도 다시 센다(값 의미는 "받은 횟수").
- 이 기능 배포 전에 저장된 거래는 원문이 없다. 원문 조회 API는 `sourceAvailable=false`로 보여 주고, 필요하면 원문 보완 재수집(15.6)으로
  채운다. 점검 SQL `INFO1`이 원문 없는 저장 거래 수를 보여 준다.
- 보관 기간·정리 정책은 운영 후 정한다(Deferred). 전체 재적재(약 24만 행) 뒤 내용이 바뀐 거래만 늘어난다.

### 15.2 결손 묶음·목록·원문 조회

- 묶음: PENDING 실거래 결손을 payload `aptSeq`로 묶는다(`aptSeq` 없는 결손은 묶지 않는다). 묶음마다 결손 수, 단지명 표기, 시군구·법정동,
  도로명·지번·건축연도(payload 원문), 동·계약월·사유별 건수, 후보 아파트 id(`reason_detail`의 `candidateApartmentIds=` 합집합, 10.4),
  살아 있는 수동 규칙, 이 aptSeq로 저장된 거래 수와 연결 아파트를 준다. payload JSONB 인덱스는 두지 않았다(결손 수 실측 후 Deferred).
- 목록: payload·매처가 시도한 키(`keys=[..]`)·후보·원문 id(같은 `gap_key`의 `transaction_source_record.id`).
- 후보 경고(2026-10-26 결정 D5): 묶음·목록은 후보 아파트마다 결손 원문과 비교한 경고(`candidateWarnings`)를 준다. 규칙은 16.2 검수 경고와 같고
  같은 코드(`apartment/admin/warning/SourceWarnings`)를 쓴다(도로명 키 불일치·법정동 차이, `buildYear` ↔ 준공연도 3년 이상, 도로명 키 후보 2개
  이상). 묶음은 그 후보를 가진 결손 원문마다 계산한 경고의 합집합이다. match-v2 부분일치 보류(`REVIEW_REQUIRED`, 16.1)는 저장 거래가 아니라
  검수 조회에 나오지 않으므로 여기서 확인한다(예: 개포자이르네 원문 ↔ 개포자이아파트 후보 → 주소·연도 차이). 병합·삭제로 사라진 후보는
  `exists=false`이고 경고가 없다. 매처 스냅샷은 후보가 있을 때만 요청마다 한 번 읽는다.
- 원문: `dedupKey`(같은 거래로 합쳐진 원문 + 같은 키 결손 원문) 또는 `gapKey`로 처음 관측순.
- 거리 추천: 묶음 대표 주소 좌표 기준 같은 법정동 단지 거리 추천(최대 3개, 근거 포함)은 별도 엔드포인트이며 17절이 정본이다. 위 묶음·목록 응답은 바뀌지 않는다.

### 15.3 결손 제외 규칙 `ingest_exclusion_rule`

- 범위: `TRANSACTION`(결손 1건의 `gap_key`, RAW 키 포함) 또는 `COMPLEX`(`apt_seq` + `apt_dong`, 빈 문자열이면 단지 전체). 사유 1~500자,
  `created_by`·`deleted_by`는 `ADMIN:{관리자 계정 id}`(BE-071 `admin_account.id`, FK 없음). 소프트 삭제하고, 살아 있는 규칙끼리 같은 대상은
  부분 UNIQUE 2개가 막는다.
- **매칭 전 판정**: 정규 수집 Processor와 재처리가 정규화 직후, 매칭 전에 본다. 순서는 거래 키 → 단지+동 → 단지 전체. 걸리면 저장도
  결손도 만들지 않고(떼어내기 D2도 하지 않는다) 원장 `excluded_count`로만 센다. 원문은 보관한다. 재처리는 결손 행의 `gap_key`로 먼저 보고
  (RAW 결손이 이제 dedup_key를 만들 수 있어도 규칙은 결손 키로 만들었다), 걸리면 그 결손을 `IGNORED`(`exclusion_rule_id`)로 닫는다.
- 수집·재처리는 실행마다 규칙 스냅샷을 한 번 읽는다(Job은 JobExecution마다). 규칙 변경은 적재 Job 실행 중에 하지 않으므로(15.5)
  Job 도중 스냅샷이 낡지 않는다.
- 생성: 같은 대상의 살아 있는 규칙이 있으면 그 규칙을 돌려준다. 범위 안에 이미 저장된 거래가 있으면 만들지 않는다
  (`409 EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED`, 226). 만들면 범위 안 PENDING 결손을 `IGNORED`(`resolved_by=ADMIN:{id}`,
  `exclusion_rule_id`)로 바꾼다. 한 트랜잭션(행 잠금 + `ON CONFLICT DO NOTHING`).
- 해제: 소프트 삭제 + 그 규칙으로 IGNORED된 결손을 PENDING으로 되돌린다(같은 `gap_key`의 PENDING이 이미 있으면 그쪽을 남기고 이 행은
  IGNORED 유지, `exclusion_rule_id`는 비운다). 커밋 뒤 되돌린 결손을 즉시 재처리(`byGapIds`)한다. 다른 살아 있는 규칙 범위면 재처리가
  다시 IGNORED로 닫는다.
- 해제 시 원문으로 결손 재생성(2026-10-26 결정 D3): 규칙이 살아 있는 동안 처음 들어온 거래는 결손 없이 `excluded`로만 세어져 되돌릴 IGNORED가
  없다(최근 3개월 밖이면 정기 수집으로도 돌아오지 않는다). 그래서 같은 트랜잭션에서 범위(거래 키면 `gap_key`, 단지면 원문 payload
  `aptSeq`(+`aptDong`)) 안 `transaction_source_record`를 `gap_key`별 최신 1건(`last_seen_at` → id 내림차순)으로 골라 PENDING 결손을 만든다
  (`task_type`·`task_id` NULL, payload = 원문). 빼는 키: 이미 저장된 키(`apartment_transaction.dedup_key`가 원문의 `gap_key`·`dedup_key`), 이미
  PENDING인 키(방금 되돌린 결손 포함), 소프트 삭제 뒤 남은 살아 있는 제외 규칙에 걸리는 키. 사유는 원문이 형식 오류면 그 사유
  (`INVALID_FIELD`·`PARSE_ERROR`), 아니면 `APARTMENT_NOT_FOUND`(상세 "제외 규칙 해제로 원문에서 다시 만든 결손입니다(재처리 전).")이고, 되돌린
  결손과 함께 즉시 재처리해 실제 사유로 바뀌거나 저장된다. 응답 `recreatedFromSource`. 원문 보관(207) 배포 전 거래는 원문이 없어 만들 수 없다.

### 15.4 수동 매칭 규칙 미리보기·적용·삭제

- 미리보기 `(aptSeq, aptDong, apartmentId)`: `pendingGapsCovered`는 재처리와 같은 코드(정규화 + 제외 규칙 + 매처)로, 아파트 없이 이 aptSeq의
  살아 있는 규칙 + 제안 규칙만 넣은 스냅샷에서 `MANUAL_RULE`로 제안 아파트에 매칭되는 PENDING 결손 수다. 나머지는 `pendingGapsNotCovered`(다른 동,
  동 정보 없음, `sggCd`·`umdCd` 형식 오류, 제외 규칙 범위, 다른 동 규칙이 우선하는 동). `existingTransactionsAffected`는 이 aptSeq(+동)으로
  저장된 거래 중 대상 아파트가 아닌 것(단지 전체 규칙이면 살아 있는 동 규칙이 따로 있는 동은 뺀다).
- 적용 불가: 저장 거래 영향 > 0(`EXISTING_TRANSACTIONS_AFFECTED`, 409 `data.relinkPreviewPath`·`relinkRequest`로 226 재연결 미리보기 안내),
  동 규칙인데 덮을 결손 0(`NOTHING_TO_COVER`). 대상 아파트 없으면 404. 같은 키 다른 아파트 규칙(`MATCH_RULE_CONFLICT`)도 226 `RULE_UPDATE`를 안내한다.
  분할 단지(후보 둘 이상 또는 저장 거래가 둘 이상의 아파트)는 막지 않고 `splitComplexWarning`으로 238 병합을 안내한다(2026-10-22 사용자 결정).
- 적용: 한 트랜잭션에서 대상 아파트 공유 잠금 → 같은 키 살아 있는 규칙 잠금(같은 아파트면 그 규칙을 돌려주고, 다른 아파트면
  `409 MATCH_RULE_CONFLICT`) → 미리보기 재계산 → INSERT(V40 부분 UNIQUE, `ON CONFLICT DO NOTHING`, `created_by`=회원 id 또는 NULL). 커밋
  뒤 재처리(`byAptSeq` 또는 `byAptSeqAndDong`, `resolved_by=ADMIN:{id}`). 재처리가 실패해도 규칙은 남고 응답 `reprocess.status=FAILED`이며
  다음 정기 실행의 마지막 Step이 처리한다.
- 삭제: 9.7 `ApartmentMatchRuleDeletionService.delete`를 그대로 부른다. 삭제 미리보기는 같은 조건으로 떼어낼 저장 거래 수를 센다.

### 15.5 적재 Job과 배타

규칙 적용·삭제, 제외 생성·해제는 `IngestJobRunner.runExclusive` 안에서 실행한다(트랜잭션 커밋과 즉시 재처리 포함). 적재 Job이 실행 중이거나
파이프라인이 진행 중이면 `409 ADMIN_TRANSACTION_INGEST_RUNNING`이고 아무것도 바꾸지 않는다. 이유: Job은 시작 때 만든 매칭·제외 스냅샷으로 끝까지
수집하므로, 도중에 바뀐 규칙은 그 실행 안에서 반영되지 않고(제외 범위 결손 재생성, 새 아파트로의 자동 매칭 저장 후 다음 실행에서 조용히 변경),
수집 Writer와 재처리가 동시에 돌면 교착이 날 수 있다(11.4). 조회·미리보기는 막지 않는다(미리보기 `ingestRunning`으로 안내).
226부터 다른 관리자 변경(238 병합, 226 재연결, 다른 207 변경)이 잠금을 쥐고 있어도 기다리지 않고 같은 409다(12.5).

### 15.6 원문 보완 재수집

`POST /api/v1/admin/apartment/transactions/recollect {lawdCodes, fromYm, toYm}` → `IngestJobRunner.startTransactionRecollect`: 새 runKey로
`transactionSyncJob(runKey, fromYm, toYm, lawdCodes)`만 실행한다(아파트 Job 없음, 마지막 재처리 Step 포함). 구 코드는 `batch.ingest.lawd-codes`에
있는 값만 받는다. 적재 Job·파이프라인 실행 중이거나 다른 관리자 변경·실행 등록이 잠금을 쥐고 있으면 기다리지 않고 409
(`ADMIN_TRANSACTION_INGEST_RUNNING`, 12.5 `tryLock`). 실패 응답은 원인별이다: 기간 검증 실패만 400 `field=fromYm`, 구 코드는 400 `field=lawdCodes`,
runKey 소진·Batch 등록 거절은 409 `ADMIN_TRANSACTION_RECOLLECT_REJECTED`(`data.cause`), Job 미등록은 500. 공공데이터 API는 Job 안에서만 부른다
(조회 API는 부르지 않는다).
재수집은 일반 수집과 같아서 그 구·기간의 저장 거래·결손도 정상 규칙대로 갱신된다.

### 15.7 알려진 한계

- `jibun`·`buildYear` 필드명은 실제 응답으로 확인하지 않았다(10.7).
- 결손 묶음 조회는 payload JSONB 인덱스 없이 PENDING 결손 안에서 묶는다. 결손 수가 많으면 느려질 수 있다(Deferred).
- 관리자 변경 API는 적재 Job 실행 중(정기 실행 시간대) 409다. 화면은 잠시 뒤 다시 시도하게 안내한다.

## 16. 기존 매칭 검수·재연결 (S15P31F104-226)

이미 저장된 실거래가 올바른 아파트에 붙어 있는지 확인하고(검수), 잘못 붙은 연결을 과거 거래까지 다시 연결한다(재연결). 스키마는 V72,
API는 `docs/API.md` "관리자 기존 매칭 검수·재연결 API", 코드는 `apartment/admin/relink/`(`TransactionRelinkEngine`,
`TransactionReviewQueryService`, `TransactionLinkReviewService`, `TransactionRelinkHistoryService`).

### 16.1 부분일치 보류 정책(match-v2, 159·160·161 공통)

- 매처는 부분일치 단계(9.2 4단계)에서 후보를 찾으면 후보가 1개여도 `Matched`가 아니라 `Unmatched(REVIEW_REQUIRED, 후보 id)`를 돌려준다.
  부분일치는 다른 단지를 붙이는 경우가 있어서다(예: 원문 개포자이르네·언주로7길 6·2022 ↔ 후보 개포자이아파트·개포로109길 69·2004).
- 160 Writer·161 재처리는 같은 매처를 써서 자동 반영된다. `REVIEW_REQUIRED`는 매칭 실패라 같은 키 저장 거래는 떼어낸다(10.5 D2). 결손이라
  `apartment_transaction`에 있는 것만 노출된다는 규칙이 그대로 지켜진다(상세·지도·최근 거래·집계에 필터를 더할 필요 없음).
- 관리자가 확정하면 수동 규칙(`MANUAL_RULE`)으로 저장된다(207 규칙 적용 또는 16.3 재연결 `RULE_APPLY`).
- 이름 일치(`NAME`)는 그대로 저장하되 검수 목록에서 우선 대상으로 정렬한다. 같은 도로명 키에 여러 단지가 있으면 단지명으로 확정하고, 이름도
  같으면 `AMBIGUOUS_MATCH`다(첫 후보 임의 선택 없음, 9.2와 같다).
- `MatchMethod.NAME_PARTIAL`과 V38 CHECK 값은 match-v1 저장분 호환·이력용으로 남긴다.

### 16.2 검수(연결 단위)

- 연결 = 저장 거래의 `(apt_seq, 연결 동, apartment_id)`. 연결 동은 그 거래 동에 살아 있는 동 규칙이 있으면 그 동, 아니면 `''`(단지 전체)다.
  같은 근거로 붙은 거래를 한 단위로 본다(거래 단위 검수는 범위 밖).
- 상태 `UNREVIEWED`(행 없음 포함)·`CONFIRMED`·`ON_HOLD`, 검수자(`ADMIN:{id}`)·시각·메모. 확인 때 근거(`ApartmentMatcher.MATCHER_VERSION`,
  이 연결에 적용되는 살아 있는 규칙 id(동 규칙 → 단지 전체 규칙), 그 aptSeq 원문 최대 id(`payload->>'aptSeq'`, V72 표현식 인덱스))를 저장한다.
- 조회 때 근거 셋 중 하나라도 지금 값과 다르면 `CONFIRMED`를 `STALE`로 보여 준다(저장 값은 그대로). 원문 추가·규칙 변경·매처 버전 변경마다
  배치 경로에 트리거를 두지 않기 위해서다. `ON_HOLD`는 근거가 바뀌어도 그대로다.
- 차이 경고(확정 아님, 건수를 오매칭 수치로 쓰지 않는다): 가장 최근 원문 1건 기준 `ADDRESS_MISMATCH`(원문 도로명 키 후보(매처 스냅샷, 흡수 별칭
  포함)에 그 아파트가 없음 — 아파트 주소가 도로명이 아니면 보지 않음 — 또는 원문 법정동 ≠ 아파트 법정동), `BUILD_YEAR_GAP`(원문 `buildYear`와
  준공연도 3년 이상), `MULTIPLE_ROAD_CANDIDATES`(원문 도로명 키 후보 2개 이상). 아파트에 지번 주소가 없어 원문 `jibun`은 화면 비교용으로만 보여 준다.
  경고 계산은 207 결손 후보 경고(15.2, D5)와 같은 `apartment/admin/warning/SourceWarnings`다.
- 병합(8.10) 뒤 흡수 아파트의 검수 행은 현재 연결과 맞지 않아 보이지 않고 대표 아파트 연결은 미검수로 다시 검수한다(검수 `apartment_id` FK 없음).

### 16.3 재연결 엔진 `TransactionRelinkEngine`

입력: `aptSeq`, `aptDong`(`''`=전체), 계약월 `fromYm`~`toYm`(포함, 기본 전체, `REMATCH`에만), 목표 `RULE_APPLY(apartmentId)` |
`RULE_UPDATE(ruleId, apartmentId)` | `RULE_RELEASE(ruleId)` | `REMATCH`, 사유(필수). 규칙 키는 범위의 `(aptSeq, aptDong)`이고 수정·해제는 규칙 키가
범위와 같아야 한다(아니면 400).

| 단계 | 처리 | 트랜잭션 |
| --- | --- | --- |
| 0 | `runExclusive` 잠금(실패면 409) → 사전 검사(404 아파트·규칙, 400 범위, 409 같은 키 다른 아파트 규칙) → 이력 `RUNNING` | 자동 커밋 |
| 1 | 규칙 변경. 적용: 아파트 공유 잠금 → 같은 키 규칙 잠금(같은 아파트면 그대로) → INSERT. 수정: 옛 규칙 소프트 삭제(옛 아파트 자동 매칭 금지 표시) + 새 규칙. 해제: 9.7 D2 삭제 서비스(붙어 있던 거래 삭제 + PENDING 결손) + 원문이 있으면 그 결손 payload를 원문으로 교체(다른 유효 후보를 찾을 수 있게) + 항목 `DETACHED`. 이력 `rule_changed`·`rule_id` | 1개 |
| 2 | 범위 안 저장 거래를 id 오름차순 500건씩 잠가 현재 스냅샷으로 판정: 살아 있는 규칙(거래 `apt_seq`·`apt_dong`만, 원문 불필요) → 없으면 원문(최근 관측 1건)으로 160과 같은 매처 → 없으면 바꾸지 않고 `SKIPPED_NO_SOURCE`. 연결이면 `apartment_id`·`match_method`·`matcher_version` 갱신(`RELINKED`/`UNCHANGED`), 매칭 실패면 행 삭제 + PENDING 결손(원문 payload, 사유·후보는 160과 같은 형식, `DETACHED`). 항목·`last_transaction_id`·건수를 같은 트랜잭션에서 기록 | 묶음마다 1개 |
| 3 | 범위 안(payload aptSeq(+동)·계약월) PENDING 결손을 161 재처리(`byGapIds`, `resolved_by=ADMIN:{id}`)로 복구 | 재처리 묶음마다(REQUIRES_NEW) |
| 4 | 이력 `SUCCEEDED`(V72 CHECK: 규칙 작업은 `rule_changed`, 모두 `transactions_done`·`recovery_done`) | 자동 커밋 |

- 범위 밖 거래는 바꾸지 않는다. "기간 밖은 그대로"는 재판정(`REMATCH`)에만 해당한다: 기간을 둔 재판정은 그 계약월 안 저장 거래·PENDING
  결손만 다시 맞춘다.
- 규칙 적용·수정·해제는 기간을 둘 수 없다(2026-10-26 사용자 결정 D2, `fromYm`·`toYm`이 오면 400 `RELINK_SCOPE_INVALID`). 저장되는 규칙은
  (aptSeq, 동) 전체에 걸려 다음 수집이 기간 밖 거래를 이력 없이 바꾸기 때문이다. 해제는 D2가 그 규칙으로 붙은 거래를 기간과 관계없이 떼어낸다.
- 원문·이력은 지우지 않는다. 결손 행은 `upsertPending`(같은 키 PENDING이면 갱신)이다.
- 미리보기는 같은 판정 코드를 "규칙을 저장했다면"의 스냅샷(`ApartmentMatchSnapshotLoader.load(rulesOverride)`)으로 돌린다. 해제 미리보기는 규칙을
  잃는 거래를 원문이 없어도 결손으로 센다. 함께 복구될 결손 수는 161과 같은 Processor·제외 판정으로 센다.
- 해제 미리보기 ↔ 실행 대조(2026-10-26): 실행은 규칙을 잃는 거래를 1단계에서 모두 떼어낸 뒤(`counts.ruleDetached`) 3단계에서 원문이 다른 후보와
  맞는 거래를 다시 붙인다. 미리보기는 같은 거래를 최종 결과(`changes`·`detachCount`)로 보여 주므로, 미리보기 `ruleDetachCount`(= 실행
  `counts.ruleDetached`)와 실행 `counts.recoveredTo`(이 이력의 `DETACHED` 항목 중 복구 뒤 다시 저장된 거래의 아파트별 수, 3단계 뒤 DB에서 센다)로
  대조한다. 해제 전부터 PENDING이던 결손은 미리보기 `pendingRecoverable`·실행 `recovery.resolved`에 함께 들어간다.

### 16.4 실패·재시도

- 묶음(또는 규칙·복구 단계)이 실패하면 그 트랜잭션만 롤백하고 멈춘다. 무엇이든 커밋했으면 `PARTIAL`, 아니면 `FAILED`. `last_error`에는 예외 종류·
  SQLState(또는 오류 code)만 남긴다(메시지에 payload 값이 담길 수 있다).
- 재시도(`POST /relinks/{id}/retry`)는 같은 이력의 입력으로 남은 단계부터 이어서 실행한다: `rule_changed`면 규칙을 다시 바꾸지 않고, 거래는
  `last_transaction_id` 다음부터, 복구는 끝나지 않았으면 다시. 재판정은 "현재 규칙·매처의 결과로 맞추기"라 이미 맞춘 거래는 `UNCHANGED`이고 커밋된
  묶음의 항목은 다시 쓰지 않는다(롤백된 묶음의 항목은 남지 않는다). `SUCCEEDED`는 409. 서버 중단으로 `RUNNING`에 남은 이력은 기동 시 정리(12.4)가
  `PARTIAL`·`FAILED`(`INTERRUPTED`)로 끝내고, 정리 전에 남아 있어도 잠금을 잡은 재시도가 이어서 실행한다(배치 인스턴스 1개 전제, 12.1).
- 재시도 목표 확인(2026-10-26): 이어서 실행하기 전에 목표가 유효한지 본다. 규칙을 아직 바꾸지 않았으면 0단계 사전 검사를 다시 하고, 적용·수정으로
  규칙을 이미 바꿨으면 그 규칙(`rule_id`)이 살아 있고 목표 아파트를 가리키며 그 아파트가 있어야 한다. 그 사이 207 삭제·226 수정·238 병합 등으로
  달라졌으면 지금 규칙으로 남은 거래를 맞추는 것이 요청과 다르므로, 이력을 `FAILED`(`last_error='RELINK_TARGET_INVALID:{원인}'`)로 끝내고
  409 `RELINK_TARGET_INVALID`이며 거래를 바꾸지 않는다. 해제·재판정·전환은 고정 목표가 없어 확인하지 않는다.

### 16.5 동시 실행 차단

재연결·전환·재시도는 `IngestJobRunner.runExclusive` 안에서 끝까지 실행한다. 적재 Job(실거래 Job의 마지막 결손 재처리 Step 포함)·파이프라인·다른
관리자 변경(207 규칙·제외, 238 병합, 다른 재연결)이 실행 중이면 `409 RELINK_INGEST_RUNNING`이고 아무것도 바꾸지 않는다(12.5 `tryLock`).
TransactionSyncJob은 시작 때 스냅샷을 만들고 끝날 때까지 "실행 중"이라, 옛 스냅샷의 Job이 새 연결을 덮을 수 없다. 반대로 재연결 중에 등록된 정기
실행은 잠금을 기다렸다가 재연결이 끝난 뒤 새 스냅샷으로 시작한다.

### 16.6 배포 시 `NAME_PARTIAL` 전환(운영 절차)

match-v1로 저장된 `match_method='NAME_PARTIAL'` 거래를 한 번 다시 판정해 결손으로 옮긴다(엔진 `REMATCH`와 같은 경로, 범위 =
`match_method='NAME_PARTIAL'` 전체, 이력 1건 `NAME_PARTIAL_CONVERSION`).

> **운영은 생략한다(2026-10-26 사용자 결정 D4).** 운영은 226 배포 뒤 재적재(7절·13.7)하므로 `NAME_PARTIAL` 저장 거래가 0건이라 이 절차가
> 필요 없다. 재적재 후 점검 I12가 0행인지로 확인한다. 전환 API는 BE-071 관리자 세션 + `APARTMENT` 권한이 필요하며(2026-10-26 스위치 제거),
> 아래 절차는 match-v1 저장분이 남은 DB(로컬·개발)에서만 실행한다.

1. 적재 Job이 실행 중이 아닐 때(정기 실행 시간대를 피해) 미리보기 `POST /api/v1/admin/apartment/relinks/name-partial-conversion/preview`로 대상 수·결손 사유를 본다.
   대상이 수천 건 이상이면 실행 시간을 먼저 확인한다(동기 실행, 500건 묶음).
2. 실행 `POST /api/v1/admin/apartment/relinks/name-partial-conversion {reason}`. 살아 있는 규칙이 있는 거래는 `MANUAL_RULE`로 바뀌고, 원문이 있으면 match-v2로
   판정해 대개 `REVIEW_REQUIRED` 결손(후보 id)이 된다. 원문이 없는 거래도 `NAME_PARTIAL`로 둘 수 없어 저장 행 값으로 만든 payload(9.7과 같은 형식)의
   `REVIEW_REQUIRED` 결손(후보 = 붙어 있던 아파트)으로 옮긴다.
3. `PARTIAL`이면 재시도한다. 끝나면 정합성 점검 I12가 0행이어야 한다.
4. 운영 재적재(7절)를 226 배포 뒤에 하면 새로 저장되는 부분일치가 없어 전환 대상은 0건이다(재적재 전 저장분만 대상).

### 16.7 알려진 한계

- 원문이 없는 저장 거래(207 배포 전 저장분)는 규칙 없이 재판정할 수 없다(`skippedNoSource`). 원문 보완 재수집(15.6) 뒤 다시 실행한다.
- 원문 없이 전환한 `REVIEW_REQUIRED` 결손은 payload에 단지명·도로명이 없어, 다음 결손 재처리(Job 마지막 Step)에서 `APARTMENT_NOT_FOUND`로 바뀌고 후보
  id가 `reason_detail`에서 빠질 수 있다(결손은 PENDING으로 남는다). 그 월을 재수집하면 원문으로 다시 `REVIEW_REQUIRED`가 된다.
- 재연결은 동기 실행이다(aptSeq 단위 전제). 대량 범위 비동기·진행률, 다중 인스턴스 잠금은 Deferred다.
- 검수 목록의 `warning` 필터는 연결마다 경고를 계산한 뒤 메모리에서 거른다. 전체 대상이면 느릴 수 있어 시군구·aptSeq와 함께 쓴다.
- 검수 목록은 원문 없는 거래 수를 세기 위해 저장 거래마다 원문 키를 조회한다(`dedup_key` 인덱스). 실측 전이다.

## 17. 미매칭 묶음 거리 추천 (spec-geo-candidate-recommend)

관리자 미매칭 작업 화면(225)의 "추천 아파트" 표를 aptSeq 묶음 대표 주소의 카카오 좌표와 같은 법정동 단지의 거리로 채운다. 스펙은
`docs/review/spec-geo-candidate-recommend.md`(2026-11-05 승인, Jira 없음), REST 계약은 `docs/API.md` "미매칭 묶음 거리 추천 조회"·"미매칭 묶음 대표
주소 위치 계산"·"aptSeq 대표 주소 지오코딩 백필"·"거리 추천 보정 측정 집계"가 정본이다. 코드: `apartment/admin/transaction`
(`AptSeqRepresentativeAddress`, `GapRecommendationRanker`, `AptSeqGeocodeService`, `GapRecommendationQueryService`, `AptSeqGeocodeBackfillService`,
`AptSeqGeocodeCalibrationService`), 내부 API `batch/web/AptSeqGeocodeInternalController`, 스키마 V104 `apt_seq_geocode`.

### 17.1 목적·경계

- 결손 대부분(`APARTMENT_NOT_FOUND`, 2026-11-05 운영 aptSeq 4,696개)은 매처 후보가 없거나 이름이 비슷한 단지뿐이라 근거가 애매했다. 실거래는
  aptSeq로 묶이고 묶음 하나를 단지 하나에 연결하면 거래가 한 번에 풀리므로, **추천 단위는 aptSeq 묶음**이다(사용자 확정). 동 단위 판단은 근거
  (동 번호 앞자리 일치 건수)로만 보여 주고, 동 규칙은 기존 207 규칙 패널(특정 동)로 만든다.
- **자동 연결하지 않는다.** 거리 추천으로 수동 규칙을 만들거나 거래를 저장·연결하지 않는다. 관리자는 지금처럼 수동 매칭 규칙(15.4)으로 확정한다.
  `ApartmentMatcher`·`MATCHER_VERSION`·`match_method`·결손 `reason_code`/`reason_detail`·`candidateApartmentIds` 형식, 매칭률은 바뀌지 않는다.
- AI·LLM·임베딩을 쓰지 않는다. 등급·점수·확률 표기가 없다(Q6-A, 등급은 17.6 측정 뒤 결정).
- 화면(Q4-B): "추천 아파트" 표는 거리 추천 최대 3개 + 관리자가 검색으로 고른 단지·방금 등록한 단지만. 매처 후보·같은 값 아파트·224 중복 확인·이
  aptSeq 저장 거래 연결 단지는 별도 행으로 보이지 않고, 매처 후보 여부·기존 연결 수는 거리 추천 행의 근거 태그로만 보인다. 기존 묶음·목록 API 필드는
  그대로다(15.2).

### 17.2 대표 주소 규칙 `AptSeqRepresentativeAddress`

- 입력: `transaction_source_record`를 `payload ->> 'aptSeq'`(V72 표현식 인덱스)로 읽고 `gap_key`별 최신 1건(마지막 관측 시각 → id 내림차순, 15.3 D3과
  같은 규칙)을 1건으로 센다. 정정·재관측(`seen_count`)이 최빈 계산을 왜곡하지 않게 하기 위해서다. 원문이 하나도 없으면(207 배포 전 결손) PENDING
  결손 payload로 센다(`source_max_id = NULL`). 결손 묶음 API는 `reasonCode` 필터로 집계가 달라지므로 쓰지 않는다.
- **지번 우선**(사용자 확정): 최빈 (법정동코드 10자리, 지번). 동수면 지번 사전순 → 법정동코드 사전순. 주소 = `"{접두}{umdNm} {지번}"`.
- 도로명: 최빈 (sggCd, `도로명 본번[-부번]`(선행 0 제거, 부번 0 생략, 15.2와 같은 표기)). 동수면 도로명 사전순. 주소 = `"{접두}{roadNm} {본번[-부번]}"`.
- 접두: `SeoulDistrict`에 있는 sggCd면 `"서울특별시 {구} "`, 아니면 접두 없음(서울 밖은 결과 `b_code` 확인이 동명이동을 막는다).
- 대표 법정동: 지번이 있으면 그 지번의 법정동, 없으면 최빈 도로명 원문 중 최빈 법정동. 법정동코드가 10자리가 아니면 주소 없음(`NO_ADDRESS`).
- 그 밖: 최빈 `buildYear`(동수면 사전순), 동 값이 숫자 3~4자리(앞뒤 공백·끝 "동" 제거)인 원문 수(`numericDongCount`)와 앞자리(`n / 100`, 101 → 1,
  1201 → 12)별 건수.
- 이유: 2026-11-05 실측에서 거래별 도로명으로 지오코딩하면 큰 단지(중계그린)는 정문이 아닌 쪽 도로에 붙어 다른 단지가 1위가 됐고, aptSeq 최빈 지번
  하나로는 맞았다(지번은 필지 단위라 단지 대표 필지가 가장 많이 나오고, 도로명은 단지가 여러 도로에 접해 갈라진다).

### 17.3 후보·근거·정렬 `GapRecommendationRanker`

- 후보: 캐시 법정동코드와 `apartment.legal_dong_code`가 같은 **현재** 단지(병합 흡수로 지워진 행은 없다). 수동 등록 단지 포함(Q5-A,
  `apartment.gap-recommendation.include-manual`, 기본 true). 같은 법정동 밖 단지는 넣지 않는다(경계 단지는 Deferred, 17.6으로 규모만 잰다).
- 거리: 하버사인(지구 반경 6,371,008.8m), 정수 m 반올림. 반경 상한 `apartment.gap-recommendation.max-distance-meters`(기본 1,000m, Q3-A) 안에서
  최대 3개. 반경 안이 비면 `emptyReason=NONE_WITHIN_RADIUS` + 가장 가까운 거리, 법정동에 단지가 없으면 `NO_APARTMENT_IN_LEGAL_DONG`.
- 정렬: 거리(정수 m) 오름차순 → 동 번호 앞자리 일치 건수 내림차순 → `apartment.id` 오름차순. 준공연도·기존 연결·매처 후보는 정렬에 넣지 않고 근거로만
  보인다(숨은 점수 없음). 카카오 건물명으로 거르거나 정렬하지 않는다.
- 동률: 반경 안 다른 후보(잘린 후보 포함)와 반올림 전 거리 차가 1m 미만이면 `distanceTied`. 3번째와 1m 미만 차이로 잘린 수가 `hiddenTiedCount`.
- K-apt 좌표 동일 문제: K-apt 좌표는 K-apt 주소를 카카오로 바꾼 값이라(8.3) 같은 주소에 두 단지를 등록하면 좌표가 같다(등촌 1·2, 7·8). 이때 단지명
  번호(`([0-9]+(?:\s*[,·]\s*[0-9]+)*)\s*(단지|차)`, 숫자가 정확히 하나일 때만 `complexNumber`)와 원문 동 앞자리 일치 건수(`dongSeriesMatchCount`)가
  근거이자 동률일 때의 2순위다. 매처와 무관한 근거 표시용 휴리스틱이다.
- 근거(요청마다 계산): `buildYearDiff`(최빈 buildYear ↔ 준공연도), `linkedTransactionCount`(이 aptSeq로 그 단지에 저장된 거래 수),
  `matcherCandidate`(이 aptSeq PENDING 결손 `candidateApartmentIds` 합집합), `removedRule`(이 aptSeq의 삭제된 수동 규칙이 가리킴, 어떤 동이든).
- 후보·근거는 **조회 때마다** 계산한다. 단지 좌표(8.3 재조회)·병합 삭제(8.10)·규칙·저장 거래가 바뀌어도 캐시를 지울 필요가 없다. GET 1회 비용:
  캐시 1, aptSeq 원문 1(인덱스), PENDING 결손 1, 법정동 단지 1, (후보가 있으면) 저장 거래 집계 1·삭제 규칙 1.

### 17.4 캐시 `apt_seq_geocode`(V104)와 재계산 조건

- aptSeq PK 1행. 대표 주소(지번·도로명 문자열과 건수, 법정동), 카카오 결과(좌표·주소·건물명), `source_max_id`(계산 때 그 aptSeq 원문 id 최댓값),
  `status`, `error_code`, `attempt_count`, `geocoded_at`. apartment FK 없음. 데모 리셋은 이 테이블을 보존한다(`DemoSeedResetService`).
- 상태: `GEOCODED`(좌표 있음, `address_kind` `JIBUN`·`ROAD`) · `NOT_FOUND` · `NO_ADDRESS` · `SKIPPED_NO_APARTMENT` · `FAILED`. CHECK로
  `GEOCODED ⇔ 좌표·address_kind 있음`을 묶는다. 응답의 `NOT_GEOCODED`는 캐시 행이 없다는 뜻이다(원문·결손도 없으면 `NO_ADDRESS`).
- `attempt_count`: `GEOCODED`가 되면 1, 같은 상태로 다시 계산하면 +1, 상태가 바뀌면 1.
- `stale`(GET): 캐시가 있고 지금 원문으로 계산한 대표 주소(지번·도로명·법정동)가 캐시와 다르거나, `SKIPPED_NO_APARTMENT`인데 지금 그 법정동에 단지가
  있다. GET은 대표 주소를 매번 계산하므로 문자열로 정확히 판정한다. `stale`이어도 이전 좌표·후보를 보여 준다.
- 다시 계산(POST·백필 공통 `AptSeqGeocodeService.refresh`): 원문·결손이 없으면 저장 없이 `NO_ADDRESS` → 주소 없음 `NO_ADDRESS` 저장 → 법정동에 단지
  없음 `SKIPPED_NO_APARTMENT` 저장(호출 0) → 캐시가 `GEOCODED`·`NOT_FOUND`이고 force 아님·대표 주소 같음이면 `source_max_id`만 갱신(호출 0) →
  지번 → 도로명 → `GEOCODED`/`NOT_FOUND`. `FAILED`·`SKIPPED_NO_APARTMENT`·`NO_ADDRESS` 캐시는 대표 주소가 같아도 다시 계산한다.
- 백필 대상 선정은 수천 aptSeq를 모두 다시 계산하지 않도록 `source_max_id`가 늘어난 aptSeq만 고른 뒤 대표 주소를 비교한다(같으면 `unchangedRefreshed`).
- 계산 시점(Q2-A): 관리자 웹이 GET 결과 `NOT_GEOCODED`·`stale`이면 POST를 aptSeq·마운트당 1회 자동 호출하고, 운영은 배포 뒤 1회 백필(17.6)한다.
  배치 Job은 바뀌지 않는다(새 aptSeq는 처음 열 때 채워진다).

### 17.5 카카오 호출·실패·키 노출 방지

- 기존 `KakaoGeocodingClient.findCandidates(query, 10)`만 쓴다(같은 `kakao.rest-api-key`, 같은 `dataload.request-delay-ms` 간격, 기본 120ms).
  결과 `address.b_code`가 대표 법정동과 같은 첫 결과만 채택하고, 법정동이 다른 결과의 좌표는 쓰지 않는다. `road_address.building_name`은
  참고용으로 저장한다(빈 값 → null).
- aptSeq당 최대 2회(지번 1 + 도로명 1). 지번이 없으면 도로명 1회. `NO_ADDRESS`·`SKIPPED_NO_APARTMENT`·대표 주소 그대로면 0회.
- **GET 조회(묶음·목록·추천)는 카카오를 부르지 않고 캐시를 쓰지 않는다.** 외부 호출은 관리자 POST와 내부 백필뿐이다. POST는
  `IngestJobRunner.runExclusive` 잠금을 쓰지 않는다(매칭·결손·규칙을 바꾸지 않음).
- 실패(5xx·429·타임아웃·401 키 없음/오류): `FAILED` 저장(`error_code` = `KAKAO_HTTP_{status}` 또는 상태 없는 오류 `KAKAO_IO`, 메시지·URL 없음).
  관리자 POST는 503 `APARTMENT_GEOCODING_UNAVAILABLE`(data null). 화면은 자동 재시도하지 않는다.
- 키 노출 방지는 8.7을 따른다: 로그 `[gap-geocode] aptSeq={} status={} calls={}`(주소·키·URL 없음), 실패는 `ExternalApiException`의 안전한 메시지만.
  테스트는 실제 카카오를 부르지 않는다(대역, 가짜 키).

### 17.6 운영 백필·보정 측정(T-CAL)

배포 뒤 서버에서(Token은 셸 환경변수로만). 아파트 Job(04:00 정기 실행)과 같은 카카오 키를 쓰므로 그 시간대를 피한다. 카카오 로컬 API 일 한도는
운영자가 카카오 개발자 콘솔에서 확인하고 `limit`로 나눠 돌린다(이 문서는 한도 수치를 가정하지 않는다). 호출량 ≈ aptSeq × 최대 2회, 500개당 약 2~4분.

```bash
curl -sS -X POST http://127.0.0.1:8080/internal/v1/batch/apt-seq-geocodes/backfill \
  -H "Authorization: Bearer ${BATCH_INTERNAL_TOKEN}" -H "Content-Type: application/json" \
  -d '{"target":"PENDING","limit":500}'
```

1. `remaining`이 0이 될 때까지 반복한다(대기 aptSeq 5,012개 기준 약 11회). `aborted=true`나 `failed>0`이면 원인(키·한도)을 확인한 뒤
   `"retryFailed":true`로 한 번 더 돌린다.
2. 보정 표본: `{"target":"LINKED","limit":500}`(저장 거래가 단지 1개에만 연결되고 PENDING 결손이 없는 aptSeq, `md5(apt_seq)` 순).
3. `curl -sS http://127.0.0.1:8080/internal/v1/batch/apt-seq-geocodes/calibration -H "Authorization: Bearer ${BATCH_INTERNAL_TOKEN}"`
   결과(주소·단지명 없음)를 아래 표에 날짜·표본 수와 함께 기록한다.
4. 같은 결과로 반경 상한(정답 거리 p99 기준 반올림 제안, Q3)과 등급 여부·기준 초안(Q6)을 사용자에게 보고해 결정받는다. 결정 전에는 기본값을 유지한다.
   `correctOutsideLegalDong / GEOCODED 표본`이 5%를 넘으면 같은 법정동 제한이 맞지 않으므로 사용자에게 묻는다(스펙 멈춤 조건).

측정 결과: _아직 없음(배포 뒤 1회 측정해 기록)._

| 날짜 | 표본 | GEOCODED | 1·2·3위 | 3위 밖·반경 밖 | 법정동 밖 | 1위 동률(동 번호로 맞음) | 정답 거리 p50/p90/p95/p99/max | 비고 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |

LINKED 표본은 도로명으로 이미 매칭된 쉬운 단지에 치우친다(정답이 K-apt에 있음이 보장됨). 그래서 정답 거리 분포·동률 빈도를 재는 데 쓰고, K-apt
미가입 묶음에서 "추천이 틀릴 비율"을 재는 데는 쓰지 않는다. 미가입 묶음의 위험은 반경 상한(Q3)과 화면 문구로 다룬다.

### 17.7 알려진 한계

- 같은 법정동 밖 단지(법정동 경계 단지)는 후보가 아니다. 규모는 17.6 `correctOutsideLegalDong`으로 잰 뒤 결정한다(Deferred).
- K-apt 미가입 단지(대부분의 `APARTMENT_NOT_FOUND`)에도 반경 안 다른 단지가 추천될 수 있다. 거리 추천은 근거일 뿐이며 관리자가 원문과 비교해 확정한다.
- 서울 밖 sggCd는 시도·시군구 이름 표가 없어 접두 없이 묻는다(`b_code`로 검증, Deferred).
- 백필 동시 실행 차단은 프로세스 안 `AtomicBoolean`이다(인스턴스 1개 전제, 12.1). 동기 실행이라 `limit`이 크면 요청이 오래 걸린다.
- 단지명 번호·동 번호 앞자리는 휴리스틱이다(`1,2단지`처럼 번호가 여러 개면 `complexNumber=null`).
- 캐시 정리 정책(결손이 모두 해결된 aptSeq 행 보존 기간)은 정하지 않았다(Deferred). 묶음 목록의 추천 요약 열·지도 다중 마커도 Deferred다.
