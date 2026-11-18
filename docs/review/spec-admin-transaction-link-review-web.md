---
title: '관리자 웹 기존 매칭 검수·재연결 화면 (ADMIN-FE-003)'
type: 'feature'
created: '2026-10-27'
status: 'done'
baseline_commit: 'd234e94ec179cfb4276cc79569c10f0c73472b59'
jira: 'S15P31F104-227'
context:
  - 'docs/review/spec-admin-apartment-web.md (224, 승인 — 공통 기반·"관리자 웹 내부 계약" 재사용)'
  - 'docs/review/spec-admin-transaction-relink.md (226 BE, D2·재시도 목표 검증·기동 시 정리)'
  - 'docs/API.md "관리자 기존 매칭 검수·재연결 API 공통 정책" ~ "재연결 항목 조회"(38426~39016행), 207 "수동 매칭 규칙 적용"·"수동 매칭 규칙 목록 조회"(38001~38120행)'
  - 'docs/BATCH_INGEST.md 16절'
  - 'admin/README.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 짝 BE 226(검수 목록·검수 상태·재연결 미리보기/실행/재시도·이력)이 develop에 있지만 관리자 웹 `/transactions/matches`는 "준비 중"
자리뿐이다. 관리자는 이미 저장된 실거래가 맞는 단지에 붙어 있는지 원문과 비교할 수 없고, 잘못 붙은 aptSeq를 고치려면 API를 직접 불러야
해서 기간 지정 금지(D2)·실행 중 409·부분 실패 재시도·규칙 해제 뒤 결손 처리 같은 규칙을 놓치기 쉽다. 225(미매칭)가 "기존 저장 거래 변경
필요"(207 409 `relinkRequest`)를 만났을 때 넘길 곳도 없다.

**Approach:** `admin/`에 ① 검수 목록(서버 우선순위·필터·URL 동기화), ② 연결 상세(원문 표본·현재 아파트·같은 주소 후보 비교, 저장 거래,
검수 완료·보류·취소와 재검토 필요 표시), ③ 재연결(범위 단지/동 명시 선택, 기간은 재판정만·기본 전체, 미리보기 → 확인 → 실행 → 결과·재시도),
④ 재연결 이력(목록·상세·항목·재시도) 화면을 만든다. 224 공통 기반(API 클라이언트·`apiErrors`·공용 컴포넌트·`useSingleFlight`·`registerLink`)을
그대로 쓰고, 225 → 227 진입 계약(쿼리스트링 + `relinkRequest` 변환)을 이 스펙이 정본으로 정한다.

## Boundaries & Constraints

**Always:**
- 범위는 `admin/`만이다. `backend/`·`frontend/`(Expo)·`ai/`·`docs/API.md`는 고치지 않는다(백엔드·문서 요청은 Contracts "다른 레이어 요청").
  admin에는 `ssbp-frontend`(Expo) 대신 `admin/README.md` "화면 추가하는 법"과 224 관례(Ant Design 6, `PageHeader`, `BRAND`, `routes.tsx` 한 줄)를 따른다.
- 224 "관리자 웹 내부 계약"의 이름을 그대로 import한다: `request`·`ApiError.data`, `apiErrors.ts`의 `hasErrorCode`·`isIngestRunningError`·
  `getValidationError`·`getErrorData`·`describeApiError`·`toFormFieldErrors`·`isForbiddenError`·`isNotFoundError`, `apartments.ts`의
  `getApartment`·`apartmentKeys`·`PageResponse`, `CompareCard`·`ImpactPreviewPanel`·`ServerWarningList`·`QueryErrorResult`·`ApartmentSearchSelect`·
  `ApartmentSourceTag`, `useSingleFlight`, `utils/format.ts`, `constants/seoulDistricts.ts`, `registerLink.ts`. 같은 역할을 새로 만들지 않는다.
- 224가 만든 파일은 **수정하지 않는다**(예외: Tasks에 "조건부"로 적은 224 이관 결과의 이력 링크 1줄). 226 실행 중 409 코드
  `RELINK_INGEST_RUNNING`은 224 `INGEST_RUNNING_CODES`에 없으므로 227 모듈(`relinkErrors.ts`)에서 함께 판별한다.
- 모든 API 호출은 `client.ts`의 `request()`로만, 경로는 `/apartment/transaction-links…`, `/apartment/relinks…`, `/apartment/match-rules`.
  쿼리 키는 `['admin', 'apartment', 'transaction-links' | 'relinks' | 'match-rules', …]`.
- 401은 client 만료 처리에 맡기고 화면 오류 안내를 띄우지 않는다. 403 조회는 `QueryErrorResult`(재시도 없음), 403 변경은 224 문구.
- 차이 경고(`ADDRESS_MISMATCH`·`BUILD_YEAR_GAP`·`MULTIPLE_ROAD_CANDIDATES`)는 "확인 필요" 표시로만 쓴다. 경고 수를 합산해 보여 주지 않고,
  강조(`differs`)는 서버가 준 경고에 해당하는 행에만 한다. 화면이 경고 규칙을 다시 계산하지 않는다(후보 비교는 값만 나란히).
- 원문이 없거나 읽지 못한 경우를 "문제 없음"처럼 보이지 않게 한다: `sourceSample=null`이면 경고가 비어도 "원문 표본이 없어 차이 경고를
  계산하지 않았어요"를 표시한다. `sourceMissingCount>0`이면 "원문 없는 거래 N건"을 태그로 표시한다.
- 검수 상태: `CONFIRMED`(검수 완료, 메모 선택)·`ON_HOLD`(보류, **메모 필수** 1~500자)·`UNREVIEWED`(검수 취소, 메모 선택). `STALE`은
  저장 선택지에 없고 "재검토 필요 — 확인 뒤 원문 추가·규칙 변경·매처 버전 변경이 있었어요"로 표시하며 이전 검수자·시각·메모를 함께 보인다.
  상태는 서버 값만 믿는다(저장 성공 뒤 목록·상세를 다시 불러옴, 새로고침 후에도 같음).
- 재연결 범위는 **명시적으로 고른다**: 검수 화면에서 들어오면 범위(단지 전체/특정 동)가 선택되지 않은 상태로 시작하고, 고르기 전에는
  미리보기 버튼이 비활성이다. 225 진입(`scope` 쿼리 있음)은 그 범위로 채운 채 "미매칭 화면에서 넘어온 범위"로 표시한다.
- 기간(`fromYm`·`toYm`, `YYYYMM`)은 `REMATCH`에서만 입력칸을 보이고 기본은 비움(= 전체)이다. `RULE_APPLY`·`RULE_UPDATE`·`RULE_RELEASE` 요청
  본문에는 `fromYm`·`toYm` 키 자체를 넣지 않는다(D2). 화면에 "규칙 작업은 (aptSeq, 동) 전체에 걸려 기간을 지정할 수 없어요"를 보인다.
- 목표 종류는 선택한 범위 키 `(aptSeq, aptDong)`의 살아 있는 규칙 유무로 정한다: 규칙 없음 → `RULE_APPLY`·`REMATCH`, 규칙 있음 →
  `RULE_UPDATE`(그 `ruleId` 고정)·`RULE_RELEASE`(그 `ruleId`)·`REMATCH`.
- 재연결 범위는 aptSeq(+동) 안의 **모든 저장 거래**(연결된 아파트와 무관)임을 범위 선택 옆과 미리보기 제목에 쓴다.
- 미리보기 → 확인 → 실행 순서만 허용한다. 실행 본문은 미리보기와 같은 입력(사유 포함 현재 입력값)이며 미리보기 결과 값을 싣지 않는다.
  사유를 뺀 입력이 미리보기 뒤 바뀌면 실행을 비활성하고 "다시 미리보기"를 요구한다. 실행 응답을 받으면(어떤 `status`든) 같은 미리보기로
  다시 실행할 수 없고, 이어서 맞추기는 재시도 API로만 한다.
- 실행·재시도 응답은 HTTP 200이어도 `status !== 'SUCCEEDED'`면 성공으로 표시하지 않는다(client가 성공 `code`를 버리므로 `status`로 판정).
- 실행·재시도·검수 저장 버튼은 요청 중 `loading`+비활성이고 처리기는 `useSingleFlight`로 감싼다(연타 1회 전송).
- 실행 중 409(`RELINK_INGEST_RUNNING`, 그리고 224 `INGEST_RUNNING_CODES`)는 "적재 또는 다른 관리자 작업이 실행 중이라 실행하지 않았어요.
  아무것도 바뀌지 않았어요. 끝난 뒤 다시 시도해 주세요."로 안내하고 입력·미리보기를 유지한다. 자동 재시도하지 않는다. 미리보기 응답
  `ingestRunning=true`면 실행 버튼을 비활성하고 같은 안내를 보인다.
- 225 진입·복귀 계약(Contracts "재연결 화면 진입")은 이 스펙이 정본이다. `returnTo`는 224 `sanitizeReturnTo`(`/transactions/` 내부 경로만)로 거른다.
- 관리자 표시는 서버 형식대로: 검수자·요청자 `"ADMIN:9"` → "관리자 #9", 규칙 `createdBy` 숫자 → 224 `formatAdminId`.

**Ask First:**

> 2026-10-27 사용자 결정(승인): 목록 맨 위에 **"의심 연결" 구역**을 따로 둔다 — `warning=MULTIPLE_ROAD_CANDIDATES`(같은 도로명 키 후보 단지 2개 이상)로 별도 조회한 결과를 먼저 보여 준다(자체 페이지·건수 표시, 비면 구역에 '의심 연결 없음'). 그 아래는 기존 전체 목록을 서버 정렬 그대로 보여 주며, 의심 연결은 전체 목록에도 다시 나오되 경고 배지로 구분한다(서버에 제외 필터가 없음). 빠른 보기 버튼은 필터로 유지(주소 다름·준공연도 다름·미검수·STALE·보류). 기간 필터는 넣지 않고 R1·R2로 유지. 백엔드 변경 없음. 2~4는 발생 시 멈추고 확인.

