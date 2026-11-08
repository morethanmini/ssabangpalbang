---
title: '미매칭 실거래 aptSeq 묶음의 K-apt 후보 추천을 대표 주소 지오코딩 거리 기준으로 바꾸기'
type: 'feature'
created: '2026-11-05'
status: 'done'
baseline_commit: '1801654330842bf86238dd0682aca04bf2cd3860'
jira: '없음(2026-11-05 사용자: Jira 만들지 않음)'
context:
  - '_workspace/2026-11-05-001-geo-candidate-recommend/00_input_request.md (요청·운영 실측·지오코딩 테스트)'
  - 'docs/BATCH_INGEST.md 8.3·8.7(좌표 조회·키 노출 방지), 8.9·8.10(수동 단지·병합), 9.2(매칭 순서), 13.5(내부 배치 API), 15(207 미매칭 연결), 16(226 검수·재연결)'
  - 'docs/API.md "관리자 실거래 미매칭 연결 API 공통 정책" ~ "미매칭 실거래 목록 조회"(38841~), "내부 배치 적재 API 공통 정책"(35936~)'
  - 'docs/review/spec-admin-transaction-gap-link.md (207 BE), spec-admin-transaction-gap-web.md (225 FE), spec-admin-transaction-link-review-web.md (227 FE), spec-admin-transaction-relink.md (226 BE)'
  - '.claude/skills/ssbp-backend/references/batch-ingest.md'
  - 'docs/ops/FLYWAY_MIGRATION_GUARD.md (origin/develop, 번호·SQL 제한)'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 관리자 미매칭 실거래 작업 화면(225)의 "추천 아파트" 표는 매처가 남긴 후보(`candidateApartmentIds`: 같은 도로명 키 여러 개 =
`AMBIGUOUS_MATCH`, 단지명 부분일치 = `REVIEW_REQUIRED`), 같은 기준 값 아파트, 224 중복 확인(주소·이름) 결과를 모은 것이라, 결손의 대부분인
`APARTMENT_NOT_FOUND`(aptSeq 4,696개)에는 후보가 없거나 "이름이 비슷한 단지"뿐이어서 무엇을 근거로 골라야 하는지 애매하다. 실거래는 aptSeq로
묶이므로 묶음 하나를 단지 하나에 연결하면 그 묶음 거래가 한 번에 풀리는데(대기 aptSeq 5,012개 / 42,290건), 묶음 단위의 위치 근거가 없다.

**Approach:** aptSeq 묶음마다 원문에서 대표 주소(최빈 지번, 없거나 못 찾으면 최빈 도로명)를 골라 기존 `KakaoGeocodingClient`로 한 번 좌표를 구해
aptSeq 단위 캐시 테이블에 저장하고, 조회 때 같은 법정동의 단지 좌표와 하버사인 거리를 계산해 가까운 순 최대 3개를 근거(거리·거리 동률·준공연도 차이·
동 번호 앞자리 ↔ 단지 번호 일치·같은 aptSeq 기존 연결·매처 후보 여부·지운 규칙·참고용 카카오 건물명)와 함께 보여 준다. AI는 쓰지 않고 자동 연결도
하지 않는다. 관리자는 지금처럼 수동 매칭 규칙(207)으로 확정하며, 매처·`match_method`·매칭률은 바뀌지 않는다.

## Boundaries & Constraints

**Always:**
- 추천 단위는 **aptSeq 묶음**이다(사용자 확정). 동 단위 판단은 근거(동 번호 앞자리 일치 건수)로만 보여 주고, 동 규칙 적용은 기존 207 연결 규칙
  패널(특정 동)로 한다.
- 대표 주소는 **지번 우선**(사용자 확정): 최빈 (법정동코드, 지번) → 카카오 결과 중 `address.b_code`가 그 법정동코드와 같은 첫 결과만 채택. 채택 못 하면
  최빈 도로명(시군구+도로명+본번[-부번])으로 한 번 더. 둘 다 못 하면 `NOT_FOUND`. 법정동코드가 다른 결과의 좌표는 쓰지 않는다.
- 후보는 대표 주소의 법정동코드와 `apartment.legal_dong_code`가 같은 **현재 존재하는** 단지(병합 흡수로 지워진 행 제외)다. MANUAL 단지 포함 여부는
  Ask First Q5 결과를 따른다(권장안: 포함).
- 거리는 하버사인(지구 반경 6,371,008.8m), 정수 m 반올림. 정렬은 거리(m) 오름차순 → 동 번호 앞자리 일치 건수 내림차순 → `apartment.id` 오름차순.
  거리 차가 1m 미만인 다른 후보가 있으면 `distanceTied=true`(동률 허용, 사용자 확정). 반경 상한(Ask First Q3, 권장 1,000m) 안에서 최대 3개.
- 후보·근거는 **조회 때마다** 현재 `apartment`·`apartment_transaction`·`apartment_match_rule`·결손에서 계산한다. 캐시에는 대표 주소와 카카오 결과
  (좌표·건물명)만 둔다. 그래서 단지 좌표·병합·규칙이 바뀌어도 캐시를 지울 필요가 없다.
- 카카오 호출은 기존 `KakaoGeocodingClient`만 쓴다(같은 `kakao.rest-api-key`, 같은 `dataload.request-delay-ms` 간격, `ExternalApiException`의
  안전한 메시지만 로그). aptSeq당 최대 2회(지번 1 + 도로명 1). 같은 법정동에 후보 단지가 하나도 없으면 호출하지 않는다(`SKIPPED_NO_APARTMENT`).
- 기존 API(`GET .../transaction-gaps/groups`, `GET .../transaction-gaps`)의 응답 필드·의미는 바꾸지 않는다(`candidateApartmentIds`·
  `candidateWarnings`·`matchKeyCompare` 유지, 결손 목록 표도 그대로). 추천은 새 엔드포인트로만 준다.
- 화면 표기는 "거리 추천" + 근거다. 확률·% 표기를 쓰지 않는다. 기존 금지어(`미등재`(의심 제외)·`오매칭`·`잘못 연결` 등)도 지킨다.
- 마이그레이션은 V104(아래 Contracts). 구현 시작 전에 이 브랜치를 최신 `origin/develop`에 맞추고, 병합 직전 develop 최신 번호를 다시 확인해
  겹치면 최신+1로 옮긴다. `python infra/cd/migration_guard.py --repo . --base origin/develop --head HEAD`가 PASS여야 한다.

**Ask First 결정(2026-11-05 사용자):** Q1=A(새 캐시 테이블), Q2=A(화면 자동 POST 1회 + 운영 백필, 배치 Job 변경 없음), Q3=A(기본 1,000m,
T-CAL 뒤 조정), **Q4=B(완전 대체: "추천 아파트" 표는 거리 추천 최대 3개만. 매처 후보·같은 값 아파트·224 중복 확인·이 aptSeq 저장 거래 연결 단지를 별도
행·접힘 표로 보여 주지 않는다. 관리자가 검색으로 고른 단지·방금 등록한 단지는 지금처럼 비교 대상으로 표에 붙는다. 매처 후보 여부·기존 연결 수는 거리 추천
행의 근거 태그로만 보인다)**, Q5=A(MANUAL 포함·출처 태그), Q6=A(등급 없음, 근거·주의 태그만), Q7=Jira 없음 + 최신 `origin/develop`에서 새 브랜치
`feature/geo-candidate-recommend`. 아래 원래 질문은 기록용으로 둔다. 구현 중 멈춤 조건 2개(마지막 두 줄)는 그대로 유효하다.

**Ask First (원래 질문):** (사용자 확정 사항 — AI 미사용, 자동 연결 금지, 그룹 단위, 거리 동률 허용, 지번 우선 — 은 다시 묻지 않는다)
- **Q1 저장 위치.** (A) 새 캐시 테이블 `apt_seq_geocode`(aptSeq PK 1행, 대표 주소·좌표·건물명·상태) **[권장: 결손 행 42k건에 중복 저장하지 않고,
  결손이 RESOLVED/IGNORED로 바뀌어도 남아 연결된 묶음으로 보정 측정에 재사용 가능]** (B) `ingest_gap`에 좌표 컬럼 추가(거래 행마다 같은 값 중복,
  재처리·재생성 때 지워짐) (C) 저장하지 않고 화면을 열 때마다 카카오 호출(일 한도·지연 부담, 백필 불가).
