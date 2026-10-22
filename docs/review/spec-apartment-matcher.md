---
title: '아파트 메모리 매칭 모듈 구현 (BATCH-003)'
type: 'feature'
created: '2026-10-20'
status: 'approved'
baseline_commit: 'e5bfbfba815d504507ea52bb0285dc7569204b31'
jira: 'S15P31F104-159'
context: ['docs/review/spec-batch-ingest-schema.md', 'docs/review/spec-apartment-sync-job.md', '.claude/skills/ssbp-backend/references/batch-ingest.md', 'docs/BATCH_INGEST.md']
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 실거래와 아파트 기준정보는 공통 식별자가 없어 주소·단지명으로 연결해야 한다. 지금 `ApartmentTransactionDataLoadService`는 시군구마다 `도로명|본번|부번 → apartmentId` Map을 만들고 **같은 키의 두 번째 단지를 버린 채 첫 단지에 연결**한다(`toMap(..., (first, ignored) -> first)`). 실패 사유도 구분하지 않고 건수만 로그로 남기며, 단지명 기반 보조 규칙(+2.4%)과 관리자 수동 규칙이 없다.

**Approach:** 실거래 1건을 받아 `apartment.id` 또는 사유 있는 실패를 돌려주는 순수 Java 매칭 모듈을 만든다. Job 시작 시 아파트·수동 규칙을 한 번 읽어 불변 스냅샷을 만들고, 매칭은 메모리에서만 한다. 순서는 수동 규칙 → 도로명 → 법정동+단지명 → 같은 법정동 부분일치이며, 후보가 여럿이면 단지명으로 좁히고 그래도 남으면 연결하지 않는다. Job 연결(160)·결손 재처리(161)·관리자 화면(207)이 이 모듈을 그대로 쓴다.

## Boundaries & Constraints

**Always:**
- 매칭 순서와 결과 `match_method`:
  1. `MANUAL_RULE`: `apartment_match_rule`에서 `(aptSeq, aptDong)`을 먼저 찾고, 없으면 `(aptSeq, '')`(단지 전체)를 찾는다.
  2. `ROAD_ADDRESS`: 키 `lawd_code|도로명|건물본번|부번`. 도로명은 공백 제거, 번호는 숫자로 바꿔 선행 0 제거, 부번 없음은 0. 아파트 쪽은 `apartment.address`를 기존 `RoadAddressKey.fromFullAddress`로, 실거래 쪽은 `roadNm`·`roadNmBonbun`·`roadNmBubun`을 `RoadAddressKey.fromParts`로 만든다.
  3. `NAME`: 키 `법정동코드(10자리)|정규화 단지명`. 아파트 쪽 법정동코드는 `legal_dong_code`, 실거래 쪽은 `sggCd + umdCd`.
  4. `NAME_PARTIAL`: 같은 법정동 안에서 정규화 단지명이 서로 포함 관계인 아파트가 **정확히 1개**일 때만. 양쪽 정규화 이름이 모두 2자 이상일 때만 비교한다.
- 단지명 정규화는 이전 실측 스크립트 `Get-NameKey` 규칙을 그대로 옮긴다(Design Notes). 아파트는 `name`+`dong_name`, 실거래는 `aptNm`+`umdNm`을 입력으로 쓴다.
- 한 단계에서 후보가 2개 이상이면 정규화 단지명이 같은 후보만 남긴다. 1개가 되면 그 단계의 방식으로 매칭하고, 0개 또는 2개 이상이면 **다음 단계로 넘어가지 않고** `AMBIGUOUS_MATCH`로 끝낸다.
- 실패 사유(2026-10-20 사용자 결정으로 `APARTMENT_NOT_REGISTERED` 폐지):
  - 모든 단계에서 연결 못 함(K-apt 미등록 단지 포함) → `APARTMENT_NOT_FOUND`. 미등록 단지도 관리자가 아파트를 수동 생성한 뒤 수동 규칙으로 연결할 대상이므로 따로 구분하지 않는다.
  - 후보는 있었으나 하나로 확정 못 함 → `AMBIGUOUS_MATCH` (위 규칙)
  - `sggCd` 또는 `umdCd`가 없거나 형식 오류(5자리 숫자 아님) → `INVALID_FIELD`
