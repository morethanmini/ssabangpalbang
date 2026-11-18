# 배치 적재 정합성·장애·재시작 통합 검증 (S15P31F104-164)

- 스펙: `docs/review/spec-batch-ingest-verification.md`(approved)
- 대상: 157~163 배치 적재(아파트 Job → 실거래 Job → 결손 재처리, 재시작·기동 시 정리·파이프라인·스케줄)
- 규칙 정본: `docs/BATCH_INGEST.md`(점검 SQL 사용법은 14절)
- 이 문서 상태(2026-10-22): 검증 코드·점검 SQL 작성, 4절 발견 사항 수정(2026-10-21 사용자 결정 D1·D2, 결함 수정
  164-A·164-D, 2026-10-22 사용자 결정 U1) 완료. 2026-10-21 결정 D3(아파트 Partition이 모두 실패하면 실거래 미실행)은 163 파이프라인 결정이라 4절이 아니라
  BATCH_INGEST 13.3에 있다. **자동 테스트는 실행해 통과했다(2.3).** 실측 리허설은 아직 하지 않았다(5절 수치 칸
  "미실측"). 추정치를 결과 칸에 쓰지 않는다.

## 1. 정합성 불변식과 점검 SQL

서비스 데이터(`apartment`, `apartment_transaction`), 작업 원장(`apartment_ingest_task`, `transaction_ingest_task`),
결손 원장(`ingest_gap`), Spring Batch 메타(`batch_*`)가 서로 맞는지 보는 규칙이다. 점검 SQL
`backend/src/main/resources/db/ops/batch_ingest_consistency_check.sql`은 불변식 1~8을 쿼리 1개씩으로 갖고, 위반 행을
돌려준다(0행이면 정상). 테스트(`IngestConsistencyChecker`)와 운영·리허설(`psql -f`)이 같은 파일을 쓴다.

| 번호 | 불변식 | 점검 방법 | 비고 |
| --- | --- | --- | --- |
| I1 | 실거래 원장 `DONE`: `fetched = matched + gap + excluded`, `matched ≥ inserted + updated` | SQL, 위반 원장 1행씩 | `FAILED` 원장은 마지막 실행이 중간에 끝나 보지 않는다. `excluded`는 207 제외 규칙으로 센 거래 수(V71, 2026-10-26 갱신) |
| I2 | 아파트 원장 `DONE`: `fetched ≥ inserted + updated + gap` | SQL, 위반 원장 1행씩 | |
| I3 | 원장 `DONE` ↔ 같은 runKey·Partition의 마지막 Worker Step 실행 `COMPLETED`, 원장 `FAILED` ↔ `FAILED` | SQL, 위반 원장 1행씩 | 원장 `job_execution_id`가 메타에 없으면(메타 정리) 건너뛴다. Job 실행 중에는 짧은 틈에 위반으로 보일 수 있다 |
| I4 | `RUNNING` 원장은 그 원장의 `job_execution_id`가 실행 중(`STARTING`·`STARTED`·`STOPPING`)일 때만 있다 | SQL, 위반 원장 1행씩 | 강제 종료 직후에는 메타도 실행 중이라 위반으로 안 나온다(기동 시 정리 대상, BATCH_INGEST 12.4) |
| I5 | `PENDING` 실거래 결손의 `gap_key`가 `apartment_transaction.dedup_key`에 없다 | SQL, 위반 결손 1행씩 | 4절 164-A·B. `reason_code = PARSE_ERROR`인 PENDING은 같은 키 저장 행이 있어도 제외(4절 U1) |
| I6 | 같은 `(data_type, gap_key)`의 `PENDING`은 최대 1행 | SQL, 위반 키 1행씩 | 부분 UNIQUE `uq_ingest_gap_pending`이 보장 |
| I7 | `apartment_transaction`의 모든 행은 `match_method`·`apt_seq` NOT NULL | SQL, 요약 1행 | BATCH_INGEST 7절 재적재 이후 기준. 재적재 전 기존 행은 위반으로 나온다 |
| I8 | `apartment_transaction.apartment_id`는 모두 존재하는 `apartment.id` | SQL, 요약 1행 | FK가 보장 |
| I9 | `apartment.id` 집합은 재적재 전후로 줄지 않는다 | 실행 전 스냅샷과 비교(5.3) | 점검 SQL에 없다(스냅샷 필요). 그 사이 관리자 병합(238)·수동 단지 삭제·이관(223)으로 지워진 id는 빼고 비교한다(5.2 8단계) |

결과 열은 `invariant`(I1~I8), `subject`(위반 대상: 테이블·id·runKey 등), `detail`(비교한 값)이다.

## 2. 자동 검증

### 2.1 통합 테스트 매트릭스