- **Q2 계산 시점.** (A) 관리자 작업 화면이 캐시 없음·낡음을 보면 `POST .../geocode`를 1회 자동 호출 + 운영 1회 백필 내부 API **[권장: 배치 Job 변경
  없음, 새 aptSeq도 처음 열 때 채워짐]** (B) (A) + 실거래 Job 마지막에 새 Step으로 새 aptSeq 자동 지오코딩(Job에 외부 호출·실패 경로 추가)
  (C) 백필만(새 aptSeq는 다음 백필까지 "계산 안 됨").
- **Q3 반경 상한.** (A) 설정값 기본 1,000m, 보정 측정(T-CAL) 결과로 조정 **[권장: K-apt 미가입 단지(대부분의 `APARTMENT_NOT_FOUND`)에 먼 단지 3개를
  "추천"으로 보여 잘못 연결하게 하는 위험을 줄임]** (B) 상한 없음(같은 법정동만으로 제한) (C) 500m.
- **Q4 기존 후보와의 관계(화면).** (A) "추천 아파트" 표 = 거리 추천(최대 3) → 이 aptSeq 저장 거래 연결 단지 → 검색 선택 → 방금 등록. 매처 후보·같은 값
  아파트·224 중복 확인 후보 중 거리 추천에 없는 것은 그 아래 "다른 근거 후보" 접힘 표로 옮기고, 거리 추천 행에는 "매처 후보" 근거 태그를 붙인다.
  거리 추천이 비거나 계산 못 했으면 접힘 표를 펼친 상태로 연다. API 필드는 그대로 **[권장: 이름 기준 후보를 앞에서 빼되 같은 도로명(AMBIGUOUS) 후보를
  잃지 않음]** (B) 완전 대체(매처·같은 값·중복 확인 후보를 표에서 제거) (C) 병행(거리 추천을 출처 하나로 맨 앞에 추가, 나머지 지금처럼).
- **Q5 MANUAL 단지 포함.** (A) 포함하고 출처 태그로 구분 **[권장: 관리자가 K-apt 미가입 단지를 수동 등록하면 다음 묶음부터 거리 추천에 잡힘. 현재 운영 0개]**
  (B) K-apt(`source='KAPT'`)만.
- **Q6 등급.** (A) 이번에는 등급 없이 근거 + 주의 태그(동률·준공연도 3년 이상·지운 규칙)만, 보정 측정(T-CAL) 결과를 보고 다음 단계에서 결정
  **[권장: 등급 기준을 측정 전에 정하면 근거 없는 숫자가 됨]** (B) T-CAL 결과로 3단계 등급(예: 근거 강함/보통/약함, 거리 백분위·동률·동 번호 일치로
  정의)을 정해 이번 범위에 포함(T-CAL 결과 보고 → 사용자 기준 승인 → 구현 순서로 일정이 늘어남) (C) 등급을 두지 않음(측정은 반경 조정에만 사용).
- **Q7 이슈·브랜치.** Jira 이슈가 없다. (A) 새 이슈를 만들고 최신 develop에서 새 브랜치(225 브랜치는 표시 수정 MR로 따로 병합) **[권장]**
  (B) 225 브랜치에 이어서 작업.
- 구현 중: 카카오 일 한도·응답 형식이 이 스펙 가정(`documents[].address.b_code`, `road_address.building_name`)과 다르면 멈추고 묻는다.
- 구현 중: T-CAL 결과에서 정답 단지가 대표 주소 법정동 밖인 비율이 5%를 넘으면(같은 법정동 제한이 맞지 않음) 멈추고 묻는다.

**Never:**
- 거리 추천으로 수동 매칭 규칙을 만들거나 거래를 저장·연결하지 않는다(자동 연결 금지). `ApartmentMatcher`·`MATCHER_VERSION`·`match_method`·
  결손 `reason_code`/`reason_detail`·`candidateApartmentIds` 형식을 바꾸지 않는다.
- AI·LLM·임베딩을 쓰지 않는다.
- GET 조회 API(묶음·목록·추천 조회)에서 카카오를 부르거나 캐시를 쓰지 않는다. 외부 호출은 `POST .../geocode`와 내부 백필에서만 한다.
- 카카오 키, `Authorization` 헤더, 요청 URL 원문을 로그·응답·예외 메시지·테스트 픽스처에 넣지 않는다. 캐시 `error_code`에는 코드·HTTP 상태만 둔다.
- "확률", "%", "정답률" 같은 확률 표기를 화면·API 필드명에 쓰지 않는다. 카카오 건물명으로 후보를 거르거나 정렬하지 않는다(참고 표시만).
- 같은 법정동 밖 단지를 후보에 넣지 않는다(법정동 경계 단지는 Deferred, T-CAL로 측정만).
- 운영 compose·환경변수를 이번 변경의 필수 조건으로 만들지 않는다(새 설정은 기본값으로 동작).

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 큰 단지, 일부 기존 연결 | aptSeq `11350-120`(원문 542건, 최빈 지번 `중계동 502-1`), 같은 aptSeq 거래 160건이 #1441에 저장됨, 캐시 `GEOCODED` | `GET .../groups/11350-120/recommendations` → `status=GEOCODED`, `representative.addressKind=JIBUN`, `jibunAddress="서울특별시 노원구 중계동 502-1"`, `geocode.buildingName="중계그린아파트 A,B 상가"`, `candidates[0]={apartmentId:1441, distanceMeters:111, linkedTransactionCount:160, ...}`, `candidates[1]` 중계주공1단지 329m | — |
| 같은 좌표 단지 2개(동률) | `11500-54`(AMBIGUOUS, 동 201~206 117건 + 빈 동 22건), #2058 등촌주공2단지·#4746 등촌주공1단지 좌표 같음 | 둘 다 `distanceMeters=55`, `distanceTied=true`. #2058 `complexNumber=2, dongSeriesMatchCount=117`, #4746 `complexNumber=1, dongSeriesMatchCount=0` → #2058이 1번. `representative.numericDongCount=117`. #2058·#4746 모두 `matcherCandidate=true` | — |
| 캐시 없음 | 처음 여는 aptSeq | GET → `status=NOT_GEOCODED`, `representative`는 원문으로 계산해 채움, `geocode=null`, `candidates=[]`. 카카오 호출 0 | 화면(Q2-A)이 `POST .../geocode` 1회 자동 호출 후 GET 재조회 |
| 지번 성공 | POST, 최빈 지번 있음, 카카오 결과 `b_code`=대표 법정동 | 캐시 `GEOCODED`, `address_kind=JIBUN`, 호출 1회, 응답 `geocodeCalled=true` | — |
| 지번 실패 → 도로명 | 지번 결과 없음 또는 `b_code` 다름, 도로명 결과 `b_code` 같음 | `GEOCODED`, `address_kind=ROAD`, 호출 2회 | — |
| 지번 없음 | 원문 지번이 모두 빈 값, 도로명 있음 | 지번 호출 없이 도로명 1회 → `GEOCODED`/`ROAD` 또는 `NOT_FOUND` | — |
| 주소 없음 | 지번·도로명 모두 없음(또는 법정동코드 10자리 아님) | 캐시 `NO_ADDRESS`, 호출 0, `candidates=[]` | — |
| 원문·결손 모두 없음 | 존재하지 않는 aptSeq | GET·POST 모두 `status=NO_ADDRESS`, `representative=null`, 캐시 쓰지 않음 | — |
| 둘 다 못 찾음 | 지번·도로명 결과 없음 또는 `b_code` 불일치 | 캐시 `NOT_FOUND`(좌표 null), `candidates=[]` | 화면: "대표 주소로 위치를 찾지 못했어요" + 다른 단지 찾기·다시 찾기 |
| 법정동에 단지 없음 | 대표 법정동에 (Q5 범위) 단지 0개 | 캐시 `SKIPPED_NO_APARTMENT`, 호출 0, `emptyReason=NO_APARTMENT_IN_LEGAL_DONG` | 나중에 그 법정동에 단지가 생기면 GET `stale=true` → 화면이 POST로 다시 계산 |
| 반경 밖만 있음 | 같은 법정동 단지 최근접 1,420m, 상한 1,000m | `candidates=[]`, `emptyReason=NONE_WITHIN_RADIUS`, `nearestDistanceMeters=1420`, `maxDistanceMeters=1000` | — |
| 4번째가 3번째와 동률 | 3·4번째 거리 차 1m 미만 | 3개만, `hiddenTiedCount=1`, 3번째 `distanceTied=true` | — |
| 카카오 장애 | POST 중 5xx·429·타임아웃·401(키 없음/오류) | 캐시 `FAILED`(`error_code` 예: `KAKAO_HTTP_503`, `attempt_count+1`), 응답 503 `APARTMENT_GEOCODING_UNAVAILABLE`(data null) | 로그는 `ExternalApiException` 안전한 메시지만. 화면은 자동 재호출하지 않고 "다시 시도" 버튼 |
| 낡은 캐시, 대표 주소 바뀜 | 캐시 뒤 새 원문 유입으로 최빈 지번이 바뀜 | GET `stale=true`(이전 좌표·후보는 그대로 보여 줌) → POST(force 없음) 재지오코딩 | — |
| 낡은 캐시, 대표 주소 그대로 | 원문 최대 id만 늘고 대표 주소 문자열·법정동 같음 | POST → 카카오 호출 없이 `source_max_id`만 갱신, `geocodeCalled=false` | — |
| 강제 다시 찾기 | `POST .../geocode {"force":true}` | 대표 주소를 다시 계산하고 카카오 다시 호출 | — |
| 지운 규칙의 단지 | 이 aptSeq의 삭제된 수동 규칙이 #3382를 가리킴, #3382가 거리 후보 | 후보에 남기되 `removedRule=true`(주의 태그 "전에 지운 연결") | — |
| 병합으로 사라진 단지 | 캐시 뒤 후보 단지가 병합 흡수(행 삭제) | 조회 때 현재 `apartment`만 보므로 후보에서 빠짐 | — |
| aptSeq 형식 | 경로 aptSeq 공백·21자 이상 | 400 `COMMON_INVALID_REQUEST` `{field:"aptSeq"}` | — |
| 권한 | 세션 없음 / `APARTMENT` 권한 없음 / POST XSRF 없음 | 401 / 403 / 403, 아무것도 바꾸지 않음 | — |
| 백필 | `POST /internal/v1/batch/apt-seq-geocodes/backfill {"target":"PENDING","limit":500}` | 대상 = PENDING 실거래 결손 aptSeq 중 캐시 없음·낡음(`source_max_id` 증가·SKIPPED 법정동에 단지 생김)·(`retryFailed=true`면 FAILED), 결손 수 많은 순 → aptSeq 순, 최대 `limit`개를 순서대로 처리. 200 `{processed, geocoded, notFound, noAddress, skippedNoApartment, failed, unchangedRefreshed, kakaoCalls, remaining, aborted}` | 동시 실행 409 `BATCH_APT_SEQ_GEOCODE_ALREADY_RUNNING`. `limit` 1~1000 아니면 400. 연속 FAILED 5건이면 남은 대상을 건너뛰고 `aborted=true` |
| 보정용 표본 | `{"target":"LINKED","limit":500}` | 저장 거래가 단지 1개에만 연결되고 PENDING 결손이 없는 aptSeq 중 캐시 없는 것을 `md5(apt_seq)` 순으로 `limit`개 지오코딩 | 위와 같음 |
| 보정 측정 | `GET /internal/v1/batch/apt-seq-geocodes/calibration` | 캐시가 있고 저장 거래가 단지 1개에 연결된 aptSeq로 집계만 반환(주소·이름 없음): 1·2·3위 적중 수, 3위 밖, 반경 밖, 법정동 밖, 1위 동률 수·그중 동 번호로 1위가 맞은 수, 정답 거리 p50/p90/p95/p99/max, 정답 준공연도 차 분포 | 표본 0이면 200 + 모든 값 0/null |

