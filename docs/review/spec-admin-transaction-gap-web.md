---
title: '관리자 웹 미매칭 실거래 관리 화면 (ADMIN-FE-002)'
type: 'feature'
created: '2026-10-27'
status: 'done'
baseline_commit: 'd234e94ec179cfb4276cc79569c10f0c73472b59'
jira: 'S15P31F104-225'
context:
  - 'docs/review/spec-admin-apartment-web.md (224, 승인 — 공통 기반·"관리자 웹 내부 계약"·등록 화면 진입/복귀 registerLink)'
  - 'docs/review/spec-admin-transaction-link-review-web.md (227, 승인 — 225 → 227 재연결 진입 계약 relinkLink, matchRules.ts 소유, "의심 연결" 구역 결정)'
  - 'docs/review/spec-admin-transaction-gap-link.md (207 BE, D3·D5·재수집 tryLock)'
  - 'docs/review/spec-admin-transaction-relink.md (226 BE, D2·REVIEW_REQUIRED·relinkRequest 통일)'
  - 'docs/API.md "관리자 실거래 미매칭 연결 API 공통 정책" ~ "실거래 원문 보완 재수집"(37597~38424행)'
  - 'admin/README.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 짝 BE 207(결손 묶음·목록·원문, 수동 매칭 규칙 미리보기·적용·삭제, 제외 생성·해제, 재수집)과 226(후보 경고 `candidateWarnings`,
`REVIEW_REQUIRED` 보류, 409 `relinkRequest`)이 develop에 있지만 관리자 웹 `/transactions/unmatched`는 "준비 중" 자리뿐이다. 관리자는 매칭에
실패한 실거래를 aptSeq 단위로 모아 원문과 후보 단지를 비교할 수 없고, API를 직접 부르면 "동 미입력 = 단지 전체" 착각, 저장 거래가 걸린 범위의
규칙 적용·제외 시도(409), 재처리 일부 실패를 성공으로 오해하기 쉽다. 후보를 못 찾은 묶음을 "K-apt 미등재"로 단정하는 실수도 생긴다.

**Approach:** `admin/`에 ① aptSeq 묶음 목록(서버 우선순위·필터·URL 동기화·상태 태그), ② aptSeq 작업 화면(원문 요약 ↔ 후보 비교와 판정 구분,
기존 단지 검색·224 등록 진입/복귀, 범위 단지 전체/특정 동 명시 선택 → 영향 미리보기 → 규칙 적용·결손 재처리 → 결과·다시 처리, 개별/단지 제외,
결손 목록·원문 보기, 규칙 표, 원문 재수집), ③ 제외 규칙 목록·해제 화면을 만든다. 기존 저장 거래를 바꿔야 하는 경우는 직접 바꾸지 않고 227 재연결
화면으로 넘긴다. 224·227이 만든 공통 기반과 계약 이름(`apiErrors`·공용 컴포넌트·`registerLink`·`relinkLink`·`matchRules.ts`)을 그대로 쓴다.

## Boundaries & Constraints

**Always:**
- 범위는 `admin/`만이다. `backend/`·`frontend/`(Expo)·`ai/`·`docs/API.md`는 고치지 않는다(필요한 변경은 Contracts "다른 레이어 요청"). admin에는
  `ssbp-frontend`(Expo) 대신 `admin/README.md` "화면 추가하는 법"과 224·227 관례(Ant Design 6, `PageHeader`, `BRAND`, `routes.tsx` 한 줄)를 따른다.
- 224 "관리자 웹 내부 계약"과 227 Contracts의 이름을 그대로 import한다: `request`·`ApiError.data`, `apiErrors.ts`(`hasErrorCode`·`isIngestRunningError`·
  `getValidationError`·`getErrorData`·`describeApiError`·`describeQueryError`·`toFormFieldErrors`·`isForbiddenError`·`isNotFoundError`), `apartments.ts`
  (`getApartment`·`checkApartmentDuplicate`·`apartmentKeys`·`PageResponse`), 공용 컴포넌트(`CompareCard`·`ImpactPreviewPanel`·`ServerWarningList`·
  `QueryErrorResult`·`ApartmentSearchSelect`·`ApartmentSourceTag`·`CoordinateMap`), `useSingleFlight`, `utils/format.ts`, `constants/seoulDistricts.ts`,
  `registerLink.ts`(`buildApartmentRegisterUrl`·`sanitizeReturnTo`·`parseLinkApartmentId`·`LINK_APARTMENT_ID_PARAM`), 227의 `relinkLink.ts`
  (`buildRelinkUrl`·`relinkPrefillFromRequest`·`RelinkPrefill`), `linkFilters.ts`(`buildLinkListUrl`), `linkReview.ts`(`formatActor`),
  `relinkErrors.ts`(`isOutcomeUnknown`), `transactionLinks.ts`(`getTransactionLinks`·`transactionLinkKeys`·`SourceWarningCode`), `matchRules.ts`
  (`getMatchRules`·`MatchRuleItem`·`matchRuleKeys`). 같은 역할을 새로 만들지 않는다.
- 224·227이 만든 파일은 수정하지 않는다. 예외는 227 스펙이 정한 `admin/src/api/matchRules.ts`에 207 미리보기·적용·삭제 함수를 **추가**하는 것뿐이다.
- 모든 API 호출은 `client.ts`의 `request()`로만, 경로는 `/apartment/transaction-gaps…`·`/apartment/transaction-sources`·`/apartment/match-rules…`·
  `/apartment/exclusions…`·`/apartment/transactions/recollect`(+ 재사용: 224 `/apartment/apartments…`, 227 `/apartment/transaction-links`).
  쿼리 키는 `['admin', 'apartment', 'transaction-gaps' | 'match-rules' | 'exclusions', …]`.