`backend/src/test/java/com/ssafy/ssabangpalbang/batch/integration/IngestPipelineIntegrationPostgresTest.java`
(`@Tag("postgres")`). 실제 PostgreSQL(Testcontainers, Flyway V40까지)에서 돌리고, 외부 API 클라이언트 4개는 mock이다.
실거래 응답은 XML 픽스처(`src/test/resources/batch/fixtures/trade-*.xml`)를, 단지목록 응답은 JSON 픽스처를 실제
`AptTradeClient`·`AptListClient`가 `MockRestServiceServer`로 해석한 결과다(값은 모두 가짜, 서비스 키 없음). 모든
시나리오는 끝에서 점검 SQL 위반 0행을 확인하고, 아파트 Job이 도는 시나리오는 I9도 본다.

| 행 | 시나리오 | 테스트 메서드 | 주요 확인 | 결과 |
| --- | --- | --- | --- | --- |
| 1 | 정상 최초 적재(2개 구 × 2개월, 파이프라인) | `m01_…` | 두 Job `COMPLETED`·같은 runKey, 기존 단지 3개를 먼저 둬 강남 원장 INSERT 2·UPDATE 3(기존 단지 id 유지·값 갱신), 서초 INSERT 3, 실거래 21행·결손 2, 위반 0, I9(빈 집합이 아닌 스냅샷) | 통과 |
| 2 | 237/231/6 | `m02_…` | 원장 237/231/6, 실거래 231, PENDING 6, Step `readCount` = `writeCount` = 원장 `fetched`(237), `filterCount`=0, 원장 `inserted+updated`=231(인수 조건, D1) | 통과 |
| 3 | 반복 수집(새 runKey) | `m03_…` | `inserted=updated=0`, 실거래 행·결손 행 그대로 | 통과 |
| 4 | 재조회·정정·해제 | `m04_…` | `updated=2`, 바뀐 행은 가격 정정·해제 2행뿐, 행 수 그대로 | 통과 |
| 5 | 빈 월·다중 페이지 | `m05_…` | 1,350건 `page_count=2`(실제 클라이언트가 XML 2페이지로 읽음), 빈 월 `DONE` 0건 `page_count=1` | 통과 |
| 6 | 복수 후보·필수값 오류 | `m06_…` | `AMBIGUOUS_MATCH`(gap_key = dedup_key, matcher_version 있음), `INVALID_FIELD`(`RAW:`+sha256 68자, matcher_version NULL) | 통과 |
| 7 | API 타임아웃 | `m07_…` | 3회 시도 후 그 Partition만 `FAILED`·`EXTERNAL_API_FAILED`, 결손 0, 재처리 Step 미실행, I3 | 통과 |
| 8 | DB 장애(Writer) | `m08_…` | Writer 마지막 단계(원장 카운터 누적)에 실패 주입 → 같은 Chunk의 실거래 UPSERT·이전 결손 해결(RESOLVED)·새 결손 기록이 모두 롤백, 원장 카운터 0·`DB_ERROR` | 통과 |
| 9 | 첫 Chunk 후 중단 → 재시작 | `m09_…` | 실패 직후 위반 0, `restart` 후 1,350행·중복 없음, 원장 `inserted=350`·`retry_count=1` | 통과 |
| 10 | 서버 재시작 | `m10_…` | `STARTED`·`RUNNING` 시드 → `ApplicationReadyEvent` 정리 → `INTERRUPTED`, 위반 0, `restart` 성공 | 통과 |
| 11 | 동시 요청 | `m11_…` | 실행 중 점검 위반 0, 수동 요청(컨트롤러) `BATCH_JOB_ALREADY_RUNNING`(409), 스케줄 회차 건너뜀, 실행 각 1개 | 통과 |
| 12 | 결손 복구 | `m12_…` | 수동 규칙 후 파이프라인: 수집 월 결손은 Writer가, 범위 밖 월 결손은 재처리 Step이 `RESOLVED`(`BATCH`), I5 | 통과 |

- 11행의 수동 요청은 HTTP가 아니라 `BatchInternalController` 빈을 직접 호출해 `BusinessException`의 오류 코드(HTTP 409)를
  확인한다. 내부 Token 인증·HTTP 매핑은 `BatchInternalControllerTest`가 맡는다. 스케줄은 `IngestScheduler`를 테스트에서
  만들어 `runScheduledPipeline()`을 호출한다(cron을 기다리지 않는다).
- 13행(실측 리허설)은 5절이다.

4절 발견 사항을 고친 뒤 추가한 정상 테스트(같은 클래스, 이전 `@Disabled askFirst*`를 바꿨다. `@Disabled`는 남아 있지 않다):