</frozen-after-approval>

## Code Map

백엔드 (`backend/src/main/java/com/ssafy/ssabangpalbang/`)
- `apartment/dataload/client/KakaoGeocodingClient.java` -- `findCandidates`가 `road_address.building_name`도 읽어 `GeocodingCandidate.buildingName`에 넣는다. 호출 간격·키 처리·예외 변환은 그대로.
- `apartment/dataload/dto/GeocodingCandidate.java` -- 6번째 필드 `buildingName`(nullable) 추가 + 기존 5인자 생성자 유지(`AptTradeItem`과 같은 호환 방식). `AdminGeocodingService`·`ApartmentGeocodeResponse`는 바꾸지 않음.
- `apartment/admin/transaction/AptSeqRepresentativeAddress.java` (신규) -- 원문 목록 → 대표 주소(최빈 지번/도로명, 법정동, 최빈 건축연도, 숫자 동 목록) 계산. 상태 없음.
- `apartment/admin/transaction/GapRecommendationRanker.java` (신규) -- 하버사인, 반경, 정렬, 동률, 단지 번호 추출, 동 번호 앞자리 일치 계산. 상태 없음.
- `apartment/admin/transaction/AptSeqGeocodeService.java` (신규) -- 대표 주소 계산 → (필요 시) 카카오 호출 → 캐시 UPSERT. POST·백필 공용. `KakaoGeocodingClient` 주입.
- `apartment/admin/transaction/AptSeqGeocodeRepository.java` (신규) -- `apt_seq_geocode` 조회·UPSERT(`ON CONFLICT (apt_seq) DO UPDATE`), aptSeq 원문 조회(`transaction_source_record`의 `(payload->>'aptSeq')` 인덱스, `gap_key`별 최신 1건), 원문 최대 id, 법정동 단지 조회, 백필·보정 대상 선정 SQL.
- `apartment/admin/transaction/GapRecommendationQueryService.java` (신규) -- GET 추천 조회(캐시 + 현재 단지·저장 거래·규칙·PENDING 결손 후보 id로 후보·근거 계산, 외부 호출 없음).
- `apartment/admin/transaction/GapRecommendationProperties.java` (신규) -- `apartment.gap-recommendation.max-distance-meters`(기본 1000, Q3), `include-manual`(기본 true, Q5).
- `apartment/admin/transaction/AdminTransactionGapController.java` -- `GET {TRANSACTION_GAPS}/groups/{aptSeq}/recommendations`, `POST {TRANSACTION_GAPS}/groups/{aptSeq}/recommendations/geocode` 추가.
- `apartment/admin/transaction/AptSeqGeocodeInternalController.java` (신규) -- `/internal/v1/batch/apt-seq-geocodes/backfill`(POST), `/calibration`(GET). 경로가 `/internal/v1/batch/**`라 `BatchInternalSecurityConfiguration`의 Token 체인이 그대로 적용됨(확인 완료: `PATH_PATTERN = "/internal/v1/batch/**"`).
- `apartment/admin/transaction/AptSeqGeocodeCalibrationService.java` (신규) -- 보정 집계(T-CAL).
- `apartment/admin/transaction/dto/response/GapRecommendationResponse.java`, `GeocodeBackfillResponse.java`, `GeocodeCalibrationResponse.java` (신규), `dto/request/GeocodeRefreshRequest.java`, `GeocodeBackfillRequest.java` (신규).
- `apartment/admin/transaction/dto/response/AdminTransactionResponseCode.java` -- `ADMIN_TRANSACTION_GAP_RECOMMENDATIONS_SUCCESS`, `ADMIN_TRANSACTION_GAP_RECOMMENDATIONS_GEOCODED` 추가.
- `batch/web/dto/BatchResponseCode.java` 또는 내부 응답 코드 위치 -- `BATCH_APT_SEQ_GEOCODE_BACKFILL_DONE`, `BATCH_APT_SEQ_GEOCODE_CALIBRATION_SUCCESS`.
- `global/error/ErrorCode.java` -- `BATCH_APT_SEQ_GEOCODE_ALREADY_RUNNING`(409) 추가. 503은 기존 `APARTMENT_GEOCODING_UNAVAILABLE` 재사용.
- 그대로 두는 것(참고): `AdminTransactionGapQueryService`·`TransactionGapGroupItem`·`TransactionGapItem`·`CandidateWarning`·`apartment/admin/warning/SourceWarnings`·`batch/matching/*`(`ApartmentMatcher`, `ApartmentMatchSnapshot`, `ApartmentNameKey`)·`batch/gap/ApartmentGapReason`. `TransactionGapPayloads`(package-private)의 `item`·`roadAddress`·`legalDongCode`·`trim`은 같은 패키지라 그대로 재사용. `region/domain/SeoulDistrict`는 시군구 코드 → "서울특별시 {구}" 접두에 사용.