- 실패 결과에는 사유와 함께 검토용 정보(시도한 키, 후보 apartment id 최대 5개)를 담는다.
- 모든 결과에 `matcher_version`을 담는다. 값은 상수 `"match-v1"`이며, 규칙을 바꾸면 올린다.
- 스냅샷은 생성 후 바뀌지 않는다(불변 컬렉션). 스냅샷을 만드는 DB 조회는 아파트 1회 + 수동 규칙 1회뿐이고, 매칭 중에는 DB를 조회하지 않는다.
- 같은 입력과 같은 스냅샷이면 항상 같은 결과를 낸다(후보 정렬은 `apartment.id` 오름차순).

**Ask First:**
- 실제 응답 기반 평가용 픽스처를 만들려면 공공데이터 키로 API를 호출해야 할 때(키 사용 승인 필요).
- 평가 결과 도로명 단계 매칭률이 82.5%보다 눈에 띄게 낮을 때(규칙 이식 오류 가능성).
- `Get-NameKey` 규칙을 바꾸거나 새 규칙을 추가하고 싶을 때.
- 158이 `GapReasonCode` 같은 사유 enum을 다른 이름·위치로 이미 만들었을 때.

**Never:**
- 후보가 여럿일 때 첫 번째·가장 가까운 후보를 임의로 고르지 않는다.
- 매칭 중 DB를 조회하지 않는다. 스냅샷을 Spring Batch `ExecutionContext`에 넣지 않는다(DB에 직렬화됨).
- 실거래 데이터로 `apartment` 행을 새로 만들지 않는다. 자동 aptSeq→apartment 매핑을 저장하지 않는다.
- 기존 `ApartmentTransactionDataLoadService`의 매칭 로직을 이 스펙에서 바꾸지 않는다(제거는 163).
- `aptSeq` 하나만으로 매칭하지 않는다(수동 규칙 제외). 로컬 DB에서 한 aptSeq가 두 아파트에 걸린 사례가 있다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 수동 규칙(동) | 규칙 `(11500-49, '101') → A`, 거래 aptSeq `11500-49`, aptDong `101` | `Matched(A, MANUAL_RULE)` | — |
| 수동 규칙(단지 전체) | 규칙 `(X, '') → B`, 거래 aptSeq `X`, aptDong `203` | `Matched(B, MANUAL_RULE)` | — |
| 도로명 단일 | 키 `11680|역삼로|314|0`에 아파트 1개 | `Matched(id, ROAD_ADDRESS)` | — |
| 도로명 선행 0 | 거래 `roadNmBonbun='00314'`, `roadNmBubun='00000'` | 키 `...|314|0`으로 매칭 | — |
| 도로명 다수→이름으로 확정 | 같은 키에 아파트 2개, 정규화 이름이 거래와 같은 것이 1개 | `Matched(그 id, ROAD_ADDRESS)` | — |
| 도로명 다수→확정 불가 | 같은 키에 2개, 이름 일치 0개 또는 2개 | `Unmatched(AMBIGUOUS_MATCH, 후보 2개)` | 다음 단계로 안 넘어감 |
| 시군구가 다른 같은 도로명 | 다른 lawd에 같은 `도로명|번호` | 거래의 lawd 쪽 아파트에만 매칭 | — |
| 단지명 매칭 | 도로명 없음, `법정동|정규화이름` 1개 | `Matched(id, NAME)` | — |
| 이름 정규화 | `래미안대치팰리스(1단지)` ↔ `래미안 대치팰리스 아파트` | 같은 키 | — |
| 부분일치 단일 | 같은 법정동 `개나리푸르지오` ↔ 거래 `역삼개나리푸르지오`(포함), 후보 1 | `Matched(id, NAME_PARTIAL)` | — |
| 부분일치 다수 | 포함 관계 후보 2개 이상 | `Unmatched(AMBIGUOUS_MATCH)` | — |
| 너무 짧은 이름 | 정규화 이름 1자 | 부분일치 비교 안 함 | — |
| 도로명 주소 없는 아파트 | `address`가 지번 주소(로컬 DB 26건) | 도로명 인덱스에 없음, NAME·NAME_PARTIAL로만 매칭 | — |
| 미등록 단지 | 거래 법정동에 아파트 0개 | `Unmatched(APARTMENT_NOT_FOUND)` | — |
| 못 찾음 | 법정동에 아파트 있으나 모든 단계 실패 | `Unmatched(APARTMENT_NOT_FOUND)` | — |
| 수동 생성 아파트 | 관리자가 만든 아파트 + 수동 규칙 `(aptSeq,'')` | 다음 실행부터 `Matched(id, MANUAL_RULE)` | — |
| 필수 필드 누락 | `umdCd` null 또는 `'1060'` | `Unmatched(INVALID_FIELD)` | — |
| 실제 사례: aptSeq 공유 | `11500-49` 거래, 도로명 `화곡로68길 103` | 등촌우성102동에만 매칭(101동은 `115`) | — |
| DB 조회 0회 | 거래 10,000건 매칭 | 스냅샷 생성 후 추가 쿼리 0회 | — |