| 발견 | 테스트 메서드 | 주요 확인 | 결과 |
| --- | --- | --- | --- |
| 164-A | `fix164A_…` | 정상 거래 + 같은 키 `PARSE_ERROR` 거래(결손 대상이 먼저 옴) → 원장 2/2/0, 실거래 1행, `ingest_gap` 0행, 위반 0 | 통과 |
| 164-B | `fix164B_…` | `MANUAL_RULE`로 저장된 거래의 규칙 행을 SQL로 지운 뒤 재수집 → 행 삭제, 같은 키 `APARTMENT_NOT_FOUND` PENDING, 원장 matched 0·gap 1, 위반 0 | 통과 |
| 164-B(D2) | `d2_…` | 관리자 규칙 삭제 서비스 → 거래 떼어내 결손, 재수집에서 지운 규칙의 아파트로는 자동 매칭 안 됨·다른 아파트로는 매칭, 같은 규칙을 다시 만들면 다시 붙음, 단계마다 위반 0 | 통과 |
| 164-C | `m02_…` | 인수 조건 문구 변경(D1)에 따른 긍정 단언 | 통과 |
| U1 | `u1_…` | 저장된 거래 → 같은 키 `PARSE_ERROR`만 오는 재수집: 행 유지(값 그대로), `PARSE_ERROR` PENDING, 원장 matched 0·gap 1, 위반 0(I5 예외) → 정상 값 재수집: 결손 `RESOLVED`(`BATCH`), PENDING 0, 실거래 1행, 위반 0 | 통과 |
| 164-D | `fix164D_…` | 원장 `DONE` 기록만 실패 주입 → Step·Job `FAILED`(메타 저장 확인), 원장 `FAILED`·`DB_ERROR`, I3·I4 0행 → 제약 제거 → `restart` `STARTED` → `COMPLETED`, 원장 `DONE`·`retry_count=1`, I3·I4 0행 | 통과 |

### 2.2 점검 SQL 자체 검증

| 테스트 | 내용 | 결과 |
| --- | --- | --- |
| `IngestConsistencyCheckSqlFormatTest`(Docker 불필요) | 파일에 I1~I8이 순서대로 한 쿼리씩, `SELECT`/`WITH`로만 시작하고 쓰기 문이 없음, 파서 형식 규칙 | 통과 |
| `IngestConsistencyCheckerPostgresTest`(`postgres`) | 정합한 데이터 0행, I1~I8마다 일부러 깬 데이터를 넣으면 그 쿼리만 위반 행을 돌려줌(I6은 부분 UNIQUE, I8은 FK를 잠시 내렸다 같은 정의로 복구), I3의 메타 정리 원장 건너뛰기, I9 스냅샷 비교, I5의 U1 예외(저장 행 + 같은 키 `PARSE_ERROR` PENDING은 0행, `APARTMENT_NOT_FOUND`는 위반) | 통과 |

### 2.3 실행 명령

```bash
cd backend
./gradlew test --tests 'com.ssafy.ssabangpalbang.batch.integration.*'          # 형식 검사(Docker 불필요)
./gradlew postgresTest --tests 'com.ssafy.ssabangpalbang.batch.integration.*'  # 통합·점검 SQL(Docker 필요)
./gradlew test && ./gradlew postgresTest                                        # 전체 회귀
```

| 회귀 | 결과 |
| --- | --- |
| `./gradlew test` | 2,491건, 실패 0, 오류 0, 건너뜀 37(로컬 인프라 필요 `*LocalIntegrationTest`·`LocalInfrastructureConnectionTest` 16개 클래스의 조건부 스킵, batch 패키지 스킵 0). 5분 9초 |
| `./gradlew postgresTest`(기존 실거래 조회·아파트·챗봇 기준 시점 테스트 포함) | 286건, 실패 0, 오류 0, 건너뜀 0. 9분 22초 |

- 출처: 2026-10-21~22 qa-runner 전체 실행(`_workspace/2026-10-21-164/04b_qa-runner_full-report.md`). 157~164와 4절 수정이 모두
  들어간 미커밋 작업 트리 그대로, 다른 Gradle 테스트 실행이 없는 상태에서 돌렸다. 이 결과에 4절 수정 코드·테스트가 포함된다.
- 그 뒤 바뀐 것은 문서와 동작에 영향 없는 Java 텍스트뿐이다: 주석 2줄(`DemoSeedRunner`·`DemoSeedProperties`의 삭제된 클래스
  언급 제거), 2026-10-22 감사 반영(`BatchInternalController` Swagger 400 설명 문자열, `PipelineResult`·
  `ApartmentMatchRuleDeletionService` Javadoc, `IngestPipelineIntegrationPostgresTest` 주석). 이 변경 뒤에는
  `./gradlew compileJava compileTestJava`만 확인했다.
- 2026-10-22 사용자 결정 U1로 점검 SQL I5 조건(`AND g.reason_code <> 'PARSE_ERROR'`)과 테스트(`IngestConsistencyCheckerPostgresTest`
  I5 2건, `u1_…`)가 바뀌었다. 바뀐 클래스만 다시 돌렸다(2026-10-22 09:50): `IngestConsistencyCheckSqlFormatTest` 3건,
  `IngestConsistencyCheckerPostgresTest` 12건, `IngestPipelineIntegrationPostgresTest` 17건, 모두 실패 0·건너뜀 0. 위 전체 회귀
  표는 이 변경 전 결과다.

## 3. 검증 방식 메모

- 장애 주입은 기능 코드를 바꾸지 않고 테스트 안에서만 한다: 외부 API는 mock 예외, DB 오류는 `NOT VALID` 임시 CHECK
  제약(시나리오 끝에 `finally`로 제거).