DB
- `backend/src/main/resources/db/migration/V104__create_apt_seq_geocode.sql` (신규) -- 아래 Contracts. (확인: HEAD 최고 V100, origin/develop V102, 열린 MR !226이 V101, `origin/feature/S15P31F104-127-location-usage-ledger`가 V103 사용 중.)

관리자 웹 (`admin/` — Vite + React + antd, `frontend/`(Expo 앱)는 변경 없음)
- `admin/src/api/transactionGaps.ts` -- 타입 `GapRecommendation`·`GapRecommendationCandidate`, `getGapRecommendations(aptSeq)`, `geocodeGapRecommendations(aptSeq, {force})`, 쿼리 키 `transactionGapKeys.recommendations(aptSeq)`.
- `admin/src/pages/transactions/unmatched/useGapRecommendation.ts` (신규) -- GET → `NOT_GEOCODED` 또는 `stale`이면 POST 1회 자동(마운트·aptSeq당 1회) → 성공 시 GET 무효화. `FAILED`·503은 자동 재시도 없음.
- `admin/src/pages/transactions/unmatched/recommendation.ts` (신규) -- 근거 태그 만들기(순수 함수), 상태별 안내 문구 선택.
- `admin/src/pages/transactions/unmatched/groupSummary.ts` -- `collectCandidates`에 `geo` 입력 추가: 추천 행은 출처 `GEO`(순위 순)만, 그다음 관리자가 고른 `SEARCH`·`REGISTERED`. MATCHER·SAME_KEY·DUPLICATE·STORED 행은 만들지 않음(Q4-B).
- `admin/src/pages/transactions/unmatched/labels.ts` -- `CandidateOrigin`에 `'GEO'`(라벨 "거리 추천"), 근거 라벨.
- `admin/src/pages/transactions/unmatched/CandidateComparePanel.tsx` -- 표 위 대표 주소 줄, 열 "거리"·"근거" 추가, "다른 근거 후보" 접힘 표, 상태 안내·"다시 찾기" 버튼.
- `admin/src/pages/transactions/unmatched/WorkspaceView.tsx` -- `useGapRecommendation` 연결, 패널에 전달.
- `admin/src/pages/transactions/unmatched/copy.ts` -- 새 문구, `FORBIDDEN_PATTERNS`에 `/확률/`, `/%\s*(일치|가능)/` 추가.
- `admin/src/pages/transactions/unmatched/testFixtures.ts`, `groupSummary.test.ts`, `copy.test.ts`, `recommendation.test.ts`(신규) -- 테스트.

문서
- `docs/API.md` -- 관리자 추천 조회·지오코딩 2개, 내부 백필·보정 2개 절 추가. 공통 정책의 "공공데이터 API는 조회 API에서 부르지 않는다" 옆에 "카카오는 추천 지오코딩 POST·내부 백필에서만" 한 줄.
- `docs/BATCH_INGEST.md` -- 17절(신규) "미매칭 묶음 거리 추천", 13.5 표에 내부 API 2개, 15.2에 "추천은 17절" 한 줄.
- `docs/ERD.md` -- `apt_seq_geocode`(V104) 표·제약.
- `.claude/skills/ssbp-backend/references/batch-ingest.md` + `CLAUDE.md` 변경 이력 1행 -- 17절 요약.

## Contracts

### DB — `V104__create_apt_seq_geocode.sql`

```sql
-- aptSeq 묶음 대표 주소의 카카오 좌표 캐시(미매칭 실거래 거리 추천). 후보·근거는 저장하지 않고 조회 때 계산한다.
-- apartment FK 없음(병합·이관·데모 리셋과 무관). 기존 행 변경 없음.
CREATE TABLE apt_seq_geocode (
    apt_seq          VARCHAR(20)      PRIMARY KEY,
    status           VARCHAR(25)      NOT NULL,
    address_kind     VARCHAR(10),
    legal_dong_code  VARCHAR(10),
    legal_dong_name  VARCHAR(50),
    jibun_address    VARCHAR(300),
    jibun_count      INT,
    road_address     VARCHAR(300),
    road_count       INT,
    address_total    INT              NOT NULL DEFAULT 0,
    longitude        DOUBLE PRECISION,
    latitude         DOUBLE PRECISION,
    kakao_address    VARCHAR(300),
    building_name    VARCHAR(200),
    source_max_id    BIGINT,
    error_code       VARCHAR(50),
    attempt_count    INT              NOT NULL DEFAULT 1,
    geocoded_at      TIMESTAMPTZ      NOT NULL DEFAULT now(),
    CONSTRAINT ck_apt_seq_geocode_status CHECK (
        status IN ('GEOCODED', 'NOT_FOUND', 'NO_ADDRESS', 'SKIPPED_NO_APARTMENT', 'FAILED')
    ),
    CONSTRAINT ck_apt_seq_geocode_address_kind CHECK (address_kind IS NULL OR address_kind IN ('JIBUN', 'ROAD')),
    CONSTRAINT ck_apt_seq_geocode_coordinate CHECK (
        (status = 'GEOCODED') = (longitude IS NOT NULL AND latitude IS NOT NULL AND address_kind IS NOT NULL)
    ),
    CONSTRAINT ck_apt_seq_geocode_attempt_count CHECK (attempt_count >= 1)
);
COMMENT ON TABLE apt_seq_geocode IS '...';   -- 컬럼 COMMENT는 기존 V69·V102 형식(단순 COMMENT ON TABLE/COLUMN ... IS '문자열')만
```
- `jibun_address`·`road_address`: 카카오에 보낸(보낼) 대표 주소 문자열(시도·시군구 접두 포함). `jibun_count`·`road_count`: 그 값의 원문 건수,
  `address_total`: 대표 주소 계산에 쓴 원문 건수(gap_key별 최신 1건 기준).
- `source_max_id`: 계산 때 그 aptSeq `transaction_source_record.id` 최댓값(원문이 없어 결손 payload로 계산했으면 NULL).
- `error_code`: `FAILED`일 때만. `KAKAO_HTTP_{status}` 또는 `KAKAO_IO`(상태 없는 오류). 메시지·URL 없음.
- 인덱스 추가 없음(PK 조회, 백필은 PENDING 결손 aptSeq와 조인). 행 수 상한 ≈ aptSeq 수(수천~수만).

### REST — 관리자(BE-071 세션 + `APARTMENT` 권한, POST는 XSRF)

`GET /api/v1/admin/apartment/transaction-gaps/groups/{aptSeq}/recommendations` → 200 `ADMIN_TRANSACTION_GAP_RECOMMENDATIONS_SUCCESS`
`POST /api/v1/admin/apartment/transaction-gaps/groups/{aptSeq}/recommendations/geocode` body `{ "force": Boolean? }`(본문 없음 = false)
→ 200 `ADMIN_TRANSACTION_GAP_RECOMMENDATIONS_GEOCODED`(같은 `data` 형식 + `geocodeCalled`), 503 `APARTMENT_GEOCODING_UNAVAILABLE`(data null)

`data` (`GapRecommendationResponse`):