- 401은 client 만료 처리에 맡기고 화면 오류 안내를 띄우지 않는다. 403 조회는 `QueryErrorResult`(재시도 없음), 403 변경은 224 변경 문구.
- 실행 중 409(`ADMIN_TRANSACTION_INGEST_RUNNING`, 224 `INGEST_RUNNING_CODES`에 이미 있음)는 224 문구("…아무것도 바뀌지 않았어요. 끝난 뒤 다시
  시도해 주세요.")로 안내하고 입력·미리보기를 유지한다. 자동 재시도하지 않는다. 미리보기 `ingestRunning=true`면 적용 버튼을 비활성하고 같은 안내를 보인다.
- 묶음 목록은 서버 순서(미매칭 많은 순, 같으면 aptSeq) 그대로 보여 주고 화면이 다시 정렬하지 않는다. 사유 필터를 쓰면 건수·동·기간·사유 집계도
  그 사유 결손만 센 값임을 표 위에 표시한다.
- 판정은 서로 다른 제목·색·설명으로 구분한다: **부분일치 확인 필요**(`REVIEW_REQUIRED`), **후보 여러 개**(`AMBIGUOUS_MATCH`), **기존 단지를 찾지
  못함**(`APARTMENT_NOT_FOUND`, 후보 없음), **원문 값 오류**(`INVALID_FIELD`·`PARSE_ERROR`), **K-apt 수집 실패 단지와 같음**(224 중복 확인
  `KAPT_LOAD_FAILED`), **미등재 의심**(후보 없음 + 224 중복 확인 `NO_CANDIDATE`일 때만), **원문 미보관**(결손 `sourceRecordIds`가 빈 경우),
  **동 정보 없음**(`countsByDong[""]>0`). "미등재 의심"에는 항상 "K-apt 등록 여부는 확정할 수 없어요"를 함께 쓴다.
- 후보 비교에서 강조(`differs`)는 서버 `candidateWarnings`가 준 경고에 해당하는 행에만 한다(`ADDRESS_MISMATCH` → 도로명·법정동 행,
  `BUILD_YEAR_GAP` → 건축연도 행). 화면이 경고 규칙을 다시 계산하지 않는다. 경고 없는 후보(저장 거래 연결 단지·중복 확인 후보·검색 선택·등록 복귀)는 값만 나란히 둔다.
- 적용·제외 범위는 **명시적으로 고른다**: "단지 전체" / "특정 동"(+동 입력) 라디오가 선택되지 않은 상태로 시작하고, 고르기 전에는 미리보기·제외
  버튼이 비활성이다. "특정 동"인데 동이 비어 있으면 요청을 만들지 않고 칸 오류를 낸다(동 미입력을 단지 전체로 바꾸지 않는다). 단지 전체만 `aptDong: ''`를 보낸다.
- 규칙 적용은 미리보기 → 확인 → 적용 순서만 허용한다. 적용 본문은 미리보기와 같은 입력 `{aptSeq, aptDong, apartmentId}`이고 미리보기 결과 값을 싣지
  않는다. 미리보기 뒤 범위·대상이 바뀌면 적용을 비활성하고 "다시 미리보기"를 요구한다. 영향 건수는 서버 미리보기 값만 표시한다.
- 기존 저장 거래 변경이 필요한 경우는 이 화면에서 바꾸지 않고 227 재연결 화면으로 넘긴다(227 `buildRelinkUrl(…, { from: 'unmatched', returnTo: 현재 225 URL })`):
  미리보기 `blockReason=EXISTING_TRANSACTIONS_AFFECTED` → `RULE_APPLY`, 미리보기 `activeRule.apartmentId ≠ 대상` → `RULE_UPDATE(activeRule.ruleId)`,
  적용 409 `MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED`·`MATCH_RULE_CONFLICT` → `data.relinkRequest`, 단지 제외 409 `EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED`
  → 범위만(`{aptSeq, scope}`), 규칙 삭제 미리보기 `attachedTransactions>0` → `RULE_RELEASE(ruleId)`. 넘기기 전에 "이 화면에서는 저장 거래 N건을 바꾸지
  않았어요"를 보인다.
- 적용 결과는 `reprocess`로 판정한다: `COMPLETED`·`stillFailed=0`·`skipped=0`·`failedWithError=0`·`targeted>0` → 성공, `stillFailed>0`·`skipped>0` →
  일부 연결(남은 결손 표시), `FAILED` → "규칙은 저장됐지만 재처리가 중단됐어요", `targeted=0` 또는 `created=false`이며 처리 0건 → 건너뜀. 성공이 아니면 성공
  문구를 쓰지 않고 "다시 처리"(같은 본문 재적용 → 서버가 같은 규칙으로 200 `created=false` + 재처리)를 제공한다.
- 모든 변경(미리보기 포함) 버튼은 요청 중 `loading`+비활성이고 처리기는 `useSingleFlight`로 감싼다(연타 1회 전송).
- 변경 성공·실패 후 상태는 서버 값만 믿는다: 성공·일부 성공·409 충돌 뒤 `invalidateQueries({ queryKey: ['admin', 'apartment'] })` 한 번으로 묶음·결손·
  규칙·제외·227 검수·224 아파트 캐시를 함께 갱신한다. 낙관적 갱신을 하지 않는다.
- 224 등록 진입은 `buildApartmentRegisterUrl(registerPrefill(summary), 현재 225 URL)`, 복귀는 `parseLinkApartmentId`로 읽어 대상 아파트로 미리 고른 뒤
  `replace`로 주소에서 `linkApartmentId`를 지운다.
- 관리자 표시는 서버 형식대로: 제외 규칙 `createdBy`·`deletedBy` `"ADMIN:9"` → 227 `formatActor`, 수동 규칙 `createdBy` 숫자 → 224 `formatAdminId`.

**Ask First:**

> 2026-10-27 사용자 결정(승인): 1 **백엔드에 aptSeq 묶음 조회를 추가한다**(권장 대체안 대신. 묶음 API에 `aptSeq` 필터 또는 단건 조회 — 별도 BE MR, 225 화면은 이 API로 작업 화면 요약을 얻는다. 'URL로 목록 페이지 재조회·최근 100건 요약' 대체안은 쓰지 않는다). 2 목록 맨 위 "부분일치 확인 필요" 구역(`reasonCode=REVIEW_REQUIRED` 별도 조회) + 아래 서버 순(권장안). 3-1 제외 해제는 확인 창만, 사유 입력 없음(권장안). 3-2 "선택 결손 재처리"는 별도 기능·안내를 만들지 않는다 — 규칙 적용이 곧 범위 내 PENDING 결손 재처리이고 이후 배치도 규칙을 따른다. 제외 해제·재수집은 각자 버튼으로만 둔다. 3-3 상황 태그 + 제외 목록 화면(권장안). 4~6은 발생 시 멈추고 확인.

1. **aptSeq 한 묶음의 요약을 어디서 얻나(사용자 확인 필요):** 묶음 조회 API에 `aptSeq` 필터가 없다(코드 `AdminTransactionGapController.getGroups`
   파라미터는 `districtCode`·`reasonCode`·`page`·`size`뿐). 그래서 224 등록 복귀·227 링크(`/transactions/unmatched?aptSeq=…`)·새로고침으로 작업 화면에
   바로 들어오면 그 묶음 행을 받을 수 없을 수 있다. **권장안:** 작업 화면 URL에 목록 조건(`districtCode`·`reasonCode`·`page`)을 함께 두어 같은 목록 페이지를
   불러 그 aptSeq 행을 찾고(서버 집계 그대로), 없으면 `GET transaction-gaps?aptSeq=…&size=100`(최근 100건)으로 요약을 만들어 "최근 100건 기준(전체 N건)"을
   표시한다. 영향 건수는 어느 경우든 서버 미리보기 값만 믿는다. BE에 R1(묶음 조회 `aptSeq` 필터)을 요청하고 생기면 그쪽으로 바꾼다.
   대안: R1을 먼저 받고 225는 그 API만 쓴다(225 착수가 BE 변경을 기다림).
2. **목록 우선순위 표시(사용자 확인 필요, 사용자 의견 "미매칭은 aptSeq 단위로 묶고 우선순위가 보이게"):** 207 묶음 API는 정렬이 미매칭 건수↓·aptSeq↑로
   고정이고 사유 필터는 1개 값뿐이며 기간·단지명 검색·상태 필터가 없다. **권장안(227 "의심 연결" 구역 결정과 같은 방식):** 서버 순서 그대로 + 순위 번호·
   건수 막대. 목록 맨 위에 **"부분일치 확인 필요" 구역**을 따로 둔다 — `reasonCode=REVIEW_REQUIRED`로 별도 조회(같은 시군구 필터, 자체 페이지·건수,
   비면 '확인 필요 묶음 없음'), 사유 필터를 고르면 구역을 숨긴다. 그 아래 전체 목록에는 같은 묶음이 다시 나오되 "부분일치 확인 필요 N" 태그로 구분한다.
   빠른 보기 버튼은 사유 필터 1개(`후보 여러 개`·`기존 단지를 찾지 못함`·`원문 값 오류`)로 둔다. 행마다 상태 태그(저장 거래 있음·규칙 있음·분할 의심·동 정보
   없음·원문 일부 미보관 표시)를 붙인다. 정렬 바꾸기·기간·단지명 검색은 R2로 미룬다. 대안: 구역 없이 빠른 보기만.
3. **API가 없는 Jira 항목의 대체(사용자 확인 필요):** (a) "제외 해제 사유 입력" — 해제 `DELETE /exclusions/{id}`에 본문이 없어 사유를 저장할 수 없다.
   권장: 해제는 영향 안내 + 확인 체크만, 사유 칸 없음(R3). (b) "선택 결손 재처리" — 결손 id 단위 재처리 API가 없다. 권장: 재처리는 ① 같은 규칙 다시 적용
   (범위 결손 재처리), ② 제외 해제(되돌린·재생성 결손 즉시 재처리), ③ 원문 재수집(마지막 Step 재처리) 세 경로로 제공하고 결손 체크박스 선택 재처리는 두지
   않는다(R4). (c) "처리 상태" — 묶음 API는 PENDING만 준다. 권장: 상태는 묶음 필드로 만든 태그(미처리·규칙 있음·남은 결손·저장 거래 있음) + 제외 목록 화면으로
   대신하고, 해결된 묶음 목록은 두지 않는다(R5).
4. (구현 중 발생 시 멈춤) 실제 응답이 Contracts와 다를 때(필드 이름·nullable·오류 코드·`data` 키). 화면에서 임의로 맞추지 않는다.
5. (구현 중 발생 시 멈춤) 224·227 파일(`matchRules.ts` 추가 제외)을 바꿔야만 할 때, 또는 227이 아직 머지되지 않아 import할 이름이 없을 때.
6. (구현 중 발생 시 멈춤) 컴포넌트·E2E 테스트 도구가 필요해 보일 때. 224·227 결정대로 도입하지 않는 것이 기본이다.

**Never:**
- "미등재", "K-apt에 없는 단지", "등재되지 않음"을 확정 문구로 쓰지 않는다("미등재 의심"만 허용). 경고를 "오매칭", "잘못 연결됨"으로 쓰지 않는다.
  판정·경고별 전체 합계("미등재 의심 N묶음", "경고 N건")와 강남구 검토 수치 등 표본 통계를 전수 결과처럼 표시하지 않는다.
- 동 미입력을 단지 전체로 바꿔 보내지 않는다. 범위를 고르지 않은 채 미리보기·적용·제외하지 않는다.
- 미리보기 없이, 또는 입력이 바뀐 옛 미리보기로 적용하지 않는다. 미리보기 결과 값을 적용 본문에 싣지 않는다. 적용·제외·해제·재수집을 자동 반복하지 않는다.
- 저장 거래가 걸린 경우(`attachedTransactions>0`인 규칙 삭제, `EXISTING_TRANSACTIONS_AFFECTED`, 다른 아파트 규칙 충돌)를 이 화면에서 처리하지 않는다.
  226 재연결 API(`/apartment/relinks…`)를 이 화면에서 부르지 않는다(227 화면으로 이동만).
- `reprocess.status=FAILED`·`stillFailed>0`·`failedWithError>0`를 성공으로 표시하지 않는다. 적용 요청이 네트워크 오류·5xx로 끝났을 때 자동 재요청하지 않는다.
- 207 API 목업을 만들지 않는다. 완료 판정은 실제 백엔드 연동으로만 한다. 화면에서 `fetch` 직접 사용·색 코드 하드코딩 금지.
- 묶음 목록 행마다 224 중복 확인(`POST duplicate-check`)을 부르지 않는다(작업 화면에서 그 묶음 1회만).
- 세션 쿠키·XSRF 토큰 값, 결손·원문 payload 전체를 콘솔에 출력하지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 목록 첫 진입 | `/transactions/unmatched`, 필터 없음 | `GET /apartment/transaction-gaps/groups?page=0&size=20`, 서버 순서 그대로 표: 순위(#1부터, 페이지 이어서), aptSeq, 단지명 표기(첫 값 + "외 n"), 시군구·법정동, 도로명, 미매칭 건수(막대), 동(`101 7 · 102 5`, `""` → "동 없음"), 기간(`2026-08 ~ 2026-09`), 사유 태그(건수), 후보 수·경고 태그, 상태 태그, 최근 관측, "처리하기". Ask First 2 권장안이면 위에 "부분일치 확인 필요" 구역(`reasonCode=REVIEW_REQUIRED` 별도 조회) | 5xx·네트워크 → `QueryErrorResult` + 다시 시도. 403 → 권한 없음(재시도 없음) |
| 목록 필터·URL | 시군구 강남구, 사유 `AMBIGUOUS_MATCH`, 2페이지 | URL `?districtCode=11680&reasonCode=AMBIGUOUS_MATCH&page=2` 동기화, 요청 `page=1&size=20`. 새로고침·뒤로가기 유지. 표 위 "사유 필터 적용 중: 건수·동·기간은 이 사유 결손만 센 값이에요" | URL 허용 밖 값(`reasonCode=FOO`, `districtCode=abc`·서울 25구 밖)은 무시하고 요청에 넣지 않음. 400 → 상단 경고 |
| 빈 목록 | 0건 | 필터 없음: "미매칭(결손) 실거래 묶음이 없어요. aptSeq가 없는 결손은 묶음에 나오지 않아요." 필터 있음: "조건에 맞는 묶음이 없어요" | — |
| 상태 태그 | 묶음 `activeRules=[{17,'103',3382}]`, `storedTransactionCount=2`, `linkedApartments=[{3382,2}]`, 후보 2개, `countsByDong[""]=0`, `jibuns=[]`·`buildYears=[]` | "규칙 있음 · 남은 결손 12", "저장 거래 2건", "분할 의심"(후보 ≥2 또는 연결 아파트 ≥2), "지번·건축연도 없음". 규칙·저장 거래 없으면 "미처리" | — |
| 작업 화면 진입(목록) | 행 "처리하기" | `/transactions/unmatched?districtCode=11680&page=2&aptSeq=11680-9999`로 이동, 같은 목록 페이지 응답의 그 행을 요약으로 사용(서버 집계) | — |
| 작업 화면 진입(직접·복귀) | `/transactions/unmatched?aptSeq=11680-9999`(목록 페이지에 그 행 없음) | `GET transaction-gaps?aptSeq=11680-9999&page=0&size=100`으로 요약을 만들고 "최근 100건 기준(전체 N건)" 표시(N≤100이면 "결손 N건 기준"). 저장 거래는 227 `getTransactionLinks({aptSeq, size:100})`의 아파트별 합 | aptSeq가 1~20자가 아니면 API 없이 404 화면. 결손 0건이면 "이 aptSeq에 남은 미매칭 거래가 없어요(연결·제외로 처리됐을 수 있어요)" + 검수 화면(`buildLinkListUrl({aptSeq})`)·제외 목록 링크 |
| 규칙·제외 현황 | 작업 화면 | `GET /apartment/match-rules?aptSeq=…`(살아 있는 규칙 표: #id·범위 "단지 전체"/"101동"·대상 아파트 이름 #id·만든 관리자·시각) + `GET /apartment/exclusions`에서 이 aptSeq 것(단지 범위는 aptSeq 일치, 거래 범위는 `gapKey`가 `aptSeq|`로 시작) | 규칙 조회 실패 → 연결 패널 비활성 + 다시 시도 |
| 판정: 부분일치 확인 필요 | `countsByReason.REVIEW_REQUIRED=3`, 후보 #2107 | 주황 "부분일치 확인 필요 — 단지명이 일부만 같은 후보가 있어 자동 연결하지 않았어요. 원문과 후보를 비교해 주세요." | — |
| 판정: 후보 여러 개 | `AMBIGUOUS_MATCH`, 후보 [3382, 3383] | "후보 여러 개 — 하나로 정하지 못했어요." 후보마다 비교 카드 | — |
| 판정: 기존 단지를 찾지 못함 | `APARTMENT_NOT_FOUND`만, 후보 없음 | "기존 단지를 찾지 못함" + 224 `checkApartmentDuplicate({name: 대표 단지명, address: 구 이름 + 대표 도로명, legalDongCode: 대표 법정동코드})` 1회. 결과 `NO_CANDIDATE` → "미등재 의심 — 같은 시군구에서 주소·이름으로도 기존 단지를 찾지 못했어요. K-apt 등록 여부는 확정할 수 없어요(표기 차이일 수 있어요)." `DUPLICATE_SUSPECTED` → "표기가 다른 기존 단지 후보가 있어요" + 후보 카드(`matchedBy` 라벨, 경고 없음) | 법정동코드 또는 (도로명·지번) 둘 다 없으면 확인하지 않고 "원문 주소가 없어 기존 단지 확인을 못 했어요". 중복 확인 400·5xx → 판정 칸에 실패 + 다시 시도(다른 영역은 동작) |
| 판정: K-apt 수집 실패 | 중복 확인 `KAPT_LOAD_FAILED`(kaptCode A10027999) | 빨강 "K-apt 수집 실패 단지와 같아요 — K-apt 단지목록에는 있지만 기본정보·좌표 수집에 실패했어요. 수동 등록 대신 아파트 동기화 재실행이 필요해요." kaptCode·사유 라벨·gapId 표. "새 단지 등록" 버튼 옆에 같은 경고 | — |
| 판정: 원문 값 오류 | `countsByReason.INVALID_FIELD=2` | "원문 값 오류 2건 — 필수 항목이 비었거나 형식이 달라 연결 규칙으로도 다시 처리되지 않아요. 제외하거나 원문을 재수집해 주세요." | — |
| 판정: 원문 미보관 | 표본 결손 중 `sourceRecordIds=[]` 5건 | "보관된 원문이 없는 결손 5건(원문 보관 배포 전) — 지번·건축연도가 없어 연도 차이 경고를 계산하지 못할 수 있어요." + "원문 재수집" 버튼 | — |
| 판정: 동 정보 없음 | `countsByDong[""]=4` | "동 정보 없는 결손 4건 — 특정 동 규칙으로는 연결되지 않고 단지 전체 규칙으로만 연결돼요." | — |
| 원문 ↔ 후보 비교 | 원문 역삼미등록빌·역삼로 314·123-4·역삼동(1168010100)·2004 ↔ 후보 #3383 역삼미등록빌2차·서울특별시 강남구 역삼로 314·2009-11, 경고 `BUILD_YEAR_GAP`·`MULTIPLE_ROAD_CANDIDATES` | `CompareCard`(원문 요약 ↔ #3383): 단지명(원문 표기 전부)·도로명/주소·지번(후보 "—")·법정동·건축연도/준공연월. 건축연도 행만 `differs`. 경고 라벨(227 라벨 재사용)+"확인 필요". 후보 상세(`getApartment`, 최대 5개)로 단지코드·출처 태그·세대수 추가, 고른 대상만 `CoordinateMap readOnly height=200` | `exists=false` → "#3383 없음(병합·이관으로 사라졌을 수 있어요)" 카드, 연결 버튼 없음. 상세 404도 같음 |
| 후보 출처 | 매처 후보·저장 거래 연결 단지(`linkedApartments`)·중복 확인 후보·검색 선택·등록 복귀 | 카드마다 출처 태그("매처 후보"·"이 aptSeq 저장 거래 연결"·"주소·이름으로 찾은 단지"·"검색으로 고름"·"방금 등록"), 경고 강조는 매처 후보만 | 같은 id는 카드 1개로 합침(출처 태그 여러 개) |
| 기존 단지 검색 | "다른 단지 찾기" | `ApartmentSearchSelect`(기본 `districtCode`=묶음 시군구, "다른 시군구도 검색" 끄면 해제) → 고르면 대상 카드 | — |
| 224 등록 진입 | "새 단지 등록" | `buildApartmentRegisterUrl({name:'역삼미등록빌', address:'강남구 역삼로 314', legalDongCode:'1168010100', dongName:'역삼동', aptSeq:'11680-9999'}, '/transactions/unmatched?…&aptSeq=11680-9999&scope=…')`로 이동 | 도로명이 없으면 address=`구 이름 + 법정동 이름 + 지번`, 그것도 없으면 address 생략 |
| 224 등록 복귀 | `/transactions/unmatched?aptSeq=11680-9999&linkApartmentId=4001` | 대상 #4001 선택("방금 등록" 태그, 상세 조회 비교 카드), 범위는 URL `scope`·`aptDong`이 있으면 복원, 주소에서 `linkApartmentId` 제거(`replace`) | `linkApartmentId`가 양의 정수가 아니면 무시. 상세 404 → "등록한 단지 #4001을 찾을 수 없어요" |
| 범위 선택 | 처음 진입 | "단지 전체"·"특정 동" 둘 다 선택 안 됨, 미리보기 비활성("적용 범위를 골라 주세요") | — |
| 특정 동 선택 | "특정 동" + 동 선택/입력 | 동 목록 = `countsByDong` 키(빈 키 제외, 건수 표시) + 자유 입력(≤30자) | 동 비움 → 칸 오류 "동을 입력해 주세요(단지 전체로 하려면 '단지 전체'를 고르세요)", 요청 없음. 31자 → 입력 단계 차단 |
| 같은 범위 규칙 있음 | 범위 `('11680-9999','103')`에 규칙 #17 → #3382 | 대상 #3382면 "같은 규칙 #17이 있어요. 적용하면 남은 결손만 다시 처리해요". 다른 대상이면 적용 대신 "규칙 변경은 재연결 화면에서" 버튼(`RULE_UPDATE` #17) | — |
| 영향 미리보기 | 대상 #3382, 범위 101동, "영향 미리보기" | `POST /apartment/match-rules/preview {aptSeq:'11680-9999', aptDong:'101', apartmentId:3382}` → "다시 연결을 시도할 결손 7건 · 이 규칙으로 덮이지 않는 결손 5건(다른 동·동 없음·원문 값 오류·제외 범위·다른 동 규칙 우선) · 다른 아파트로 저장된 거래 0건" | 400 → `field` 칸(`aptDong`) 또는 상단. 404 `APARTMENT_NOT_FOUND` → "대상 아파트 #3382를 찾을 수 없어요(병합·이관)" + 대상 해제 |
| 미리보기: 저장 거래 영향 | `blockReason=EXISTING_TRANSACTIONS_AFFECTED`, `existingTransactionsAffected=5` | 적용 비활성. "이 범위에는 다른 아파트로 저장된 거래 5건이 있어 이 화면에서는 적용할 수 없어요. 재연결 화면에서 저장 거래와 함께 옮겨 주세요." + "재연결 화면으로"(`RULE_APPLY`, 범위·대상 채움) | — |
| 미리보기: 덮을 결손 없음 | 동 규칙, `blockReason=NOTHING_TO_COVER` | 적용 비활성, "이 동으로 연결할 미매칭 거래가 없어요. 동 값을 확인하거나 단지 전체를 고르세요." | — |
| 미리보기: 다른 아파트 규칙 | `activeRule={ruleId:17, apartmentId:3382}`, 대상 #3383, `representable=true` | 적용 비활성(서버는 적용 때 409 `MATCH_RULE_CONFLICT`), "같은 범위에 #3382로 가는 규칙 #17이 있어요" + "재연결 화면에서 규칙 변경"(`RULE_UPDATE`, ruleId 17, apartmentId 3383) | — |
| 미리보기: 분할 의심 | `splitComplexWarning=true` | 경고 "이 aptSeq는 후보나 저장 거래가 여러 단지에 걸쳐 있어요. 먼저 분할 단지 병합을 검토해 주세요" + `/apartments/merge` 링크. 적용은 막지 않음 | — |
| 미리보기: 실행 중 | `ingestRunning=true` | 적용 비활성 + 실행 중 안내 | — |
| 미리보기: 단지 전체 0건 | 단지 전체, `pendingGapsCovered=0`, `representable=true` | "지금 다시 처리될 결손이 없어요. 규칙은 이후 수집에 적용돼요" 경고 + 확인 체크 후 적용 가능 | — |
| 규칙 적용 | 확인 체크 "영향 건수를 확인했어요" + "규칙 적용·결손 재처리" | 같은 입력으로 `POST /apartment/match-rules`. 진행 중: 버튼 loading·범위·대상 잠금, "규칙을 저장하고 결손을 다시 처리하고 있어요" | 409 실행 중 → 안내·입력·미리보기 유지, 다시 누르면 재요청. 409 `MATCH_RULE_NOTHING_TO_COVER` → 미리보기와 같은 문구, 다시 미리보기 요구 |
| 적용 성공 | 201 `{ruleId:17, created:true, reprocess:{COMPLETED, targeted:7, resolved:7, …0}}` | "규칙 #17을 만들고 결손 7건을 모두 연결했어요" + 결과 표(대상·해결·여전히 실패·건너뜀·오류·제외됨). 캐시 무효화 → 묶음·결손·규칙 다시 불러옴 | 다른 아파트에 저장 거래가 남아 있으면(`linkedApartments`에 대상 아닌 아파트) "이 aptSeq로 #2107에 저장된 거래 3건은 바뀌지 않았어요" + 재연결 링크 |
| 적용 일부 실패 | `reprocess={COMPLETED, targeted:7, resolved:5, stillFailed:2}` | 경고 "5건 연결, 2건은 다시 매칭에 실패해 미매칭으로 남았어요" + "다시 처리" + 남은 결손 보기. 성공 문구 없음 | — |
| 적용 재처리 실패 | `reprocess.status=FAILED`, `failedWithError=3` | "규칙 #17은 저장됐지만 결손 재처리가 중단됐어요(오류 3건). 다음 정기 적재가 처리하거나 '다시 처리'를 눌러 주세요." | — |
| 건너뜀 | 200 `created:false`, `reprocess.targeted=0` | "같은 규칙 #17이 이미 있고 다시 처리할 결손이 없었어요" | `skipped>0` → "원문을 읽지 못해 N건을 건너뛰었어요" |
| 다시 처리 | 결과 화면 "다시 처리" | 같은 본문으로 `POST /apartment/match-rules` 1회(200 `created:false` 기대) → 결과 갱신 | 409 `MATCH_RULE_CONFLICT`(그 사이 규칙이 바뀜) → 재연결 안내 |
| 적용 409 저장 거래 | `MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED`, `data.relinkRequest={aptSeq:'11680-9999', aptDong:'', target:{type:'RULE_APPLY', apartmentId:3382}}` | "그 사이 저장 거래가 생겨 적용하지 않았어요" + "재연결 화면으로"(`/transactions/matches/relink?aptSeq=11680-9999&scope=COMPLEX&type=RULE_APPLY&apartmentId=3382&from=unmatched&returnTo=…`) | `relinkRequest` 모양이 다르면 범위만으로 이동 |
| 적용 결과 불명 | 네트워크 오류·5xx | "결과를 확인하지 못했어요. 규칙이 저장됐을 수 있어 규칙·결손을 다시 불러왔어요" → 규칙 표에 같은 키·같은 대상 규칙이 보이면 "다시 처리" 안내 | 자동 재요청 없음 |
| 중복 제출 | 미리보기·적용·다시 처리·제외·해제·삭제·재수집 연타 | 각 요청 1번 | — |
| 개별 제외 | 결손 목록 행 "이 거래 제외" + 사유 | `POST /apartment/exclusions {scope:'TRANSACTION', gapId:5012, reason}` → 201 "제외 규칙 #3 · 결손 1건 제외" / 200 `created:false` "같은 거래 제외 규칙 #3이 이미 있어요(사유는 처음 값 유지)" | 사유 비움·500자 초과 → 칸 오류·전송 안 함. 404 `INGEST_GAP_NOT_FOUND` → "이미 처리됐거나 없는 결손이에요" + 목록 다시 불러옴. 409 `EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED` → "같은 거래 키로 저장된 거래가 있어 제외할 수 없어요" + 검수 화면 링크 |
| 단지·동 제외 | "단지 제외" → 범위(단지 전체/특정 동, 미선택 시작) + 사유 + 확인 | 확인창 "이 범위의 미매칭 거래(단지 전체 12건 / 101동 7건)를 제외해요. 이후 수집·재처리에서도 저장·결손 없이 건수만 세요. 원문은 보관되고 해제하면 다시 처리돼요." → `POST {scope:'COMPLEX', aptSeq, aptDong:''|'101', reason}` | 409 `EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED {existingTransactions:2}` → "이 범위에 이미 저장된 거래 2건이 있어 제외할 수 없어요" + 재연결 화면(범위만, 목표는 관리자가 고름). 409 실행 중 → 안내 |
| 제외 목록 | `/transactions/unmatched/exclusions?aptSeq=11680-9999&includeDeleted=true` | `GET /apartment/exclusions?includeDeleted=true`(최근순) 표: #id·범위(거래 1건 `gapKey` / 단지 aptSeq + "단지 전체"/"101동")·사유·만든 관리자·시각·지금 제외된 결손 수·해제 시각·해제자. aptSeq는 화면에서 거름 | 빈 결과 "제외 규칙이 없어요" |
| 제외 해제 | 행 "해제" → 확인 | 확인창 "제외된 결손 N건을 미매칭으로 되돌리고, 범위 안 보관 원문으로 결손을 다시 만든 뒤 바로 다시 처리해요. 원문 보관 전 거래는 돌아오지 않을 수 있어요." → `DELETE /apartment/exclusions/3` → "되돌림 12 · 원문으로 다시 만듦 3 · 재처리 결과(대상 15·해결 0·여전히 실패 15)" | `ALREADY_DELETED` → "이미 해제된 규칙이에요". 404 `EXCLUSION_NOT_FOUND` → 목록 다시 불러옴. 409 실행 중 |
| 해제 새로고침 | 해제 후 F5 | 서버 값으로 해제 시각·해제자 표시(`includeDeleted=true`일 때), 기본 목록에서는 사라짐 | — |
| 규칙 삭제 | 규칙 표 "규칙 삭제" | `POST /apartment/match-rules/17/delete-preview` → `attachedTransactions=0`: 확인창 "규칙을 지워요. 지운 규칙은 이 범위 거래를 #3382에 자동 연결하지 않는 표시로 남아요." → `DELETE /apartment/match-rules/17` | `attachedTransactions>0` → DELETE 없이 "저장 거래 N건이 이 규칙으로 붙어 있어 재연결 화면에서 해제해야 해요" + `RULE_RELEASE` 이동. `deleted=true`/`ALREADY_DELETED` → "이미 지운 규칙이에요". 404 `MATCH_RULE_NOT_FOUND` → 규칙 다시 불러옴 |
| 결손 목록 | 작업 화면 하단 | `GET transaction-gaps?aptSeq=…&page=0&size=20`(최근 id순) 표: 계약일(`dealYear-dealMonth-dealDay`)·동(`''`→"동 없음" 태그)·층·전용면적·거래금액(원문 문자열)·사유·후보 #id(+경고 태그)·원문 보관(보관됨 n / 미보관)·재시도 횟수·최근 관측. 필터: 동(목록 동만)·기간(`YYYYMM`)·사유 | "동 없음"만 거르는 필터는 없음(API 제약, 안내 문구). 형식 오류·From>To는 입력 단계 차단 |
| 원문 보기 | 행 "원문 보기" | `GET /apartment/transaction-sources?gapKey=…` → 모달: 원문 행(처음 관측순)마다 받은 횟수·처음/마지막 관측·runKey, 주요 필드(aptNm·도로명+본번·jibun·buildYear·umdNm·aptDong·dealAmount·계약일). 같은 키 저장 거래가 있으면 "이 키로 저장된 거래 #901(아파트 #2107)" | `sourceAvailable=false` → "보관된 원문이 없어요(원문 보관 배포 전 결손). 목록의 값은 결손 기록 값이에요." 원문처럼 보이게 하지 않음 |
| 원문 재수집 | "원문 재수집" | 확인창: 시군구(묶음 시군구, 서울 25구만)·기간(기본 계약월 최소~최대, 수정 가능)·"공공데이터를 다시 받아 적재 Job을 실행해요(구×월 수만큼 호출)" → `POST /apartment/transactions/recollect` 202 → "재수집을 시작했어요(runKey 20261023_004). 끝나면 결손 재처리까지 자동으로 해요. 몇 분 뒤 새로고침해 주세요." | 400 `field=lawdCodes`·`fromYm` → 칸 오류(`reason`). 409 실행 중 → 안내. 409 `ADMIN_TRANSACTION_RECOLLECT_REJECTED` `cause` → `RUN_KEY_EXHAUSTED` "오늘 실행 키를 다 썼어요" / `LAUNCH_REJECTED` "적재 Job 등록이 거절됐어요" / 그 밖 코드 그대로. 500 → 서버 설정 문제 안내 |
| 권한 없음 | `APARTMENT` 권한 없는 세션 | 메뉴에 "미매칭 실거래" 없음, 직접 주소 입력 시 403 화면, `/api/v1/admin/apartment/` 요청 0건 | — |
| 사용 중 권한 회수 | 화면 열린 채 권한 삭제 | 다음 조회 403 → 화면 안 권한 없음(재시도 없음). 변경 403 → 224 변경 문구, 입력 유지 | — |
| 세션 만료 | 아무 요청 401 | 로그인 이동·캐시 비움·안내 1회, 화면 추가 오류 없음 | — |
| 통신 오류 | 조회 중 백엔드 꺼짐 | 그 영역에 실패 결과 + 다시 시도(묶음·결손·규칙·제외 각각) | 변경 요청 네트워크 오류 → 224 네트워크 문구(적용은 "결과 불명" 행) |

</frozen-after-approval>

## Code Map

기존(확인함, 224 브랜치 작업 트리 기준):
- `admin/src/routes.tsx` -- `/transactions/unmatched` placeholder(`ADMIN-FE-002`, `access: 'APARTMENT'`, `menu: 'apartment'`, "매칭 검수·재매칭"보다 위) element 교체, 메뉴 없는 라우트 `/transactions/unmatched/exclusions` 추가. (224·227도 이 파일을 고치므로 둘 머지 후 작업)
- `admin/src/api/client.ts` -- `request()`(성공 `code` 버림 → 201/200 구분은 `created`로), `ApiError.data`. 변경 없음.
- `admin/src/api/apiErrors.ts` -- `INGEST_RUNNING_CODES`에 `ADMIN_TRANSACTION_INGEST_RUNNING` 있음(확인함), `describeQueryError` 있음. 변경 없음.
- `admin/src/api/apartments.ts` -- `getApartment`·`checkApartmentDuplicate`·`DuplicateCheckResult`·`apartmentKeys.detail`·`PageResponse`. 변경 없음.
- `admin/src/components/CompareCard.tsx`(`title?`), `ImpactPreviewPanel.tsx`(`warningLabels`·`emphasize`·`danger`), `ServerWarningList.tsx`, `QueryErrorResult.tsx`(`notFoundDescription`·`notFoundExtra`), `components/apartment/ApartmentSearchSelect.tsx`(`districtCode`·`excludeIds`), `ApartmentSourceTag.tsx`, `CoordinateMap.tsx`(`readOnly`·`height`) -- 재사용.
- `admin/src/hooks/useSingleFlight.ts`, `admin/src/utils/format.ts`(`formatDateTime`·`formatNumber`·`formatAdminId`·`EMPTY_LABEL`), `admin/src/constants/seoulDistricts.ts`(`SEOUL_DISTRICTS`·`isSeoulDistrictCode`·`findSeoulDistrictName`) -- 재사용.
- `admin/src/pages/apartments/registerLink.ts` -- `buildApartmentRegisterUrl`·`sanitizeReturnTo`·`parseLinkApartmentId`·`LINK_APARTMENT_ID_PARAM` 재사용. `ApartmentRegisterPage.tsx`가 `returnTo`로 복귀·취소함을 확인(취소는 `linkApartmentId` 없이).
- `admin/vite.config.ts` -- vitest `node`·`src/**/*.test.ts`. 변경 없음. `admin/package.json` -- 의존성 추가 없음.
- `admin/README.md` -- 225 절 추가.

227이 만들 파일(227 스펙 승인, 아직 미구현 — 225 착수 전에 있어야 함, Ask First 5):
- `admin/src/api/matchRules.ts` -- `getMatchRules`·`MatchRuleItem`·`matchRuleKeys`. **225가 같은 파일에 미리보기·적용·삭제 미리보기·삭제 함수와 타입을 추가**.
- `admin/src/api/transactionLinks.ts` -- `getTransactionLinks`·`transactionLinkKeys`·`SourceWarningCode`.
- `admin/src/pages/transactions/matches/relinkLink.ts` -- `buildRelinkUrl`·`relinkPrefillFromRequest`·`RelinkPrefill`.
- `admin/src/pages/transactions/matches/linkFilters.ts` -- `buildLinkListUrl`.
- `admin/src/pages/transactions/matches/linkReview.ts` -- `formatActor`.
- `admin/src/pages/transactions/matches/relinkErrors.ts` -- `isOutcomeUnknown`.
- `admin/src/pages/transactions/matches/labels.ts` -- 경고 라벨·설명(`ADDRESS_MISMATCH`·`BUILD_YEAR_GAP`·`MULTIPLE_ROAD_CANDIDATES`). 내보내는 이름은 227 구현에서 확인해 import(없으면 Ask First 5).

신규(묶음 A — API·순수 로직):
- `admin/src/api/transactionGaps.ts` (신규) -- 묶음·결손·원문·재수집 타입·함수·`transactionGapKeys`, 공용 `ReprocessSummary`·`CandidateWarning`·`GapReasonCode`
- `admin/src/api/exclusions.ts` (신규) -- 제외 생성·목록·해제 타입·함수·`exclusionKeys`
- `admin/src/pages/transactions/unmatched/labels.ts` (신규) -- 사유·판정·재처리 상태·제외 범위·`matchedBy`·재수집 거절 원인 라벨
- `admin/src/pages/transactions/unmatched/copy.ts`, `copy.test.ts` (신규) -- 판정·빈 화면·결과·확인창 문구와 금지어 검사
- `admin/src/pages/transactions/unmatched/unmatchedFilters.ts`, `unmatchedFilters.test.ts` (신규) -- 목록·작업 화면 URL ↔ 상태, 빠른 보기, 순위
- `admin/src/pages/transactions/unmatched/groupSummary.ts`, `groupSummary.test.ts` (신규) -- 묶음/결손 → 요약 뷰모델, 판정·상태 태그, 기간, 동 목록, 등록 prefill, 중복 확인 입력
- `admin/src/pages/transactions/unmatched/linkForm.ts`, `linkForm.test.ts` (신규) -- 범위 → 요청, 미리보기 키, 적용 가능 판정, 재연결 넘김 URL, 재처리 결과 판정
- `admin/src/pages/transactions/unmatched/exclusionForm.ts`, `exclusionForm.test.ts` (신규) -- 제외 요청 변환·사유 검증, aptSeq별 제외 거르기, 범위 표시
- `admin/src/pages/transactions/unmatched/recollectForm.ts`, `recollectForm.test.ts` (신규) -- 재수집 기본값·검증·요청
- `admin/src/pages/transactions/unmatched/unmatchedErrors.ts`, `unmatchedErrors.test.ts` (신규) -- 207 오류 문구·필드 매핑·409에서 227 이동 URL 만들기

신규(묶음 B — 화면):
- `admin/src/pages/transactions/unmatched/UnmatchedPage.tsx` (신규) -- 라우트 진입점: `aptSeq` 쿼리 있으면 작업 화면, 없으면 목록
- `admin/src/pages/transactions/unmatched/GroupListView.tsx`, `GroupTable.tsx`, `ReviewRequiredSection.tsx` (신규, 구역은 Ask First 2)
- `admin/src/pages/transactions/unmatched/WorkspaceView.tsx`, `WorkspaceHeader.tsx`, `GroupFindings.tsx` (신규) -- 요약 출처 결정, 머리·판정 Alert
- `admin/src/pages/transactions/unmatched/CandidateComparePanel.tsx` (신규) -- 원문 요약 ↔ 후보 카드, 검색·등록 진입
- `admin/src/pages/transactions/unmatched/LinkRulePanel.tsx`, `ScopeFields.tsx`, `ReprocessResultView.tsx`, `ActiveRulesTable.tsx` (신규)
- `admin/src/pages/transactions/unmatched/GapTable.tsx`, `SourceRecordsModal.tsx` (신규)
- `admin/src/pages/transactions/unmatched/ExclusionModal.tsx`, `ExclusionListPage.tsx` (신규)
- `admin/src/pages/transactions/unmatched/RecollectModal.tsx` (신규)

## Contracts

**REST 변경 없음.** 225는 207·224·227 API를 소비만 한다. 아래는 코드(`backend/.../apartment/admin/transaction/**`, `ErrorCode`,
`batch/exclusion/IngestExclusionTarget`) 기준으로 API.md와 대조한 정본이다. 차이·함정은 ※로 표시.

### 공통

- 응답 `{ success, code, message, data, timestamp }`, 시각 Asia/Seoul 오프셋 ISO. 페이지 `{content, totalElements, page, size, totalPages}`, `page` 기본 0,
  `size` 1~100 기본 20(400 `field=page|size`).
- 401 `AUTH_ACCESS_TOKEN_INVALID`, 403 `COMMON_FORBIDDEN`, 400 `COMMON_INVALID_REQUEST` `data={field, reason}`(필드 1개).
- 실행 중 409: 규칙 적용·삭제, 제외 생성·해제, 재수집 모두 `ADMIN_TRANSACTION_INGEST_RUNNING`(`data: null`, `tryLock` — 같은 변경의 동시 중복 요청도 뒤 요청이 409).
  조회·미리보기·삭제 미리보기는 잠그지 않는다.

### 타입 — `admin/src/api/transactionGaps.ts`

```ts
import type { SourceWarningCode } from './transactionLinks'; // 227 — 재정의하지 않음

export type GapReasonCode = 'APARTMENT_NOT_FOUND' | 'AMBIGUOUS_MATCH' | 'REVIEW_REQUIRED' | 'INVALID_FIELD' | 'PARSE_ERROR';

export interface CandidateWarning {
  apartmentId: number;
  exists: boolean;                       // false면 이름·주소·준공연월 null, warnings []
  apartmentName: string | null; address: string | null; completionYearMonth: string | null;
  warnings: string[];                    // SourceWarningCode, 모르는 값은 원래 이름으로 표시. 원문을 못 읽으면 []
}

export interface TransactionGapGroupFilter { districtCode?: string; reasonCode?: GapReasonCode; page?: number; size?: number }

export interface TransactionGapGroup {
  aptSeq: string;
  pendingGapCount: number;               // 필터에 맞는 PENDING 결손 수
  lastSeenAt: string;
  aptNames: string[];                    // 많이 나온 순, 최대 10
  sigunguCodes: string[];
  legalDongs: { code: string; name: string | null }[];
  roadAddresses: string[];               // "역삼로 314"(시군구 없음)
  jibuns: string[]; buildYears: string[]; // 207 이후 수집분만
  countsByDong: Record<string, number>;  // "" = 동 없음
  countsByMonth: Record<string, number>; // yyyyMM
  countsByReason: Record<string, number>;
  candidateApartmentIds: number[];
  candidateWarnings: CandidateWarning[]; // candidateApartmentIds 순서, 후보별 경고 합집합
  activeRules: { ruleId: number; aptDong: string; apartmentId: number; apartmentName: string | null }[];
  storedTransactionCount: number;
  linkedApartments: { apartmentId: number; name: string; transactionCount: number }[];
}
// ※ reasonCode 필터를 주면 pendingGapCount뿐 아니라 이름·동·월·사유·후보 집계도 그 사유 결손만으로 만든다(코드 findGroupGaps가 같은 필터). API.md는 건수만 명시.

export interface TransactionGapFilter {
  aptSeq?: string; aptDong?: string; fromYm?: string; toYm?: string; reasonCode?: GapReasonCode; page?: number; size?: number;
}
// ※ aptDong은 빈 값이면 null(거르지 않음) → "동 없음" 결손만 거를 방법이 없다(R6). 기간은 dealYear+dealMonth 기준, 값이 없는 결손은 기간 조건에서 빠짐.

export interface TransactionGap {
  id: number; gapKey: string; reasonCode: string; reasonDetail: string | null;
  triedKeys: string[]; candidateApartmentIds: number[]; candidateWarnings: CandidateWarning[];
  matcherVersion: string | null; retryCount: number;
  payload: Record<string, unknown>;      // API 원문 필드(문자열). 읽지 못하면 {}. 화면은 문자열 키만 읽는다
  sourceRecordIds: number[];             // 비면 원문 미보관(207 배포 전)
  createdAt: string; lastSeenAt: string; lastRetriedAt: string | null;
}

export interface TransactionSourceResponse {
  key: string; keyType: 'DEDUP_KEY' | 'GAP_KEY'; sourceAvailable: boolean;
  storedTransaction: { id: number; apartmentId: number; matchMethod: string | null; price: number; canceled: boolean } | null;
  // ※ price는 DB null이면 0으로 온다(코드 getLong). 화면은 0을 "—"로 표시
  sources: {
    id: number; contentHash: string; dedupKey: string | null; gapKey: string | null; lawdCode: string; dealYm: string;
    payload: Record<string, unknown>; firstSeenRunKey: string; lastSeenRunKey: string;
    firstSeenAt: string; lastSeenAt: string; seenCount: number;
  }[];
}

export interface ReprocessSummary {
  status: 'COMPLETED' | 'FAILED' | 'NOT_RUN';
  targeted: number; resolved: number; stillFailed: number; skipped: number; failedWithError: number; excluded: number;
}

export interface RecollectRequest { lawdCodes: string[]; fromYm: string; toYm: string }
export interface RecollectResult { runKey: string; jobExecutionId: number; lawdCodes: string[]; fromYm: string; toYm: string }
```

| 함수 | 요청 | 성공 | 화면이 처리할 오류 |
|---|---|---|---|
| `getTransactionGapGroups(filter)` | `GET /apartment/transaction-gaps/groups` | `PageResponse<TransactionGapGroup>` 건수↓·aptSeq↑ | 400 `field`(districtCode·reasonCode·page·size) |
| `getTransactionGaps(filter)` | `GET /apartment/transaction-gaps` | `PageResponse<TransactionGap>` id↓ | 400 `field`(aptSeq·aptDong·fromYm·toYm·reasonCode·page·size, From>To는 `fromYm`) |
| `getTransactionSources({gapKey} \| {dedupKey})` | `GET /apartment/transaction-sources` | `TransactionSourceResponse`(없으면 `sources=[]`) | 400(둘 다/둘 다 없음, 200자 초과) |
| `recollectTransactions(body)` | `POST /apartment/transactions/recollect` | 202 `RecollectResult` | 400 `field=lawdCodes`(형식·설정에 없는 구)·`field=fromYm`(기간 검증 전부), 409 `ADMIN_TRANSACTION_INGEST_RUNNING`·`ADMIN_TRANSACTION_RECOLLECT_REJECTED`(`data.cause`: `RUN_KEY_EXHAUSTED`·`LAUNCH_REJECTED`), 500 |

재수집 클라이언트 검증(서버와 같은 값): `lawdCodes` 1~25개 숫자 5자리(화면은 서울 25구만 고르게 함), `fromYm`·`toYm` `^[0-9]{4}(0[1-9]|1[0-2])$`,
`200601 ≤ fromYm ≤ toYm ≤ 현재 월(Asia/Seoul)`. 기간 최대 개월(`batch.ingest.transaction.max-months`, 기본 240)은 서버 400(`field=fromYm`)으로만 확인.

```ts
export const transactionGapKeys = {
  all: ['admin', 'apartment', 'transaction-gaps'] as const,
  groups: (filter: TransactionGapGroupFilter) => ['admin', 'apartment', 'transaction-gaps', 'groups', filter] as const,
  gaps: (filter: TransactionGapFilter) => ['admin', 'apartment', 'transaction-gaps', 'list', filter] as const,
  sources: (gapKey: string) => ['admin', 'apartment', 'transaction-gaps', 'sources', gapKey] as const,
  duplicateCheck: (input: { name: string; address: string; legalDongCode: string }) =>
    ['admin', 'apartment', 'transaction-gaps', 'duplicate-check', input] as const, // 224 checkApartmentDuplicate 결과(읽기 전용 POST)
};
```

### 타입 — `admin/src/api/matchRules.ts`(227 파일에 추가)

```ts
import type { ReprocessSummary } from './transactionGaps';

export interface MatchRuleRequest { aptSeq: string; aptDong: string /* '' = 단지 전체(명시) */; apartmentId: number }
export type MatchRuleBlockReason = 'EXISTING_TRANSACTIONS_AFFECTED' | 'NOTHING_TO_COVER';
export interface MatchRulePreview {
  pendingGapsCovered: number; pendingGapsNotCovered: number; existingTransactionsAffected: number;
  representable: boolean; blockReason: MatchRuleBlockReason | null; splitComplexWarning: boolean;
  candidateApartmentIds: number[];
  activeRule: { ruleId: number; apartmentId: number } | null;
  ingestRunning: boolean;
}
export interface MatchRuleApplyResult { ruleId: number; created: boolean; reprocess: ReprocessSummary }
export interface MatchRuleDeletePreview { ruleId: number; deleted: boolean; attachedTransactions: number }
export interface MatchRuleDeleteResult { ruleId: number; status: 'DELETED' | 'ALREADY_DELETED'; detachedTransactions: number }
```

| 함수 | 요청 | 성공 | 화면이 처리할 오류 |
|---|---|---|---|
| `previewMatchRule(body)` | `POST /apartment/match-rules/preview` | `MatchRulePreview` | 400 `field`(aptSeq·aptDong·apartmentId), 404 `APARTMENT_NOT_FOUND`(`{apartmentId}`) |
| `applyMatchRule(body)` | `POST /apartment/match-rules` | 201(`created:true`)/200(`created:false`, 같은 규칙 → 재처리만 다시) `MatchRuleApplyResult` | 위 + 409 `MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED`(`{blockReason, pendingGapsCovered, pendingGapsNotCovered, existingTransactionsAffected, relinkPreviewPath, relinkRequest}`)·`MATCH_RULE_NOTHING_TO_COVER`(`{blockReason, pendingGapsCovered, pendingGapsNotCovered, existingTransactionsAffected}`)·`MATCH_RULE_CONFLICT`(`{ruleId, apartmentId, relinkPreviewPath, relinkRequest}` — `relinkRequest.target={type:'RULE_UPDATE', ruleId, apartmentId:<요청 대상>}`)·`ADMIN_TRANSACTION_INGEST_RUNNING` |
| `previewMatchRuleDelete(ruleId)` | `POST /apartment/match-rules/{ruleId}/delete-preview` | `MatchRuleDeletePreview` | 400, 404 `MATCH_RULE_NOT_FOUND`(`{ruleId}`) |
| `deleteMatchRule(ruleId)` | `DELETE /apartment/match-rules/{ruleId}` | `MatchRuleDeleteResult` | 400, 404 `MATCH_RULE_NOT_FOUND`, 409 `ADMIN_TRANSACTION_INGEST_RUNNING` |

※ 미리보기는 같은 키 규칙이 다른 아파트여도 `representable=true`일 수 있다(`blockReason`은 저장 거래·덮을 결손만 본다). 적용은 기존 규칙 확인이 먼저라
409 `MATCH_RULE_CONFLICT`가 난다(코드 `AdminMatchRuleService.applyInTransaction` → `existingOrConflict`). 화면은 `activeRule.apartmentId !== apartmentId`를
적용 불가로 판정한다.
※ 같은 키·같은 아파트 규칙이 있으면 적용은 미리보기 차단 검사 없이 그 규칙을 돌려주고 재처리만 한다(`created=false`). 이것이 "다시 처리" 경로다.
※ 규칙 적용 재처리(`ReprocessSummary.of`)의 `status`는 `COMPLETED` 또는 `FAILED`뿐이다(`NOT_RUN`은 제외 해제에서만).

### 타입 — `admin/src/api/exclusions.ts`

```ts
import type { ReprocessSummary } from './transactionGaps';

export type ExclusionScope = 'TRANSACTION' | 'COMPLEX';
export type ExclusionCreateRequest =
  | { scope: 'TRANSACTION'; gapId: number; reason: string }                // aptSeq·aptDong 키를 넣지 않음(넣으면 400)
  | { scope: 'COMPLEX'; aptSeq: string; aptDong: string; reason: string }; // gapId 키를 넣지 않음. aptDong '' = 단지 전체(명시)
export interface ExclusionCreateResult { exclusionId: number; created: boolean; ignoredGaps: number }
export interface ExclusionItem {
  id: number; scope: ExclusionScope;
  gapKey: string | null;                  // TRANSACTION만
  aptSeq: string | null; aptDong: string | null; // COMPLEX만, aptDong '' = 단지 전체
  reason: string; createdBy: string /* "ADMIN:9" */; createdAt: string;
  deletedAt: string | null; deletedBy: string | null; ignoredGaps: number;
}
export interface ExclusionDeleteResult {
  exclusionId: number; status: 'DELETED' | 'ALREADY_DELETED'; reopenedGaps: number; recreatedFromSource: number; reprocess: ReprocessSummary;
}
export const exclusionKeys = {
  all: ['admin', 'apartment', 'exclusions'] as const,
  list: (includeDeleted: boolean) => ['admin', 'apartment', 'exclusions', 'list', { includeDeleted }] as const,
};
```

| 함수 | 요청 | 성공 | 화면이 처리할 오류 |
|---|---|---|---|
| `createExclusion(body)` | `POST /apartment/exclusions` | 201/200 `ExclusionCreateResult`(이미 있으면 `created:false`, `ignoredGaps:0`, 사유는 처음 값) | 400 `field`(scope·gapId·aptSeq·aptDong·reason), 404 `INGEST_GAP_NOT_FOUND`(`{gapId}`), 409 `EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED`(`{existingTransactions}`, `relinkRequest` 없음 — 226 결정 16)·`ADMIN_TRANSACTION_INGEST_RUNNING` |
| `getExclusions({includeDeleted})` | `GET /apartment/exclusions` | `ExclusionItem[]` 최근 생성순, 페이지 없음 | — |
| `deleteExclusion(id)` | `DELETE /apartment/exclusions/{id}`(본문 없음 — 사유 저장 불가, R3) | `ExclusionDeleteResult`(`ALREADY_DELETED`면 0·`NOT_RUN`) | 400, 404 `EXCLUSION_NOT_FOUND`(`{exclusionId}`), 409 `ADMIN_TRANSACTION_INGEST_RUNNING` |

aptSeq별 제외 거르기(`exclusionsForAptSeq`): `COMPLEX`는 `aptSeq.trim() === aptSeq`, `TRANSACTION`은 `gapKey.startsWith(aptSeq + '|')`(dedup_key 형식
`aptSeq|계약일|면적|층|동`). `RAW:` 키 거래 제외는 aptSeq를 알 수 없어 작업 화면에 나오지 않고 제외 목록 화면에서만 보인다(R7).

### 오류 문구·필드 매핑(`unmatchedErrors.ts`)

- `UNMATCHED_ERROR_OVERRIDES`를 `describeApiError(error, overrides)`에 넘긴다: `MATCH_RULE_NOTHING_TO_COVER`, `MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED`,
  `MATCH_RULE_CONFLICT`, `MATCH_RULE_NOT_FOUND`, `EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED`, `EXCLUSION_NOT_FOUND`, `INGEST_GAP_NOT_FOUND`,
  `APARTMENT_NOT_FOUND`(대상 아파트), `ADMIN_TRANSACTION_RECOLLECT_REJECTED`(cause 라벨은 `recollectRejectedMessage(error)`). 실행 중 409는 224 기본 문구.
- 필드 매핑: 규칙 폼 `aptDong` → 동 칸, `apartmentId` → 대상 칸, `aptSeq`·그 밖 → 상단. 제외 폼 `reason`·`aptDong` → 칸, `scope`·`gapId`·`aptSeq` → 상단.
  재수집 `lawdCodes`·`fromYm` → 칸(`toYm` 오류도 서버는 `fromYm`으로 줌).
- `relinkUrlFromError(error, scope, returnTo)`: `MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED`·`MATCH_RULE_CONFLICT`면 `relinkPrefillFromRequest(data.relinkRequest)`
  → `buildRelinkUrl(prefill, {from:'unmatched', returnTo})`, prefill이 `null`이거나 `EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED`면 `buildRelinkUrl({aptSeq, scope}, …)`. 그 밖 `null`.
- 적용 결과 불명은 227 `isOutcomeUnknown(error)`(네트워크 `TypeError`·5xx)로 판정.

### 화면 주소

| 화면 | 경로 | 메뉴 |
|---|---|---|
| 묶음 목록 | `/transactions/unmatched?districtCode=&reasonCode=&page=` | 기존 "미매칭 실거래" |
| aptSeq 작업 화면 | `/transactions/unmatched?aptSeq=11680-9999`(+ 목록 조건 `districtCode`·`reasonCode`·`page`, 범위 복원 `scope=COMPLEX\|DONG`·`aptDong`) | 없음 |
| 제외 목록 | `/transactions/unmatched/exclusions?aptSeq=&includeDeleted=` | 없음(목록·작업 화면 헤더 버튼) |

URL 규칙(`unmatchedFilters.ts`): `districtCode`는 `isSeoulDistrictCode`일 때만, `reasonCode`는 5개 값만, `page`는 UI 1부터(API 0부터), `aptSeq` 1~20자(trim),
`scope`는 `COMPLEX`/`DONG`(`DONG`인데 `aptDong`이 비거나 30자 초과면 둘 다 무시), 그 밖은 무시. 224·227로 넘길 `returnTo`는 현재 작업 화면 URL에서
`linkApartmentId`를 뺀 값이며 `sanitizeReturnTo`를 통과한다(`/transactions/unmatched?…`). 227이 이미 쓰는 `/transactions/unmatched?aptSeq=…` 링크와 맞는다.

### 순수 함수(테스트 대상, 이름 고정)

- `groupSummary.ts`: `summaryFromGroup(group)`, `summaryFromGaps(gaps, totalElements)`(도로명 = `roadNm` + 본번[-부번] 선행 0 제거·부번 0 생략, 법정동코드 =
  `sggCd+umdCd`, 계약월 = `dealYear` + 두 자리 `dealMonth` — 서버 `TransactionGapPayloads`와 같은 규칙), `groupStateTags(summary)`, `groupFindings(summary,
  duplicateCheck?)`, `monthRange(countsByMonth)` → `{from, to} | null`, `dongOptions(countsByDong)`(빈 키 제외, 건수↓), `registerPrefill(summary)`,
  `duplicateCheckInput(summary)` → 입력 또는 `null`, `sourceMissingCount(gaps)`.
- `linkForm.ts`: `type LinkScope = { kind: 'COMPLEX' } | { kind: 'DONG'; aptDong: string }`, `toMatchRuleRequest(aptSeq, scope | null, apartmentId | null)` →
  `{ ok: true, request } | { ok: false, field: 'scope' | 'aptDong' | 'apartmentId' }`, `matchRulePreviewKey(request)`, `findScopeRule(rules, aptSeq, aptDong)`(227
  규칙과 같은 trim 비교, `deletedAt === null`), `applyBlock(preview, request)` → `null | { kind: 'INGEST_RUNNING' | 'NOTHING_TO_COVER' } | { kind: 'RELINK', prefill: RelinkPrefill }`,
  `canApply({ preview, previewKey, currentKey, acknowledged })`, `reprocessOutcome(result)` → `'success' | 'partial' | 'failed' | 'skipped'`, `untouchedStoredLinks(linkedApartments, apartmentId)`.
- `exclusionForm.ts`: `toExclusionRequest(input)`(reason trim 1~500, 범위 미선택·동 비움이면 `ok:false`), `exclusionsForAptSeq(items, aptSeq)`, `exclusionScopeLabel(item)`.
- `recollectForm.ts`: `defaultRecollect(summary, now)`, `validateRecollect(input, now)`, `toRecollectRequest(input)`.
- `unmatchedFilters.ts`: `parseUnmatchedParams(search)`, `toUnmatchedSearch(state)`, `UNMATCHED_QUICK_VIEWS`, `groupRank(page, size, index)`, `workspaceUrl(state, aptSeq)`, `returnToFromLocation(pathname, search)`.

### 다른 레이어 요청(이번 Tasks 아님, backend-dev 후보)

- R1: 묶음 조회에 `aptSeq` 필터(정확 일치) — 작업 화면이 어떤 진입이든 서버 집계를 쓰게(Ask First 1).
- R2: 묶음 조회 정렬 선택(`sort=gapCount|lastSeenAt`), 계약월 기간·단지명 검색·사유 다중 값·"후보 있음" 필터 — 우선순위 다양화(Ask First 2).
- R3: 제외 해제 사유(본문 또는 쿼리 `reason`) 저장(Ask First 3a).
- R4: 결손 id 목록 재처리 API(선택 결손 재처리, Ask First 3b).
- R5: 처리된(RESOLVED·IGNORED) 결손·묶음 이력 조회(처리 상태 목록, Ask First 3c).
- R6: 결손 목록 `aptDong` 정확 일치(빈 값 = 동 없음만), aptSeq 없는 결손만 보기 필터.
- R7: 제외 목록 `aptSeq` 필터·페이지, `TRANSACTION` 제외 항목에 aptSeq 표기.
- R8: 재수집 진행 상황 조회(`runKey`) — 지금은 202 뒤 새로고침 안내뿐.
- R9(문서): API.md에 ① 묶음 사유 필터 시 집계도 그 사유만, ② 미리보기 `representable=true`여도 `activeRule`이 다른 아파트면 적용 409, ③ 원문 조회
  `storedTransaction.price` null → 0, ④ 제외 목록 `createdBy`는 `ADMIN:{id}` 문자열(규칙 목록은 숫자 id)을 명시. 원문 조회 `price`를 nullable로 바꾸는 것은 BE 판단.

레이어별 맞출 곳: frontend-dev(admin 범위)만. backend-dev·ai-dev 없음. DB 마이그레이션 없음.

## Tasks & Acceptance

**Execution:** (224·227이 develop에 머지된 뒤 시작. 묶음 A → B → C, A 안은 서로 독립. Ask First 1~3 결정 반영)

묶음 A — API·순수 로직
- [ ] [frontend] `admin/src/api/transactionGaps.ts` (신규) -- Contracts 타입·함수 4개·`transactionGapKeys`. `SourceWarningCode`는 227 `transactionLinks.ts`에서 type import
- [ ] [frontend] `admin/src/api/matchRules.ts` -- 227 파일에 `MatchRuleRequest`·`MatchRulePreview`·`MatchRuleApplyResult`·`MatchRuleDeletePreview`·`MatchRuleDeleteResult` 타입과 `previewMatchRule`·`applyMatchRule`·`previewMatchRuleDelete`·`deleteMatchRule` **추가만**(기존 `getMatchRules`·`matchRuleKeys` 불변)
- [ ] [frontend] `admin/src/api/exclusions.ts` (신규) -- 타입·함수 3개·`exclusionKeys`. 요청 본문은 범위별로 필요한 키만(불필요 키 미포함)
- [ ] [frontend] `admin/src/pages/transactions/unmatched/labels.ts`, `copy.ts`, `copy.test.ts` (신규) -- 사유·판정·재처리 상태·제외 범위·`matchedBy`·재수집 거절 원인 라벨(모르는 코드는 원래 값), I/O 매트릭스 문구. 테스트: 모든 문구·라벨에 `/미등재(?! 의심)/`, `/K-apt에 없/`, `/등재되지 않/`, `/오매칭/`, `/전수/`, `/잘못 (연결|붙)/`이 없고, "미등재 의심" 문구에는 "확정할 수 없"이 함께 있음
- [ ] [frontend] `admin/src/pages/transactions/unmatched/unmatchedFilters.ts`, `unmatchedFilters.test.ts` (신규) -- Contracts "화면 주소"·URL 규칙 함수
- [ ] [frontend] `admin/src/pages/transactions/unmatched/groupSummary.ts`, `groupSummary.test.ts` (신규) -- Contracts "순수 함수" groupSummary 항목
- [ ] [frontend] `admin/src/pages/transactions/unmatched/linkForm.ts`, `linkForm.test.ts` (신규) -- Contracts "순수 함수" linkForm 항목. 재연결 넘김은 227 `buildRelinkUrl`·`relinkPrefillFromRequest`로만 만든다
- [ ] [frontend] `admin/src/pages/transactions/unmatched/exclusionForm.ts`, `exclusionForm.test.ts`, `recollectForm.ts`, `recollectForm.test.ts` (신규)
- [ ] [frontend] `admin/src/pages/transactions/unmatched/unmatchedErrors.ts`, `unmatchedErrors.test.ts` (신규) -- `UNMATCHED_ERROR_OVERRIDES`, `toLinkFieldErrors`·`toExclusionFieldErrors`·`toRecollectFieldErrors`, `relinkUrlFromError`, `recollectRejectedMessage`

묶음 B — 화면(A 이후)
- [ ] [frontend] `admin/src/pages/transactions/unmatched/UnmatchedPage.tsx`, `GroupListView.tsx`, `GroupTable.tsx`, `ReviewRequiredSection.tsx` (신규) -- 필터(시군구 `SEOUL_DISTRICTS`, 사유)·빠른 보기·URL 동기화, 표(I/O 매트릭스 열·순위·상태 태그), 사유 필터 안내, 빈·실패·403, 헤더 버튼 "제외 목록"·"매칭 검수"(227). 구역은 Ask First 2 결정대로
- [ ] [frontend] `admin/src/pages/transactions/unmatched/WorkspaceView.tsx`, `WorkspaceHeader.tsx`, `GroupFindings.tsx` (신규) -- aptSeq 파싱(1~20자 아니면 `NotFoundPage`), 요약 출처(같은 목록 페이지 행 → 없으면 결손 100건, Ask First 1), 규칙·제외·저장 거래 현황, 판정 Alert(224 중복 확인은 후보 없는 묶음에만 1회 `useQuery`), "목록으로"(목록 조건 유지)·"제외 목록"·"검수 화면에서 저장 거래 보기"(`buildLinkListUrl`)·"원문 재수집"
- [ ] [frontend] `admin/src/pages/transactions/unmatched/CandidateComparePanel.tsx` (신규) -- 원문 요약 ↔ 후보 `CompareCard`(출처 태그 합치기, 매처 후보만 경고 강조, 상세 최대 5개 `useQueries(apartmentKeys.detail)`), `ApartmentSearchSelect`, "새 단지 등록"(224), `linkApartmentId` 복귀 처리(`replace`), 고른 대상 `CoordinateMap readOnly height=200`
- [ ] [frontend] `admin/src/pages/transactions/unmatched/LinkRulePanel.tsx`, `ScopeFields.tsx`, `ReprocessResultView.tsx`, `ActiveRulesTable.tsx` (신규) -- 범위(미선택 시작)·대상·같은 범위 규칙 안내 → 미리보기 → `ImpactPreviewPanel`(확인 체크, `applyBlock`·키 불일치면 비활성+이유, 재연결 이동 버튼) → 적용(`useSingleFlight`) → 결과(`reprocessOutcome`, 다시 처리, 바뀌지 않은 저장 거래 안내) → `['admin','apartment']` 무효화. 규칙 표 삭제(삭제 미리보기 → 0이면 확인·DELETE, >0이면 `RULE_RELEASE` 이동)
- [ ] [frontend] `admin/src/pages/transactions/unmatched/GapTable.tsx`, `SourceRecordsModal.tsx` (신규) -- 결손 표(필터·페이지·"동 없음" 태그·원문 보관 표시), 행 "원문 보기"(`sourceAvailable=false` 안내)·"이 거래 제외"
- [ ] [frontend] `admin/src/pages/transactions/unmatched/ExclusionModal.tsx`, `ExclusionListPage.tsx` (신규) -- 개별·단지/동 제외 확인창(범위 미선택 시작, 사유 필수), 409 처리, 제외 목록(`includeDeleted` 토글·aptSeq 거르기 URL 동기화)·해제 확인창·결과
- [ ] [frontend] `admin/src/pages/transactions/unmatched/RecollectModal.tsx` (신규) -- 기본값(묶음 시군구·계약월 범위)·검증·확인·202 결과(runKey)·오류
- [ ] [frontend] `admin/src/routes.tsx` -- `/transactions/unmatched` element를 `UnmatchedPage`로, 메뉴 없는 `/transactions/unmatched/exclusions`(`access: 'APARTMENT'`) 추가

묶음 C — 문서
- [ ] [docs] `admin/README.md` -- "미매칭 실거래(ADMIN-FE-002)" 절: 화면 주소 표, 판정 구분, 범위 명시 선택 규칙, 224 등록 진입·복귀와 227 재연결 넘김 요약, API 모듈(`transactionGaps.ts`·`exclusions.ts`·`matchRules.ts` 추가분), 로컬 확인(결손 사례 찾는 SQL)

**Acceptance Criteria:**
- Given `APARTMENT` 권한 없는 세션, when `/admin/transactions/unmatched`·`/admin/transactions/unmatched/exclusions`로 이동하면, then 메뉴 묶음이 없고 403 화면이며 `/api/v1/admin/apartment/` 요청이 0건이다.
- Given 목록 URL `?districtCode=11680&reasonCode=AMBIGUOUS_MATCH&page=2`, when 새로고침하면, then `GET /apartment/transaction-gaps/groups?districtCode=11680&reasonCode=AMBIGUOUS_MATCH&page=1&size=20`을 보내고 표 위에 사유 필터 안내가 보인다. `?reasonCode=FOO&districtCode=abc`면 두 값 없이 요청한다(`unmatchedFilters.test.ts`).
- Given 서버가 `[11680-9999(12건), 11680-1111(9건), 11500-2222(9건)]` 순으로 주고 2페이지(size 20)면, then 표도 그 순서이고 순위가 21·22·23이다(`groupRank`).
- Given 묶음 `countsByDong={"":4,"101":7,"102":5}`, `countsByMonth={"202608":6,"202609":6}`, then 동 칸은 `101 7 · 102 5 · 동 없음 4`, 기간은 `2026-08 ~ 2026-09`, `dongOptions`는 `['101','102']`이고 "동 정보 없는 결손 4건" 판정이 보인다(`groupSummary.test.ts`).
- Given 묶음 `activeRules=[{ruleId:17, aptDong:'103', apartmentId:3382}]`, `storedTransactionCount=2`, `linkedApartments=[{3382,'역삼미등록빌',2}]`, 후보 [3382, 3383], then 상태 태그가 "규칙 있음 · 남은 결손 12"·"저장 거래 2건"·"분할 의심"이고, 셋 다 없으면 "미처리"다.
- Given 결손 표본에 payload `{roadNm:'역삼로', roadNmBonbun:'00314', roadNmBubun:'00000', sggCd:'11680', umdCd:'10100', dealYear:'2026', dealMonth:'8'}`, then `summaryFromGaps`의 도로명이 `역삼로 314`, 법정동코드 `1168010100`, 계약월 `202608`이다. `totalElements=340`·결손 100건이면 요약 출처 문구가 "최근 100건 기준(전체 340건)"이다.
- Given 후보 없는 `APARTMENT_NOT_FOUND` 묶음(aptNames ['역삼미등록빌'], roadAddresses ['역삼로 314'], legalDongs [{1168010100,'역삼동'}], sigunguCodes ['11680']), then `duplicateCheckInput`이 `{name:'역삼미등록빌', address:'강남구 역삼로 314', legalDongCode:'1168010100'}`이고, 결과 `NO_CANDIDATE`면 "미등재 의심"과 "확정할 수 없어요"가 함께 보이며, `KAPT_LOAD_FAILED`면 "K-apt 수집 실패" 판정과 kaptCode가 보인다. 법정동이 없으면 중복 확인을 부르지 않는다. 목록 화면에서는 중복 확인 요청이 0건이다.
- Given 매처 후보 #3383 경고 `["BUILD_YEAR_GAP","MULTIPLE_ROAD_CANDIDATES"]`, then 비교 카드에서 건축연도 행만 강조되고 경고 라벨이 보이며, 검색으로 고른 #4100 카드에는 강조가 없다. `exists=false`인 후보는 연결 버튼이 없다.
- Given "새 단지 등록", then 이동 주소를 `parseApartmentRegisterParams`로 풀면 `prefill={name:'역삼미등록빌', address:'강남구 역삼로 314', legalDongCode:'1168010100', dongName:'역삼동', aptSeq:'11680-9999'}`, `returnTo`가 `/transactions/unmatched?`로 시작하고 `aptSeq=11680-9999`를 포함하며(`registerPrefill` 단위 테스트), 224에서 #4001 등록 후 `/admin/transactions/unmatched?…&aptSeq=11680-9999&linkApartmentId=4001`로 돌아오면 대상이 #4001로 선택되고 주소창에서 `linkApartmentId`가 사라진다.
- Given 작업 화면 첫 진입, then 범위 라디오가 둘 다 선택되지 않았고 미리보기 버튼이 비활성이다. "특정 동"을 고르고 동을 비우면 `toMatchRuleRequest`가 `{ok:false, field:'aptDong'}`이고 요청이 없다. "단지 전체"면 본문이 `{aptSeq:'11680-9999', aptDong:'', apartmentId:3382}`, 101동이면 `aptDong:'101'`이다(`linkForm.test.ts`).
- Given 미리보기 `{pendingGapsCovered:7, pendingGapsNotCovered:5, existingTransactionsAffected:0, representable:true, activeRule:null, ingestRunning:false}`, then 영향 건수 7·5·0이 보이고 확인 체크 후 적용이 켜진다. 미리보기 뒤 범위나 대상을 바꾸면 적용이 비활성이고 "다시 미리보기"가 보인다. 적용 본문은 미리보기 본문과 같다.
- Given 미리보기 `blockReason='EXISTING_TRANSACTIONS_AFFECTED'`(단지 전체, 대상 3382), then 적용이 비활성이고 "재연결 화면으로"가 `/transactions/matches/relink?aptSeq=11680-9999&scope=COMPLEX&type=RULE_APPLY&apartmentId=3382&from=unmatched&returnTo=…`를 가리킨다. `activeRule={ruleId:17, apartmentId:3382}`·대상 3383·101동이면 `scope=DONG&aptDong=101&type=RULE_UPDATE&ruleId=17&apartmentId=3383`이다(`applyBlock`). `ingestRunning=true`면 적용 비활성·실행 중 안내, `NOTHING_TO_COVER`면 비활성·동 확인 안내다.
- Given 적용 409 `MATCH_RULE_CONFLICT {ruleId:17, apartmentId:3382, relinkRequest:{aptSeq:'11680-9999', aptDong:'101', target:{type:'RULE_UPDATE', ruleId:17, apartmentId:3383}}}`, then `relinkUrlFromError`가 위 `RULE_UPDATE` URL을 만들고 화면에 "재연결 화면으로"가 보인다. `relinkRequest`가 없거나 모양이 다르면 `aptSeq`·범위만 담은 URL이다.
- Given 적용 응답 `reprocess` `{COMPLETED,7,7,0,0,0,0}`/`{COMPLETED,7,5,2,0,0,0}`/`{FAILED,0,0,0,0,3,0}`/`created:false`·`{COMPLETED,0,0,0,0,0,0}`, then `reprocessOutcome`이 각각 `success`/`partial`/`failed`/`skipped`이고 `success`가 아니면 성공 문구가 없고 "다시 처리"가 보인다. "다시 처리"는 같은 본문으로 `POST /apartment/match-rules`를 1번 보낸다.
- Given 적용 버튼을 빠르게 두 번 누르면, then `POST /apartment/match-rules`는 1번이다(미리보기·제외·해제·삭제·재수집도 같다).
- Given 적용이 409 `ADMIN_TRANSACTION_INGEST_RUNNING`, then "아무것도 바뀌지 않았어요" 안내가 보이고 범위·대상·미리보기가 유지되며 다시 누르면 재요청된다.
- Given 적용 요청이 네트워크 오류(`TypeError`)로 끝나면, then 자동 재요청 없이 "결과를 확인하지 못했어요"가 보이고 규칙·결손 조회가 다시 나간다.
- Given 적용 성공 후 `linkedApartments=[{2107,'…',3}]`이고 대상이 3382면, then "이 aptSeq로 #2107에 저장된 거래 3건은 바뀌지 않았어요"와 재연결 링크가 보인다(`untouchedStoredLinks`).
- Given 결손 5012 "이 거래 제외" + 사유 "계약일 오기 신고", then 본문이 정확히 `{scope:'TRANSACTION', gapId:5012, reason:'계약일 오기 신고'}`다. 단지 제외 단지 전체면 `{scope:'COMPLEX', aptSeq:'11680-9999', aptDong:'', reason}`, 범위 미선택·사유 공백이면 전송하지 않는다(`exclusionForm.test.ts`).
- Given 단지 제외 409 `EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED {existingTransactions:2}`, then "이미 저장된 거래 2건" 안내와 `/transactions/matches/relink?aptSeq=11680-9999&scope=COMPLEX&from=unmatched&returnTo=…`(type 없음) 링크가 보인다.
- Given 제외 목록 `[{COMPLEX,aptSeq:'11680-9999',aptDong:''}, {TRANSACTION,gapKey:'11680-9999|2026-08-15|84.96|1|101'}, {TRANSACTION,gapKey:'11680-99990|…'}, {TRANSACTION,gapKey:'RAW:…'}]`, then `exclusionsForAptSeq(…,'11680-9999')`는 앞의 두 개만이다.
- Given 제외 #3 해제 응답 `{status:'DELETED', reopenedGaps:12, recreatedFromSource:3, reprocess:{COMPLETED,15,0,15,0,0,0}}`, then 결과에 12·3·대상 15·여전히 실패 15가 보이고, 새로고침 뒤 `includeDeleted=true` 목록에서 해제 시각과 "관리자 #9"가 보인다. 해제 확인창에 사유 칸이 없다(Ask First 3a 권장안).
- Given 규칙 #17 삭제 미리보기 `attachedTransactions=12`, then `DELETE` 요청이 없고 `…relink?aptSeq=11680-9999&scope=DONG&aptDong=103&type=RULE_RELEASE&ruleId=17&from=unmatched…` 링크가 보인다. `attachedTransactions=0`이면 확인 후 `DELETE /apartment/match-rules/17`이 1번 나간다.
- Given 원문 보기 응답 `sourceAvailable=false`, then "보관된 원문이 없어요" 안내만 보이고 원문 필드 표가 없다. `storedTransaction.price=0`이면 가격이 "—"다.
- Given 재수집 기본값(묶음 시군구 11680, 계약월 202608~202609), then 본문 `{lawdCodes:['11680'], fromYm:'202608', toYm:'202609'}`이다. `fromYm=200512`·From>To·미래 월은 입력 단계에서 막힌다. 202 응답 runKey가 보이고, 409 `ADMIN_TRANSACTION_RECOLLECT_REJECTED {cause:'RUN_KEY_EXHAUSTED'}`면 "오늘 실행 키를 다 썼어요"다(`recollectForm.test.ts`, `unmatchedErrors.test.ts`).
- Given `/transactions/unmatched?aptSeq=` 값이 21자 이상, then API 요청 없이 404 화면이다. 결손 0건 aptSeq면 "남은 미매칭 거래가 없어요"와 검수·제외 목록 링크가 보인다.
- `cd admin && npm run typecheck`, `npm test`, `npm run build`가 모두 성공한다.

## Spec Change Log

- 2026-10-27 미매칭 목록의 건수 막대 제거(사용자 결정): 페이지 첫 행 대비 비율이라 적은 건수(3건 vs 2건)에서 차이를 과장하고 페이지마다 기준이 바뀜. 건수 숫자만 표시.

- 2026-10-27 구현 완료(출처 `_workspace/2026-10-27-225/03·05`). BE 선행: 묶음 조회 `aptSeq` 필터(브랜치 feature/S15P31F104-225-gap-group-aptseq-filter) — 225는 이 MR 머지 후 머지. 편차: 원문 미보관 판정은 최근 결손 100건 표본(표본임을 문구로 밝힘), 같은 범위·같은 대상 규칙이면 미리보기 blockReason이 있어도 적용 허용(BE가 재처리만 함), 재처리 COMPLETED+failedWithError>0은 partial, `applyGate` 추가. round1(검토 B1·m1~m3): 응답 묶음 aptSeq ≠ URL aptSeq면 요약 미사용·오류 안내, 서버로 보내는 aptSeq는 모두 URL 값, 제외 해제 재처리 실패는 경고, 규칙 삭제 detachedTransactions>0 경고·검수 링크, 적용 시 linkedApartments 보관.

- 2026-10-27 승인. Ask First 1은 BE aptSeq 묶음 조회 추가로 결정(R1 승격, 별도 BE MR 선행), 2·3-1·3-3 권장안, 3-2 선택 재처리 기능 없음(규칙 적용 = 재처리). 구현 순서 224 → 227 → 225.

## Design Notes

- **작업 화면을 목록 URL의 `aptSeq` 쿼리로 둔 이유:** 224 등록 복귀(`returnTo`)와 227 해제 결과 링크가 이미 `/transactions/unmatched?aptSeq=…`를 쓴다. 같은 주소로
  작업 화면을 열면 새 계약 없이 맞는다. 목록 조건(`districtCode`·`reasonCode`·`page`)을 함께 두면 새로고침·복귀 때 같은 목록 페이지를 다시 불러 그 행(서버
  집계)을 찾을 확률이 높고, 못 찾으면 결손 100건 요약으로 내려간다(Ask First 1). 영향 판단은 어느 쪽이든 서버 미리보기만 믿으므로 요약이 근사여도 잘못 적용되지 않는다.
- **"미등재 의심"을 중복 확인 뒤에만 쓰는 이유:** 매처는 도로명 키·같은 법정동 이름으로만 찾는다. 후보가 없다는 것만으로는 표기 차이와 구별할 수 없어서,
  224와 같은 기준(도로명·이름·부분일치 + K-apt 적재 실패 결손)으로 한 번 더 확인한 뒤에도 없을 때만 "의심"으로 표시하고 확정 표현은 쓰지 않는다. 같은 확인이
  `KAPT_LOAD_FAILED`를 찾아 주므로 Jira "수집 실패"(K-apt 기본정보·좌표 수집 실패)를 원문 값 오류(`INVALID_FIELD`·`PARSE_ERROR`)와 따로 보여 줄 수 있다.
- **범위를 명시적으로 고르게 한 이유:** 207은 `aptDong` 생략·빈 문자열을 단지 전체로 해석한다. 화면이 동 칸 비움을 그대로 보내면 관리자가 "특정 동"을 의도했어도
  단지 전체 규칙이 생긴다. 라디오를 미선택으로 시작하고 "특정 동 + 빈 동"은 요청을 만들지 않는다(227 재연결 범위와 같은 원칙).
- **저장 거래 변경을 227로 넘기는 경계:** 207 적용은 저장 거래 영향이 있으면 거절하고, 규칙 삭제(D2)는 붙어 있던 저장 거래를 결손으로 떼어낸다. 둘 다
  "기존 저장 거래 변경"이라 225는 직접 하지 않고 227(재연결 엔진: 과거 거래 이동·복구·이력·재시도)로 넘긴다. 그래서 규칙 삭제는 붙은 저장 거래가 0건일 때만 이 화면에서 한다.
- **미리보기 `activeRule` 검사:** 서버 미리보기의 `representable`은 저장 거래·덮을 결손만 본다. 같은 키에 다른 아파트 규칙이 있으면 적용이 409로 끝나므로
  화면이 `activeRule`로 먼저 막고 `RULE_UPDATE`로 안내한다. 같은 아파트 규칙이면 적용이 재처리만 다시 하므로 이를 "다시 처리"로 쓴다.
- **재처리 결과 판정:** 규칙은 커밋된 뒤 재처리가 따로 돈다. `FAILED`여도 규칙은 남고, `stillFailed`는 같은 범위인데도 매처가 다시 실패한 것이다. 둘 다 성공처럼
  보이면 관리자가 남은 결손을 놓치므로 성공/일부/실패/건너뜀을 나누고 "다시 처리"는 같은 본문 재적용(서버 멱등)으로만 한다.
- **우선순위(Ask First 2):** 서버가 페이지를 자르므로 화면 재정렬은 페이지 사이 순서를 깨뜨린다. 227과 같이 서버 순서 + 별도 조회 구역 + 빠른 보기로 근사한다.
  `REVIEW_REQUIRED`는 match-v2 이전에는 자동 저장되던 부분일치라 후보가 이미 있어 확인만 하면 처리되는 묶음이므로 맨 위에 둔다.
- **중복 확인을 `useQuery`(POST)로 부르는 이유:** 224 `duplicate-check`는 데이터를 바꾸지 않는 읽기다. 작업 화면에서 후보 없는 묶음에 한 번만 부르고
  입력값을 키로 캐시한다. 목록 행마다 부르면 시군구 전체 비교가 행 수만큼 돈다(Never).
- **테스트 범위:** 224·227과 같이 판단 로직(URL, 요약, 판정, 범위 → 요청, 적용 차단, 재처리 판정, 제외 요청·거르기, 재수집 검증, 오류 → 227 URL)을 순수 `.ts`로
  빼서 vitest(node)로 검증하고, 화면 동작은 실제 백엔드 수동 시나리오로 확인한다.

## Verification

**Commands:**
- `cd admin && npm run typecheck` -- 오류 0
- `cd admin && npm test` -- 224·227 테스트 + 신규 `copy`·`unmatchedFilters`·`groupSummary`·`linkForm`·`exclusionForm`·`recollectForm`·`unmatchedErrors` 전부 통과
- `cd admin && npm run build` -- 성공, `dist/` 생성

**Manual checks (로컬 실제 백엔드, 로컬 복제 DB에서만 — 규칙 적용·제외는 되돌리기 어려움):**

준비: 224 Verification 준비 1~3과 같다(백엔드 local + `VITE_ADMIN_AUTH_MODE=server`, DevTools Network). 결손이 있는 로컬 DB가 필요하다. 사례 찾기:
`SELECT payload->>'aptSeq' AS apt_seq, reason_code, count(*) FROM ingest_gap WHERE data_type='TRANSACTION' AND status='PENDING' GROUP BY 1,2 ORDER BY 3 DESC LIMIT 30;`

- U1 목록: 시군구·사유·빠른 보기·페이지 → URL 반영 → 새로고침 유지, 서버 순서·순위가 Network 응답과 같은지, (Ask First 2) 확인 필요 구역 별도 요청 확인. 결손 없는 시군구로 빈 화면 확인.
- U2 판정: `REVIEW_REQUIRED`·`AMBIGUOUS_MATCH`·후보 없는 `APARTMENT_NOT_FOUND`·`INVALID_FIELD` 묶음을 각각 열어 판정 문구, 후보 없는 묶음의 중복 확인 요청 1건과 결과별 문구 확인. 사례가 없는 판정은 "사례 없음" 기록.
- U3 비교: 경고 있는 후보 카드 강조 행, `exists=false` 후보(있으면), 검색 선택 후보 비교.
- U4 등록 경유: "새 단지 등록" → 224 미리 채움 → 등록 → 복귀 `linkApartmentId` 처리·범위 복원.
- U5 규칙 적용: 후보 하나로 단지 전체 미리보기 → 적용 → 결과(성공 또는 일부) → 묶음 건수 감소·규칙 표 갱신 → 새로고침 후 같음. 같은 요청 "다시 처리" → `created=false`.
- U6 범위: 특정 동 + 빈 동 → 요청 없음, 동 규칙 `NOTHING_TO_COVER` 사례(결손 없는 동 입력).
- U7 227 넘김: 저장 거래가 다른 아파트에 있는 aptSeq로 미리보기 → 재연결 이동 URL·227 화면 채움 확인(227 화면이 열리는지까지).
- U8 제외·해제: 결손 1건 개별 제외 → 결손 목록에서 사라짐 → 제외 목록 → 해제 → 결과(되돌림·재생성·재처리) → 새로고침 후 서버 상태 일치. 단지 제외 409(저장 거래 있는 aptSeq) 안내.
- U9 규칙 삭제: 붙은 저장 거래 0건 규칙 삭제, >0건 규칙은 `RULE_RELEASE` 이동만.
- U10 원문: 원문 보관 결손·미보관 결손 각각 "원문 보기".
- U11 재수집: 작은 범위(1구·1개월)로 202 runKey 확인. 공공데이터 키가 없으면 400/거절 응답 문구 확인으로 갈음하고 기록. 재수집 직후 규칙 적용 → 409 실행 중 안내·미리보기 `ingestRunning=true` 확인(재현 불가면 미재현 기록).
- U12 중복 제출: 미리보기·적용·제외·해제·삭제·재수집 연타 → 요청 1건.
- U13 권한·세션·통신: 224 S9·S10·S12와 같은 방법(권한 회수, 세션 만료, 백엔드 끄고 다시 시도).

## Deferred

- 묶음 조회 `aptSeq` 필터로 작업 화면 요약 정확화(R1), 정렬·기간·검색·다중 사유 필터(R2).
- 제외 해제 사유(R3), 결손 선택 재처리(R4), 처리된 결손·묶음 이력(R5), "동 없음"·aptSeq 없는 결손 필터(R6), 제외 목록 aptSeq 필터(R7), 재수집 진행 조회(R8), API.md 표기(R9).
- aptSeq 없는(`RAW:`) 결손 전용 화면 — 묶음에 나오지 않아 지금은 제외 목록에서만 보인다.
- 여러 묶음 일괄 규칙 적용·일괄 제외.
- 작성 중인 범위·사유를 떠날 때 경고.