1. **검수 목록 우선순위·기간 필터(사용자 확인 필요):** Jira는 "충돌 의심 → 부분일치 후보 → 나머지 미검수" 순서와 "기간" 필터를 요구하지만
   226 API는 정렬이 `NAME_PARTIAL` 거래 있음 → `NAME` 거래 있음 → 그 밖(같으면 거래 수↓)으로 고정이고, 경고·검수 상태는 순위에 없으며
   기간(계약월) 필터가 없다(`warning`·`reviewStatus`도 값 1개만). **권장안:** 서버 정렬을 그대로 쓰고, 목록 위에 "빠른 보기" 버튼으로
   `같은 주소 후보 여러 개(충돌 의심)`=`warning=MULTIPLE_ROAD_CANDIDATES`, `주소 차이`·`연도 차이`, `미검수`=`reviewStatus=UNREVIEWED`,
   `재검토 필요`=`STALE`, `보류`=`ON_HOLD`를 제공한다. 기간 필터는 넣지 않고(연결 상세의 저장 거래 표가 최근 계약일순) BE 요청 R1·R2로 미룬다.
   대안: BE 정렬·필터 변경(R1·R2)을 먼저 받고 227을 맞춘다.
2. (구현 중 발생 시 멈춤) 실제 응답이 Contracts와 다를 때(필드 이름·nullable·오류 코드·`data` 키). 화면에서 임의로 맞추지 않는다.
3. (구현 중 발생 시 멈춤) 224 공통 파일(`client.ts`·`apiErrors.ts`·공용 컴포넌트·`registerLink.ts`)을 바꿔야만 할 때. 224 내부 계약 재협상이다.
4. (구현 중 발생 시 멈춤) 컴포넌트·E2E 테스트 도구가 필요해 보일 때. 224 결정대로 도입하지 않는 것이 기본이다.

**Never:**
- 경고·차이를 "오매칭", "잘못 연결됨"처럼 확정하는 문구, "오매칭 N건"·"경고 N건" 같은 합계, 강남구 검토 수치 등 표본 통계를 전수 결과처럼
  쓰지 않는다. 미매칭(결손)을 "K-apt 미등재"·"K-apt에 없는 단지"로 단정하지 않는다.