| 필드 | 타입 | 설명 |
|---|---|---|
| `aptSeq` | String | 경로 값(trim) |
| `status` | String | `NOT_GEOCODED`(캐시 없음) · `GEOCODED` · `NOT_FOUND` · `NO_ADDRESS` · `SKIPPED_NO_APARTMENT` · `FAILED` |
| `stale` | Boolean | 캐시가 있고, 지금 원문으로 계산한 대표 주소(`jibunAddress`·`roadAddress`·`legalDongCode`)가 캐시와 다르거나, `SKIPPED_NO_APARTMENT`인데 지금 그 법정동에 단지가 있음. 캐시 없으면 false |
| `geocodeCalled` | Boolean | POST 응답에만 의미(이번 요청에서 카카오를 불렀는지). GET은 항상 false |
| `representative` | Object, nullable | 지금 원문 기준 대표 값. 원문·결손이 하나도 없으면 null |
| `representative.addressKind` | String, nullable | 캐시가 채택한 주소 종류 `JIBUN`·`ROAD`(GEOCODED일 때만) |
| `representative.jibunAddress` / `jibunCount` | String·Integer, nullable | 최빈 지번 주소 / 그 건수 |
| `representative.roadAddress` / `roadCount` | String·Integer, nullable | 최빈 도로명 주소 / 그 건수 |
| `representative.addressTotal` | Integer | 계산에 쓴 원문 건수 |
| `representative.legalDongCode` / `legalDongName` | String, nullable | 대표 주소의 법정동(10자리) / `umdNm` |
| `representative.buildYear` | String, nullable | 최빈 `buildYear` |
| `representative.numericDongCount` | Integer | 동 값이 숫자 3~4자리(끝 "동" 허용)인 원문 건수 |
| `geocode` | Object, nullable | `GEOCODED`일 때 `{latitude, longitude, kakaoAddress, buildingName(nullable, 참고용), geocodedAt}` |
| `candidates[]` | Array | 최대 3개(아래). `GEOCODED`가 아니면 `[]` |
| `emptyReason` | String, nullable | `GEOCODED`이고 후보 0개일 때 `NO_APARTMENT_IN_LEGAL_DONG` · `NONE_WITHIN_RADIUS` |
| `nearestDistanceMeters` | Integer, nullable | `NONE_WITHIN_RADIUS`일 때 가장 가까운 단지 거리 |
| `hiddenTiedCount` | Integer | 3번째 후보와 1m 미만 차이로 잘린 후보 수 |
| `maxDistanceMeters` | Integer | 적용한 반경 상한(Q3) |
| `failure` | Object, nullable | `FAILED`일 때 `{errorCode, attemptCount, attemptedAt}` |

`candidates[]` 항목:

| 필드 | 타입 | 설명 |
|---|---|---|
| `rank` | Integer | 1~3 |
| `apartmentId` | Long | |
| `name`, `address` | String | `apartment.name`·`address` 원래 값(225 원래 표기 원칙) |
| `source` | String | `KAPT`·`MANUAL` |
| `legalDongCode`, `dongName` | String | |
| `completionYearMonth` | String, nullable | `yyyy-MM` |
| `latitude`, `longitude` | Double | |
| `distanceMeters` | Integer | 대표 좌표 ↔ 단지 좌표 하버사인, 반올림 |
| `distanceTied` | Boolean | 반경 안 다른 후보와 거리 차 1m 미만 |
| `buildYearDiff` | Integer, nullable | `|representative.buildYear − 준공연도|`, 둘 중 하나 없으면 null |
| `complexNumber` | Integer, nullable | 단지명에서 뽑은 단지·차수 번호(Design Notes), 없거나 여러 개면 null |
| `dongSeriesMatchCount` | Integer, nullable | 숫자 동의 앞자리(3자리 → 첫 자리, 4자리 → 앞 두 자리)가 `complexNumber`와 같은 원문 건수. `complexNumber` null이면 null |
| `linkedTransactionCount` | Integer | 이 aptSeq로 이 단지에 저장된 거래 수(0 이상) |
| `matcherCandidate` | Boolean | 이 aptSeq PENDING 결손의 `candidateApartmentIds` 합집합에 있음 |
| `removedRule` | Boolean | 이 aptSeq(어떤 동이든)의 삭제된 수동 규칙이 이 단지를 가리킴 |

예외: 400 `COMMON_INVALID_REQUEST` `{field:"aptSeq"|"force"}`, 401, 403(권한·XSRF), 503(POST만). 404 없음(없는 aptSeq는 `NO_ADDRESS`).
POST는 `IngestJobRunner.runExclusive` 잠금을 쓰지 않는다(매칭·결손·규칙을 바꾸지 않음). 같은 aptSeq 동시 POST·백필은 UPSERT로 마지막 값이 남는다.

### REST — 내부 배치(`Authorization: Bearer {BATCH_INTERNAL_TOKEN}`, 기존 `/internal/v1/batch/**` 체인)

`POST /internal/v1/batch/apt-seq-geocodes/backfill` body `{ "target": "PENDING"|"LINKED", "limit": 1~1000 (기본 200), "retryFailed": Boolean (기본 false) }`
→ 200 `BATCH_APT_SEQ_GEOCODE_BACKFILL_DONE` `{target, processed, geocoded, notFound, noAddress, skippedNoApartment, failed, unchangedRefreshed, kakaoCalls, remaining, aborted}`
(동기 실행, 요청 스레드에서 끝까지). 400 `COMMON_INVALID_REQUEST`, 401, 409 `BATCH_APT_SEQ_GEOCODE_ALREADY_RUNNING`(프로세스 안 `AtomicBoolean`, 인스턴스 1개 전제 12.1).

`GET /internal/v1/batch/apt-seq-geocodes/calibration` → 200 `BATCH_APT_SEQ_GEOCODE_CALIBRATION_SUCCESS`
`{sampleSize, byStatus:{GEOCODED,NOT_FOUND,NO_ADDRESS,SKIPPED_NO_APARTMENT,FAILED}, correctOutsideLegalDong, rank1, rank2, rank3, beyondTop3WithinRadius, beyondRadius, rank1Tied, rank1TiedCorrectByDongSeries, correctDistanceMeters:{p50,p90,p95,p99,max}, rank1GapMeters:{p10,p50} (정답 1위일 때 2위와 거리 차), buildYearDiffOfCorrect:{"0","1","2","3+","null"}, buildingNamePresent}`.
반경 상한과 무관한 분포(`correctDistanceMeters`)와 현재 상한 기준 순위를 함께 준다. 응답·로그에 주소·단지명 없음.

### 내부 Java 계약
- `GeocodingCandidate(String roadAddress, String jibunAddress, String legalDongCode, Double longitude, Double latitude, String buildingName)` + 기존 5인자 생성자(→ `buildingName=null`).

### 레이어별 맞출 곳
- backend-dev: V104, 위 4개 엔드포인트, `GeocodingCandidate` 확장, 응답 필드명·enum 값 그대로.
- frontend-dev(관리자 웹 `admin/`): 위 관리자 2개 엔드포인트 타입·호출, 화면. `frontend/`(앱)·ai-dev: 변경 없음.

## Tasks & Acceptance

**Execution:**

선행
- [x] [orchestrator] 브랜치 정리 -- 최신 `origin/develop`에서 `feature/geo-candidate-recommend` 생성(오케스트레이터가 구현 전에 수행). 시작 때 migration 최신 번호 재확인.