- "서버 강제 종료"는 실패한 실행의 메타·원장을 SQL로 `STARTED`·`RUNNING`으로 되돌려 재현한다(162 테스트와 같은 방식).
- 동시 실행은 단지목록 mock이 래치에서 기다리게 해 "실행 중"을 만든다.

## 4. 발견 사항과 처리

검증 중 코드 읽기로 찾고 재현 테스트로 확인한 사항이다. 2026-10-21 사용자 결정·승인으로 157~163 쪽에서 고쳤다(이 스펙의
"기능 코드를 바꾸지 않는다"는 164 범위 규칙이며, 수정은 각 스펙의 Spec Change Log에 기록했다). 수정 확인 테스트는 2.1 표 아래다.

| 번호 | 내용 | 처리 |
| --- | --- | --- |
| 164-A | 같은 Partition에 정상 거래와 dedup_key가 같은 `PARSE_ERROR` 거래가 오면 같은 Chunk에서 저장·결손 해결 뒤 결손을 기록해 `gap_key` = 저장된 dedup_key인 `PENDING`이 남았다(I5 위반, Chunk 순서에 따라 RESOLVED·PENDING이 갈리고 거짓 RESOLVED 이력 누적) | **수정**: `TradeDuplicateResolver`가 같은 키의 `PARSE_ERROR` 항목도 쌍둥이로 흡수(남는 1건으로 바꿔 `matched`로 셈, `fetched = matched + gap` 유지). BATCH_INGEST 10.5, 160 Spec Change Log |
| 164-B | 저장된 거래가 다음 수집에서 매칭에 실패하면 옛 `apartment_id` 행이 남고 같은 키 PENDING이 생겼다(I5 위반) | **사용자 결정 D2**: 매칭 실패면 행을 지우고 같은 키 PENDING 결손으로 기록(Writer, 한 Chunk 트랜잭션). 관리자 규칙 삭제는 소프트 삭제(V40) + 그 규칙으로 붙은 거래 떼어내기 서비스(207이 호출), 지운 규칙은 그 아파트로의 자동 매칭 금지 표시. BATCH_INGEST 9.2·9.7·10.5, 159·160·161 Spec Change Log |
| 164-C | 인수 조건 "Step `writeCount` = 원장 `inserted+updated`"는 현재 설계에서 성립하지 않는다(Processor가 결손도 Writer로 넘김) | **사용자 결정 D1**: 인수 조건을 "`readCount = writeCount = 원장 fetched(237)`, 원장 `inserted+updated = 231`"로 변경, 코드 그대로. 164 Spec Change Log |
| 164-D | Worker Step 종료 때 원장 기록이 DB 오류로 실패하면 리스너가 `ExitStatus.FAILED`만 돌려 `BatchStatus`가 `COMPLETED`로 남고 Job `COMPLETED`(재시작 불가), 원장 `RUNNING` 고착(I4 위반 지속) | **수정**: 리스너가 StepExecution을 `FAILED`로 바꾸고 예외를 실패 목록에 넣은 뒤 원장을 `FAILED`·`DB_ERROR`로 한 번 더 기록. Spring Batch 5.2.6 `AbstractStep`은 afterStep 뒤 StepExecution을 저장하므로(소스 확인) Job `FAILED` → `restart`로 복구되는 것을 `fix164D_…`로 확인. BATCH_INGEST 12.3, 162 Spec Change Log |

**사용자 결정 U1(2026-10-22, A안)**: 저장된 거래가 다음 수집에서 같은 키로 `PARSE_ERROR`만 오면(같은 Partition에 정상
쌍둥이 없음) 저장 행은 유지하고 같은 키 PENDING 결손도 응답 깨짐 신호로 유지한다. Writer·`TradeNormalizer`는 바꾸지 않았고
D2 떼어내기는 매칭 실패에만 적용한다. 점검 SQL I5는 `status = 'PENDING'`·`reason_code = 'PARSE_ERROR'`·같은 키 저장 행인
경우만 뺀다(`AND g.reason_code <> 'PARSE_ERROR'`). 다음 수집에서 정상 값이 오면 UPSERT와 같은 Chunk에서 결손이
`RESOLVED`(`BATCH`)로 닫힌다(`u1_…`로 확인). BATCH_INGEST 10.7·14.2.

## 5. 실측 리허설(축소 범위 1차, 2026-10-22~23)

매트릭스 13행. 157~163 머지 후, **로컬 DB 복제본에서만** 실행한다. 운영 DB와 원본 로컬 DB(`ssabangpalbang-postgres` 기본
볼륨)는 건드리지 않는다. 실제 공공데이터·카카오 API 호출은 2026-10-21 사용자 허용 범위(서울 25개 구 × 202107~현재 월)
안에서만 한다. 범위를 바꾸려면 Ask First다.

### 5.1 환경