</frozen-after-approval>

## Code Map

- `backend/src/main/java/com/ssafy/ssabangpalbang/batch/matching/MatchMethod.java` (신규) -- `MANUAL_RULE`, `ROAD_ADDRESS`, `NAME`, `NAME_PARTIAL` (V38 CHECK와 같은 값)
- `.../batch/matching/TradeMatchInput.java` (신규) -- record: `sggCd, umdCd, umdNm, aptNm, aptSeq, aptDong, roadNm, roadNmBonbun, roadNmBubun`
- `.../batch/matching/MatchResult.java` (신규) -- sealed: `Matched(apartmentId, method, matcherVersion)`, `Unmatched(reasonCode, detail, candidateIds, matcherVersion)`
- `.../batch/matching/ApartmentNameKey.java` (신규) -- `Get-NameKey` 이식(정적 함수)
- `.../batch/matching/ApartmentMatchSnapshot.java` (신규) -- 불변 인덱스 4개: 수동 규칙 `(aptSeq,aptDong)→id`, 도로명키→후보 List, `법정동|이름키`→후보 List, 법정동→`(id, 이름키)` List
- `.../batch/matching/ApartmentMatchSnapshotLoader.java` (신규, JdbcTemplate) -- `SELECT id, name, address, dong_name, legal_dong_code, district_code FROM apartment` 1회, `SELECT apt_seq, apt_dong, apartment_id FROM apartment_match_rule` 1회
- `.../batch/matching/ApartmentMatcher.java` (신규) -- `MatchResult match(TradeMatchInput)`; 상태 없음, 스냅샷을 생성자로 받음. `MATCHER_VERSION = "match-v1"`
- `.../batch/gap/GapReasonCode.java` -- 158이 만들었으면 재사용, 없으면 신규(enum 문자열 = V38 규약)
- `.../apartment/dataload/support/RoadAddressKey.java` -- 변경 없이 재사용(필요 시 lawd 접두는 매처에서 붙임)
- 테스트 (신규): `ApartmentNameKeyTest`, `ApartmentMatcherTest`(H2 불필요, 순수 단위), `ApartmentMatchSnapshotLoaderPostgresTest`(`@Tag("postgres")`), 평가 테스트 `ApartmentMatcherEvaluationTest`(`@Tag("matching-eval")`, 픽스처가 있을 때만)
- `backend/build.gradle` -- `test` 태스크 `excludeTags`에 `matching-eval` 추가
- `docs/BATCH_INGEST.md` -- 매칭 순서·정규화 규칙·실패 사유 정의·matcher_version 규칙

## Contracts

- REST / Kafka: 변경 없음.
- DB: 스키마 변경 없음. 읽기 전용(`apartment`, `apartment_match_rule`).
- 모듈 계약(160·161·207이 사용):
  - `ApartmentMatchSnapshotLoader.load(): ApartmentMatchSnapshot`
  - `new ApartmentMatcher(snapshot).match(TradeMatchInput): MatchResult`
  - `Matched.method()` → `apartment_transaction.match_method`, `matcherVersion()` → `matcher_version`
  - `Unmatched.reasonCode()` → `ingest_gap.reason_code`, `detail()`(≤1,000자) → `reason_detail`, `matcherVersion()` → `ingest_gap.matcher_version`