백엔드 (계약이 위에 확정되어 프론트와 병렬 가능)
- [x] [backend] `apartment/dataload/dto/GeocodingCandidate.java`, `client/KakaoGeocodingClient.java` -- `buildingName` 추가(`road_address.building_name`, 빈 값 → null), 5인자 생성자 유지. `KakaoGeocodingClientTest`에 건물명 있음/없음/`road_address` null 케이스.
- [x] [backend] `V104__create_apt_seq_geocode.sql` -- Contracts DDL. `./gradlew postgresTest`로 적용 확인, `migration_guard.py` PASS.
- [x] [backend] `AptSeqRepresentativeAddress.java` (신규) -- 입력: 원문 payload 목록(gap_key별 최신 1건) 또는 결손 payload. 최빈 (법정동코드, 지번) → 동수면 지번 사전순 오름차순. 최빈 도로명(`TransactionGapPayloads.roadAddress` 형식 + sggCd) → 동수면 사전순. 접두: `SeoulDistrict`에 있는 sggCd면 `"서울특별시 {구} "`, 아니면 접두 없음. 지번 주소 `"{접두}{umdNm} {jibun}"`, 도로명 주소 `"{접두}{roadNm} {본번[-부번]}"`. 최빈 buildYear, 숫자 동 목록. 단위 테스트.
- [x] [backend] `GapRecommendationRanker.java` (신규) -- 하버사인·반경·정렬·동률·`hiddenTiedCount`·`complexNumber`·`dongSeriesMatchCount`·`buildYearDiff`. 단위 테스트(아래 Acceptance 수치).
- [x] [backend] `AptSeqGeocodeRepository.java` (신규) -- 캐시 조회·UPSERT(`attempt_count`는 같은 상태 재시도 때 +1, 성공하면 1로), aptSeq 원문 조회(`WHERE payload->>'aptSeq' = ?` + `DISTINCT ON (gap_key) ORDER BY gap_key, last_seen_at DESC, id DESC`), 원문 최대 id, 법정동 단지 조회(`legal_dong_code = ?`, Q5에 따라 `source` 조건), 저장 거래 연결 수(`apartment_transaction.apt_seq`), 삭제 규칙 대상(`apartment_match_rule.deleted_at IS NOT NULL`), PENDING 결손 `reason_detail`, 백필 대상(PENDING·LINKED)·남은 수 SQL.
- [x] [backend] `AptSeqGeocodeService.java` (신규) -- `refresh(aptSeq, force)`: 대표 주소 계산 → 원문·결손 0이면 저장 없이 `NO_ADDRESS` → 주소 없음 `NO_ADDRESS` → 법정동 단지 0 `SKIPPED_NO_APARTMENT` → 캐시가 있고 force 아님·대표 주소 같음·상태가 `FAILED` 아님 → `source_max_id`만 갱신(`geocodeCalled=false`) → 지번 `findCandidates(query, 10)`에서 `legalDongCode` 일치 첫 결과 → 없으면 도로명 → `GEOCODED`/`NOT_FOUND`. `ExternalApiException` → `FAILED` 저장 후 다시 던짐(컨트롤러가 503). 로그 `[gap-geocode] aptSeq={} status={} calls={}`(주소·키 없음, 실패는 `exception.getMessage()`만).
- [x] [backend] `GapRecommendationQueryService.java`, `GapRecommendationProperties.java` (신규) -- GET 응답 조립(외부 호출·쓰기 없음). `@ConfigurationProperties("apartment.gap-recommendation")`, 기본 `max-distance-meters=1000`, `include-manual=true`(Q3·Q5 결과 반영).
- [x] [backend] `AdminTransactionGapController.java`, `AdminTransactionResponseCode.java` -- 관리자 2개 엔드포인트, Swagger 설명. `AdminTransactionGapControllerTest`에 200/400/401/403(XSRF)/503.
- [x] [backend] `AptSeqGeocodeInternalController.java`, `AptSeqGeocodeCalibrationService.java`, 응답 코드·`ErrorCode.BATCH_APT_SEQ_GEOCODE_ALREADY_RUNNING` -- 백필(동기, `AtomicBoolean`, 연속 FAILED 5건 중단)과 보정 집계. 내부 Token 401 테스트, 409 테스트.
- [x] [backend] `AptSeqGeocodePostgresTest` (신규, `@Tag("postgres")`) -- `KakaoGeocodingClient`를 테스트 대역으로 바꿔 I/O 매트릭스 행(지번 성공·도로명 대체·NOT_FOUND·SKIPPED·FAILED·stale·force·동률·반경 밖·removedRule·linkedTransactionCount·matcherCandidate·백필 대상 선정·LINKED 표본·보정 집계)을 검증. 카카오 키 문자열을 픽스처에 넣지 않는다.

T-CAL 보정 측정 (운영 1회, 구현 완료·배포 뒤)
- [ ] [backend] 운영 측정 -- `backfill {"target":"LINKED","limit":500}` → `calibration` 결과를 `docs/BATCH_INGEST.md` 17.6에 표로 기록(날짜·표본 수·값). 같은 결과로 Q3 반경(정답 거리 p99 기준 반올림 제안)과 Q6(등급 여부·기준 초안)을 사용자에게 보고하고 결정 받는다. 결정 전에는 기본값 유지.

관리자 웹 (`admin/`)
- [x] [frontend] `admin/src/api/transactionGaps.ts` -- Contracts 타입(필드명 그대로, `status`·`emptyReason`는 문자열 유니온 + 모르는 값 허용), `getGapRecommendations`, `geocodeGapRecommendations(aptSeq, {force})`(XSRF는 기존 `client.ts` 처리), 쿼리 키.
- [x] [frontend] `useGapRecommendation.ts` (신규) -- GET → `NOT_GEOCODED` 또는 `stale=true`면 POST(force 없음) 1회 자동(같은 aptSeq·마운트에서 다시 하지 않음) → 성공 시 GET 무효화. 503·`FAILED`는 자동 재시도 없음, `retry()`·`forceRefresh()` 제공. 백엔드가 404(옛 서버)면 "추천 없음" 상태로 두고 화면 나머지는 동작.
- [x] [frontend] `recommendation.ts` (신규) + `labels.ts` -- 근거 태그(순서 고정): 거리 `"111m"`, 동률 `"거리 같음"`(warning), 단지 번호 `"동 2xx 117/117건"`(`complexNumber`·`dongSeriesMatchCount`·`numericDongCount`, 일치 0이면 neutral), 준공 차 `"준공 차 0년"`(3년 이상 warning), `"이 aptSeq 연결 160건"`, `"매처 후보"`, `"전에 지운 연결"`(warning). `CandidateOrigin`에 `'GEO'` → "거리 추천".
- [x] [frontend] `groupSummary.ts` -- `collectCandidates`에 `geo?: GapRecommendationCandidate[]` 추가. Q4-B: 행 = GEO(순위, 최대 3) → SEARCH → REGISTERED. MATCHER·SAME_KEY·DUPLICATE·STORED 출처로는 행을 만들지 않는다(더 이상 쓰지 않는 출처 코드·라벨·테스트 정리). 같은 id는 한 행·출처 합침. GEO 행의 매처 후보 표시는 API `matcherCandidate` 근거 태그로, 기존 `candidateWarnings` 경고는 그 단지가 GEO 행에 있을 때만 그 행에 붙인다.
- [x] [frontend] `CandidateComparePanel.tsx`, `WorkspaceView.tsx`, `copy.ts` -- 추천 표 위 한 줄: `"대표 주소(지번): 서울특별시 노원구 중계동 502-1 · 542건 중 n건"` + 카카오 건물명 `"(참고) 카카오 건물명: …"`. 열 "거리"(GEO 아니면 "—")·"근거"(태그). 상태 안내: 계산 중(스피너), `NOT_FOUND`/`NO_ADDRESS`/`SKIPPED_NO_APARTMENT`/`NONE_WITHIN_RADIUS`(가장 가까운 거리 포함)/`FAILED`(다시 시도 버튼) 문구, "주소로 다시 찾기"(force). "다른 근거 후보" 접힘 표는 만들지 않는다(Q4-B). 거리 추천이 비거나 GEOCODED가 아니면 상태 안내 + "검색해서 단지 고르기" 안내. 지도는 고른 대상만(기존). `FORBIDDEN_PATTERNS`에 `/확률/`, `/%\s*(일치|가능)/`.
- [x] [frontend] 테스트 -- `recommendation.test.ts`(태그·문구), `groupSummary.test.ts`(primary/otherBasis 분리·합침), `copy.test.ts`(새 문구 금지어), `testFixtures.ts`에 추천 픽스처(`11500-54` 동률 사례).

문서
- [x] [docs] `docs/API.md` -- 관리자 2개·내부 2개 절(필드표·예시 JSON은 I/O 매트릭스 1·2행 값), 공통 정책 한 줄.
- [x] [docs] `docs/BATCH_INGEST.md` -- 17절: 17.1 목적·경계(자동 연결 없음), 17.2 대표 주소 규칙, 17.3 후보·근거·정렬, 17.4 캐시 상태·재계산 조건, 17.5 카카오 호출·실패·키 노출 방지(8.7 준용)·호출량, 17.6 운영 백필·보정 절차와 측정 결과, 17.7 알려진 한계. 13.5 표·15.2 한 줄.
- [x] [docs] `docs/ERD.md` -- V104 표·제약. `.claude/skills/ssbp-backend/references/batch-ingest.md` 요약 + `CLAUDE.md` 변경 이력 1행.