| 항목 | 값 |
| --- | --- |
| 실행 일시 | 2026-10-22 14:15~14:38(1차, K-apt 주소 폐기로 실패), 2026-10-23 14:52~15:04(2·3차) |
| 커밋 | develop `509eb75`(1차), develop `6e12d2b` + 브랜치 `feature/S15P31F104-158-kapt-api-v4-v5`(2·3차) |
| 복제본 DB(컨테이너·DB 이름·포트) | `ssabangpalbang-postgres-rehearsal`·`ssabangpalbang_rehearsal`·`127.0.0.1:55432`(리허설 후 `docker rm -fv`로 삭제) |
| 원본 덤프 시각·`apartment`·`apartment_transaction` 행 수 | 2026-10-22 14:15, 3,381 / 198,501. 원본에는 다른 브랜치의 V38~V40(`add_apartment_ingest_ledger`·`add_spring_batch_schema`·`add_public_data_quota_usage`)이 있어, 사용자 승인으로 **복제본에서만** 그 객체와 이력 38~40행을 지우고 V37 상태에서 시작했다(원본은 그대로) |
| 범위 | 1차: 서울 25개 구 × `202107`~`202610`. 2·3차: **사용자 결정으로 축소** — 강남구(`--batch.ingest.lawd-codes=11680`) × `202608`~`202610` |
| JVM 옵션(최대 힙) | 기본값(Java 21, `-Xmx` 미지정) |
| 키 출처 | 이전 프로젝트 `infra/.env.local`의 값을 셸 환경변수로만 주입(값은 기록하지 않음) |

### 5.2 절차

**안전 원칙**: 원본 로컬 DB(`ssabangpalbang-postgres`)는 덤프만 하고 덤프 직후 정지해 둔다. 이후 모든 `psql`은
`-h 127.0.0.1 -p <복제본 포트> -d <복제본 DB>`를 명시하고, 쓰기 전에 대상이 복제본인지 먼저 확인한다. 앱은
`SPRING_DATASOURCE_URL`을 통째로 지정해 복제본에만 붙는다. 아래 예시 값은 포트 `55432`, DB `ssabangpalbang_rehearsal`,
컨테이너 `ssabangpalbang-postgres-rehearsal`이다. 명령 기록에 비밀값이 남지 않게 한다(`set +x`, 값 `echo` 금지).

1. **덤프 후 원본 정지**: 원본 컨테이너 안에서 덤프만 하고(읽기), 컨테이너 자신의 환경변수를 쓴다. 덤프가 끝나면 원본을
   정지한다. 리허설이 끝날 때까지 다시 켜지 않는다(로컬 compose를 다시 올리면 원본이 켜지므로 compose도 올리지 않는다).

   ```bash
   docker exec ssabangpalbang-postgres sh -c 'pg_dump -U "$POSTGRES_USER" -d "$POSTGRES_DB" -Fc -f /tmp/rehearsal.dump'
   docker cp ssabangpalbang-postgres:/tmp/rehearsal.dump ./rehearsal.dump
   docker exec ssabangpalbang-postgres rm -f /tmp/rehearsal.dump
   IMAGE="$(docker inspect -f '{{.Config.Image}}' ssabangpalbang-postgres)"
   docker stop ssabangpalbang-postgres
   ```

2. **복제본 만들기**: 원본과 같은 이미지로 **다른 이름·포트·볼륨**의 컨테이너를 띄우고 복원한다. 복제본 계정·비밀번호는
   셸에서 새로 만든 값이다(원본 비밀번호를 쓰지 않는다).

   ```bash
   export REHEARSAL_PG_USER=rehearsal
   export REHEARSAL_PG_PASSWORD="$(openssl rand -hex 24)"
   docker run -d --name ssabangpalbang-postgres-rehearsal \
     -e POSTGRES_USER="$REHEARSAL_PG_USER" -e POSTGRES_PASSWORD="$REHEARSAL_PG_PASSWORD" \
     -e POSTGRES_DB=ssabangpalbang_rehearsal \
     -p 127.0.0.1:55432:5432 "$IMAGE"
   docker cp ./rehearsal.dump ssabangpalbang-postgres-rehearsal:/tmp/rehearsal.dump
   docker exec ssabangpalbang-postgres-rehearsal pg_restore -U "$REHEARSAL_PG_USER" -d ssabangpalbang_rehearsal \
     --no-owner --no-privileges /tmp/rehearsal.dump
   export PGPASSWORD="$REHEARSAL_PG_PASSWORD"
   ```

3. **대상 확인(모든 psql 작업 전에)**: 결과가 `ssabangpalbang_rehearsal`·`5432`(컨테이너 안 포트)가 아니면 즉시 중단한다.

   ```bash
   psql -h 127.0.0.1 -p 55432 -U "$REHEARSAL_PG_USER" -d ssabangpalbang_rehearsal -v ON_ERROR_STOP=1 \
     -c "SELECT current_database(), inet_server_port();"
   ```