- 규칙 작업(`RULE_*`) 요청에 `fromYm`·`toYm`을 보내지 않는다. 범위를 고르지 않은 채 미리보기·실행하지 않는다.
- 미리보기 없이, 또는 입력이 바뀐 옛 미리보기로 실행하지 않는다. 실행·재시도를 자동 반복하지 않는다. `PARTIAL`·`FAILED`를 성공으로 표시하지 않는다.
- 재연결 실행 요청이 네트워크 오류·5xx로 끝났을 때 자동 재요청하지 않는다(서버에서 실행됐을 수 있음 → 이력 확인 안내).
- 부분일치 전환 API(`/relinks/name-partial-conversion[/preview]`)를 화면에서 부르지 않는다(운영 절차, D4). 이력 표시만 한다.
- 226 API 목업을 만들지 않는다. 완료 판정은 실제 백엔드 연동으로만 한다. 화면에서 `fetch` 직접 사용·색 코드 하드코딩 금지.
- 225의 미매칭 연결(207 규칙 적용·삭제·제외·재수집) 화면·호출을 여기서 만들지 않는다(227은 207 규칙 **목록 조회**만 쓴다).
- 세션 쿠키·XSRF 토큰 값, 원문 payload 전체를 콘솔에 출력하지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 검수 목록 첫 진입 | `/transactions/matches`, 필터 없음 | `GET /apartment/transaction-links?page=0&size=20`, 서버 순서 그대로 표(우선 표시 태그 `부분일치(v1)`·`이름 일치`, aptSeq·연결 동(`''`→"단지 전체"), 원문 단지명 ↔ 연결 아파트 이름·#id, 원문 도로명·건축연도 ↔ 아파트 주소·준공연월, 경고 태그, 거래 수, 원문 확보, 검수 상태·검수자·시각, "자세히") | 5xx·네트워크 → `QueryErrorResult` + 다시 시도 |
| 목록 필터·URL | 시군구 강남구, 매칭 방식 `NAME`, 버전 `match-v1`, 상태 `UNREVIEWED`, 경고 `BUILD_YEAR_GAP`, 원문 `false`, 2페이지 | URL `?districtCode=11680&matchMethod=NAME&matcherVersion=match-v1&reviewStatus=UNREVIEWED&warning=BUILD_YEAR_GAP&sourceAvailable=false&page=2` 동기화, 요청 `page=1`. 새로고침·뒤로가기 유지 | URL의 허용 밖 값(예: `reviewStatus=FOO`, `districtCode=abc`)은 무시하고 요청에 넣지 않음. 400은 상단 경고 |
| 경고 필터 단독 | `warning`만 있고 시군구·aptSeq 없음 | 조회는 하되 "경고 필터는 시군구나 aptSeq와 함께 쓰면 빨라요" 안내 | — |
| 빠른 보기(Ask First 1) | "같은 주소 후보 여러 개" 클릭 | `warning=MULTIPLE_ROAD_CANDIDATES`로 바꾸고 `page` 초기화. 다른 빠른 보기는 해당 필터 1개만 설정 | — |
| 빈 결과 | 0건 | 필터 있음: "조건에 맞는 연결이 없어요", 필터 없음: "검수할 저장 거래 연결이 없어요(aptSeq가 없는 옛 저장분은 나오지 않아요)" | — |
| 연결 상세 진입 | `/transactions/matches/links/11680-9001?aptDong=&apartmentId=501` | `GET transaction-links?aptSeq=11680-9001&size=100`에서 `(aptDong '', 501)` 연결을 찾아 머리(aptSeq·범위·아파트·방식·버전·거래 수·원문 확보·검수 상태)·비교·저장 거래·검수 패널 표시 | 그 연결이 없으면 "이 연결의 저장 거래가 더 이상 없어요(재연결·병합으로 바뀌었을 수 있어요)" + 같은 aptSeq의 다른 연결 목록. `apartmentId`가 양의 정수가 아니거나 aptSeq가 20자 초과면 API 없이 404 화면 |
| 원문 ↔ 현재 아파트 비교 | 원문 개포자이르네·언주로7길 6·지번 1234·2022 ↔ 개포자이아파트·개포로109길 69·2004-06, 경고 `ADDRESS_MISMATCH`·`BUILD_YEAR_GAP` | `CompareCard`(원문 표본 ↔ #501): 단지명·도로명/주소·지번(아파트 쪽 "—", 비교 안 함)·법정동·건축연도/준공연월. 주소·법정동 행과 연도 행만 `differs`. 경고는 라벨+설명(확인 필요) | — |
| 같은 주소 복수 단지 | `MULTIPLE_ROAD_CANDIDATES`, `roadCandidateIds=[2201,2202]`(현재 2201 개포주공6단지) | 현재 아닌 후보마다 `getApartment` 상세로 `CompareCard`(원문 ↔ 후보: 이름·단지코드·출처 태그·주소·준공연월·세대수, 읽기 전용 지도) + "이 단지로 재연결" 버튼. 6·7단지를 이름·단지코드·준공연월·세대수·좌표로 구분 가능 | 후보 상세 404 → "#2202 없음(병합·이관)" 카드, 재연결 버튼 없음. 후보는 최대 5개 상세 조회, 나머지는 #id 링크만 |
| 후보 없음 | `roadCandidateIds=[]` | "자동으로 찾은 다른 후보가 없어요. 표기 차이로 못 찾았을 수 있어요." + 아파트 검색으로 재연결·"새 단지 등록"(224) 버튼 | — |
| 원문 없음 | `sourceAvailable=false`, `sourceMissingCount=20`, `sourceSample=null` | "원문 없는 거래 20건" 태그, 비교 카드의 원문 칸 "원문 없음(원문 보관 전 저장분)", "원문 표본이 없어 차이 경고를 계산하지 않았어요", 재판정 시 바뀌지 않을 수 있음 안내 | `sourceSample=null`인데 `sourceMissingCount=0`이면 "원문 표본을 읽지 못했어요" |
| 저장 거래 표 | 상세 하단 | `GET transaction-links/11680-9001/transactions?apartmentId=501&page=0&size=20`(연결 동이 `''`이면 `aptDong` 생략), 최근 계약일순: 계약일·전용면적·가격(만원)·층·동(`''`→"동 없음" 태그)·취소·방식·버전·원문(있음/없음). 행 펼침: 원문 `aptNm`·`roadNm`+본번·`jibun`·`buildYear`·`umdNm` | 연결 동이 특정 동이면 `aptDong=101` 전달. 원문 키가 없거나 문자열이 아니면 "—" |
| 검수 완료 | 상세 "검수 완료" + 메모(선택) | `PUT /apartment/transaction-links/review {aptSeq, aptDong:'', apartmentId:501, status:'CONFIRMED', note}` → 상태 "검수 완료 · 관리자 #9 · 2026-10-27 14:05", 목록·상세 다시 불러옴 | 404 `TRANSACTION_LINK_NOT_FOUND` → "이 연결의 거래가 없어졌어요" + 목록 새로고침 |
| 보류 | "보류" + 메모 | 메모 비면 저장 비활성·칸 오류 "보류 사유를 입력해 주세요". 저장 시 `status:'ON_HOLD'` | 400 `field=note` 등 → 칸 오류 |
| 검수 취소 | `CONFIRMED` 연결에서 "검수 취소" | `status:'UNREVIEWED'` 저장 → "미검수" | — |
| 재검토 필요 | 서버 `reviewStatus=STALE` | 주황 "재검토 필요" 태그 + 설명 + 이전 검수자·시각·메모. 저장 선택지는 완료·보류·취소 | — |
| 검수 새로고침 유지 | 보류 저장 후 F5 | 서버 값으로 "보류"·메모 그대로 | — |
| 재연결 진입(검수) | 상세 "이 단지로 재연결"(후보 2202) | `/transactions/matches/relink?aptSeq=11680-9001&apartmentId=2202&from=review` → aptSeq·대상 아파트 채움, **범위 미선택**, 목표 종류는 범위 선택 후 결정 | — |
| 재연결 진입(225) | `/transactions/matches/relink?aptSeq=11680-9999&scope=DONG&aptDong=101&type=RULE_UPDATE&ruleId=17&apartmentId=3382&from=unmatched&returnTo=%2Ftransactions%2Funmatched%3FaptSeq%3D11680-9999` | 상단 "미매칭 실거래 화면에서 넘어왔어요(기존 저장 거래 변경 필요)", 범위 101동·목표 규칙 변경 #17 → #3382 채움, 사유 빈칸. "미매칭 화면으로 돌아가기" 링크 | 잘못된 값(타입 오타, `ruleId` 비숫자, aptDong 30자 초과, 허용 밖 `returnTo`)은 그 항목만 무시. `fromYm`·`toYm` 쿼리는 항상 무시 |
| 범위 선택 | "단지 전체" 또는 "특정 동" + 동 입력(≤30자, 제안: 살아 있는 동 규칙의 동·목록의 연결 동) | 범위 키의 살아 있는 규칙(`GET /apartment/match-rules?aptSeq=`)을 찾아 목표 종류 선택지 갱신. aptSeq의 다른 살아 있는 규칙도 표로 보여 줌("101동은 동 규칙 #18 → #3382가 먼저 적용돼요") | 규칙 조회 실패 → 목표 선택 비활성 + 다시 시도 |
| 규칙 없음 범위 | `(11680-9001,'')` 규칙 없음 | 선택지 `규칙 적용`·`재판정` | — |
| 규칙 있음 범위 | `(11680-9999,'101')` 규칙 #17 → #3382 | 선택지 `규칙 변경`(ruleId 17 고정)·`규칙 해제`·`재판정`. 현재 규칙 대상 표시 | — |
| 기간 | `재판정` 선택 | 기간 입력칸(From·To `YYYYMM`) 표시, 비우면 전체. 규칙 작업으로 바꾸면 칸이 사라지고 값 버림 | 형식(`^[0-9]{4}(0[1-9]|1[0-2])$`)·From>To는 입력 단계에서 막음 |
| 대상 아파트 | `규칙 적용`/`규칙 변경` | `ApartmentSearchSelect` + 빠른 선택(같은 주소 후보·이 aptSeq에 연결된 아파트) + 고른 아파트 `CompareCard`(원문 표본 ↔ 대상) | 현재 규칙과 같은 아파트로 `규칙 변경` 선택 시 "지금 규칙과 같은 아파트예요" 비활성 |
| 새 단지 등록 경유 | "새 단지 등록" | `buildApartmentRegisterUrl({name: 원문 aptNm, address: 원문 도로명, legalDongCode, dongName: umdNm, aptSeq}, returnTo=현재 재연결 URL)`로 이동 → 224 등록 → `…/relink?…&linkApartmentId=4001` 복귀 → 대상 #4001 미리 선택, 주소에서 `linkApartmentId` 제거(`replace`) | `linkApartmentId`가 양의 정수 아니면 무시 |
| 미리보기 | 범위·목표·사유 채움, "미리보기" | `POST /apartment/relinks/preview`: 범위 안 저장 거래 수, 변경 전→후 아파트별 건수(이름은 상세 조회), 그대로, 결손이 될 수(사유별 라벨), 함께 복구될 결손, 원문 없어 재판정 못 함, 규칙 해제로 떼어낼 수 | 400 `RELINK_SCOPE_INVALID`·`COMMON_INVALID_REQUEST` → `field` 매핑(아래 Contracts) 칸 오류, 매핑 없으면 상단. 404 `APARTMENT_NOT_FOUND` → "대상 아파트 #id를 찾을 수 없어요". 404 `MATCH_RULE_NOT_FOUND` → 규칙 다시 불러옴 + 안내 |
| 미리보기 규칙 충돌 | `규칙 적용`인데 같은 키 규칙이 다른 아파트 → 409 `MATCH_RULE_CONFLICT` | "같은 범위에 #3383으로 가는 규칙 #17이 있어요. 규칙 변경으로 바꿀 수 있어요" + "규칙 변경으로 바꾸기"(data.`relinkRequest` 적용, 다시 미리보기 필요) | — |
| 바뀔 것 없음 | `RULE_APPLY`/`REMATCH`, `targetTransactions=0`·`pendingRecoverable=0` | "이 범위에 저장 거래·복구할 결손이 없어요. 동 값을 확인하거나 미매칭 화면에서 처리해 주세요." 실행 비활성 | — |
| 해제 미리보기 | `RULE_RELEASE`, `ruleDetachCount=12`, `changes=[{501→2201,4}]`, `detachCount=8` | "규칙 #17로 붙은 12건을 떼어내요. 4건은 다른 후보(#2201)로 다시 붙고, 8건은 후보가 없어 미매칭(결손)으로 남아 단지 상세·지도·최근 거래 등 일반 조회에서 빠져요." | — |
| 실행 중 표시 | 미리보기 `ingestRunning=true` | 실행 비활성 + 실행 중 안내 | — |
| 실행 | 확인 체크 "변경 전후 건수를 확인했어요" + "재연결 실행" | 같은 입력으로 `POST /apartment/relinks`, 실행 중 버튼 loading·입력 잠금 | 409 `RELINK_INGEST_RUNNING` → 실행 중 안내, 입력·미리보기 유지, 다시 누르면 재요청. 400·404·409(충돌)는 미리보기와 같음 |
| 실행 성공 | `status=SUCCEEDED`, `historyId=12` | 결과: 판정·옮김·그대로·결손 이동·원문 없어 건너뜀·규칙 해제·복구(targeted/resolved/stillFailed/excluded/skipped/failedWithError)·다시 붙은 곳, 규칙 #, "이력 #12 보기". `['admin','apartment']` 무효화. 해제였다면 남은 결손 수(`ruleDetached − Σ recoveredTo.count`)와 미매칭 화면 링크 | `skippedNoSource>0`이면 "원문이 없어 N건은 바꾸지 않았어요. 원문 재수집 뒤 재판정하세요" |
| 일부 실패 | 200 `status=PARTIAL` | 경고 "일부만 반영된 채 멈췄어요. 재시도하면 멈춘 곳부터 이어서 맞춰요" + 누적 건수 + "재시도" + 이력 링크. 성공 문구 없음 | — |
| 실패 | 200 `status=FAILED` | "재연결이 끝나지 않았어요. 바뀐 것이 없어요" + "재시도" | `status=RUNNING`(이례) → "상태를 확인하지 못했어요. 이력에서 확인해 주세요" |
| 재시도 | 결과·이력 상세 "재시도" | `POST /apartment/relinks/12/retry`(본문 없음) → 결과 패널 갱신(누적 건수) | 409 `RELINK_TARGET_INVALID` → `cause` 라벨(규칙 삭제/규칙 대상 변경/대상 아파트 없음/그 밖 코드) + "이력은 실패로 끝났어요. 새로 미리보기해 주세요" + 재시도 숨김. 409 `RELINK_HISTORY_NOT_RETRYABLE` → "이미 완료된 이력이에요" + 이력 다시 불러옴. 404 `RELINK_HISTORY_NOT_FOUND`. 409 실행 중 → 실행 중 안내 |
| 실행 결과 불명 | 실행 요청이 네트워크 오류·5xx·504 | "결과를 확인하지 못했어요. 서버에서 실행됐을 수 있으니 이력에서 확인해 주세요" + `/transactions/matches/relinks?aptSeq=…` 링크. 자동 재요청 없음, 실행 버튼은 새 미리보기 전까지 비활성 | — |
| 중복 실행 | 실행·재시도·검수 저장 연타 | 요청 1번 | — |
| 이력 목록 | `/transactions/matches/relinks?aptSeq=11680-9001&status=PARTIAL&page=1` | `GET /apartment/relinks?…&page=0&size=20` 최근순: #id·작업 라벨·범위(aptSeq·단지 전체/동·기간 또는 "전체 기간")·대상(#아파트/규칙)·상태 태그·건수 요약·요청자·시작/종료·시도 횟수 | 빈 결과 "재연결 이력이 없어요". 전환 이력(`NAME_PARTIAL_CONVERSION`, aptSeq null)은 "부분일치 전환(운영) · 부분일치 저장 거래 전체" |
| 이력 상세 | `/transactions/matches/relinks/12` | `GET /apartment/relinks/12` 머리(사유·요청자·범위·대상·단계 플래그 규칙 변경/거래 갱신/결손 복구·`lastError` 코드·건수) + `GET …/12/items?page=0&size=50` 항목(거래 id 또는 "떼어냄"·dedupKey·변경 전→후 아파트·방식 전→후·결과·결손 사유) | 404 → "이력을 찾을 수 없어요". 잘못된 id(`abc`, `0`) → API 없이 404 화면. `SUCCEEDED`가 아니면 재시도 버튼 |
| 권한 없음 | `APARTMENT` 권한 없는 세션 | 메뉴에 "매칭 검수·재매칭" 없음, 직접 주소 입력 시 403 화면, `/api/v1/admin/apartment/` 요청 0건 | — |
| 사용 중 권한 회수 | 화면 열린 채 서버에서 권한 삭제 | 다음 조회 403 → 화면 안 권한 없음(재시도 없음). 변경 403 → 224 변경 문구, 입력 유지 | — |
| 세션 만료 | 아무 요청 401 | 로그인 이동·캐시 비움·안내 1회, 화면 추가 오류 없음 | — |

</frozen-after-approval>

## Code Map

기존(확인함, 224 브랜치 작업 트리 기준 — 이름이 224 스펙과 같음을 확인):
- `admin/src/routes.tsx` -- `/transactions/matches` placeholder(`ADMIN-FE-003`, `access: 'APARTMENT'`, `menu: 'apartment'`) element 교체, 메뉴 없는 라우트 추가. `App.tsx`가 `route.path`를 그대로 `<Route>`로 쓰므로 `:aptSeq`·`:historyId` 사용 가능, `findActiveMenuPath`가 `/transactions/matches/...`에서 부모 메뉴를 켠다. (224도 이 파일을 고치므로 224 머지 후 작업)
- `admin/src/api/client.ts` -- `request()`, `ApiError.data`(224가 추가, 확인함). 변경 없음.
- `admin/src/api/apiErrors.ts` -- 224 함수·문구. `INGEST_RUNNING_CODES`에 `RELINK_INGEST_RUNNING` 없음(확인함). 변경 없음.
- `admin/src/api/apartments.ts` -- `getApartment`, `apartmentKeys.detail`, `PageResponse`. 변경 없음.
- `admin/src/api/apartmentTransfer.ts` -- `RelinkCounts`·`RelinkChange` 타입이 226 응답과 같은 모양(확인함). 227은 이 두 타입을 type import로 재사용(새로 정의하지 않음). 이 파일의 `RelinkOperation`('RULE_APPLY'|'RULE_UPDATE')은 이관 전용이라 227은 `RelinkTargetType` 이름을 따로 쓴다.
- `admin/src/components/CompareCard.tsx`(`title?` 추가 확인), `ImpactPreviewPanel.tsx`(`warningLabels`·`emphasize`·`danger` 추가 확인), `ServerWarningList.tsx`, `QueryErrorResult.tsx`(`notFoundDescription`·`notFoundExtra` 추가 확인), `components/apartment/ApartmentSearchSelect.tsx`, `ApartmentSourceTag.tsx`, `CoordinateMap.tsx`(`readOnly`, `height`) -- 재사용. 224 스펙 대비 prop이 늘었을 뿐 이름 차이 없음.
- `admin/src/hooks/useSingleFlight.ts`, `admin/src/utils/format.ts`(`formatDateTime`·`formatNumber`·`formatAdminId`·`EMPTY_LABEL`), `admin/src/constants/seoulDistricts.ts`(`SEOUL_DISTRICTS`·`isSeoulDistrictCode`·`findSeoulDistrictName`) -- 재사용.
- `admin/src/pages/apartments/registerLink.ts` -- `buildApartmentRegisterUrl`·`sanitizeReturnTo`·`parseLinkApartmentId`·`LINK_APARTMENT_ID_PARAM` 재사용(확인함).
- `admin/vite.config.ts` -- vitest `node`·`src/**/*.test.ts`. 변경 없음. `admin/package.json` -- 의존성 추가 없음.
- `admin/README.md` -- 227 절 추가.

신규(묶음 A — API·순수 로직):
- `admin/src/api/transactionLinks.ts` (신규) -- 검수 목록·연결 거래·검수 저장 타입·함수·`transactionLinkKeys`
- `admin/src/api/relinks.ts` (신규) -- 재연결 미리보기·실행·재시도·이력·항목 타입·함수·`relinkKeys`
- `admin/src/api/matchRules.ts` (신규) -- 207 규칙 목록 조회만(`getMatchRules`)·`matchRuleKeys`. 225가 같은 파일에 미리보기·적용·삭제를 더한다
- `admin/src/pages/transactions/matches/labels.ts` (신규) -- 매칭 방식·검수 상태·경고·작업·이력 상태·항목 결과·결손 사유·재시도 무효 원인 라벨
- `admin/src/pages/transactions/matches/copy.ts`, `copy.test.ts` (신규) -- 화면 문구와 금지어 검사
- `admin/src/pages/transactions/matches/linkFilters.ts`, `linkFilters.test.ts` (신규) -- 목록 필터 ↔ URL, 빠른 보기
- `admin/src/pages/transactions/matches/linkReview.ts`, `linkReview.test.ts` (신규) -- 검수 저장 가능 판정·요청 변환, 비교 행 생성, 원문 표본 상태, 관리자 표시, 연결 키·상세 URL
- `admin/src/pages/transactions/matches/relinkLink.ts`, `relinkLink.test.ts` (신규) -- 225 → 227 진입 계약
- `admin/src/pages/transactions/matches/relinkForm.ts`, `relinkForm.test.ts` (신규) -- 폼 → 요청, 목표 종류, 미리보기 키, 실행 가능 판정, 해제 요약
- `admin/src/pages/transactions/matches/relinkErrors.ts`, `relinkErrors.test.ts` (신규) -- 226 오류 판별·필드 매핑·문구

신규(묶음 B — 화면):
- `admin/src/pages/transactions/matches/LinkReviewListPage.tsx` (신규)
- `admin/src/pages/transactions/matches/LinkDetailPage.tsx`, `LinkComparePanel.tsx`, `LinkTransactionsTable.tsx`, `LinkReviewPanel.tsx` (신규)
- `admin/src/pages/transactions/matches/RelinkPage.tsx`, `RelinkScopeFields.tsx`, `RelinkTargetFields.tsx`, `RelinkPreviewView.tsx`, `RelinkResultView.tsx`, `RelinkCountsTable.tsx` (신규)
- `admin/src/pages/transactions/matches/RelinkHistoryListPage.tsx`, `RelinkHistoryDetailPage.tsx` (신규)
- `admin/src/pages/transactions/matches/ApartmentIdLabel.tsx` (신규) -- `#id` → `apartmentKeys.detail` 조회로 "이름 #id"(404면 "#id(없음)"), 상세 링크

조건부(224 묶음 C 머지 후 파일이 있을 때):
- `admin/src/pages/apartments/ApartmentTransferPage.tsx` -- 이관 미완료 결과의 `relinkHistoryId`를 `/transactions/matches/relinks/{id}` 링크로(1줄 수준). 없으면 건너뛰고 Deferred로.

## Contracts

**REST 변경 없음.** 227은 226·207 API를 소비만 한다. 아래는 코드(`backend/.../apartment/admin/relink/**`, `AdminMatchRuleController`, `ErrorCode`) 기준으로
API.md와 대조한 정본이다. 차이는 ※로 표시.

### 공통

- 응답 `{ success, code, message, data, timestamp }`, 시각 Asia/Seoul 오프셋 ISO. 페이지 `{content, totalElements, page, size, totalPages}`, `page` 기본 0, `size` 1~100 기본 20.
- 401 `AUTH_ACCESS_TOKEN_INVALID`, 403 `COMMON_FORBIDDEN`, 400 `COMMON_INVALID_REQUEST` `data={field, reason}`.
- 실행 중 409: 재연결 실행·재시도 `RELINK_INGEST_RUNNING`(`data: null`). 검수 저장·조회·미리보기는 잠그지 않는다.

### 타입 — `admin/src/api/transactionLinks.ts`

```ts
export type MatchMethod = 'MANUAL_RULE' | 'ROAD_ADDRESS' | 'NAME' | 'NAME_PARTIAL';
export type LinkReviewStatus = 'UNREVIEWED' | 'CONFIRMED' | 'ON_HOLD' | 'STALE';
export type StorableReviewStatus = Exclude<LinkReviewStatus, 'STALE'>;
export type SourceWarningCode = 'ADDRESS_MISMATCH' | 'BUILD_YEAR_GAP' | 'MULTIPLE_ROAD_CANDIDATES';

export interface TransactionLinkFilter {
  districtCode?: string; aptSeq?: string; matchMethod?: MatchMethod; matcherVersion?: string;
  reviewStatus?: LinkReviewStatus; warning?: SourceWarningCode; sourceAvailable?: boolean; page?: number; size?: number;
}

export interface TransactionLinkItem {
  aptSeq: string;
  aptDong: string;                       // '' = 단지 전체(연결 동: 살아 있는 동 규칙이 있는 동이면 그 동)
  apartment: { id: number; name: string; address: string | null; completionYearMonth: string | null; legalDongCode: string | null };
  transactionCount: number;
  matchMethods: string[];                // 사전순, 모르는 값은 원문 그대로 표시
  matcherVersions: string[];
  sourceAvailable: boolean;              // 모든 거래에 원문 있음
  sourceMissingCount: number;
  sourceSample: {                        // ※ 원문이 없을 때뿐 아니라 payload를 읽지 못해도 null(코드 TransactionReviewQueryService)
    sourceId: number; dedupKey: string | null; aptNm: string | null; umdNm: string | null; legalDongCode: string | null;
    roadAddress: string | null; jibun: string | null; buildYear: string | null;
  } | null;
  warnings: string[];                    // SourceWarningCode, 원문 없으면 []
  roadCandidateIds: number[];
  reviewStatus: LinkReviewStatus;
  reviewedBy: string | null;             // "ADMIN:9"
  reviewedAt: string | null;
  reviewNote: string | null;
  activeRuleId: number | null;
}

export interface LinkTransactionItem {
  id: number; dedupKey: string; apartmentId: number; dealDate: string; exclusiveArea: number; price: number | null;
  floor: number | null; aptDong: string; canceled: boolean; canceledDate: string | null;
  matchMethod: string | null; matcherVersion: string | null; sourceAvailable: boolean; sourceId: number | null;
  source: Record<string, unknown> | null; // ※ API.md 예시는 4개 키지만 코드는 원문 payload 전체(JsonNode). 화면은 필요한 문자열 키만 읽는다
}

export interface LinkReviewRequest { aptSeq: string; aptDong: string; apartmentId: number; status: StorableReviewStatus; note?: string }
export interface LinkReviewResponse {
  aptSeq: string; aptDong: string; apartmentId: number; status: StorableReviewStatus; reviewedBy: string; reviewedAt: string;
  note: string | null; basisMatcherVersion: string; basisRuleId: number | null; basisSourceMaxId: number | null;
}
```

| 함수 | 요청 | 성공 | 화면이 처리할 오류 |
|---|---|---|---|
| `getTransactionLinks(filter)` | `GET /apartment/transaction-links` | `PageResponse<TransactionLinkItem>` 서버 정렬(부분일치 → 이름 일치 → 그 밖, 거래 수↓, aptSeq·동·아파트 id) | 400 `field`(districtCode·aptSeq·matchMethod·matcherVersion·reviewStatus·warning·page·size) |
| `getLinkTransactions(aptSeq, {aptDong?, apartmentId?, page?, size?})` | `GET /apartment/transaction-links/{encodeURIComponent(aptSeq)}/transactions` | `PageResponse<LinkTransactionItem>` 최근 계약일순. `aptDong` 비우면 모든 동 | 400 |
| `saveLinkReview(body)` | `PUT /apartment/transaction-links/review` | `LinkReviewResponse` | 400, 404 `TRANSACTION_LINK_NOT_FOUND`(`data={aptSeq, aptDong, apartmentId}`) |

```ts
export const transactionLinkKeys = {
  all: ['admin', 'apartment', 'transaction-links'] as const,
  list: (filter: TransactionLinkFilter) => ['admin', 'apartment', 'transaction-links', 'list', filter] as const,
  transactions: (aptSeq: string, aptDong: string, apartmentId: number, page: number) =>
    ['admin', 'apartment', 'transaction-links', 'transactions', { aptSeq, aptDong, apartmentId, page }] as const,
};
```

### 타입 — `admin/src/api/relinks.ts`

```ts
import type { RelinkChange, RelinkCounts } from './apartmentTransfer'; // 224 이관 타입과 같은 모양 — 재정의하지 않음

export type RelinkTargetType = 'RULE_APPLY' | 'RULE_UPDATE' | 'RULE_RELEASE' | 'REMATCH';
export type RelinkOperationName = RelinkTargetType | 'NAME_PARTIAL_CONVERSION';
export type RelinkStatus = 'RUNNING' | 'SUCCEEDED' | 'PARTIAL' | 'FAILED';
export type RelinkItemResult = 'RELINKED' | 'DETACHED' | 'UNCHANGED' | 'SKIPPED_NO_SOURCE';

export type RelinkTarget =
  | { type: 'RULE_APPLY'; apartmentId: number }
  | { type: 'RULE_UPDATE'; ruleId: number; apartmentId: number }
  | { type: 'RULE_RELEASE'; ruleId: number }
  | { type: 'REMATCH' };

export interface RelinkRequest {
  aptSeq: string;      // 1~20자(trim)
  aptDong: string;     // '' = 단지 전체, ≤30자
  fromYm?: string;     // REMATCH에만 키 존재 가능(D2), YYYYMM
  toYm?: string;
  target: RelinkTarget;
  reason: string;      // 1~500자(trim)
}

export interface RelinkPreview {
  operation: RelinkTargetType; aptSeq: string; aptDong: string; fromYm: string | null; toYm: string | null;
  targetTransactions: number; changes: RelinkChange[]; unchangedCount: number;
  detachCount: number; detachReasons: Record<string, number>; pendingRecoverable: number; skippedNoSource: number;
  ruleDetachCount: number; ruleId: number | null; ingestRunning: boolean;
}

export interface RelinkResult { historyId: number; operation: RelinkOperationName; status: RelinkStatus; counts: RelinkCounts; ruleId: number | null }

export interface RelinkHistoryItem {
  historyId: number; operation: RelinkOperationName;
  aptSeq: string | null; aptDong: string | null;               // 전환 이력은 null
  scope: { aptSeq?: string; aptDong?: string; fromYm?: string | null; toYm?: string | null; matchMethod?: string };
  target: { type: string; apartmentId?: number; ruleId?: number };
  reason: string; status: RelinkStatus; counts: RelinkCounts; // 빈 건수는 0·null로 옴(EMPTY)
  ruleId: number | null; ruleChanged: boolean; transactionsDone: boolean; recoveryDone: boolean; attemptCount: number;
  requestedBy: string; startedAt: string; finishedAt: string | null; lastError: string | null; // 예외 종류·SQLState·오류 code만
}

export interface RelinkItem {
  itemId: number; transactionId: number | null; dedupKey: string; beforeApartmentId: number | null; afterApartmentId: number | null;
  beforeMatchMethod: string | null; afterMatchMethod: string | null; result: RelinkItemResult; gapReasonCode: string | null; createdAt: string;
}
```

| 함수 | 요청 | 성공 | 화면이 처리할 오류 |
|---|---|---|---|
| `previewRelink(body)` | `POST /apartment/relinks/preview` | `RelinkPreview` | 400 `COMMON_INVALID_REQUEST`·`RELINK_SCOPE_INVALID`(`{field, reason}`), 404 `APARTMENT_NOT_FOUND`(`{apartmentId}`)·`MATCH_RULE_NOT_FOUND`(`{ruleId}`), 409 `MATCH_RULE_CONFLICT`(`{ruleId, apartmentId, relinkPreviewPath, relinkRequest}`) |
| `executeRelink(body)` | `POST /apartment/relinks` | `RelinkResult`(HTTP 200, `status`로 판정) | 위 + 409 `RELINK_INGEST_RUNNING`. 오류면 이력 없음·변경 없음 |
| `retryRelink(historyId)` | `POST /apartment/relinks/{id}/retry`(본문 없음) | `RelinkResult`(누적 건수) | 404 `RELINK_HISTORY_NOT_FOUND`, 409 `RELINK_HISTORY_NOT_RETRYABLE`(※ 코드 `data={historyId, status}`, API.md 미기재)·`RELINK_INGEST_RUNNING`·`RELINK_TARGET_INVALID`(`{historyId, cause, reason}`) |
| `getRelinkHistories({aptSeq?, status?, page?, size?})` | `GET /apartment/relinks` | `PageResponse<RelinkHistoryItem>` 최근순 | 400 |
| `getRelinkHistory(id)` | `GET /apartment/relinks/{id}` | `RelinkHistoryItem` | 404 |
| `getRelinkItems(id, {page, size})` | `GET /apartment/relinks/{id}/items` | `PageResponse<RelinkItem>` 항목 id↑ | 404 |

※ 실행·재시도의 `status=RUNNING`은 서버가 `ADMIN_RELINK_PARTIAL` 코드로 돌려준다(코드 `TransactionRelinkController.result`). 화면은 `SUCCEEDED` 외 전부 미완료.
※ 재연결 범위는 `aptSeq`(+`aptDong`이 비어 있지 않으면 그 동, 재판정이면 기간) 안 저장 거래 **전부**이며 연결 아파트로 거르지 않는다(`TransactionRelinkRepository.scopeCondition`). API.md는 이를 명시하지 않는다.

```ts
export const relinkKeys = {
  all: ['admin', 'apartment', 'relinks'] as const,
  list: (params: { aptSeq?: string; status?: RelinkStatus; page: number }) => ['admin', 'apartment', 'relinks', 'list', params] as const,
  detail: (historyId: number) => ['admin', 'apartment', 'relinks', 'detail', historyId] as const,
  items: (historyId: number, page: number) => ['admin', 'apartment', 'relinks', 'items', historyId, page] as const,
};
```

### 타입 — `admin/src/api/matchRules.ts`(227은 목록만, 225가 확장)

```ts
export interface MatchRuleItem {
  id: number; aptSeq: string; aptDong: string /* '' = 단지 전체 */; apartmentId: number; apartmentName: string | null;
  createdBy: number | null; createdAt: string; updatedAt: string; deletedAt: string | null;
}
export const getMatchRules = (params: { aptSeq?: string; includeDeleted?: boolean } = {}) =>
  request<MatchRuleItem[]>('/apartment/match-rules', { query: { aptSeq: params.aptSeq, includeDeleted: params.includeDeleted ?? false } });
export const matchRuleKeys = {
  all: ['admin', 'apartment', 'match-rules'] as const,
  list: (aptSeq: string | null, includeDeleted = false) => ['admin', 'apartment', 'match-rules', 'list', { aptSeq, includeDeleted }] as const,
};
```

범위 키의 살아 있는 규칙 = `deletedAt === null && rule.aptSeq.trim() === aptSeq && rule.aptDong.trim() === aptDong`(서버도 `btrim` 비교).

### 오류 필드 매핑(`relinkErrors.ts`)

| 서버 `field` | 폼 칸 |
|---|---|
| `aptSeq` | `aptSeq` |
| `aptDong` | `aptDong` |
| `fromYm`, `toYm` | `fromYm`, `toYm`(규칙 작업이면 칸이 없으므로 상단 경고 — 정상 흐름에선 생기지 않음) |
| `target.type` | `targetType` |
| `target.apartmentId` | `apartmentId` |
| `target.ruleId` | 칸 없음 → 상단 경고 + 규칙 목록 다시 불러옴 |
| `reason` | `reason` |
| 그 밖·없음 | 상단 경고(`reason` 또는 서버 `message`) |

`isRelinkBlockedError(error) = isIngestRunningError(error) || hasErrorCode(error, 'RELINK_INGEST_RUNNING')`,
`RELINK_ERROR_OVERRIDES = { RELINK_INGEST_RUNNING: <Always의 실행 중 문구>, RELINK_HISTORY_NOT_RETRYABLE: '이미 완료된 이력이에요.', … }`를
`describeApiError(error, RELINK_ERROR_OVERRIDES)`로 쓴다. `RELINK_TARGET_INVALID`의 `cause` 라벨: `RULE_DELETED` "이 재연결이 만든 규칙이 지워졌어요",
`RULE_TARGET_CHANGED` "규칙이 다른 아파트를 가리켜요", `APARTMENT_NOT_FOUND` "대상 아파트가 없어요(병합·이관)", 그 밖 코드는 코드 그대로 + 서버 `reason`.

### 재연결 화면 진입(225 → 227, 이 스펙이 정본) — `admin/src/pages/transactions/matches/relinkLink.ts`

경로 `RELINK_PATH = '/transactions/matches/relink'`(라우터 기준, basename `/admin` 제외).

| 쿼리 | 값 | 규칙 |
|---|---|---|
| `aptSeq` | 1~20자 | 없거나 길면 무시(화면에서 입력) |
| `scope` | `COMPLEX` \| `DONG` | 없으면 범위 미선택(관리자가 고름). `DONG`인데 `aptDong`이 비거나 30자 초과면 둘 다 무시 |
| `aptDong` | 1~30자 | `scope=DONG`일 때만 읽음 |
| `type` | `RULE_APPLY` \| `RULE_UPDATE` \| `RULE_RELEASE` \| `REMATCH` | 그 밖 무시 |
| `apartmentId`, `ruleId` | 양의 정수 | 그 밖 무시. 목표 종류에 필요 없는 값은 버림 |
| `from` | `unmatched` \| `review` \| `history` | 문맥 안내용. 그 밖 무시 |
| `returnTo` | 224 `sanitizeReturnTo` 통과 값 | 결과 화면 "돌아가기" 링크에만 사용(자동 이동 없음) |
| `linkApartmentId` | 224 등록 복귀 값 | `parseLinkApartmentId`로 읽어 대상 아파트로 미리 선택 후 `replace`로 제거 |
| `fromYm`, `toYm`, `reason` | — | **읽지 않는다**(기간은 화면에서 재판정일 때만, 사유는 관리자가 입력) |

```ts
export interface RelinkPrefill {
  aptSeq?: string;
  scope?: { kind: 'COMPLEX' } | { kind: 'DONG'; aptDong: string };
  type?: RelinkTargetType; apartmentId?: number; ruleId?: number;
}
export function buildRelinkUrl(prefill: RelinkPrefill, options?: { from?: 'unmatched' | 'review' | 'history'; returnTo?: string }): string;
export function parseRelinkParams(search: string): { prefill: RelinkPrefill; from: 'unmatched' | 'review' | 'history' | null; returnTo: string | null };
/** 207·226 409 data.relinkRequest → prefill. 모양이 다르면 null. aptDong ''→COMPLEX, 그 외→DONG */
export function relinkPrefillFromRequest(relinkRequest: unknown): RelinkPrefill | null;
```

225가 쓰는 경우:
- 207 적용 409 `MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED`·`MATCH_RULE_CONFLICT`: `getErrorData(error, code)?.relinkRequest` → `relinkPrefillFromRequest` →
  `buildRelinkUrl(prefill, { from: 'unmatched', returnTo: 현재 225 URL })`. 예: `{aptSeq:'11680-9999', aptDong:'', target:{type:'RULE_APPLY', apartmentId:3382}}` →
  `/transactions/matches/relink?aptSeq=11680-9999&scope=COMPLEX&type=RULE_APPLY&apartmentId=3382&from=unmatched&returnTo=…`.
- 207 미리보기 `representable=false`·`blockReason=EXISTING_TRANSACTIONS_AFFECTED`(409 아님): 225가 같은 모양 `{aptSeq, aptDong, target:{type:'RULE_APPLY', apartmentId}}`를 만들어 위 함수로.
- 207 제외 409 `EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED`(`relinkRequest` 없음, 226 결정 16): `buildRelinkUrl({ aptSeq, scope }, { from: 'unmatched', returnTo })` — 목표는 관리자가 고른다.
- 225의 "저장 거래 연결 보기"(묶음 `linkedApartments`)는 검수 목록 `/transactions/matches?aptSeq=11680-9999`로 보낸다(`buildLinkListUrl({aptSeq})`, `linkFilters.ts`).

227 → 224 등록: `buildApartmentRegisterUrl({ name: sourceSample.aptNm, address: sourceSample.roadAddress, legalDongCode: sourceSample.legalDongCode, dongName: sourceSample.umdNm, aptSeq }, 현재 재연결 URL)`.
원문 표본이 없으면 `aptSeq`만. 복귀 URL은 `/transactions/matches/relink?…&linkApartmentId=4001`(224 `buildReturnUrl`).

### 화면 주소

| 화면 | 경로 | 메뉴 |
|---|---|---|
| 검수 목록 | `/transactions/matches` | 기존 "매칭 검수·재매칭" |
| 연결 상세 | `/transactions/matches/links/:aptSeq?aptDong=&apartmentId=` | 없음 |
| 재연결 | `/transactions/matches/relink` | 없음(목록 헤더 버튼) |
| 이력 목록 | `/transactions/matches/relinks` | 없음(목록 헤더 버튼) |
| 이력 상세 | `/transactions/matches/relinks/:historyId` | 없음 |

### 다른 레이어 요청(이번 Tasks 아님, backend-dev 후보)

- R1: 검수 목록 정렬에 경고(`MULTIPLE_ROAD_CANDIDATES` 우선)·검수 상태(`UNREVIEWED`·`STALE` 우선)를 반영하거나 `sort` 파라미터 추가 — Jira 우선순위(Ask First 1).
- R2: 검수 목록 계약월 기간 필터(`fromYm`·`toYm`)와 `warning`·`reviewStatus` 다중 값 — Jira "기간" 필터(Ask First 1).
- R3: aptSeq별 저장 거래 동·건수 집계(또는 연결 거래 API의 `aptDong` 정확 일치·"동 없음"만 필터) — 지금은 동 범위를 자유 입력 + 제안으로 받고 미리보기 0건으로 확인한다.
- R4: 재연결 미리보기 `changes`·이력·항목·검수 목록 후보에 아파트 이름 포함 — 지금은 id마다 상세를 따로 부른다.
- R5(문서): API.md에 ① `sourceSample`은 payload를 읽지 못해도 null, ② 연결 거래 `source`는 원문 payload 전체, ③ 재시도 `RELINK_HISTORY_NOT_RETRYABLE`의 `data={historyId, status}`,
  ④ 실행·재시도 `status=RUNNING`이면 `code=ADMIN_RELINK_PARTIAL`, ⑤ 재연결 범위가 연결 아파트와 무관하게 aptSeq(+동) 전체임을 적는다.
- R6: 관리자 id → 이름(224 R5와 같음).

레이어별 맞출 곳: frontend-dev(admin 범위)만. backend-dev·ai-dev 없음. 225(frontend-dev)는 `relinkLink.ts`·`matchRules.ts`를 import한다.

## Tasks & Acceptance

**Execution:** (224가 develop에 머지된 뒤 시작. 묶음 A → B → C, A 안은 서로 독립)

묶음 A — API·순수 로직
- [ ] [frontend] `admin/src/api/transactionLinks.ts`, `admin/src/api/relinks.ts`, `admin/src/api/matchRules.ts` (신규) -- Contracts 타입·함수·쿼리 키 그대로. `RelinkCounts`·`RelinkChange`는 `apartmentTransfer.ts`에서 type import. aptSeq 경로 인코딩
- [ ] [frontend] `admin/src/pages/transactions/matches/labels.ts`, `copy.ts`, `copy.test.ts` (신규) -- 라벨표(모르는 코드는 원래 값), 경고 설명("확인 필요"), 빈 화면·해제·원문 없음·결과 문구. 테스트: 모든 문구·라벨에 `/오매칭/`, `/미등재/`, `/등재되지 않/`, `/K-apt에 없/`, `/전수/`, `/잘못 (연결|붙)/`이 없음
- [ ] [frontend] `admin/src/pages/transactions/matches/linkFilters.ts`, `linkFilters.test.ts` (신규) -- `parseLinkFilters(search)`(허용 값만, `page` UI 1부터 → API 0부터), `toLinkFilterSearch(filters)`, `QUICK_VIEWS`(Ask First 1 권장안), `buildLinkListUrl`, `warningNeedsScopeHint(filters)`
- [ ] [frontend] `admin/src/pages/transactions/matches/linkReview.ts`, `linkReview.test.ts` (신규) -- `linkKey(link)`, `buildLinkDetailUrl(link)`·`parseLinkDetailParams(aptSeq, search)`, `canSaveReview(status, note)`(ON_HOLD 메모 필수·500자), `toLinkReviewRequest(link, status, note)`(note trim, 비면 생략), `sourceSampleState(link)`(`present`/`missing`/`unreadable`), `compareRowsForCurrent(link)`(경고→`differs` 행만), `compareRowsForCandidate(link, detail)`(`differs` 없음), `formatActor('ADMIN:9')`→"관리자 #9"(형식 다르면 원문), `pickSourceFields(source)`(문자열 키만)
- [ ] [frontend] `admin/src/pages/transactions/matches/relinkLink.ts`, `relinkLink.test.ts` (신규) -- Contracts "재연결 화면 진입" 함수와 규칙
- [ ] [frontend] `admin/src/pages/transactions/matches/relinkForm.ts`, `relinkForm.test.ts` (신규) -- `findScopeRule(rules, aptSeq, aptDong)`, `availableTargetTypes(scopeRule)`, `toRelinkRequest(form)`(규칙 작업이면 `fromYm`·`toYm` 키 없음, 범위 `COMPLEX`→`aptDong:''`, trim), `validateYearMonthRange(from, to)`, `relinkPreviewKey(request)`(사유 제외 직렬화), `canExecute({preview, previewKey, currentKey, executed})`, `isNoopPreview(preview)`, `summarizeRelease(counts)`(`remainingDetached = ruleDetached − Σ recoveredTo.count`, 0 미만이면 0), `applyConflictSuggestion(form, relinkRequest)`
- [ ] [frontend] `admin/src/pages/transactions/matches/relinkErrors.ts`, `relinkErrors.test.ts` (신규) -- `isRelinkBlockedError`, `RELINK_ERROR_OVERRIDES`, `toRelinkFieldErrors(error)`(매핑 표), `targetInvalidMessage(error)`, `isOutcomeUnknown(error)`(네트워크 `TypeError`·5xx면 true), `resultKind(result)`(`SUCCEEDED`→`success`, `PARTIAL`·`FAILED`→`incomplete`, 그 밖→`unknown`), `canRetry(status)`(`SUCCEEDED` 외)

묶음 B — 화면(A 이후)
- [ ] [frontend] `admin/src/pages/transactions/matches/ApartmentIdLabel.tsx`, `LinkReviewListPage.tsx` (신규) -- 필터(시군구 `SEOUL_DISTRICTS`, aptSeq, 방식, 버전 `match-v1`/`match-v2`, 상태, 경고, 원문 확보)·빠른 보기·URL 동기화, 표(I/O 매트릭스 열), 빈·실패·403, 헤더 버튼 "재연결"·"재연결 이력"
- [ ] [frontend] `admin/src/pages/transactions/matches/LinkDetailPage.tsx`, `LinkComparePanel.tsx`, `LinkTransactionsTable.tsx`, `LinkReviewPanel.tsx` (신규) -- 연결 찾기(없음 안내), 원문 ↔ 현재 `CompareCard`, 후보 `useQueries`(최대 5, `apartmentKeys.detail`) 비교 + `CoordinateMap readOnly height=200`, 경고 `ServerWarningList`(라벨·설명), 저장 거래 표(페이지·행 펼침·"동 없음"), 검수 패널(완료·보류·취소, 메모, `useSingleFlight`, 성공 시 `transactionLinkKeys.all` 무효화), "재연결"·"이 단지로 재연결"·"이력 보기" 이동
- [ ] [frontend] `admin/src/pages/transactions/matches/RelinkPage.tsx`, `RelinkScopeFields.tsx`, `RelinkTargetFields.tsx`, `RelinkPreviewView.tsx`, `RelinkResultView.tsx`, `RelinkCountsTable.tsx` (신규) -- 진입 파싱·문맥 안내·`linkApartmentId` 처리, 현재 상태(aptSeq 연결 목록 `size=100`·살아 있는 규칙 표), 범위(미선택 시작)·목표·대상(검색·빠른 선택·새 단지 등록)·기간(재판정만)·사유, 미리보기 mutation → `ImpactPreviewPanel`(확인 체크, `ingestRunning`·`isNoopPreview`·키 불일치면 비활성+이유) → 실행 → 결과(성공/미완료/불명) → 재시도, 해제 요약, 충돌 제안 적용, 성공·미완료 모두 `['admin','apartment']` 무효화, `returnTo` 돌아가기 링크
- [ ] [frontend] `admin/src/pages/transactions/matches/RelinkHistoryListPage.tsx`, `RelinkHistoryDetailPage.tsx` (신규) -- 목록(aptSeq·상태 필터 URL 동기화), 상세(머리·단계 플래그·`lastError`·`RelinkCountsTable`·항목 표 `size=50`·재시도), id 파싱(양의 정수 아니면 `NotFoundPage`), 전환 이력 표시
- [ ] [frontend] `admin/src/routes.tsx` -- `/transactions/matches` element를 `LinkReviewListPage`로, 메뉴 없는 라우트 4개(Contracts "화면 주소", 모두 `access: 'APARTMENT'`) 추가
- [ ] [frontend] (조건부) `admin/src/pages/apartments/ApartmentTransferPage.tsx` -- 224 묶음 C가 있으면 미완료 결과의 재연결 이력 id를 `/transactions/matches/relinks/{id}` 링크로. 파일이 없으면 하지 않고 Deferred 유지

묶음 C — 문서
- [ ] [docs] `admin/README.md` -- "매칭 검수·재연결(ADMIN-FE-003)" 절: 화면 주소 표, 225 → 227 진입 계약 요약(`relinkLink.ts`), 공유 API 모듈(`transactionLinks.ts`·`relinks.ts`·`matchRules.ts`), D2(규칙 작업 기간 금지), 로컬 확인 순서

**Acceptance Criteria:**
- Given `APARTMENT` 권한 없는 세션, when `/admin/transactions/matches`·`/admin/transactions/matches/relink`로 이동하면, then 메뉴 묶음이 없고 403 화면이며 `/api/v1/admin/apartment/` 요청이 0건이다.
- Given 목록 URL `?districtCode=11680&reviewStatus=STALE&page=2`, when 새로고침하면, then `GET /apartment/transaction-links?districtCode=11680&reviewStatus=STALE&page=1&size=20`을 보낸다. `?reviewStatus=FOO&districtCode=abc`면 두 값 없이 요청한다(`linkFilters.test.ts`).
- Given 서버가 `[NAME_PARTIAL 연결(20건), NAME 연결(50건), ROAD_ADDRESS 연결(90건)]` 순으로 주면, then 표도 그 순서이고 화면이 다시 정렬하지 않는다.
- Given 연결(원문 개포자이르네·언주로7길 6·2022 ↔ #501 개포자이아파트·개포로109길 69·2004-06, 경고 `ADDRESS_MISMATCH`·`BUILD_YEAR_GAP`), then 비교 카드의 주소·법정동 행과 연도 행만 강조되고 경고 라벨이 "주소 차이 확인 필요"·"건축연도 차이 확인 필요"이며 화면 어디에도 "오매칭"이 없다(`copy.test.ts`, `linkReview.test.ts`의 `compareRowsForCurrent`).
- Given `MULTIPLE_ROAD_CANDIDATES`, `roadCandidateIds=[2201, 2202]`, 현재 연결 #2201, then 후보 카드는 #2202 하나이고 이름·단지코드·준공연월·세대수·지도가 보이며 "이 단지로 재연결"을 누르면 `/transactions/matches/relink?aptSeq=…&apartmentId=2202&from=review`로 가고 범위는 선택되지 않은 상태다.
- Given `sourceSample=null`, `sourceMissingCount=20`, then "원문 없는 거래 20건" 태그와 "원문 표본이 없어 차이 경고를 계산하지 않았어요"가 보인다. `sourceSample=null`, `sourceMissingCount=0`이면 "원문 표본을 읽지 못했어요"다.
- Given 연결 상세에서 "보류"를 고르고 메모를 비우면, then 저장 버튼이 비활성이다. 메모 "주소 확인 중" 입력 후 저장하면 본문이 `{aptSeq:'11680-9001', aptDong:'', apartmentId:501, status:'ON_HOLD', note:'주소 확인 중'}`이고, 새로고침 뒤에도 "보류 · 관리자 #9"와 메모가 보인다.
- Given 살아 있는 규칙이 없는 연결을 "검수 완료"로 저장한 뒤 같은 범위에 `RULE_APPLY`(같은 아파트)로 재연결을 실행하면(새 규칙 → 확인 근거 규칙 id가 달라짐), then 목록·상세에서 그 연결이 "재검토 필요"로 보인다(서버 STALE).
- Given 검수 저장 404 `TRANSACTION_LINK_NOT_FOUND`, then "이 연결의 거래가 없어졌어요" 안내 후 목록을 다시 불러온다.
- Given 재연결 화면을 검수에서 열면, then 범위를 고르기 전에는 미리보기 버튼이 비활성이다.
- Given 범위 `(11680-9001,'')`에 살아 있는 규칙이 없으면 목표 선택지는 `규칙 적용`·`재판정`뿐이고, `(11680-9999,'101')`에 규칙 #17이 있으면 `규칙 변경(#17)`·`규칙 해제(#17)`·`재판정`뿐이다(`relinkForm.test.ts`).
- Given 목표 `규칙 적용`·`규칙 변경`·`규칙 해제`, then 기간 입력칸이 없고 미리보기·실행 본문에 `fromYm`·`toYm` 키가 없다. `재판정`에서 기간을 비우면 본문에도 두 키가 없고, `202401`~`202412`면 `fromYm:'202401', toYm:'202412'`이다. `202413`·From>To는 입력 단계에서 막힌다(`relinkForm.test.ts`).
- Given 225 진입 URL `/transactions/matches/relink?aptSeq=11680-9999&scope=DONG&aptDong=101&type=RULE_UPDATE&ruleId=17&apartmentId=3382&from=unmatched&returnTo=%2Ftransactions%2Funmatched%3FaptSeq%3D11680-9999&fromYm=202401`, then 범위 101동·규칙 변경 #17 → #3382가 채워지고 기간은 비어 있으며 "미매칭 화면으로 돌아가기"가 `/transactions/unmatched?aptSeq=11680-9999`를 가리킨다. `returnTo=https://evil.example`이면 링크가 없다(`relinkLink.test.ts`).
- Given 207 409 `data.relinkRequest = {aptSeq:'11680-9999', aptDong:'', target:{type:'RULE_APPLY', apartmentId:3382}}`, then `relinkPrefillFromRequest`가 `{aptSeq:'11680-9999', scope:{kind:'COMPLEX'}, type:'RULE_APPLY', apartmentId:3382}`를 돌려주고 `buildRelinkUrl(…, {from:'unmatched'})`이 `scope=COMPLEX&type=RULE_APPLY&apartmentId=3382`를 포함한다. `target.type`이 없거나 `apartmentId`가 문자열이면 `null`이다.
- Given 미리보기 후 범위·목표·대상·기간 중 하나를 바꾸면, then 실행 버튼이 비활성이고 "다시 미리보기" 안내가 보인다. 사유만 바꾸면 실행은 그대로 가능하고 실행 본문의 `reason`은 바뀐 값이다.
- Given 미리보기 `ingestRunning=true`, then 실행 버튼이 비활성이다. `RULE_APPLY`·`targetTransactions=0`·`pendingRecoverable=0`이면 "바뀔 거래가 없어요" 안내와 함께 실행 비활성이다.
- Given 미리보기 409 `MATCH_RULE_CONFLICT {ruleId:17, apartmentId:3383, relinkRequest:{…RULE_UPDATE…}}`, when "규칙 변경으로 바꾸기"를 누르면, then 목표가 `규칙 변경 #17`로 바뀌고 미리보기를 다시 해야 실행할 수 있다.
- Given `RULE_RELEASE` 실행 결과 `counts.ruleDetached=12`, `recoveredTo=[{apartmentId:2201,count:4}]`, then "8건은 다른 후보가 없어 미매칭(결손)으로 남아 일반 조회에서 빠졌어요"와 `/transactions/unmatched?aptSeq=…` 링크가 보인다(`summarizeRelease` 단위 테스트).
- Given 실행 버튼을 빠르게 두 번 누르면, then `POST /apartment/relinks`는 1번이다. 실행 응답을 받은 뒤에는 새 미리보기 전까지 실행 버튼이 다시 켜지지 않는다.
- Given 실행이 409 `RELINK_INGEST_RUNNING`, then "실행하지 않았어요. 아무것도 바뀌지 않았어요" 안내가 보이고 입력·미리보기가 유지되며 다시 누르면 재요청된다.
- Given 실행 응답 200 `{status:'PARTIAL', historyId:12}`, then 성공 문구가 없고 "일부만 반영" 경고·누적 건수·"재시도"가 보인다. "재시도" → `POST /apartment/relinks/12/retry` → `SUCCEEDED`면 성공 결과로 바뀐다.
- Given 재시도 409 `RELINK_TARGET_INVALID {historyId:12, cause:'RULE_DELETED'}`, then "이 재연결이 만든 규칙이 지워졌어요"와 "새로 미리보기" 안내가 보이고 재시도 버튼이 사라진다. 409 `RELINK_HISTORY_NOT_RETRYABLE`이면 이력을 다시 불러와 "완료"로 보인다.
- Given 실행 요청이 네트워크 오류(`TypeError`)로 끝나면, then 자동 재요청 없이 "결과를 확인하지 못했어요"와 이력 링크가 보인다.
- Given 이력 목록에 `NAME_PARTIAL_CONVERSION`(aptSeq null) 이력이 있으면, then "부분일치 전환(운영)"으로 보이고 화면 어디에도 전환 실행 버튼이 없다.
- Given `/transactions/matches/relinks/abc`, then API 요청 없이 404 화면이다.
- Given 재연결에서 "새 단지 등록" → 224 등록에서 #4001 등록, then `/admin/transactions/matches/relink?…&linkApartmentId=4001`로 돌아와 대상이 #4001로 선택되고 주소창에서 `linkApartmentId`가 사라진다.
- `cd admin && npm run typecheck`, `npm test`, `npm run build`가 모두 성공한다.

## Spec Change Log

- 2026-10-27 구현 완료(출처 `_workspace/2026-10-27-227/03·05`). 편차: Code Map 외 `relinkHistory.ts`·`LinkTags.tsx` 추가, 검수 메모 빈 칸 시작, 연결 상세에 현재 연결 아파트 카드(지도) 포함, 범위 변경 시 목표·기간 초기화, 225 진입 목표가 규칙 상태와 안 맞으면 미선택+안내. round1(검토 M1·m1~m5): 해제 요약은 `recoveredTo=null`·비SUCCEEDED·`recoveryDone=false`면 미확정 안내, 현재 상태 표 조회 실패 구분, 재시도 409 NOT_RETRYABLE 시 이력 재조회로 결과 갱신, FAILED는 변경 없음일 때만 '바뀐 것이 없어요', 실행 뒤 목표 불일치 경고 숨김, 진입 범위와 같을 때만 '미매칭 화면에서 넘어온 범위' 태그. 실측 미확인: 데이터가 있는 검수·재연결(로컬 연결 0건).

- 2026-10-27 승인. Ask First 1: 목록 상단 "의심 연결" 구역(`warning=MULTIPLE_ROAD_CANDIDATES` 별도 조회) + 아래 전체 목록 서버 순. 구현 순서 224 → 227 → 225 유지, 227은 224 브랜치 위에서 시작.

## Design Notes

- **검수 단위·우선순위:** 226은 연결 `(aptSeq, 동, 아파트)` 단위로 검수하고 정렬을 서버가 고정한다. 페이지가 서버에서 잘리므로 화면이 다시
  정렬하면 페이지 사이 순서가 깨진다. 그래서 Jira 우선순위는 서버 정렬 + 빠른 보기 필터로 근사하고(Ask First 1), 정확한 순서는 R1로 미룬다.
  match-v2 이후 부분일치는 저장되지 않고 225의 `REVIEW_REQUIRED` 결손으로 가므로, 227 목록의 "부분일치"는 옛 match-v1 저장분뿐이다(라벨 `부분일치(v1)`).
- **범위를 명시적으로 고르게 한 이유:** 범위 `''`는 aptSeq의 모든 거래(동 규칙이 있는 동은 동 규칙이 먼저 적용)이고, 특정 동은 그 동 거래만이다.
  연결 동은 "동 규칙이 있으면 그 동"이라 검수 연결의 동을 그대로 기본값으로 쓰면 의도와 다른 범위가 될 수 있다. 225는 207 규칙 키
  (`relinkRequest.aptDong`)가 곧 범위라 채워서 넘긴다(바꾸면 `ruleId`가 맞지 않아 400).
- **목표 종류를 규칙 유무로 좁힌 이유:** 같은 키에 다른 아파트 규칙이 있으면 `RULE_APPLY`는 409, 규칙이 없으면 `RULE_UPDATE`·`RELEASE`는 404/400이다.
  규칙 목록(207 GET)으로 미리 좁혀 실패할 선택지를 보이지 않는다. 서버 409가 와도 `relinkRequest` 제안으로 복구한다.
- **미리보기 키에서 사유를 뺀 이유:** 사유는 판정에 영향이 없고 실행 본문에는 현재 입력값이 실린다. 사유를 다듬을 때마다 다시 미리보기를
  강요하지 않으면서도 "미리보기와 같은 입력" 원칙(범위·목표·기간)은 지킨다.
- **실행 후 재실행 금지:** 재연결은 수렴형이라 다시 실행해도 안전하지만 이력이 하나 더 생긴다. 이어서 맞추기는 같은 이력의 재시도로만 해서
  이력이 "한 번의 결정 = 한 이력"이 되게 한다. 결과가 불명(네트워크·5xx)이면 서버에서 실행됐을 수 있으므로 이력부터 보게 한다.
- **후보 비교에서 화면이 경고를 계산하지 않는 이유:** 경고 규칙(도로명 키·흡수 별칭·법정동·3년)은 서버 `SourceWarnings`에만 있다. 화면이
  흉내 내면 기준이 갈라지고, 후보 쪽 "차이"를 화면이 확정하는 셈이 된다. 서버 경고는 현재 연결 아파트에만 오므로 후보는 값만 나란히 둔다.
- **`RELINK_INGEST_RUNNING` 처리 위치:** 224 `INGEST_RUNNING_CODES`는 224 내부 계약이라 바꾸지 않고, 227 `relinkErrors.ts`가 224 판별과 OR로 묶는다.
  나중에 공용 목록에 넣고 싶으면 224 계약 재협상(추가만)으로 한다.
- **`matchRules.ts`를 227이 만드는 이유:** 순서가 224 → 227 → 225라 227이 먼저 규칙 목록이 필요하다. 207 소비 파일이므로 225가 같은 파일에
  미리보기·적용·삭제 함수를 더하고, 쿼리 키 `['admin','apartment','match-rules', …]`를 함께 쓴다.
- **캐시 무효화:** 재연결은 검수 상태(STALE)·규칙·이력·아파트 거래 화면에 모두 영향을 준다. 실행·재시도 응답 뒤(성공·미완료 모두)
  `invalidateQueries({ queryKey: ['admin','apartment'] })` 한 번으로 224·225 캐시까지 갱신한다(224 병합·이관과 같은 방식).
- **저장 거래 표 건수 차이:** 연결 동이 `''`인 연결의 거래 표는 `aptDong`을 생략해 부르는데, 서버는 이때 모든 동을 돌려주므로 같은 아파트의
  동 규칙 동 거래까지 섞여 연결 `transactionCount`보다 많을 수 있다(`aptDong=''`만 거르는 필터가 없음, R3). 표 위에 "동 규칙이 있는 동의 거래가
  함께 보일 수 있어요"를 표시하고 건수는 표의 `totalElements`를 따로 보인다.
- **테스트 범위:** 224와 같이 판단 로직을 순수 `.ts`로 빼서 vitest(node)로 검증하고, 화면 동작은 실제 백엔드 수동 시나리오로 확인한다.

## Verification

**Commands:**
- `cd admin && npm run typecheck` -- 오류 0
- `cd admin && npm test` -- 224 테스트 + 신규 `copy`·`linkFilters`·`linkReview`·`relinkLink`·`relinkForm`·`relinkErrors` 전부 통과
- `cd admin && npm run build` -- 성공, `dist/` 생성

**Manual checks (로컬 실제 백엔드, 로컬 복제 DB에서만 — 재연결은 되돌리기 없음):**

준비: 224 Verification 준비 1~3과 같다(백엔드 local + `VITE_ADMIN_AUTH_MODE=server`, DevTools Network). 실거래가 적재된 로컬 DB가 필요하다.

- M1 목록: 필터 각각·빠른 보기·페이지 → URL 반영 → 새로고침 유지. 서버 순서 그대로인지 Network 응답과 대조.
- M2 비교: `warning=MULTIPLE_ROAD_CANDIDATES`로 같은 주소 후보 사례(가능하면 개포주공6·7단지, 강남구 `11680`)를 열어 후보 카드·지도로 구분되는지 확인. 사례가 없으면 "사례 없음" 기록.
- M3 원문 없음: `sourceAvailable=false` 연결 열기 → 태그·안내 문구.
- M4 검수: 완료(메모 없이)·보류(메모 필수)·취소 → 새로고침 유지. 완료 뒤 M5의 같은 아파트 `RULE_APPLY` 실행 → 재검토 필요 표시.
- M5 재연결 규칙 적용: 연결 하나를 같은 아파트로 `RULE_APPLY`(단지 전체) 미리보기 → 실행 → `SUCCEEDED` 결과 → 이력 상세·항목.
- M6 규칙 변경·해제: M5 범위에서 `RULE_UPDATE`(다른 후보)와 `RULE_RELEASE` 미리보기 → 실행 → 해제 안내(남은 결손 수)·미매칭 링크. 본문에 `fromYm`·`toYm` 키 없음 확인.
- M7 재판정 기간: `REMATCH` + `202401`~`202412` 미리보기·실행 → 본문 기간 확인.
- M8 실행 중 409: `POST /api/v1/admin/apartment/transactions/recollect`(콘솔 `fetch`, 몇 달)로 적재 시작 직후 실행 → 안내·입력 유지. 미리보기 `ingestRunning=true` 확인. 재현 불가면 `relinkErrors.test.ts`로 갈음하고 미재현 기록.
- M9 부분 실패·재시도: `PARTIAL`·`FAILED` 이력이 있으면 이력 상세 재시도. 없으면 거래가 많은 aptSeq 실행 중 백엔드를 강제 종료 → 재기동(기동 시 정리 `INTERRUPTED`) → 재시도. 재현 불가면 미재현 기록.
- M10 225 진입: Acceptance의 225 진입 URL을 주소창에 입력 → 채움·문맥·돌아가기 링크 확인(225 화면은 placeholder여도 URL 확인).
- M11 등록 경유: "새 단지 등록" → 224 등록 → 복귀 `linkApartmentId` 처리.
- M12 중복 제출: 실행·재시도·검수 저장 연타 → 요청 1건.
- M13 권한·세션: 224 S9·S10과 같은 방법으로 권한 회수·세션 만료.

## Deferred

- 검수 목록 정렬에 경고·검수 상태 반영(R1), 기간·다중 값 필터(R2).
- aptSeq별 저장 거래 동·건수 집계와 동 범위 선택 목록(R3).
- 미리보기·이력·후보의 아파트 이름(R4), API.md 표기 정정(R5), 관리자 이름 표시(R6).
- 연결 거래 단위 검수·여러 연결 일괄 검수.
- 부분일치 전환(운영 절차) 화면 — D4로 운영 생략.
- (조건부 Task를 못 했을 때) 224 이관 미완료 결과의 재연결 이력 링크.
- 225 화면에서 `relinkLink.ts` 사용(225 스펙에서 정본 참조).