**Acceptance Criteria:**
- Given 좌표 (37.000000, 127.000000)과 (37.001000, 127.000000), when 하버사인을 계산하면, then 111m이고 (37.0, 127.0)↔(37.0, 127.001)은 89m다.
- Given 원문 지번 `502-1` 380건·`502-2` 380건·`503` 10건(같은 법정동 `1135010600`, 중계동, sggCd `11350`), when 대표 주소를 계산하면, then `jibunAddress="서울특별시 노원구 중계동 502-1"`, `jibunCount=380`, `addressTotal=770`이다(동수는 사전순).
- Given 지번이 모두 빈 원문(도로명 `동일로207길` 본번 `00017` 부번 `00000`), then `jibunAddress=null`, `roadAddress="서울특별시 노원구 동일로207길 17"`이고 카카오 호출은 도로명 1회다.
- Given 지번 검색 결과 2건(첫 결과 `b_code=1111010100`, 둘째 `b_code=1135010600`), when 대표 법정동이 `1135010600`이면, then 둘째 결과 좌표를 쓰고 `address_kind=JIBUN`이다. 둘 다 다르면 도로명으로 넘어가고, 도로명도 다르면 `NOT_FOUND`(좌표 null)다.
- Given 대표 법정동에 단지 0개, when POST, then 카카오 호출 0회·`SKIPPED_NO_APARTMENT`이고, 그 뒤 그 법정동에 단지 1개를 넣으면 GET `stale=true`다.
- Given 같은 좌표의 #2058 "등촌주공2단지"·#4746 "등촌주공1단지", 원문 동 `201`~`206` 117건 + 빈 동 22건, when GET, then 둘 다 `distanceMeters=55`·`distanceTied=true`, #2058 `complexNumber=2`·`dongSeriesMatchCount=117`·`rank=1`, #4746 `complexNumber=1`·`dongSeriesMatchCount=0`·`rank=2`, `representative.numericDongCount=117`이다.
- Given 단지명 "등촌8단지주공아파트" → `complexNumber=8`, "중계그린" → null, "등촌주공1,2단지" → null, "신동아3차" → 3, "101동"·"1201"·"가동"·"" 동 값 → 앞자리 1·12·없음·없음.
- Given 같은 법정동 단지 5개(거리 50·120·300·300.4·900m), when 상한 1,000m, then 후보 3개(50·120·300m), 3번째 `distanceTied=true`, `hiddenTiedCount=1`이다. 상한 250m면 후보 2개다. 최근접이 1,420m이고 상한 1,000m면 `candidates=[]`·`emptyReason=NONE_WITHIN_RADIUS`·`nearestDistanceMeters=1420`이다.
- Given 같은 aptSeq 저장 거래 160건이 #1441에 연결, then #1441 후보의 `linkedTransactionCount=160`이다. 이 aptSeq 삭제된 규칙이 #3382를 가리키면 #3382 후보는 `removedRule=true`다. PENDING 결손 `reason_detail`의 `candidateApartmentIds=2055,4752`면 두 후보 `matcherCandidate=true`다.
- Given 카카오 대역이 `ExternalApiException(status=503)`을 던짐, when POST, then 응답 503 `APARTMENT_GEOCODING_UNAVAILABLE`, 캐시 `status=FAILED`·`error_code=KAKAO_HTTP_503`·`attempt_count=1`(재시도 실패 시 2), 로그·응답에 `KakaoAK`·키 값·`dapi.kakao.com` URL 문자열이 없다.
- Given 캐시 `GEOCODED`(대표 주소 A, `source_max_id=100`) 뒤 원문 id 101이 추가돼도 대표 주소가 A면, when POST(force 없음), then 카카오 호출 0회·`source_max_id=101`·`geocodeCalled=false`이고, 대표 주소가 B로 바뀌면 GET `stale=true`·POST 호출 ≥1회다. `force=true`면 대표 주소가 같아도 호출한다.
- Given GET 3회 호출, then 카카오 대역 호출 수 0이고 `apt_seq_geocode` 행 수·값이 변하지 않는다. 기존 `GET .../transaction-gaps/groups` 응답 JSON 키 목록이 변경 전과 같다.
- Given 백필 `limit=2`, PENDING aptSeq 3개(결손 10·5·5건, 캐시 없음), then 결손 10건 aptSeq와 aptSeq 사전순 앞의 5건 aptSeq를 처리하고 `remaining=1`이다. 실행 중 두 번째 요청은 409 `BATCH_APT_SEQ_GEOCODE_ALREADY_RUNNING`이다. 연속 FAILED 5건이면 `aborted=true`이고 6번째 대상은 호출하지 않는다. `limit=0`·`1001`은 400이다. Token 없으면 401이다.
- Given LINKED 캐시 3개(정답이 1위·2위·법정동 밖), when `calibration`, then `sampleSize=3, rank1=1, rank2=1, correctOutsideLegalDong=1`이고 응답 문자열에 단지명·주소가 없다.
- Given 관리자 웹에서 `status=NOT_GEOCODED` 응답, then POST가 정확히 1회 나가고 성공 뒤 GET이 다시 불린다. `FAILED` 응답이면 POST가 자동으로 나가지 않고 "다시 시도" 버튼이 보인다.
- Given 거리 추천 [#2058, #4746]과 매처 후보 [#2058, #4746, #9000], when 표를 그리면(Q4-B), then "추천 아파트" 행은 #2058·#4746 두 개뿐이고(거리 55m, "거리 같음", "매처 후보" 태그) #9000은 화면 어디에도 후보로 나오지 않는다. 거리 추천이 `NOT_FOUND`면 추천 행 0개 + 상태 안내 + 검색 안내가 보이고, 관리자가 검색으로 고른 단지는 행으로 붙는다.
- Given 모든 새 문구, then `FORBIDDEN_PATTERNS`(추가된 `/확률/` 포함)에 걸리지 않는다.

## Spec Change Log

- 2026-11-05 승인. Ask First Q1~Q7 결정 반영(위 "Ask First 결정"). Q4는 권장안 A 대신 B(완전 대체, 추천 3개만)로 바뀌어 Code Map·frontend
  Task·Acceptance의 "다른 근거 후보" 접힘 표를 지웠다. Jira 없이 `feature/geo-candidate-recommend` 브랜치로 진행.
- 2026-11-06 구현·검증 완료(`status: done`). 구현 중 결정: 내부 컨트롤러는 `batch/web`(경로 검사 테스트 때문, URL 동일), `apt_seq_geocode`를
  데모 리셋 보존 목록에 추가, `SKIPPED_NO_APARTMENT`에도 `emptyReason=NO_APARTMENT_IN_LEGAL_DONG`, 원문 id만 갱신은 캐시 `GEOCODED`·`NOT_FOUND`일 때로 한정,
  LINKED 백필은 원문 있는 aptSeq만, 정렬 1순위는 반올림 정수 m(동률 판정은 반올림 전 1m 미만). 관리자 웹은 거리를 "근거" 열에서 빼고 "거리" 열에만 표시,
  숫자 동 0건이면 동 번호 태그 없음, 224 중복 확인 쿼리는 `KAPT_LOAD_FAILED` 안내용으로만 유지. 검토 MINOR m1~m3은 미수정(아래 Deferred). T-CAL 운영 측정과
  `migration_guard.py`(커밋 후)는 미실행.
- 2026-11-06 화면 확인 뒤 사용자 요청(관리자 웹만, API 불변): 근거 열·출처 열·표 위 안내 문장 3줄·"주소로 다시 찾기" 버튼 삭제, 거리는 초록 박스만(동률은
  같은 숫자로 구분), 가로 스크롤 제거. 표 아래 지도를 항상 표시(실거래 위치·추천 단지·검색 단지 마커, 같은 좌표 묶음, 선택 단지 중심 이동). 실거래 화면
  (`pages/transactions/` 미매칭·매칭 검수) 지도를 카카오 지도로 교체(키 없음·로드 실패 시 기존 Leaflet). 아파트 기준정보 화면·공용 지도 컴포넌트는 변경 없음.

## Design Notes

**대표 주소를 aptSeq 하나로 고르는 이유.** 00 입력의 테스트에서 거래별 도로명으로 지오코딩하면 큰 단지(중계그린)가 정문이 아닌 쪽 도로에 붙어 다른
단지가 1위가 됐고, aptSeq 최빈 지번 하나로는 맞았다. 지번은 필지 단위라 단지 대표 필지가 가장 많이 나오고, 도로명은 단지가 여러 도로에 접해 갈라진다.

**원문 집계 단위.** `transaction_source_record`를 aptSeq로 읽고 `gap_key`별 최신 1건(15.3 D3과 같은 규칙)을 1건으로 센다. 정정·재관측(`seen_count`)이
최빈 계산을 왜곡하지 않게 하기 위해서다. 원문이 하나도 없으면(207 배포 전 결손) PENDING 결손 payload로 대신 센다(`source_max_id=NULL`).
결손 묶음 API는 `reasonCode` 필터로 집계가 달라지므로 쓰지 않는다(필터와 무관한 대표 값이 필요).

**카카오 결과 채택.** `findCandidates(query, 10)` 결과 중 `address.b_code`가 대표 법정동과 같은 첫 결과. 서울 밖 sggCd는 시도·시군구 이름 표가 코드에
없어 접두 없이 "{umdNm} {지번}"으로 묻는데, 이 `b_code` 확인이 동명이동(다른 구의 같은 동 이름)을 막는다. 기본 수집 범위는 서울 25개 구다
(`BatchIngestProperties.SEOUL_LAWD_CODES`).

**K-apt 좌표 동일 문제와 동 번호 근거.** K-apt 좌표는 K-apt 도로명(없으면 지번) 주소를 카카오로 바꾼 값이라(8.3) 같은 주소에 두 단지를 등록하면 좌표가
완전히 같다(등촌 1·2, 7·8). 이때 거리로는 구분이 안 되므로 실거래 동 번호 앞자리(201~206 → 2)와 단지명 번호(2단지)를 근거로 보여 주고, 동률일 때만
정렬 2순위로 쓴다. 단지 번호 추출: 단지명에서 `([0-9]+(?:\s*[,·]\s*[0-9]+)*)\s*(단지|차)`를 찾아 숫자가 정확히 하나면 그 값, 여러 개("1,2단지")·없으면
null. 동 값: 앞뒤 공백·끝 "동" 제거 후 `^[0-9]{3,4}$`이면 3자리는 `n/100`, 4자리는 `n/100`(1201 → 12). 이 규칙은 근거 표시용 휴리스틱이고 매처와 무관하다.

**정렬에 숨은 점수를 두지 않는 이유.** 사용자가 확정을 맡으므로 순서는 설명 가능한 규칙(거리 → 동률일 때 동 번호 일치 → id)만 쓴다. 준공연도·기존 연결·
매처 후보는 정렬에 넣지 않고 태그로만 보인다. 등급은 Q6에서 측정 뒤 결정한다.

**후보·근거를 조회 때 계산하는 이유.** 단지 좌표(K-apt 동기화의 주소 변경 재조회 8.3), 병합 삭제(8.10), 규칙·저장 거래 변화가 캐시를 낡게 만들지 않는다.
캐시는 비싼 외부 호출 결과(대표 주소 → 좌표)만 둔다. GET 1회 비용: aptSeq 원문 조회 1(인덱스), 법정동 단지 조회 1, 저장 거래 집계 1, 규칙 1, PENDING 결손 1.

**`stale` 판정을 두 가지로 하는 이유.** GET은 대표 주소를 매번 다시 계산하므로 문자열 비교로 정확히 판정한다. 백필은 수천 aptSeq를 모두 다시 계산하지 않도록
`source_max_id`가 늘어난 aptSeq만 후보로 뽑은 뒤 대표 주소를 비교한다(같으면 호출 없이 `unchangedRefreshed`).

**호출량.** 1회 백필 ≈ 5,012 aptSeq × 최대 2회, `SKIPPED_NO_APARTMENT`·`NO_ADDRESS`는 0회. 호출 간격 `dataload.request-delay-ms`(기본 120ms) +
응답 시간 → 500개당 약 2~4분. 아파트 Job(04:00 정기 실행)과 같은 키를 쓰므로 그 시간대를 피한다. 카카오 로컬 API 일 한도는 운영자가 카카오 개발자 콘솔에서
확인하고 `limit`로 나눠 돌린다(이 스펙은 한도 수치를 가정하지 않는다).

**운영 백필 절차(17.6에 옮김).** 배포 뒤 서버에서, Token은 셸 환경변수로만:
```bash
curl -sS -X POST http://127.0.0.1:8080/internal/v1/batch/apt-seq-geocodes/backfill \
  -H "Authorization: Bearer ${BATCH_INTERNAL_TOKEN}" -H "Content-Type: application/json" \
  -d '{"target":"PENDING","limit":500}'
```
`remaining`이 0이 될 때까지 반복(약 11회). `failed>0`이면 원인(키·한도) 확인 뒤 `"retryFailed":true`로 한 번 더. 이어서 `{"target":"LINKED","limit":500}`과
`GET .../calibration`으로 T-CAL 기록.

**보정 측정의 한계.** LINKED 표본은 도로명으로 이미 매칭된 쉬운 단지에 치우친다(정답이 K-apt에 있음이 보장됨). 그래서 "정답 거리 분포·동률 빈도"를 재는 데
쓰고, K-apt 미가입 묶음에서 "추천이 틀릴 비율"을 재는 데는 쓰지 않는다. 미가입 묶음의 위험은 반경 상한(Q3)과 화면 문구("거리로 고른 후보예요. 같은
단지인지 원문과 비교해 주세요")로 다룬다.

## Verification

**Commands:**
- `cd backend && ./gradlew compileJava compileTestJava` -- 성공
- `cd backend && ./gradlew test --tests 'com.ssafy.ssabangpalbang.apartment.admin.transaction.*' --tests 'com.ssafy.ssabangpalbang.apartment.dataload.*'` -- 전부 통과
- `cd backend && ./gradlew postgresTest --tests '*AptSeqGeocode*' --tests '*AdminTransactionGapQueryPostgresTest'` -- V104 적용·매트릭스 통과, 기존 묶음 조회 회귀 없음(Docker 필요)
- `cd backend && ./gradlew test` -- 기본 전체 통과
- `python infra/cd/migration_guard.py --repo . --base origin/develop --head HEAD` -- 종료 코드 0(PASS), 커밋 후 실행
- `cd admin && npm run typecheck && npm run lint && npm run test` -- 통과
- `grep -rn "KakaoAK\|rest-api-key" backend/src/test` -- 새 테스트에 키 값 없음(헤더 접두 검사용 상수 외)

**Manual checks (if no CLI):**
- 로컬(카카오 키 설정)에서 `11350-120`·`11500-54`·`11500-57` 묶음 작업 화면을 열어 자동 지오코딩 1회 → 00 입력 표의 1·2위·거리·동률·동 번호 근거가 보이는지.
- 같은 화면 새로고침 시 POST가 다시 나가지 않는지(네트워크 탭), 키를 비운 상태에서 "다시 시도"·503 안내가 나오는지.
- 서버 로그에서 `[gap-geocode]` 줄에 키·URL·주소가 없는지.

## Deferred

- 법정동 경계 단지(대표 주소 법정동 ≠ K-apt 법정동) 후보 확장(인접 법정동·반경 기준). T-CAL `correctOutsideLegalDong`으로 규모를 잰 뒤 결정.
- 묶음 목록 화면에 추천 요약(1위 거리·상태) 열, "추천 있음" 필터·정렬. 지금 목록 "후보 n개" 열은 매처 후보 수 그대로.
- 지도에 대표 좌표와 후보 3개를 함께 표시(`CoordinateMap`이 마커 1개만 지원).
- 실거래 Job에 새 aptSeq 자동 지오코딩 Step(Q2-B를 고르지 않은 경우).
- 224 "미등재 의심" 판정에 거리 결과(`NONE_WITHIN_RADIUS`·`SKIPPED_NO_APARTMENT`)를 근거로 더하는 것.
- 서울 밖 sggCd의 시도·시군구 이름 표(지금은 접두 없이 `b_code`로 검증).
- 등급(Q6-A를 고른 경우 T-CAL 결과 뒤 별도 스펙).
- `apt_seq_geocode` 정리 정책(결손이 모두 해결된 aptSeq 행 보존 기간).
- (검토 m1) 반올림 정수 m 정렬 때문에 1m 미만 동률 후보 중 일부에만 동 번호 2순위가 적용되는 경계(`GapRecommendationRanker`). 좌표가 완전히 같은 경우는 영향 없음.
- (검토 m2) `ingest_gap`의 `payload->>'aptSeq'` 조회 인덱스 없음(기존 묶음 조회와 같은 방식, PENDING 약 4.2만 행).
- (검토 m3) 후보 `address`·`dongName`을 API.md·`admin` 타입에서 nullable로 표기(DB는 nullable, 화면은 이미 null 처리).
- (검증) `Be033ErdV7ConstraintPostgresTest` 매니페스트에 develop 기존 BM·사진 테이블(V83·V89·V93~V95·V97) 제약 누락 — 이번 변경과 무관, 해당 기능 담당.