4. **Flyway 이력 확인(복제본, 읽기만)**: 로컬 DB에는 다른 브랜치가 적용한 V38~V40이 저장소의 V38~V40과 다르게 들어 있을 수
   있다(이름·체크섬·만든 테이블이 다름). 그대로 앱을 띄우면 Flyway validate가 실패하거나, 같은 이름 테이블 때문에 저장소 V38이
   실패한다.

   ```bash
   psql -h 127.0.0.1 -p 55432 -U "$REHEARSAL_PG_USER" -d ssabangpalbang_rehearsal -v ON_ERROR_STOP=1 -c "
     SELECT installed_rank, version, description, script, checksum, success
     FROM flyway_schema_history
     WHERE version ~ '^[0-9]+$' AND version::int >= 38
     ORDER BY installed_rank;"
   ```

   - 0행(V37까지)이면 다음 단계로 간다.
   - 저장소의 `V38__add_batch_ingest_schema.sql`·`V39__add_spring_batch_metadata.sql`·
     `V40__add_apartment_match_rule_soft_delete.sql`과 다른 행이 하나라도 있으면 **멈추고 기록한다. 정렬 방법(다른 브랜치
     V38~V40 이력·테이블 제거 범위, 그 브랜치가 남긴 원장·`ingest_gap`·`batch_*` 데이터 정리 범위 등)은 사용자 승인(Ask
     First) 후에만 정하고 실행한다.** 이 문서에는 정렬 SQL을 두지 않는다.

5. **앱 기동(복제본 연결)**: 키 파일 전체를 `source`하지 않는다. 필요한 두 변수만 골라 export하고 값을 출력하지 않는다.
   `SPRING_DATASOURCE_URL`·`USERNAME`·`PASSWORD`를 통째로 지정해 `infra/.env.local`의 DB 설정이 쓰이지 않게 한다.

   ```bash
   KEY_FILE="<이전 프로젝트>/infra/.env.local"
   export PUBLIC_DATA_SERVICE_KEY="$(grep -E '^PUBLIC_DATA_SERVICE_KEY=' "$KEY_FILE" | head -n1 | cut -d= -f2-)"
   export KAKAO_REST_API_KEY="$(grep -E '^KAKAO_REST_API_KEY=' "$KEY_FILE" | head -n1 | cut -d= -f2-)"
   export SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:55432/ssabangpalbang_rehearsal"
   export SPRING_DATASOURCE_USERNAME="$REHEARSAL_PG_USER"
   export SPRING_DATASOURCE_PASSWORD="$REHEARSAL_PG_PASSWORD"
   export BATCH_SCHEDULE_ENABLED=false
   export BATCH_INTERNAL_TOKEN="$(openssl rand -hex 32)"
   ```

   기동 로그의 Flyway·HikariCP 대상 URL이 `127.0.0.1:55432/ssabangpalbang_rehearsal`인지 먼저 확인하고, 다르면 즉시 앱을
   멈춘다(원본은 1단계에서 정지돼 있어 붙을 수 없다). 최대 힙을 재려면 `jstat -gc <pid> 5000 > rehearsal-gc.log`를 함께 돌린다.
6. **I9 스냅샷**(3단계 대상 확인 후, 복제본에만):
   `psql -h 127.0.0.1 -p 55432 -U "$REHEARSAL_PG_USER" -d ssabangpalbang_rehearsal -v ON_ERROR_STOP=1 -c "CREATE TABLE verify_apartment_id_before AS SELECT id FROM apartment;"`
7. **runbook**(BATCH_INGEST 13.7): 재적재 기간 기록 → BATCH_INGEST 7절 백업·사전 확인·정리 SQL. 정리 SQL은 반드시
   `psql -h 127.0.0.1 -p 55432 -U "$REHEARSAL_PG_USER" -d ssabangpalbang_rehearsal -v ON_ERROR_STOP=1`로, 3단계 확인 쿼리를 같은
   세션에서 먼저 실행한 뒤 돌린다 → `POST /internal/v1/batch/pipelines {"fromYm":"202107","toYm":"<실행 월>"}` →
   `/status`의 `latestRun.finishedAt`까지 대기 → 실패 Partition이 있으면 `restart` 후 결과를 그대로 기록한다.
8. **점검**:
   `psql -h 127.0.0.1 -p 55432 -U "$REHEARSAL_PG_USER" -d ssabangpalbang_rehearsal -v ON_ERROR_STOP=1 -f backend/src/main/resources/db/ops/batch_ingest_consistency_check.sql`
   → 모든 쿼리 0행인지(`INFO1`은 정보라 0행이 아닐 수 있다), 같은 접속으로 아래가 0행인지(I9) 본다. 병합·이관으로 정상적으로 지워진 id는 뺀다.

   ```sql
   SELECT id FROM verify_apartment_id_before
   EXCEPT SELECT id FROM apartment
   EXCEPT SELECT unnest(absorbed_apartment_ids) FROM apartment_merge_history
   EXCEPT SELECT manual_apartment_id FROM apartment_transfer_history;
   ```