- Spring 빈 등록 방식(`@JobScope` 등)은 160에서 정한다. 159는 POJO + 로더 빈만 제공한다.
- 레이어: backend-dev만.

## Tasks & Acceptance

**Execution:**
- [ ] [backend] `ApartmentNameKey` -- `Get-NameKey` 규칙 이식과 표 기반 단위 테스트
- [ ] [backend] `MatchMethod`, `TradeMatchInput`, `MatchResult`, `GapReasonCode`(재사용 또는 신규)
- [ ] [backend] `ApartmentMatchSnapshot`, `ApartmentMatchSnapshotLoader` -- 불변 인덱스, 쿼리 2회
- [ ] [backend] `ApartmentMatcher` -- 4단계 순서, 후보 좁히기, 실패 사유 판정
- [ ] [backend] 테스트 -- I/O 매트릭스 전 행을 단위 테스트로, 로더 Postgres 테스트, 평가 테스트 골격(`@Tag("matching-eval")`)
- [ ] [backend] `build.gradle` -- `matching-eval` 태그 기본 제외
- [ ] [docs] `docs/BATCH_INGEST.md` -- 매칭 규칙 절

**Acceptance Criteria:**
- Given I/O 매트릭스의 각 입력과 스냅샷, when `match`를 호출하면, then 표의 Expected와 같은 `MatchResult`(방식·사유·후보 수 포함)가 나온다.
- Given 같은 도로명 키에 아파트 2개(id 10, 20)이고 거래 단지명이 둘 다와 다름, when 매칭하면, then `Unmatched(AMBIGUOUS_MATCH, candidateIds=[10,20])`이고 NAME 단계 결과로 바뀌지 않는다.
- Given 수동 규칙 `(X,'101')→A`와 `(X,'')→B`, when aptDong `101`이면 A, `102`이면 B로 매칭된다.
- Given 스냅샷 생성 후 JdbcTemplate mock, when 거래 10,000건을 매칭하면, then mock 호출 수는 생성 때의 2회에서 늘지 않는다.
- Given 아파트 3,381건 규모 스냅샷, when 거래 200,000건을 매칭하면, then 단위 테스트 환경에서 10초 이내에 끝난다(인덱스 조회만 사용 확인용).
- Given 평가 픽스처(강남구 `11680`·`202606` 실제 응답과 해당 구 아파트), when 평가 테스트를 실행하면, then 단계별 건수·비율과 사유별 미매칭 건수를 출력하고, 도로명 단계 비율이 이전 실측 82.5%와 ±1%p 안이다.

## Spec Change Log

- 2026-10-21 (사용자 결정 D2, 164 검토 164-B): 수동 매칭 규칙을 소프트 삭제한다(V40 `apartment_match_rule.deleted_at`, `(apt_seq, apt_dong)`은 살아 있는 규칙끼리만 부분 UNIQUE). ① `MANUAL_RULE`은 살아 있는 규칙(`deleted_at IS NULL`)만 쓴다(동 → 단지 전체 순서 그대로). ② 지운 규칙은 "그 aptSeq(+동) 거래를 그 아파트에 자동 매칭하지 않는다"는 표시다. 자동 매칭(ROAD_ADDRESS·NAME·NAME_PARTIAL) 결과가 거래 키 `(aptSeq, aptDong)`·`(aptSeq, '')`의 지운 규칙이 가리키던 아파트면 `APARTMENT_NOT_FOUND`로 끝낸다. 다른 아파트로의 자동 매칭과 `AMBIGUOUS_MATCH`는 막지 않고, 같은 키에 살아 있는 규칙이 있으면 그 규칙이 우선한다. 같은 키의 지운 규칙이 여럿이면 아파트별로 판정한다. ③ 스냅샷 쿼리는 그대로 2회다(규칙 조회가 `deleted_at IS NOT NULL AS deleted`를 함께 읽는다). ④ 해석: 동 키와 단지 전체 키의 지운 규칙이 둘 다 있으면 금지 대상은 합집합으로 본다(동 키의 지운 규칙이 있다고 단지 전체 키의 금지가 풀리지 않는다). ⑤ `matcher_version`은 `match-v1` 그대로 둔다: v1은 아직 배포·재적재 전이고, 지운 규칙이 없으면 결과가 같다. 배포 후 규칙을 바꾸면 올린다. 규칙 삭제 서비스는 `ApartmentMatchRuleDeletionService`(207이 호출, BATCH_INGEST 9.7).