9. **수치 수집**: 5.4의 SQL·로그로 5.3을 채운다(5.4 SQL도 위와 같은 `-h`·`-p`·`-d`로 실행한다).
10. **정리**: 앱을 멈추고 복제본 컨테이너를 볼륨까지 지운 뒤 덤프 파일과 셸 변수를 지운다. 원본은 그다음에 다시 켠다.

    ```bash
    docker rm -fv ssabangpalbang-postgres-rehearsal
    rm -f ./rehearsal.dump
    unset PGPASSWORD REHEARSAL_PG_PASSWORD PUBLIC_DATA_SERVICE_KEY KAKAO_REST_API_KEY BATCH_INTERNAL_TOKEN \
      SPRING_DATASOURCE_URL SPRING_DATASOURCE_USERNAME SPRING_DATASOURCE_PASSWORD
    docker start ssabangpalbang-postgres
    ```

### 5.3 측정 결과

| 항목 | 값 | 측정 방법(5.4) |
| --- | --- | --- |
| runKey | `20261022_001`(1차), `20261023_001`(2차), `20261023_002`(3차) | 파이프라인 응답 |
| 아파트 Job 소요 시간 | 2차 49.6초(강남구 1개) | ① |
| 아파트 API 호출 수(목록·기본·상세·좌표) | 미측정(포털 사용량 미확인) | ② |
| 아파트 INSERT / UPDATE / 결손 | 2차 1 / 1 / 195 — **결손 195건은 결함**(아래 1)으로 생긴 잘못된 `BASIC_INFO_NOT_FOUND` | ③ |
| 실거래 Job 소요 시간 | 2차 1.5초(3 Partition) | ① |
| 실거래 Partition 수 / 페이지 수 | 3 / 3 | ④ |
| 실거래 fetched / matched / gap | 254 / 222 / 32(매칭률 87.4%, 강남구 202608~202610) | ④ |
| 매칭 방식별 건수·비율(MANUAL_RULE / ROAD_ADDRESS / NAME / NAME_PARTIAL) | 0 / 214(96.83%) / 6(2.71%) / 1(0.45%) — 저장 221행 | ⑤ |
| 결손 사유별 건수 | 실거래 `APARTMENT_NOT_FOUND` 30, `AMBIGUOUS_MATCH` 2 | ⑥ |
| 결손 재처리 Step 소요 시간 / 해결 수 | 0.03초 / 대상 0(같은 실행의 수집 결손 제외, 161 설계대로) | ⑦ |
| JVM 최대 힙 사용량 | 294.6MB(2차, `jstat -gc` 5초 간격 30표본) | ⑧ |
| 실패 Partition과 재시작 결과 | 1차: K-apt 단지목록 V3 폐기로 25개 구 전부 `FAILED`, D3로 실거래 미실행. 3차: V5 기본정보 `04` 봉투가 재시도 3회 후에도 계속돼 강남구 `FAILED(EXTERNAL_API_FAILED, resultCode=04)`, 잘못된 결손 0건, D3로 실거래 미실행. 재시작은 공급자 안정 후로 미룸 | `/status`, 원장 `FAILED` |
| 불변식 I1~I8 결과 | 전부 0행(3차 후) | 점검 SQL |
| I9(재적재 전후 `apartment.id`) | 0행(사라진 id 없음, 3,381 → 3,382) | 5.2 6단계 스냅샷, 8단계 비교 |

**리허설에서 찾은 결함과 조치(브랜치 `feature/S15P31F104-158-kapt-api-v4-v5`)**

1. K-apt API 폐기: `AptListService3/getSigunguAptList3`, `AptBasisInfoServiceV4/getAphus{Bass,Dtl}InfoV4`가 "해당 오픈API 서비스가
   없거나 폐기됨"(HTTP 400)을 돌려줬다. 후속 `AptListService4/getSigunguAptList4`, `AptBasisInfoServiceV5/getAphus{Bass,Dtl}InfoV5`로
   교체하고 주소를 설정값(`dataload.kapt-*-url`)으로 뺐다. 응답 필드 이름은 같았다. 실거래 API는 영향 없음.
2. 게이트웨이 오류 봉투 오분류: V5가 간헐적으로 HTTP 200 + `OpenAPI_ServiceResponse`(`returnReasonCode=04`)를 주는데, 이를
   "단지 없음" 결손으로 분류해 재시도도 하지 않았다(2차 195건). 봉투는 외부 API 오류로 던져 01·02·04·05는 재시도, 나머지는 즉시
   실패하게 고쳤다. 3차에서 재시도 3회 후 Partition `FAILED`, 잘못된 결손 0건을 실제 API로 확인했다.
3. 공급자 상태: 2026-10-23 15시 전후 V5 기본·상세 호출의 약 40%가 `04` 봉투였다. 이 상태에서는 아파트 Partition이 끝까지 성공하기
   어렵고, Chunk 1000(결정 U2)이라 구 하나의 진행이 한 번에 롤백된다. 전체 범위 리허설과 실패 Partition 재시작 검증은 공급자 안정 후
   다시 한다.
   - 2026-10-27 원인 재판정: 호출 간격(rate limit) — 간격 2초에서 해소(0.15초 전부 `04`, 약 1초 약 70% 성공, 3초 10/10 성공).
     K-apt 전용 간격 `dataload.kapt-request-delay-ms`(기본 2000)를 실거래 간격과 분리했다(`docs/BATCH_INGEST.md` 8.2).

### 5.4 측정 SQL·방법

`:run_key`는 리허설 runKey다.

```sql
-- ① Job 소요 시간
SELECT i.job_name, e.job_execution_id, e.status, e.start_time, e.end_time, e.end_time - e.start_time AS elapsed
FROM batch_job_execution e
JOIN batch_job_instance i ON i.job_instance_id = e.job_instance_id
JOIN batch_job_execution_params p ON p.job_execution_id = e.job_execution_id AND p.parameter_name = 'runKey'
WHERE p.parameter_value = :'run_key'
ORDER BY e.job_execution_id;

-- ③ 아파트 원장 합계
SELECT count(*) AS partitions, sum(fetched_count) AS fetched, sum(inserted_count) AS inserted,
       sum(updated_count) AS updated, sum(gap_count) AS gap,
       count(*) FILTER (WHERE status = 'FAILED') AS failed
FROM apartment_ingest_task WHERE run_key = :'run_key';

-- ④ 실거래 원장 합계(페이지 수 = 재시도를 뺀 실거래 API 호출 수)
SELECT count(*) AS partitions, sum(page_count) AS pages, sum(fetched_count) AS fetched,
       sum(matched_count) AS matched, sum(gap_count) AS gap, sum(inserted_count) AS inserted,
       count(*) FILTER (WHERE status = 'FAILED') AS failed
FROM transaction_ingest_task WHERE run_key = :'run_key';

-- ⑤ 매칭 방식별
SELECT match_method, count(*), round(100.0 * count(*) / sum(count(*)) OVER (), 2) AS pct
FROM apartment_transaction GROUP BY match_method ORDER BY match_method;

-- ⑥ 결손 사유별(PENDING)
SELECT data_type, reason_code, count(*) FROM ingest_gap WHERE status = 'PENDING'
GROUP BY data_type, reason_code ORDER BY data_type, reason_code;

-- ⑦ 결손 재처리 Step
SELECT s.start_time, s.end_time, s.end_time - s.start_time AS elapsed, s.read_count AS targeted,
       s.write_count AS resolved, s.filter_count AS still_failed, s.status
FROM batch_step_execution s
JOIN batch_job_execution_params p ON p.job_execution_id = s.job_execution_id AND p.parameter_name = 'runKey'
WHERE p.parameter_value = :'run_key' AND s.step_name = 'transactionGapReprocessStep';
```

- ② 아파트 API 호출 수: 공공데이터포털 마이페이지의 API별 일일 사용량(리허설 전후 차이)과 카카오 개발자 콘솔 호출 통계로
  잰다. 같은 날 다른 호출과 섞이지 않게 한다. 재시도 횟수는 로그 `[batch] 외부 API 호출 실패 n/3`로 따로 센다.
  실거래 API 호출 수도 같은 방법으로 재고 ④의 페이지 합과 비교한다.
- ⑧ 최대 힙: `rehearsal-gc.log`(`jstat -gc`)에서 `S0U+S1U+EU+OU`의 최댓값(KB). 측정 간격(5초)을 함께 적는다.
- 매칭률은 `matched / fetched`(④)로 적고, 이전 표본(강남구 2026-06, 도로명 82.5%)과 비교할 때 기준이 다름(전체 기간·
  25개 구, 이전 스크립트와 규칙 차이)을 함께 적는다.

## 6. 남은 운영 한계

- 점검 SQL은 Job이 실행 중이 아닐 때 돌린다(I3 일시 위반 가능). 운영 DB에서도 SELECT만 하지만 `batch_step_execution`
  전체를 창 함수로 훑으므로 메타가 많이 쌓이면 느려질 수 있다(실측 전).
- Batch 메타를 보존 기간 후 정리하면 그 원장은 I3에서 빠진다(비교 대상 없음). I4는 메타가 없으면 위반으로 나온다.
- 강제 종료 직후의 고립 `RUNNING`은 메타도 실행 중이라 SQL로 구분할 수 없다. 기동 시 정리(BATCH_INGEST 12.4)가 맡는다.
- I7은 BATCH_INGEST 7절 정리·재적재 전 기존 행 때문에 위반이 나온다. 리허설에서 0행이면 `match_method` NOT NULL 전환(157 Deferred)의
  근거가 된다.
- 4절 발견 4건은 처리했다(결정 D1·D2, 결함 수정 164-A·164-D). 4절 끝의 저장 거래 + 같은 키 `PARSE_ERROR`는 사용자 결정 U1(2026-10-22)로 I5 예외 처리했다.
- 로컬 DB의 다른 브랜치 V38~V40 정렬 방법은 리허설 전에 사용자 승인이 필요하다(5.2 4단계).