## Design Notes

**`Get-NameKey` 이식 규칙(순서대로, 이전 프로젝트 `privateDocs/data/probe-matching-addr.ps1`):**
1. trim
2. `\d+\s*동\s*[~\-,][^)]*동` 제거 (예: `101동~105동`)
3. `\([^)]*\)`, `（[^）]*）` 제거
4. 공백 전부 제거
5. `[·,．.\-_/]` 제거
6. 끝의 `아파트` 제거
7. `제(\d)` → `$1`, `(\d)\s*차` → `$1`, `(\d)\s*단지` → `$1`, 끝의 `단지` 제거
8. 동 이름(`dong_name`/`umdNm`)에서 끝 `동`을 뗀 값으로 시작하고 그보다 길면 그 접두를 제거 (예: `역삼개나리` → `개나리`)

**기준선 주의:** 82.5%(도로명만)와 84.8%(+이름 +부분일치)는 **강남구 2026-06 한 달** 표본 측정값이다. 서울 전체·전체 기간 값은 160 적재 후 164에서 실측한다. 이전 스크립트는 같은 키의 첫 단지를 고르므로, 이 모듈(다수 후보 → 이름으로 좁히기 → 실패)과 수치가 약간 다를 수 있다.

**실패 사유 정의(2026-10-20 사용자 결정):** `APARTMENT_NOT_REGISTERED`는 쓰지 않는다. K-apt 미등록 단지도 관리자가 아파트를 수동으로 만든 뒤 `apartment_match_rule`로 연결할 수 있어야 하므로, 연결 못 한 거래는 모두 `APARTMENT_NOT_FOUND`로 남겨 관리자 검토 대상으로 둔다. 수동 생성 아파트는 K-apt 목록에 없으므로 ApartmentSyncJob(158)이 갱신·삭제하지 않는다.

**실데이터 관찰(로컬 DB, 2026-10-20):** 실거래 aptSeq가 아파트 2개에 걸린 사례 4건. `11500-49`(등촌우성101동/102동, 도로명 115/103), `11710-131`(오금현대백조/임대, 15/20), `11740-171`(천호삼성아파트/임대, 6/15), `11305-13`(미아벽산임대 278건/벽산라이브파크 2건 — 임대 단지에 278건은 오매칭 의심). 앞의 3건은 도로명이 달라 이 모듈로 올바르게 갈린다.

**구조:** 매처를 Spring 빈이 아닌 POJO로 두는 이유는 스냅샷 수명(Job 1회)과 테스트 용이성 때문이다. 160이 `@JobScope` 빈 또는 `JobExecutionListener`에서 로더를 호출해 만든다.

## Verification

**Commands:**
- `cd backend && ./gradlew test --tests '*ApartmentNameKey*' --tests '*ApartmentMatcher*'` -- 단위 테스트 통과
- `cd backend && ./gradlew postgresTest --tests '*ApartmentMatchSnapshotLoader*'` -- Docker 필요
- `cd backend && ./gradlew test` -- 전체 회귀 통과(`matching-eval` 제외)

**Manual checks (if no CLI):**
- 평가 픽스처가 준비되면 `./gradlew test --tests '*ApartmentMatcherEvaluation*' -DincludeTags=matching-eval`(구현 시 실행 방법 확정)로 단계별 매칭률을 확인하고 결과를 이 스펙 Spec Change Log에 기록한다.

## Deferred

- `11305-13` 미아벽산임대 278건 오매칭 의심 확인 → 160 재적재 후 164 또는 207 검수.
- 평가 픽스처 수집(실제 API 응답 저장) → 키 사용 승인 후.
- 관리자 수동 아파트 생성(`complex_code` 규칙, 좌표 입력) → 207.
- 이름 유사도(편집거리 등) 같은 추가 규칙 → 범위 밖.
