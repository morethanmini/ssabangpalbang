---
title: '관리자 웹 아파트 기준정보 관리 화면 (ADMIN-FE-001)'
type: 'feature'
created: '2026-10-27'
status: 'done'
baseline_commit: 'd234e94ec179cfb4276cc79569c10f0c73472b59'
jira: 'S15P31F104-224'
context:
  - 'admin/README.md'
  - 'docs/API.md (관리자 아파트 기준정보 API 공통 정책 ~ 아파트 병합 후보 조회, 36386~37595행)'
  - 'docs/review/spec-admin-apartment-registry.md'
  - 'docs/review/spec-apartment-merge.md'
  - 'docs/contracts/admin-session-be071.md'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 짝 BE(223·238·이관 D1)가 develop에 머지됐지만 관리자 웹 `admin/`의 `/apartments`는 "준비 중" 자리뿐이라, 관리자가
기존 단지를 찾거나 K-apt에 없는 단지를 수동 등록·수정하거나 동기화 보류 단지를 전환·별개 확정할 수 없다. 화면 없이 API를 직접
부르면 이름 검색 실패만으로 "미등재"로 착각하거나, 적재 실패 단지·중복 의심 단지를 새로 등록하는 실수가 생긴다.

**Approach:** `admin/`에 아파트 기준정보 목록·상세·등록·수정·K-apt 보류 처리 화면을 만들고, 등록은 "기존 단지 찾기 → 주소 검색·지도 좌표
→ 서버 중복 확인(후보/적재 실패/후보 없음 구분) → 등록" 순서로만 진행되게 한다. 225(미매칭)·227(검수·재연결)이 재사용할 공통 기반
(API 타입·함수, 쿼리 키, 오류 판별, 공용 컴포넌트, 등록 화면 진입·복귀 계약)을 먼저 만든다. 병합(238)·수동 단지 삭제·이관(D1) 화면은
독립 묶음(C)으로 두어 빼더라도 나머지가 성립한다.

## Boundaries & Constraints

**Always:**
- 범위는 `admin/`만이다. `backend/`·`frontend/`(Expo)·`ai/`는 수정하지 않는다. admin에는 `ssbp-frontend`(Expo 규칙) 대신
  `admin/README.md` "화면 추가하는 법"과 기존 코드 관례(Ant Design 6 컴포넌트, `PageHeader`, `BRAND`, `routes.tsx` 한 줄 등록)를 따른다.
- 모든 API 호출은 `admin/src/api/client.ts`의 `request()`로만 한다. 경로는 `/apartment/apartments...`(앞의 `/api/v1/admin`은 client가 붙임).
- `client.ts` 변경은 **추가만** 한다: `ApiError`에 서버 오류 `data`(unknown)를 싣는다. 기존 생성자 호출·401/403 처리·CSRF 동작은 그대로다.
- 쿼리 키는 `['admin', 'apartment', ...]`로 시작한다(로그아웃·세션 만료 시 `queryClient.clear()`로 비워짐).
- 401(`SessionExpiredError`)은 client의 만료 처리기(로그인 이동·캐시 비우기·안내 1회)에 맡기고 화면은 추가 오류 안내를 띄우지 않는다.
- 403은 조회면 화면 안 "권한 없음" 결과(재시도 버튼 없음), 변경이면 "권한이 없거나 보안 토큰이 맞지 않아요. 새로고침 후 다시
  시도해 주세요." 안내다(서버가 권한 없음과 XSRF 불일치를 같은 `COMMON_FORBIDDEN`으로 준다).
- 적재·다른 관리자 변경 실행 중 409(`ADMIN_APARTMENT_INGEST_RUNNING`, `APARTMENT_MERGE_INGEST_RUNNING`)는 "아무것도 바뀌지 않았어요.
  끝난 뒤 다시 시도해 주세요."로 안내하고 입력값을 유지한다. 자동 재시도하지 않는다.
- 모든 변경 버튼은 요청 중 `loading`+비활성이고, 처리기도 `isPending`이면 바로 반환한다(더블클릭·Enter 연타로 두 번 보내지 않음).
- 선택 항목(`householdCount`·`completionYearMonth`·`parkingSpaceCount`)은 비워 둘 수 있고, 비우면 `null`로 보낸다. 표시도 `null`은
  "모름"으로 하고 0으로 바꾸지 않는다.
- 클라이언트 검증은 서버 규칙(Contracts 표)과 같은 값으로 미리 막되, 서버 오류(400 `data.field`)도 항상 해당 입력칸에 매핑한다.
- 출처는 항상 태그로 구분한다: `KAPT` → "K-apt", `MANUAL` → "수동 등록". K-apt 단지는 수정·전환·삭제·이관 버튼을 보이지 않는다.
- 중복 확인 판정 3가지(`NO_CANDIDATE`·`DUPLICATE_SUSPECTED`·`KAPT_LOAD_FAILED`)는 서로 다른 색·제목·설명으로 표시한다.
  `KAPT_LOAD_FAILED`면 등록 버튼을 비활성하고 "수동 등록 대신 아파트 동기화 재실행"을 안내한다.
- 수정(PATCH)은 전체 교체이므로 상세에서 불러온 값 전체(등록 때 붙은 `[중복 확인] …` 줄이 있는 `sourceNote` 포함)를 폼 초기값으로 쓰고 모두 보낸다.
- 되돌릴 수 없는 작업(전환·별개 확정·병합·이관)은 변경 대상·보존되는 참조·결과를 보여 준 확인 단계를 거친 뒤에만 실행한다.
- 225 진입·복귀 계약(Contracts "등록 화면 진입·복귀")은 이 스펙이 정본이고 225는 그대로 쓴다.

**Ask First:**

> 2026-10-27 사용자 결정("권장대로"): 1 Leaflet + OSM 채택, 2 병합·이관 UI 224 포함(묶음 C 진행), 3 `KAPT_LOAD_FAILED`는 안내 문구만(재시도 버튼 없음, R1 보류), 4 법정동은 시군구 필터 + 검색어 + 결과 표 법정동 열로 대체(R2 보류), 5 컴포넌트·E2E 도구 도입하지 않음(순수 로직 단위 테스트 + 실제 백엔드 수동 시나리오). 6·7은 구현 중 발생 시 멈추고 확인.

1. **지도 라이브러리(사용자 확인 필요):** 기본안은 Leaflet + OpenStreetMap 타일(`leaflet`, `react-leaflet`, `@types/leaflet` 추가,
   키·도메인 등록 불필요, 화면에 "© OpenStreetMap contributors" 표기). 대안: 카카오맵 JS SDK(JS 키·도메인 등록 필요), 또는 지도 없이
   좌표 입력 + 외부 지도 새 탭 링크. 지도는 `CoordinateMap` 한 컴포넌트(B1)로 격리해 결정이 바뀌어도 그 파일과 의존성만 바뀐다.
2. **병합·수동 단지 삭제·이관 UI를 224에 포함할지(사용자 확인 필요):** 기본안은 포함(묶음 C, 상세·목록에서 진입). 빼면 묶음 C Tasks를
   통째로 제외하고 Deferred로 옮긴다. 묶음 A·B는 C 없이 완결된다.
3. `KAPT_LOAD_FAILED`의 "적재 재시도"를 버튼으로 실행해야 하는 경우: 관리자용 아파트 동기화 재실행 API가 없어 224는 kaptCode·gapId·사유를
   보여 주는 안내만 한다. 버튼이 필요하면 BE API가 먼저 필요하다(다른 레이어 요청 R1).
4. Jira "법정동으로 검색": 목록 API `keyword`는 단지명·주소·단지코드만 찾고 법정동 이름(`dong_name`)은 찾지 않는다. 224는 시군구 필터 +
   검색어로 제공하고 결과 표에 법정동을 보여 준다. 법정동 검색이 인수 조건상 필수면 BE 변경이 먼저 필요하다(다른 레이어 요청 R2).
5. 컴포넌트 테스트 도구(jsdom·@testing-library/react)나 E2E 도구(Playwright 등)를 새로 들여야 할 때. 기본안은 도입하지 않고 순수 함수
   vitest + 로컬 실제 백엔드 수동 시나리오로 검증한다.
6. `client.ts`를 추가 이상으로 바꿔야 할 때(응답 성공 `code` 노출, 401/403 동작 변경 등). FE-035 공통 파일이다.
7. 구현 중 실제 응답이 Contracts와 다를 때(필드 이름·nullable·오류 코드). 화면에서 임의로 맞추지 말고 멈춘다.

**Never:**
- 이름 검색 결과 없음·`NO_CANDIDATE`를 "미등재", "K-apt에 없는 단지", "등재되지 않음"처럼 확정하는 문구를 쓰지 않는다. 미매칭을 모두 K-apt
  미등재라고 단정하지 않는다. 강남구 검토 수치 등 표본 통계를 화면에 전수 결과처럼 넣지 않는다.
- 아파트 API 목업(가짜 응답)을 만들지 않는다. 완료 판정은 실제 백엔드 연동으로만 한다(기존 `mockAuth`는 그대로 두되 아파트 화면 검증에 쓰지 않음).
- 화면에서 `fetch`를 직접 쓰지 않는다. 화면에 색 코드를 하드코딩하지 않는다(`BRAND` 사용).
- 선택값을 0이나 빈 문자열로 보내지 않는다. K-apt 단지 수정 폼을 열지 않는다.
- 미리보기 결과 값을 실행 요청에 싣지 않는다(실행 본문은 미리보기와 같은 입력만, 서버가 다시 계산).
- 병합 흡수 대상으로 수동 단지를 고르게 하지 않는다(선택 목록 `source=KAPT`). 수동 단지는 이관 화면으로 안내한다.
- 225의 미매칭 연결(규칙 적용·제외)과 227의 검수·재연결 화면·API 호출(재연결 재시도 포함)을 여기서 만들지 않는다.
- 세션 쿠키·XSRF 토큰 값을 콘솔·화면·로그에 출력하지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 목록 첫 진입 | `/apartments`, 필터 없음 | `GET …/apartments?page=0&size=20`, 최근 수정순 표(단지명·출처 태그·단지코드·주소·시군구/법정동·세대수·수정 시각), 로딩 중 표 `loading` | 5xx·네트워크 → 표 자리에 실패 결과 + "다시 시도"(refetch) |
| 목록 검색·필터 | 검색어 "개포", 시군구 강남구(11680), 출처 수동 | URL `?keyword=개포&districtCode=11680&source=MANUAL&page=1` 동기화(새로고침·뒤로가기 유지), 요청은 `page=0` | 검색어 100자 초과는 입력 단계에서 막음. 400은 상단 경고 |
| 목록 빈 결과(필터 있음) | 결과 0건 | "검색 결과가 없어요. 표기(띄어쓰기·'아파트'·'N단지')가 다를 수 있어요." + "주소로 다시 찾기"·"수동 등록 전 확인" 버튼. "미등재" 문구 없음 | — |
| 목록 빈 결과(필터 없음) | 아파트 0건 | "아직 아파트가 없어요" 빈 화면 | — |
| 일반 계정 접근 | 세션에 `APARTMENT` 권한 없음 | 메뉴에 아파트·실거래 묶음 없음, 주소 직접 입력 시 기존 403 화면, API 호출 없음 | — |
| 사용 중 권한 회수 | 화면은 열려 있고 서버에서 권한 삭제 | 다음 조회 403 → 화면 안 "권한 없음" 결과(재시도 없음) | 변경 요청 403 → 안내 메시지, 입력 유지 |
| 세션 만료 | 아무 요청 401 | 로그인 화면 이동, 캐시 비움, 안내 1회 | 화면별 추가 오류 토스트 없음 |
| 상세 조회 | `/apartments/3382` | 기본 정보·좌표 지도(읽기 전용)·출처·등록 근거·등록/수정 관리자 id·시각, K-apt 연결 결정, 병합 별칭 표(있을 때) | 404 → "찾을 수 없는 단지(병합·이관으로 삭제됐을 수 있음)" + 목록 링크 |
| 잘못된 상세 주소 | `/apartments/abc`, `/apartments/0` | API 호출 없이 404 화면 | — |
| K-apt 단지 상세 | `source=KAPT` | "K-apt 동기화 단지라 값은 동기화가 갱신하며 여기서 수정할 수 없어요" 안내, 수정·전환·이관 버튼 없음. nullable 필드는 "—" | — |
| 등록 진입 | `/apartments/new` | 1) 기존 단지 찾기(목록 API, 결과마다 "이 단지 사용"·"상세"), 2) 등록 정보 폼, 3) 중복 확인 패널 + 등록 버튼(처음엔 비활성) | — |
| 주소 검색 | 주소 입력 후 "주소 검색" | `POST …/geocode` 후보 최대 5건 목록, 고르면 `address`(도로명 우선, 없으면 지번)·`legalDongCode`·좌표·지도 마커·시군구/법정동 이름 미리 채움(수정 가능) | 결과 0건 → "검색 결과가 없어요. 신축이면 지도에서 좌표를 직접 지정하고 법정동코드를 입력해 주세요" |
| 주소 검색 장애 | 503 `APARTMENT_GEOCODING_UNAVAILABLE` | "주소 검색 서비스에 연결할 수 없어요" + 다시 시도 버튼, 입력 유지 | 등록도 같은 이유로 503일 수 있음을 함께 안내 |
| 지도 좌표 지정 | 지도 클릭·마커 드래그 또는 위도/경도 숫자 입력 | 폼 `latitude`·`longitude`와 지도 마커가 서로 동기화 | 범위(위도 33.0~38.7, 경도 124.5~131.9) 밖은 입력칸 오류, 등록 비활성 |
| 중복 확인 실행 | 이름·주소·법정동코드 채움, "중복 확인" | `POST …/duplicate-check {name,address,legalDongCode}`, 결과를 그 세 값의 키와 함께 저장 | 400 → 해당 입력칸 오류 |
| 판정 `NO_CANDIDATE` | 후보·적재 실패 없음 | 회색/파랑 안내: "같은 시군구에서 자동으로 찾은 기존 단지 후보가 없어요. 도로명·단지명 기준이라 표기가 다르면 못 찾을 수 있어요." 등록 버튼 활성 | — |
| 판정 `DUPLICATE_SUSPECTED` | 후보 1개 이상 | 경고(주황): 후보마다 비교 카드(입력값 ↔ 후보 이름·주소·출처·`matchedBy` 라벨), 후보별 "이 단지 사용"과 "별개 단지임을 확인" 체크. `matchingWarning` 있으면 영향 거래 수 경고. 모든 후보 체크 시 등록 활성 | — |
| 판정 `KAPT_LOAD_FAILED` | 적재 실패 결손 1개 이상 | 오류(빨강): "K-apt 단지목록에는 있는데 기본정보·좌표 수집에 실패한 단지와 같아요. 수동 등록 대신 아파트 동기화를 다시 실행해야 해요." kaptCode·kaptName·사유 라벨·gapId 표, 등록 버튼 비활성(후보가 같이 있어도) | — |
| 확인 후 값 변경 | 중복 확인 뒤 이름·주소·법정동코드 중 하나 변경 | 판정 패널이 "입력이 바뀌어 다시 확인이 필요해요"로 바뀌고 등록 비활성 | — |
| 등록 성공(후보 없음) | 유효 입력, `NO_CANDIDATE` | `POST …/apartments`(선택값 비우면 `null`, `confirmDistinct` 생략), 201 → 상세로 이동, "등록했어요" | — |
| 등록 성공(별개 확인) | `DUPLICATE_SUSPECTED`, 후보 전부 체크 | `confirmDistinct=true`, `confirmedCandidateIds`=현재 후보 id 전부. 201 응답 `matchingWarning`이 있으면 상세 상단에 경고로 표시 | — |
| 등록 409 중복 의심 | 확인 뒤 후보가 늘어 409 `APARTMENT_DUPLICATE_SUSPECTED` | 중복 확인을 현재 값으로 다시 불러 패널 갱신(실패 시 409 `data`로 갱신), 새 후보 체크 전까지 등록 비활성, "후보가 바뀌었어요" 안내 | 입력 유지 |
| 등록 409 적재 실패 | 409 `APARTMENT_KAPT_LOAD_FAILED` | 패널을 `KAPT_LOAD_FAILED`로 전환, 등록 비활성 | 입력 유지 |
| 등록 409 실행 중 | 409 `ADMIN_APARTMENT_INGEST_RUNNING` | "적재 또는 다른 관리자 작업이 실행 중이라 저장하지 않았어요" | 입력·확인 상태 유지, 다시 누르면 재요청 |
| 서버 검증 오류 | 400 `COMMON_INVALID_REQUEST` `{field:'householdCount',reason}` / `APARTMENT_COORDINATE_INVALID` `{field:'latitude'}` / `APARTMENT_LEGAL_DONG_MISMATCH` `{field:'legalDongCode', geocodedLegalDongCodes}` | 해당 입력칸 아래 `reason` 표시, 법정동 불일치는 주소 검색 결과 코드 목록도 표시, 첫 오류 칸으로 스크롤 | `field`가 없거나 폼에 없는 이름이면 폼 상단 경고에 메시지 |
| `sourceNote` 합산 초과 | 400 `field=sourceNote`(확인 기록을 붙이면 500자 초과) | 등록 근거 칸에 서버 `reason` 표시 | — |
| 중복 제출 | 등록 버튼 더블클릭·Enter 연타 | 요청 1번만 전송 | — |
| 기존 단지 사용 | 찾기 결과·중복 후보에서 "이 단지 사용" | `returnTo` 없으면 `/apartments/{id}` 이동, 있으면 복귀 URL에 `linkApartmentId={id}` | — |
| 225에서 진입 | `/apartments/new?returnTo=%2Ftransactions%2Funmatched%3FaptSeq%3D11680-9999&name=역삼미등록빌&address=역삼로%20314&legalDongCode=1168010100&aptSeq=11680-9999` | 상단에 "미매칭 실거래 aptSeq 11680-9999에서 왔어요", 이름·주소·법정동코드 미리 채움, 기존 단지 찾기 검색어=이름 | 잘못된 `legalDongCode`(10자리 숫자 아님)는 무시, 허용 밖 `returnTo`는 무시(일반 등록처럼 동작) |
| 225로 복귀 | 위 진입 후 등록 성공(id 4001) | 결과 확인(경고 있으면 표시) 뒤 `/transactions/unmatched?aptSeq=11680-9999&linkApartmentId=4001`로 이동 | 취소 시 `linkApartmentId` 없이 `returnTo`로 |
| 수정 진입 | MANUAL 상세에서 "수정" → `/apartments/3382/edit` | 상세 값 전체로 폼 채움(지도·주소 검색 포함, 중복 확인 패널 없음) | KAPT 단지 주소면 수정 폼 대신 "K-apt 단지는 수정할 수 없어요" + 상세 링크 |
| 수정 선택값 비우기 | 세대수 지움 | `PATCH` 본문 `householdCount: null` | — |
| 수정 성공 | 200, `matchingWarning` 있음/없음 | 상세로 이동·캐시 갱신, 경고 있으면 "다음 수집에서 매칭이 바뀔 수 있는 저장 거래 N건(이 단지 a·다른 단지 b, 원문 없음 c)" + 서버 `message` | — |
| 수정 409 | `APARTMENT_SOURCE_READ_ONLY`(그 사이 전환됨) | "K-apt 단지로 바뀌어 수정할 수 없어요" 후 상세 다시 불러옴 | — |
| 수정 404 | `APARTMENT_NOT_FOUND`(그 사이 이관·삭제) | 찾을 수 없음 안내 + 목록 링크 | — |
| K-apt 보류 목록 | `/apartments/kapt-duplicates` | 표(kaptCode·kaptName·주소·후보 수동 단지 id 링크·최근 관측), 행마다 "수동 단지로 전환"·"별개 단지로 확정" | 빈 목록 → "보류된 K-apt 단지가 없어요" |
| 전환 확인 | 보류 행 또는 MANUAL 상세의 "K-apt로 전환" | 후보 수동 단지 선택(후보 id 상세를 불러 이름 표시, 또는 수동 단지 검색 선택) → 확인창: "아파트 #3382 단지코드 MANUAL-… → A10027999, 출처 수동 → K-apt, 아파트 id는 그대로라 찜·스터디·리포트·실거래·매칭 규칙 참조가 유지돼요. 다음 동기화가 K-apt 값으로 갱신하고 이후 여기서 수정할 수 없어요." + 메모(선택, 500자) | — |
| 전환 성공 | 200 | 상세로 이동, 출처 K-apt, 결정 `CONVERTED`·결정자·시각·메모 표시, 보류 목록·목록·상세 캐시 갱신 | — |
| 전환 실패 | 404 `APARTMENT_KAPT_DUPLICATE_NOT_FOUND` / 409 `APARTMENT_KAPT_CODE_CONFLICT` / 409 `APARTMENT_SOURCE_READ_ONLY` / 409 실행 중 | 각각 "이미 처리됐거나 없는 보류 항목이에요(목록 새로고침)" / "이 단지코드의 아파트(또는 병합 별칭)가 이미 있어요. 병합·이관으로 정리해야 해요" / "이미 K-apt 단지예요" / 실행 중 안내 | 확인창 유지, 보류 목록 다시 불러옴 |
| 별개 확정 | 보류 행 "별개 단지로 확정", 메모 선택 | 확인창 "다음 아파트 동기화가 이 단지코드를 새 아파트로 저장해요. 수동 단지는 그대로예요." → 200 결과(`DISTINCT`, 결정자, 시각) 표시, 목록에서 사라짐 | 404·409(코드 충돌·실행 중)는 전환과 같은 문구 |
| kaptCode 형식 | 전환 대상 직접 입력 `MANUAL-1` 또는 51자 | 입력 단계에서 막음(`^(?!MANUAL-)[A-Za-z0-9-]{1,50}$`) | 서버 400도 칸 오류로 |
| (C) 병합 후보 | `/apartments/merge`, 시군구 선택 | `GET …/merge-candidates?districtCode=` aptSeq 묶음(아파트·거래 수) 표, "이 묶음으로 병합 준비" | 빈 결과 → "병합 후보가 없어요" |
| (C) 병합 미리보기 | 대표 1개(K-apt), 흡수 1~5개(K-apt) 선택 → "미리보기" | `POST …/merge/preview`, 테이블별 이전·삭제 수(한국어 라벨), 병합 후 세대수·주차(null은 "모름"), 경고 목록 | 400 코드별 문구(시군구 다름·임대·수동 흡수 → 이관 화면 링크·K-apt→수동), 404 `missingApartmentIds` 표시 |
| (C) 병합 실행 | 미리보기 뒤 "되돌릴 수 없음" 체크 + 실행 | 같은 입력으로 `POST …/merge`, 결과(이력 id·이전/삭제 수) 표시, 흡수 id 상세 캐시 제거, `['admin','apartment']` 무효화, 대표 상세 링크 | 미리보기 뒤 입력이 바뀌면 실행 비활성(다시 미리보기). 409 `APARTMENT_MERGE_INGEST_RUNNING` → "잠시 뒤 미리보기부터 다시 해 주세요" |
| (C) 병합 이력 | 상세 하단 | `GET …/{id}/merge-history` 최근순(대표·흡수 id·흡수 스냅샷·건수·관리자·시각), 없으면 섹션 접힘 | 404 상세에서 이력이 있으면 "#{id}는 #{대표}로 병합됐어요" + 대표 링크 |
| (C) 이관 미리보기 | MANUAL 상세 "삭제·이관" → `/apartments/3382/transfer`, 대상(같은 시군구 검색, 자기 자신 제외)·사유 | `POST …/3382/transfer/preview`, 거래 수(aptSeq별·aptSeq 없음), 규칙·재연결 단계 표, 이전·삭제 수, 경고(`OTHER_APARTMENT_TRANSACTIONS_MOVED`는 강조+별도 확인 체크), `ingestRunning=true`면 실행 비활성+안내 | 400 대상 같음/시군구 다름, 404, 409 `APARTMENT_TRANSFER_NOT_MANUAL`·`MATCH_RULE_CONFLICT`(규칙 id·가리키는 아파트 id 표시) |
| (C) 이관 실행 성공 | `status=SUCCEEDED` | 이력 id·이전/삭제 수 표시, 수동 단지 상세 캐시 제거, 무효화, 대상 상세 링크 | — |
| (C) 이관 미완료 | 200 `status=PARTIAL`/`FAILED` | "거래 재연결이 끝나지 않아 수동 단지를 지우지 않았어요" + 단계별 상태·재연결 이력 id, "이관 다시 미리보기" 버튼, 재연결 재시도는 매칭 검수·재연결 화면(227) 안내 | 수동 단지 캐시는 유지·무효화만 |
| (C) 이관 실행 409 | `ADMIN_APARTMENT_INGEST_RUNNING` | 실행 중 안내, 입력·미리보기 유지 | — |

</frozen-after-approval>

## Code Map

기존(확인함):
- `admin/src/api/client.ts` -- `ApiError(status, code, message)`는 서버 `data`를 버린다. 409 중복 후보·400 `field`를 읽으려면 `data` 보존이 필요(추가 변경).
- `admin/src/routes.tsx` -- `/apartments` placeholder(`ADMIN-FE-001`) element 교체, 상세·등록 등 메뉴 없는 라우트 추가. `App.tsx`가 `route.path`를 그대로 `<Route>`로 쓰므로 `:id` 파라미터 사용 가능. `findActiveMenuPath`가 `/apartments/...`에서 부모 메뉴를 켠다.
- `admin/src/main.tsx` -- QueryClient 기본값(4xx 재시도 없음, 그 외 2회). 변경 없음.
- `admin/src/auth/*`, `admin/src/layout/AdminLayout.tsx`, `admin/src/menu.ts` -- 변경 없음(권한 문지기·메뉴 자동).
- `admin/src/components/PageHeader.tsx`, `admin/src/brand.ts`, `admin/src/theme.ts`, `admin/src/pages/NotFoundPage.tsx` -- 재사용.
- `admin/vite.config.ts` -- vitest `environment: 'node'`, `include: ['src/**/*.test.ts']`(→ 테스트는 순수 `.ts` 모듈만). 변경 없음.
- `admin/package.json` -- 지도 의존성 추가(Ask First 1, 묶음 B1).
- `admin/README.md` -- 화면 목록·225 진입 계약·지도 의존성 문서화.

신규(묶음 A, 공통 기반 — 225·227 재사용):
- `admin/src/api/apiErrors.ts` (신규) -- 오류 판별·문구·폼 매핑 공용 함수
- `admin/src/api/apiErrors.test.ts` (신규)
- `admin/src/api/apartments.ts` (신규) -- 223 타입·요청 함수·`apartmentKeys`
- `admin/src/constants/seoulDistricts.ts` (신규) -- 서울 25개 구 코드·이름(코드는 `backend/.../batch/BatchIngestProperties.java` 수집 대상 목록과 같음)
- `admin/src/utils/format.ts`, `admin/src/utils/format.test.ts` (신규) -- 시각(Asia/Seoul)·숫자·null("모름") 표시
- `admin/src/components/apartment/ApartmentSourceTag.tsx` (신규)
- `admin/src/components/apartment/ApartmentSearchSelect.tsx` (신규)
- `admin/src/components/QueryErrorResult.tsx` (신규)
- `admin/src/components/ServerWarningList.tsx` (신규)
- `admin/src/components/ImpactPreviewPanel.tsx` (신규)
- `admin/src/components/CompareCard.tsx` (신규)
- `admin/src/pages/apartments/registerLink.ts`, `registerLink.test.ts` (신규) -- 225 진입·복귀 URL 계약

신규(묶음 B, 기준정보 화면):
- `admin/src/components/apartment/CoordinateMap.tsx` (신규, Ask First 1)
- `admin/src/pages/apartments/ApartmentListPage.tsx` (신규)
- `admin/src/pages/apartments/ApartmentRegisterPage.tsx` (신규)
- `admin/src/pages/apartments/ApartmentDetailPage.tsx` (신규)
- `admin/src/pages/apartments/ApartmentEditPage.tsx` (신규)
- `admin/src/pages/apartments/KaptDuplicateListPage.tsx` (신규)
- `admin/src/pages/apartments/ManualApartmentForm.tsx` (신규) -- 등록·수정 공용 폼
- `admin/src/pages/apartments/AddressGeocodeField.tsx` (신규)
- `admin/src/pages/apartments/DuplicateCheckPanel.tsx` (신규)
- `admin/src/pages/apartments/MatchingWarningAlert.tsx` (신규)
- `admin/src/pages/apartments/KaptConvertModal.tsx`, `KaptDistinctModal.tsx` (신규)
- `admin/src/pages/apartments/apartmentForm.ts`, `apartmentForm.test.ts` (신규) -- 폼 ↔ 요청 변환, 등록 가능 판정
- `admin/src/pages/apartments/regionNames.ts`, `regionNames.test.ts` (신규) -- 주소 검색 후보 → 시군구·법정동 이름 미리 채움
- `admin/src/pages/apartments/copy.ts`, `copy.test.ts` (신규) -- 판정·빈 화면 문구(금지 문구 테스트)

신규(묶음 C, 병합·이관 — Ask First 2):
- `admin/src/api/apartmentMerge.ts`, `admin/src/api/apartmentTransfer.ts` (신규)
- `admin/src/components/apartment/ReferenceCountsTable.tsx`, `admin/src/components/apartment/referenceTables.ts` (신규) -- `moves`·`deletions` 한국어 라벨 표
- `admin/src/pages/apartments/ApartmentMergePage.tsx`, `mergeForm.ts`, `mergeForm.test.ts` (신규)
- `admin/src/pages/apartments/ApartmentTransferPage.tsx`, `transferResult.ts`, `transferResult.test.ts` (신규)
- `admin/src/pages/apartments/MergeHistorySection.tsx` (신규)

## Contracts

**REST 변경 없음.** 224는 기존 API를 소비만 한다. 아래는 구현자가 그대로 쓸 정본(코드 `backend/src/main/java/com/ssafy/ssabangpalbang/apartment/admin/**` 기준으로 API.md와 대조함).

### 공통

- 응답 `{ success, code, message, data, timestamp }`. 시각은 Asia/Seoul ISO-8601 오프셋 문자열.
- 401 `AUTH_ACCESS_TOKEN_INVALID`, 403 `COMMON_FORBIDDEN`(권한 없음·XSRF 누락/불일치·옛 경로).
- 400 `COMMON_INVALID_REQUEST` `data = { field, reason } | null`. **API.md는 "첫 필드 오류 1건"이라 적었지만 코드
  (`GlobalExceptionHandler`)는 필드 이름 알파벳순 최소 1건**을 고른다. 한 번에 한 칸만 오므로 클라이언트 검증으로 전 필드를 먼저 막는다.
- 실행 중 409: 등록·전환·별개 확정·이관 `ADMIN_APARTMENT_INGEST_RUNNING`, 병합 `APARTMENT_MERGE_INGEST_RUNNING`(225는
  `ADMIN_TRANSACTION_INGEST_RUNNING`). 모두 `data: null`. 수정(PATCH)·조회·미리보기는 잠그지 않는다.

### 타입(`admin/src/api/apartments.ts`) — nullable 표기는 DB 기준

```ts
export type ApartmentSource = 'KAPT' | 'MANUAL';
export type DuplicateVerdict = 'NO_CANDIDATE' | 'DUPLICATE_SUSPECTED' | 'KAPT_LOAD_FAILED';
export type DuplicateMatchedBy = 'ROAD_ADDRESS' | 'NAME' | 'NAME_PARTIAL';
export type KaptLoadFailureReason = 'BASIC_INFO_NOT_FOUND' | 'GEOCODING_FAILED';

export interface PageResponse<T> { content: T[]; totalElements: number; page: number; size: number; totalPages: number }

export interface AdminApartmentListItem {
  id: number; complexCode: string; name: string;
  address: string | null; districtName: string | null; dongName: string | null; // K-apt 행은 null 가능(V1 컬럼 nullable)
  source: ApartmentSource; householdCount: number | null; updatedAt: string;
}

export interface MatchingImpactWarning {
  code: 'MATCHING_MAY_CHANGE'; affectedTransactions: number; fromThisApartment: number;
  fromOtherApartments: number; withoutSource: number; message: string;
}

export interface KaptLinkDecision {
  kaptCode: string; decision: 'CONVERTED' | 'DISTINCT'; apartmentId: number | null;
  decidedBy: number | null; decidedAt: string; note: string | null;
}

export interface KaptAlias { kaptCode: string; role: 'PRIMARY' | 'ABSORBED'; name: string; address: string | null }

export interface AdminApartmentDetail {
  id: number; complexCode: string; name: string;
  address: string | null; districtCode: string | null; districtName: string | null; dongName: string | null;
  legalDongCode: string | null; latitude: number; longitude: number;
  householdCount: number | null; completionYearMonth: string | null; parkingSpaceCount: number | null;
  source: ApartmentSource; sourceNote: string | null;
  createdBy: number | null; updatedBy: number | null; // admin_account.id (이름 조회 API 없음 → "관리자 #7")
  createdAt: string; updatedAt: string;
  kaptLinkDecision: KaptLinkDecision | null; kaptAliases: KaptAlias[];
  matchingWarning: MatchingImpactWarning | null; // 등록(confirmDistinct)·수정 응답에서만 값, 조회는 null
}

export interface DuplicateCheckRequest { name: string; address: string; legalDongCode: string }
export interface DuplicateCandidate { apartmentId: number; name: string; address: string | null; source: ApartmentSource; matchedBy: DuplicateMatchedBy }
export interface KaptLoadFailure { kaptCode: string; kaptName: string | null; reasonCode: KaptLoadFailureReason; gapId: number }
export interface DuplicateCheckResult {
  verdict: DuplicateVerdict; candidates: DuplicateCandidate[]; kaptLoadFailures: KaptLoadFailure[];
  matchingWarning?: MatchingImpactWarning | null; // 200 응답에만 키 있음. 등록 409 data에는 키 자체가 없음
}

export interface GeocodeCandidate {
  roadAddress: string | null; jibunAddress: string | null; legalDongCode: string | null; latitude: number; longitude: number;
}

export interface ManualApartmentBody {
  name: string; address: string; legalDongCode: string; districtName: string; dongName: string;
  latitude: number; longitude: number;
  householdCount: number | null; completionYearMonth: string | null; parkingSpaceCount: number | null;
  sourceNote: string;
}
export interface CreateApartmentBody extends ManualApartmentBody { confirmDistinct?: boolean; confirmedCandidateIds?: number[] }

export interface KaptDuplicateItem {
  gapId: number; kaptCode: string; kaptName: string | null; address: string | null;
  candidateApartmentIds: number[]; lastSeenAt: string;
}
```

### 요청 함수(이름 고정, 225·227 재사용)

| 함수 | 요청 | 성공 | 화면이 처리할 오류 |
|---|---|---|---|
| `searchApartments({keyword?, districtCode?, source?, page?, size?})` | `GET /apartment/apartments` | `PageResponse<AdminApartmentListItem>`, `updatedAt`↓·`id`↓ | 400 |
| `getApartment(id)` | `GET /apartment/apartments/{id}` | `AdminApartmentDetail` | 400, 404 `APARTMENT_NOT_FOUND` |
| `checkApartmentDuplicate(body)` | `POST /apartment/apartments/duplicate-check` | `DuplicateCheckResult` | 400 |
| `geocodeAddress(address)` | `POST /apartment/apartments/geocode` `{address}` | `{ candidates: GeocodeCandidate[] }`(0~5건, 0건은 정상) | 400, 503 `APARTMENT_GEOCODING_UNAVAILABLE` |
| `createApartment(body)` | `POST /apartment/apartments` | 201 `AdminApartmentDetail` | 400 `COMMON_INVALID_REQUEST`·`APARTMENT_COORDINATE_INVALID`(`data.field` latitude/longitude)·`APARTMENT_LEGAL_DONG_MISMATCH`(`data.field=legalDongCode`, `data.geocodedLegalDongCodes: string[]`), 409 `APARTMENT_DUPLICATE_SUSPECTED`·`APARTMENT_KAPT_LOAD_FAILED`(`data = {verdict, candidates, kaptLoadFailures}`), 409 `ADMIN_APARTMENT_INGEST_RUNNING`, 503 |
| `updateApartment(id, body: ManualApartmentBody)` | `PATCH /apartment/apartments/{id}`(전체 교체) | `AdminApartmentDetail`(+`matchingWarning`) | 400(등록과 같음), 404, 409 `APARTMENT_SOURCE_READ_ONLY`, 503(주소·법정동이 바뀐 경우만) |
| `getKaptDuplicates()` | `GET /apartment/apartments/kapt-duplicates` | `KaptDuplicateItem[]`(페이지 없음, `lastSeenAt`↓) | — |
| `convertToKapt(manualId, {kaptCode, note?})` | `POST /apartment/apartments/{manualId}/convert` | `AdminApartmentDetail`(`source=KAPT`, `kaptLinkDecision.decision=CONVERTED`) | 400, 404 `APARTMENT_NOT_FOUND`·`APARTMENT_KAPT_DUPLICATE_NOT_FOUND`, 409 `APARTMENT_SOURCE_READ_ONLY`·`APARTMENT_KAPT_CODE_CONFLICT`·`ADMIN_APARTMENT_INGEST_RUNNING` |
| `confirmKaptDistinct(kaptCode, {note?})` | `POST /apartment/apartments/kapt-duplicates/{kaptCode}/distinct`(kaptCode는 `encodeURIComponent`) | `KaptLinkDecision`(`DISTINCT`, `apartmentId=null`) | 400, 404 `APARTMENT_KAPT_DUPLICATE_NOT_FOUND`, 409 `APARTMENT_KAPT_CODE_CONFLICT`·`ADMIN_APARTMENT_INGEST_RUNNING` |

검사 순서 메모(BE 결정): 등록은 좌표 범위 → 법정동 일치(카카오) → 잠금(409 실행 중) → 서버 중복 재확인(`KAPT_LOAD_FAILED`가
`DUPLICATE_SUSPECTED`보다 우선). 전환은 수동 여부(409 READ_ONLY) → 코드 충돌(409) → 보류 결손 없음(404) 순(223 M1).

### 등록·수정 값 규칙(클라이언트 검증 = 서버 규칙)

| 필드 | 규칙 | 비울 때 |
|---|---|---|
| `name` | 앞뒤 공백 제거 후 1~200자 | 필수 |
| `address` | 앞뒤 공백 제거·연속 공백 1개로 1~300자 | 필수 |
| `legalDongCode` | `^[0-9]{10}$` | 필수 |
| `districtName`·`dongName` | 1~50자 | 필수 |
| `latitude` / `longitude` | 33.0~38.7 / 124.5~131.9 | 필수 |
| `householdCount` | 정수 ≥ 1 | `null` |
| `completionYearMonth` | `^[0-9]{4}-(0[1-9]|1[0-2])$`(입력은 텍스트 "예: 2004-03", dayjs 추가 안 함) | `null` |
| `parkingSpaceCount` | 정수 ≥ 0 | `null` |
| `sourceNote` | 1~500자. 중복 의심 확인 등록이면 서버가 `\n[중복 확인] 별개 단지로 확인한 후보 apartmentId=1201,1202`를 덧붙여 500자를 넘으면 400 → 남은 글자 수 안내(덧붙일 길이 = 접두 `'\n[중복 확인] 별개 단지로 확인한 후보 apartmentId='` 35자 + 후보 id를 `,`로 이은 길이. 서버 `AdminApartmentService.CONFIRMATION_PREFIX`와 같은 문자열을 `apartmentForm.ts` 상수로 둔다) | 필수 |
| `confirmedCandidateIds` | 현재 판정 후보 id 전부(≤50) | 판정이 `DUPLICATE_SUSPECTED`가 아니면 보내지 않음 |
| 전환 `kaptCode` | `^(?!MANUAL-)[A-Za-z0-9-]{1,50}$` | 필수 |
| 전환·별개 `note` | ≤500자 | 생략 |

### (묶음 C) 병합·이관 — `admin/src/api/apartmentMerge.ts`, `apartmentTransfer.ts`

```ts
export type ReferenceCounts = Record<string, number>; // moves: 13개 키 고정 순서(아래, API.md 본문의 "11개"는 낡은 표기 — 예시 JSON·코드는 13개), deletions: apartment_favorite·apartment_image(+이관은 apartment_match_rule)
export interface ServerWarning { code: string; message: string }

export interface MergeRequest { representativeId: number; absorbedIds: number[] } // 1~5, 중복 없음
export interface MergePreview { moves: ReferenceCounts; deletions: ReferenceCounts; mergedHouseholdCount: number | null; mergedParkingSpaceCount: number | null; warnings: ServerWarning[] }
export interface MergeResult { mergeHistoryId: number; representativeId: number; moves: ReferenceCounts; deletions: ReferenceCounts }
export interface MergeHistoryItem {
  id: number; representativeId: number; absorbedIds: number[];
  absorbedSnapshot: { id: number; complexCode: string; source: ApartmentSource; name: string; address: string | null; latitude: number; longitude: number; householdCount: number | null; parkingSpaceCount: number | null }[];
  moves: ReferenceCounts; deletions: ReferenceCounts; mergedBy: number | null; mergedAt: string;
}
export interface MergeCandidate { aptSeq: string; apartments: { id: number; name: string; transactionCount: number }[] }

export interface TransferRequest { targetApartmentId: number; reason: string } // reason 1~500
export interface RelinkChange { fromApartmentId: number; toApartmentId: number; count: number }
export interface TransferPreview {
  manualApartmentId: number; targetApartmentId: number; transactionCount: number;
  transactionsByAptSeq: { aptSeq: string; count: number }[]; transactionsWithoutAptSeq: number;
  relinks: { aptSeq: string; aptDong: string /* '' = 단지 전체 */; operation: 'RULE_APPLY' | 'RULE_UPDATE'; ruleId: number | null;
    targetTransactions: number; changes: RelinkChange[]; unchangedCount: number; detachCount: number; pendingRecoverable: number; skippedNoSource: number }[];
  moves: ReferenceCounts; deletions: ReferenceCounts; warnings: ServerWarning[]; ingestRunning: boolean;
}
export interface RelinkCounts {
  scanned: number; relinked: number; unchanged: number; detached: number; skippedNoSource: number; ruleDetached: number;
  recovery: { targeted: number; resolved: number; stillFailed: number; excluded: number; skipped: number; failedWithError: number } | null;
  recoveredTo: { apartmentId: number; count: number }[] | null;
}
export interface TransferResult {
  transferHistoryId: number | null; status: 'SUCCEEDED' | 'PARTIAL' | 'FAILED';
  manualApartmentId: number; targetApartmentId: number;
  relinks: { aptSeq: string; aptDong: string; operation: 'RULE_APPLY' | 'RULE_UPDATE'; ruleId: number | null; relinkHistoryId: number; status: string; counts: RelinkCounts }[];
  moves: ReferenceCounts; deletions: ReferenceCounts; // 미완료면 {}
}
```

| 함수 | 요청 | 오류 |
|---|---|---|
| `previewMerge(body)` | `POST /apartment/apartments/merge/preview` | 400 `COMMON_INVALID_REQUEST`·`APARTMENT_MERGE_INVALID_TARGET`(`data.reason`)·`APARTMENT_MERGE_DISTRICT_MISMATCH`(`data.mismatchedApartmentIds`)·`APARTMENT_MERGE_MANUAL_NOT_ALLOWED`(`data.manualApartmentIds`, `data.transferPath`)·`APARTMENT_MERGE_KAPT_INTO_MANUAL`(`data.kaptApartmentIds`)·`APARTMENT_MERGE_RENTAL_NOT_ALLOWED`(`data.apartmentIds`), 404 `APARTMENT_NOT_FOUND`(`data.missingApartmentIds`) |
| `executeMerge(body)` | `POST /apartment/apartments/merge` | 위 + 409 `APARTMENT_MERGE_INGEST_RUNNING`(`data: null`) |
| `getMergeHistory(id)` | `GET /apartment/apartments/{id}/merge-history` | 400. 흡수돼 없는 id도 200(빈 배열 가능) |
| `getMergeCandidates(districtCode?)` | `GET /apartment/apartments/merge-candidates?districtCode=` | 400(`data.field=districtCode`) |
| `previewTransfer(manualId, body)` | `POST /apartment/apartments/{manualId}/transfer/preview` | 400 `COMMON_INVALID_REQUEST`·`APARTMENT_TRANSFER_INVALID_TARGET`(`data.manualApartmentId/targetApartmentId`)·`APARTMENT_TRANSFER_DISTRICT_MISMATCH`(`data.manualDistrictCode/targetDistrictCode`), 404(`data.missingApartmentIds`), 409 `APARTMENT_TRANSFER_NOT_MANUAL`(`data.apartmentId/source`)·`MATCH_RULE_CONFLICT`(`data.ruleId`, `data.apartmentId`, `data.relinkPreviewPath`, `data.relinkRequest`) |
| `executeTransfer(manualId, body)` | `POST /apartment/apartments/{manualId}/transfer` | 위 + 409 `ADMIN_APARTMENT_INGEST_RUNNING`. 200이어도 `status !== 'SUCCEEDED'`면 미완료(code `ADMIN_APARTMENT_TRANSFER_INCOMPLETE`, client는 code를 버리므로 `status`로 판정) |

`moves` 키 라벨(`referenceTables.ts`, 이 순서로 표시): `apartment_transaction` 실거래, `study` 스터디, `report` 리포트, `post` 게시글,
`chatbot_conversation` 챗봇 대화, `apartment_rag_document` RAG 문서, `apartment_match_rule` 수동 매칭 규칙, `apartment_kapt_link_decision`
K-apt 연결 결정, `property_listing` 호가 매물, `apartment_review_pending` 리뷰 작성 대기, `apartment_favorite` 찜, `apartment_image` 단지 이미지,
`apartment_kapt_alias` K-apt 단지코드 별칭. 모르는 키는 원래 이름 그대로 표시(서버가 키를 늘려도 깨지지 않게).
경고 라벨: 병합 `REPORT_IN_PROGRESS`·`DELETED_MATCH_RULE_MOVED`·`UNFINISHED_RELINK`·`INGEST_RUNNING`, 이관 `OTHER_APARTMENT_TRANSACTIONS_MOVED`·
`TRANSACTIONS_NOT_TO_TARGET`·`TRANSACTIONS_WITHOUT_APT_SEQ`·`DELETED_MATCH_RULES_DISCARDED`·`REPORT_IN_PROGRESS`·`UNFINISHED_RELINK`·`INGEST_RUNNING`.
본문은 서버 `message`를 그대로 보여 주고 코드는 작은 태그로만 쓴다.

### 관리자 웹 내부 계약(225·227이 import하는 이름 — 바꾸려면 재협상)

- `client.ts`: `ApiError.data: unknown`(없으면 `null`). `SessionExpiredError`·`ForbiddenError`도 같은 필드.
- `apiErrors.ts`:
  - `INGEST_RUNNING_CODES = ['ADMIN_APARTMENT_INGEST_RUNNING', 'APARTMENT_MERGE_INGEST_RUNNING', 'ADMIN_TRANSACTION_INGEST_RUNNING']`
  - `isIngestRunningError(error): boolean`, `hasErrorCode(error, code): boolean`
  - `getValidationError(error): { field: string; reason: string } | null` (`data.field`·`data.reason`가 문자열일 때만)
  - `getErrorData<T>(error, code): T | null` (코드가 같을 때만 `data` 반환)
  - `describeApiError(error, overrides?: Record<string, string>): string | null` — `SessionExpiredError`면 `null`(안내는 client가 함), 403·실행 중 409·네트워크(`TypeError`)·그 밖은 Always의 문구, `overrides[code]` 우선
  - `toFormFieldErrors(error, knownFields: readonly string[]): { name: string; errors: string[] }[]` — Ant `form.setFields` 입력
- `apartments.ts`의 `apartmentKeys`:
  ```ts
  all: ['admin', 'apartment'] as const
  list: (params) => ['admin', 'apartment', 'apartments', 'list', params]
  detail: (id: number) => ['admin', 'apartment', 'apartments', 'detail', id]
  kaptDuplicates: () => ['admin', 'apartment', 'apartments', 'kapt-duplicates']
  mergeHistory: (id: number) => ['admin', 'apartment', 'apartments', 'merge-history', id]   // 묶음 C
  mergeCandidates: (districtCode: string | null) => ['admin', 'apartment', 'apartments', 'merge-candidates', districtCode] // 묶음 C
  ```
  225는 `['admin', 'apartment', 'transaction-gaps', ...]`, 227은 `['admin', 'apartment', 'transaction-links' | 'relinks', ...]`를 쓴다.
  병합·이관·전환 성공 뒤에는 사라진 id의 `detail`을 `removeQueries`한 다음 `invalidateQueries({ queryKey: apartmentKeys.all })`(실거래
  화면 캐시까지 함께 갱신).
- 공용 컴포넌트 props:
  - `ApartmentSourceTag({ source })`
  - `ApartmentSearchSelect({ value, onChange(id, item), source?, districtCode?, excludeIds?, placeholder?, disabled? })` — 300ms 디바운스로
    `searchApartments({keyword, source, districtCode, size: 20})`, 옵션 "이름 · 주소 · #id" + 출처 태그
  - `QueryErrorResult({ error, onRetry, notFoundTitle? })` — 403 → 권한 없음(재시도 없음), 404 → `notFoundTitle`, 그 외 → 실패 + "다시 시도"
  - `ServerWarningList({ warnings: ServerWarning[], labels?: Record<string,string>, emphasize?: string[] })`
  - `ImpactPreviewPanel({ title, children, warnings?, acknowledgeLabel?, confirmLabel, onConfirm, confirming, disabled?, disabledReason? })` —
    확인 체크(있으면 필수) + 실행 버튼(중복 제출 방지 내장)
  - `CompareCard({ leftTitle, rightTitle, rows: { label, left, right, differs? }[], extra? })` — 입력값↔후보(224), 원문↔후보(225·227)
- 등록 화면 진입·복귀(`admin/src/pages/apartments/registerLink.ts`):
  - `buildApartmentRegisterUrl(prefill: { name?, address?, legalDongCode?, dongName?, aptSeq? }, returnTo?: string): string` →
    `/apartments/new?returnTo=…&name=…&address=…&legalDongCode=…&dongName=…&aptSeq=…`(빈 값은 생략, 모두 `URLSearchParams` 인코딩)
  - `parseApartmentRegisterParams(search: string)` → `{ prefill, returnTo: string | null }`. 길이 초과는 자르고(name 200, address 300,
    dongName 50, aptSeq 20), `legalDongCode`는 `^[0-9]{10}$`일 때만 채택.
  - `sanitizeReturnTo(value)`: `/transactions/`로 시작하는 앱 내부 경로만 허용(`//`·`\`·스킴·`/admin` 접두 거부). 아니면 `null`.
  - `buildReturnUrl(returnTo, apartmentId)`: 기존 쿼리를 유지하고 `linkApartmentId`를 설정(이미 있으면 교체).
  - `parseLinkApartmentId(search): number | null` — 225가 복귀 화면에서 읽고, 쓴 뒤 `replace`로 주소에서 지운다.
  - 이동은 React Router `navigate`(basename `/admin` 자동). 225는 등록 후보 선택 UI에서 `linkApartmentId` 아파트를 연결 후보로 미리 고른다.

### 다른 레이어 요청(이번 Tasks 아님, backend-dev 후보)

- R1: 관리자용 아파트 동기화 재실행(특정 kaptCode·시군구 또는 결손 gapId) API — `KAPT_LOAD_FAILED` "적재 재시도" 버튼용(Ask First 3).
- R2: 목록 `keyword`가 `dong_name`도 찾거나 `legalDongCode`/`dongName` 필터 추가 — Jira "법정동 검색"(Ask First 4).
- R3: 주소 검색 후보에 카카오 `region_2depth_name`(시군구)·`region_3depth_name`(법정동) 추가 — 지금은 화면이 서울 구 코드표·지번 주소로 추정해 채운다.
- R4: K-apt 보류 목록 후보에 수동 단지 이름 포함 — 지금은 id만 와서 전환 창에서 후보별 상세를 따로 부른다.
- R5: 관리자 계정 id → 이름 조회 — 등록·수정·결정자 표시가 "관리자 #7"에 머문다.
- R6(문서): API.md 공통 Exception의 "첫 필드 오류 1건"을 "필드 이름순 첫 오류 1건"으로 고치고, 목록·상세 응답의 `address`·`districtName`·`dongName`·`legalDongCode`·`districtCode`가 K-apt 단지에서 null일 수 있음을 표기. 병합·이관 `moves` 설명의 "11개 키"를 실제 13개
  (V60 `property_listing`·V68 `apartment_review_pending` 추가 반영, 예시 JSON은 이미 13개)로 정정.

레이어별 맞출 곳: frontend-dev(admin 범위)만. backend-dev·ai-dev 없음.

## Tasks & Acceptance

**Execution:**

묶음 A — 공통 기반(225·227 재사용, 먼저 한다)
- [ ] [frontend] `admin/src/api/client.ts` -- `ApiError`에 `readonly data: unknown` 추가(생성자 4번째 인자 선택, 기본 `null`), `SessionExpiredError`·`ForbiddenError`도 전달, `request()`가 실패 시 `envelope?.data ?? null`을 싣는다. 기존 호출·동작 불변
- [ ] [frontend] `admin/src/api/apiErrors.ts`, `apiErrors.test.ts` (신규) -- Contracts "관리자 웹 내부 계약"의 함수·문구 그대로
- [ ] [frontend] `admin/src/api/apartments.ts` (신규) -- 223 타입·요청 함수 9개·`apartmentKeys`(묶음 C 키 포함 가능, 함수는 C)
- [ ] [frontend] `admin/src/constants/seoulDistricts.ts`, `admin/src/utils/format.ts`, `format.test.ts` (신규) -- 서울 25개 구(`11110` 종로구 … `11740` 강동구), 시각 `YYYY-MM-DD HH:mm`(Asia/Seoul, `Intl`), `null` → "모름", 천 단위 구분
- [ ] [frontend] `admin/src/components/apartment/ApartmentSourceTag.tsx`, `ApartmentSearchSelect.tsx` (신규)
- [ ] [frontend] `admin/src/components/QueryErrorResult.tsx`, `ServerWarningList.tsx`, `ImpactPreviewPanel.tsx`, `CompareCard.tsx` (신규) -- `BRAND` 색만 사용
- [ ] [frontend] `admin/src/pages/apartments/registerLink.ts`, `registerLink.test.ts` (신규) -- 225 진입·복귀 계약

묶음 B — 아파트 기준정보 화면(A 이후)
- [ ] [frontend] `admin/src/components/apartment/CoordinateMap.tsx` (신규), `admin/package.json` -- **Ask First 1 결정 후.** 기본안: `leaflet`·`react-leaflet`(React 19 호환 버전)·`@types/leaflet`, `L.divIcon`(BRAND 색) 마커로 이미지 자산 문제 회피, 클릭·드래그로 좌표 지정(`onChange(lat,lng)`), `readOnly` 모드, OSM 타일+저작권 표기, `React.lazy`로 지연 로드. 좌표는 카카오 결과(WGS84) 그대로
- [ ] [frontend] `admin/src/pages/apartments/apartmentForm.ts`, `apartmentForm.test.ts`, `regionNames.ts`, `regionNames.test.ts`, `copy.ts`, `copy.test.ts` (신규) -- `toManualApartmentBody`·`toCreateApartmentBody`·`toFormValues(detail)`·`duplicateCheckKey`(trim·연속 공백 정리)·`canSubmitRegistration`, `deriveRegionNames(candidate)`(시군구: 법정동코드 앞 5자리→서울 구 표, 없으면 지번 주소 토큰; 법정동: 지번 주소의 시군구 다음 `동|가|리`로 끝나는 토큰), 판정·빈 화면 문구
- [ ] [frontend] `admin/src/pages/apartments/ApartmentListPage.tsx` (신규) -- 검색어·시군구(`SEOUL_DISTRICTS` Select)·출처 필터 URL 동기화, 표·페이지(UI 1부터, API 0부터), 헤더 버튼 "수동 등록"·"K-apt 보류 목록(n건)", 빈·실패·재시도
- [ ] [frontend] `admin/src/pages/apartments/ManualApartmentForm.tsx`, `AddressGeocodeField.tsx`, `MatchingWarningAlert.tsx`, `DuplicateCheckPanel.tsx` (신규) -- 공용 폼(등록·수정), 주소 검색 후보 선택·지도 연동, 판정 3종 패널(후보 `CompareCard`·"이 단지 사용"·별개 확인 체크), 경고 표시
- [ ] [frontend] `admin/src/pages/apartments/ApartmentRegisterPage.tsx` (신규) -- 기존 단지 찾기 → 폼 → 중복 확인 → 등록, 등록 409 시 중복 확인 재호출, 225 진입 문맥·복귀, 성공 시 `setQueryData(detail)`·목록 무효화·상세 이동(`location.state.matchingWarning`)
- [ ] [frontend] `admin/src/pages/apartments/ApartmentDetailPage.tsx`, `ApartmentEditPage.tsx` (신규) -- id 파싱(양의 정수 아니면 `NotFoundPage`), 상세 섹션·지도 읽기 전용, MANUAL만 "수정"·"K-apt로 전환"(이 id가 후보인 보류 항목이 있을 때) 버튼, 저장 직후 경고 표시, 수정 폼(PATCH 전체 교체, `SOURCE_READ_ONLY`·404 처리). 상세 하단에 묶음 C가 끼울 자리(`extraActions`, 하단 섹션)만 둔다
- [ ] [frontend] `admin/src/pages/apartments/KaptDuplicateListPage.tsx`, `KaptConvertModal.tsx`, `KaptDistinctModal.tsx` (신규) -- 보류 목록, 전환(후보 id 상세 `useQueries`로 이름 표시 + `ApartmentSearchSelect source=MANUAL` 대안)·별개 확정 확인창(`ImpactPreviewPanel`)·결과·오류 문구
- [ ] [frontend] `admin/src/routes.tsx` -- `/apartments` element를 목록으로 교체, 메뉴 없는 라우트 `/apartments/new`·`/apartments/kapt-duplicates`·`/apartments/:id`·`/apartments/:id/edit`(모두 `access: 'APARTMENT'`)

묶음 C — 병합·이관(Ask First 2. 빼면 이 묶음 전체 제외, A·B는 그대로 성립)
- [ ] [frontend] `admin/src/api/apartmentMerge.ts`, `admin/src/api/apartmentTransfer.ts` (신규) -- Contracts (묶음 C) 타입·함수 6개
- [ ] [frontend] `admin/src/components/apartment/ReferenceCountsTable.tsx`, `referenceTables.ts` (신규) -- `moves`·`deletions` 라벨 표(모르는 키 그대로)
- [ ] [frontend] `admin/src/pages/apartments/ApartmentMergePage.tsx`, `mergeForm.ts`, `mergeForm.test.ts` (신규) -- 후보 조회(시군구), 대표·흡수 선택(`ApartmentSearchSelect source=KAPT`, 흡수 1~5·대표 제외·중복 없음), 미리보기 → 확인 체크 → 실행, `previewKey(request)`가 바뀌면 실행 비활성, 400·404·409 문구, 성공 후 캐시 처리
- [ ] [frontend] `admin/src/pages/apartments/ApartmentTransferPage.tsx`, `transferResult.ts`, `transferResult.test.ts` (신규) -- MANUAL만 진입(KAPT면 안내), 대상 선택(`districtCode`=수동 단지 시군구, 자기 제외)·사유, 미리보기(규칙·재연결 단계 표, `aptDong ''`→"단지 전체", 경고 강조, `ingestRunning`이면 실행 비활성) → 실행 → `SUCCEEDED`/미완료 결과 분기
- [ ] [frontend] `admin/src/pages/apartments/MergeHistorySection.tsx` (신규), `ApartmentDetailPage.tsx`, `ApartmentListPage.tsx`, `routes.tsx` -- 상세 하단 병합 이력, KAPT 상세 "분할 단지 병합", MANUAL 상세 "삭제·이관", 상세 404 시 병합 이력 조회로 대표 안내, 목록 헤더 "분할 단지 병합", 라우트 `/apartments/merge`·`/apartments/:id/transfer`

묶음 D — 문서
- [ ] [docs] `admin/README.md` -- "아파트 기준정보(ADMIN-FE-001)" 절: 화면 주소 표, 225 진입·복귀 계약 요약(`registerLink.ts`), 공용 컴포넌트·`apiErrors` 목록, 지도 의존성·OSM 표기, 로컬 확인에 `KAKAO_REST_API_KEY` 필요

**Acceptance Criteria:**
- Given `APARTMENT` 권한 없는 관리자 세션, when `/admin/apartments`·`/admin/apartments/new`로 이동하면, then 아파트·실거래 메뉴가 없고 403 화면이며 `/api/v1/admin/apartment/` 요청이 0건이다.
- Given 상세 화면이 열린 상태에서 서버에서 APARTMENT 권한을 지운 뒤, when "다시 불러오기"/다른 단지로 이동하면, then "권한 없음" 결과가 보이고 재시도 버튼이 없다.
- Given 세션 만료, when 아무 아파트 요청이 401이면, then 로그인 화면으로 가고 만료 안내가 1번만 뜨며 화면 오류 토스트는 없다.
- Given 목록에서 `keyword=개포`, `source=MANUAL`, 2페이지, when 새로고침하면, then 같은 조건·페이지로 다시 조회한다(`page=1` 요청).
- Given 검색 결과 0건, then 빈 화면 문구에 "미등재"·"등재되지 않"·"K-apt에 없"이 없다(`copy.test.ts`가 모든 문구에 대해 검사).
- Given 주소 검색 결과 1건 선택, then `address`·`legalDongCode`·`latitude`·`longitude`가 채워지고 지도 마커가 그 좌표에 있으며, `legalDongCode=1168010300`이면 시군구 "강남구"가 채워진다.
- Given 지도에서 마커를 옮기면, then 위도·경도 입력칸이 같은 값으로 바뀐다(반대도 같다).
- Given 중복 확인 결과 `DUPLICATE_SUSPECTED`(후보 1201·1202), when 1201만 체크하면 등록 버튼은 비활성, 둘 다 체크하면 활성이고 요청 본문은 `confirmDistinct: true, confirmedCandidateIds: [1201, 1202]`다.
- Given `KAPT_LOAD_FAILED`(후보도 함께 있음), then 등록 버튼은 비활성이고 kaptCode·사유 라벨("K-apt 기본정보 수집 실패"/"K-apt 좌표 변환 실패")이 보인다.
- Given `NO_CANDIDATE`, then 패널 제목·색이 다른 두 판정과 다르고 등록 버튼이 활성이다.
- Given 중복 확인 뒤 이름을 바꾸면, then 등록 버튼이 비활성으로 돌아가고 "다시 확인" 안내가 보인다.
- Given 세대수·준공연월·주차를 비우고 등록, then 요청 본문의 세 값이 `null`이고 상세에서 "모름"으로 보인다(0이 아님).
- Given 서버가 400 `{code:'COMMON_INVALID_REQUEST', data:{field:'householdCount', reason:'세대수는 1 이상이어야 합니다.'}}`, then 세대수 칸 아래에 그 문구가 보인다. `APARTMENT_COORDINATE_INVALID {field:'latitude'}`는 위도 칸, `APARTMENT_LEGAL_DONG_MISMATCH`는 법정동코드 칸 + `geocodedLegalDongCodes` 목록이다. `data:null`이면 폼 상단 경고다(`toFormFieldErrors` 단위 테스트 포함).
- Given 등록 버튼을 빠르게 두 번 누르면, then `POST /apartment/apartments`는 1번만 나간다.
- Given 등록 요청이 409 `ADMIN_APARTMENT_INGEST_RUNNING`, then "저장하지 않았어요" 안내가 보이고 입력·확인 상태가 그대로이며 다시 누르면 재요청된다.
- Given 등록 요청이 409 `APARTMENT_DUPLICATE_SUSPECTED`(후보가 늘어남), then 중복 확인이 다시 호출되고 새 후보를 체크하기 전까지 등록이 비활성이다.
- Given `/apartments/new?returnTo=%2Ftransactions%2Funmatched%3FaptSeq%3D11680-9999&name=역삼미등록빌&legalDongCode=1168010100`, when id 4001로 등록하면, then 최종 주소는 `/admin/transactions/unmatched?aptSeq=11680-9999&linkApartmentId=4001`이다. `returnTo=https://evil.example`·`//evil`·`/apartments`이면 무시하고 상세로 간다(`registerLink.test.ts`).
- Given 중복 후보에서 "이 단지 사용"(1201)을 누르면, then `returnTo`가 있으면 `linkApartmentId=1201`로 복귀, 없으면 `/apartments/1201`로 간다.
- Given MANUAL 단지 수정에서 세대수를 지우고 저장, then `PATCH` 본문에 `householdCount: null`과 원래 `sourceNote` 전체가 있다. 응답 `matchingWarning`이 있으면 상세 상단에 `affectedTransactions`·`fromThisApartment`·`fromOtherApartments`·`withoutSource`와 서버 `message`가 보인다.
- Given KAPT 단지, then 상세에 수정·전환·이관 버튼이 없고 `/apartments/{id}/edit` 직접 진입 시 폼 대신 수정 불가 안내다.
- Given 보류 항목 `A10027999`(후보 3382) 전환 확인창, then "단지코드 MANUAL-… → A10027999", "출처 수동 → K-apt", "아파트 id 그대로·찜·스터디·리포트·실거래 참조 유지" 문구가 보이고, 성공 후 상세 출처가 K-apt, 결정 `CONVERTED`이며 보류 목록에서 그 행이 사라진다.
- Given 전환 409 `APARTMENT_KAPT_CODE_CONFLICT`, then 코드 충돌 문구(병합·이관 안내)가 보이고 보류 목록을 다시 불러온다.
- Given `/apartments/abc`, then API 요청 없이 404 화면이다.
- (C) Given 병합 미리보기 후 흡수 대상을 바꾸면, then 실행 버튼이 비활성이고 다시 미리보기해야 한다. 실행 본문은 `{representativeId, absorbedIds}`만이다.
- (C) Given 병합 성공(대표 2107, 흡수 2108), then 결과 표에 이전·삭제 수가 보이고 `/apartments/2108` 이동 시 "#2108은 #2107로 병합됐어요" 안내와 대표 링크가 보인다.
- (C) Given 병합 실행 409 `APARTMENT_MERGE_INGEST_RUNNING`, then "잠시 뒤 미리보기부터 다시" 안내이고 입력이 유지된다.
- (C) Given 이관 미리보기 경고에 `OTHER_APARTMENT_TRANSACTIONS_MOVED`가 있으면, then 그 경고가 강조되고 별도 확인 체크 없이는 실행할 수 없다. `ingestRunning=true`면 실행 버튼이 비활성이다.
- (C) Given 이관 실행 결과 `status=PARTIAL`, then "수동 단지를 지우지 않았어요"와 단계별 상태·재연결 이력 id가 보이고 수동 단지 상세는 계속 열린다. `SUCCEEDED`면 수동 단지 상세 캐시가 제거되고 대상 상세 링크가 보인다.
- `npm run typecheck`, `npm test`, `npm run build`가 모두 성공한다.

## Spec Change Log

- 2026-10-27 승인. Ask First 1~5 권장안으로 확정(위 Ask First 머리 인용).
- 2026-10-27 구현 완료(출처 `_workspace/2026-10-27-224/03·05·06`). 편차: 지도는 지연 로드 래퍼+Leaflet 뷰 2파일, 같은 tick 연타 차단 훅 `useSingleFlight` 추가, 중복 확인 수동 재실행 시 별개 체크 초기화(409 재조회는 남은 후보 체크 유지), 225 진입 등록 후 결과 창 표시 뒤 복귀, 공용 컴포넌트는 선택 props만 추가. round1(검토 MINOR m1~m4): 복귀 화면 이름을 returnTo 경로로 분류(`classifyReturnTo`), 상세 안내 1회 표시 후 history state 비움, 병합 실행 중 409 시 미리보기 초기화, 조회 403은 `describeQueryError`('권한이 없어요'). 실측 미확인: matchingWarning 표시(로컬 원문 0건), 이관 PARTIAL/FAILED. 추가 요청 R7: 아파트 id로 이관 이력 조회.

## Design Notes

- **화면 주소:** README 주소 규칙(목록 `/apartments`, 상세 `/apartments/:id`, 등록 `/apartments/new`)을 따르고, 규칙에 없는 수정은
  `/apartments/:id/edit`로 둔다(등록과 같은 폼 컴포넌트를 쓰고 상세 화면을 읽기 전용으로 단순하게 유지). 보류 목록·병합은 하위 고정 경로라
  React Router가 `:id`보다 먼저 맞춘다. 메뉴는 기존 "아파트 기준정보" 1개 그대로이고 하위 화면은 헤더 버튼으로 들어간다.
- **등록 게이트:** 서버가 등록 때 중복을 다시 확인하므로 화면 게이트는 UX다. 그래도 "같은 입력으로 확인한 결과"가 있어야 등록을 켜서
  관리자가 후보·적재 실패를 반드시 보게 한다. 확인 결과는 `duplicateCheckKey(name, address, legalDongCode)`와 함께 저장하고 키가 바뀌면 무효.
  등록 409(후보 증가·적재 실패)는 409 `data`에 `matchingWarning`이 없어서 중복 확인을 다시 불러 경고까지 갱신한다.
- **주소 선택:** 중복 확인의 도로명 키는 지번 주소로는 만들어지지 않는다. 그래서 후보 선택 시 `roadAddress`를 우선 채우고, 없을 때만 지번 주소를 쓴다.
  서버는 등록·주소 변경 수정 때 주소를 다시 카카오로 찾아 법정동을 검사하므로 지도에서 좌표만 옮기는 것은 법정동 검사에 영향이 없다.
- **시군구·법정동 이름:** 주소 검색 응답에 이름 필드가 없어(R3) 화면이 추정해 채우고 관리자가 고칠 수 있게 둔다. 서비스 지역이 서울이라
  법정동코드 앞 5자리 → 서울 구 표로 시군구를 정확히 얻고, 법정동은 지번 주소에서 고른다.
- **225 계약을 쿼리스트링으로 둔 이유:** 새로고침·새 탭에서도 유지되고 225가 URL만 만들면 된다. 열린 리다이렉트를 막으려고 `returnTo`는
  `/transactions/` 내부 경로만 받는다. 등록 결과는 복귀 URL의 `linkApartmentId`로만 넘긴다(전역 상태·localStorage 안 씀).
- **테스트 범위:** vitest가 `node` 환경·`*.test.ts`만 돌리므로 판단 로직(요청 변환, 게이트, 오류 매핑, URL 계약, 문구 금지어, 미리보기 무효화,
  이관 결과 분기)을 순수 `.ts`로 빼서 단위 테스트하고, 화면 동작은 실제 백엔드 수동 시나리오로 확인한다(도구 추가는 Ask First 5).
- **묶음 독립성:** A는 다른 묶음에 의존하지 않는다. B는 A만 쓴다. C는 A·B 위에 파일을 더하고 B의 상세·목록·라우트에 버튼·섹션·라우트 몇 줄만
  더한다. C를 빼도 B의 상세 404 안내는 "병합·이관으로 삭제됐을 수 있어요" 일반 문구로 성립한다.
- **이관 미완료 재시도:** 재연결 재시도 API(226)는 227 화면 소관이라 224는 재연결 이력 id와 "이관 다시 미리보기"만 제공한다(이관 재실행은
  남은 거래만 다시 계획하므로 안전).
- **구현 담당(권장안 3):** frontend-dev에게 `admin/` 범위와 "ssbp-frontend(Expo) 규칙 대신 admin README 우선"을 명시해 맡긴다. 하네스에
  `admin/`을 정식 추가하는 일은 이 스펙 밖이다(Deferred).

## Verification

**Commands:**
- `cd admin && npm install` -- 지도 의존성 반영(묶음 B1 결정 후), lockfile 갱신
- `cd admin && npm run typecheck` -- 오류 0
- `cd admin && npm test` -- 기존 `access.test.ts` + 신규 `apiErrors`·`format`·`registerLink`·`apartmentForm`·`regionNames`·`copy`(+C: `mergeForm`·`transferResult`) 전부 통과
- `cd admin && npm run build` -- 성공, `dist/` 생성

**Manual checks (로컬 실제 백엔드, 자동 E2E 없음):**

준비
1. `docker compose --env-file infra/.env.local -f infra/docker-compose.local.yml up -d`(DB·Redis 등), `infra/.env.local`에 `KAKAO_REST_API_KEY` 설정.
2. 백엔드 local 프로필 실행 시 `SSABANGPALBANG_ADMIN_BOOTSTRAP_LOGIN_ID=admin`, `SSABANGPALBANG_ADMIN_BOOTSTRAP_PASSWORD=<임의>` 지정(계정이 없을 때 모든 권한으로 1회 생성).
3. `admin/.env.local`의 `VITE_ADMIN_AUTH_MODE=server`, `cd admin && npm run dev` → `http://localhost:5174/admin/` 로그인. DevTools Network 탭을 열어 둔다.

시나리오(각각 Network에서 요청·응답 코드 확인)
- S1 목록: 검색어·시군구·출처·페이지 변경 → URL 반영 → 새로고침 유지. 없는 이름 검색 → 빈 화면 문구 확인(금지 문구 없음).
- S2 기존 단지 찾기 → 수동 등록: 실제 서울 주소로 주소 검색 → 후보 선택 → 지도 마커 드래그 → 중복 확인 → 판정별 화면 → 등록(선택값 비움) → 상세에서 "모름"·출처 "수동 등록"·`MANUAL-` 단지코드·등록 근거 확인.
- S3 중복 의심: 기존 K-apt 단지와 같은 도로명 주소·다른 이름으로 중복 확인 → `DUPLICATE_SUSPECTED` 후보 카드 → 일부만 체크 시 비활성 → 전부 체크 후 등록 → 상세 `sourceNote` 끝 `[중복 확인]` 줄, `matchingWarning` 표시(있으면).
- S4 적재 실패: DB에 PENDING `BASIC_INFO_NOT_FOUND` 아파트 결손이 있는 경우 그 단지명·주소로 중복 확인 → `KAPT_LOAD_FAILED` 화면·등록 비활성. 결손이 없으면 `ingest_gap`에서 조회해 사례를 고르고, 없으면 "사례 없음"으로 기록.
- S5 서버 검증 오류: DevTools에서 클라이언트 검증을 우회할 수 없으므로 법정동 불일치(주소 검색 후 법정동코드를 다른 동 코드로 바꿔 등록) → 법정동코드 칸 오류 + 검색 결과 코드 목록 확인. 좌표 범위는 입력 단계 차단 확인.
- S6 수정: S2 단지 수정에서 세대수 지우기·이름 변경 → PATCH 본문 확인(`null`, `sourceNote` 유지) → 상세 갱신·경고 표시. K-apt 단지 `/edit` 직접 진입 → 수정 불가 안내.
- S7 중복 제출: 등록·수정·전환 버튼 연타 → 요청 1건.
- S8 K-apt 보류: 보류 목록이 비어 있으면 빈 화면 확인. 항목이 있으면 전환 1건(확인창 문구·결과·목록에서 사라짐)과 별개 확정 1건. 없으면 "사례 없음"으로 기록.
- S9 권한: `UPDATE`/`DELETE`로 `admin_account_permission`에서 이 관리자의 `APARTMENT` 행을 지운 뒤 (a) 화면 유지 상태로 다른 단지 열기 → 화면 안 권한 없음, (b) 새로고침 → 메뉴 사라짐·403 화면. 끝나면 행을 되돌린다.
- S10 세션 만료: Redis에서 관리자 세션 키 삭제(또는 로그아웃 후 뒤로가기) → 다음 요청 401 → 로그인 이동·안내 1회.
- S11 실행 중 409: 가능하면 `POST /api/v1/admin/apartment/transactions/recollect`(콘솔에서 `fetch`, 몇 달 범위)로 적재를 시작한 직후 등록·전환을 시도 → `ADMIN_APARTMENT_INGEST_RUNNING` 안내·입력 유지. 공공데이터 키가 없어 재현이 어려우면 `apiErrors.test.ts` 결과로 갈음하고 미재현으로 기록.
- S12 실패·재시도: 백엔드를 끈 상태에서 목록 진입 → 실패 결과 + "다시 시도" → 백엔드 켠 뒤 다시 시도 성공.
- S13 225 진입 계약: 주소창에 Acceptance의 225 진입 URL 입력 → 미리 채움·문맥 안내 → 등록 → `/admin/transactions/unmatched?…&linkApartmentId=` 도착(225 화면은 아직 placeholder여도 URL 확인).
- (C) S14 병합: 병합 후보(예: 강서구 `11500`) → 미리보기 → 확인 → 실행 → 흡수 id 상세에서 병합 안내. 로컬 복제 DB에서만 한다(되돌리기 없음).
- (C) S15 이관: S2에서 만든 수동 단지를 같은 구 K-apt 단지로 미리보기 → 경고·단계 확인 → 실행 → 결과·수동 단지 상세 404 안내.

## Deferred

- 관리자 아파트 동기화 재실행 API와 `KAPT_LOAD_FAILED` "재시도" 버튼(R1).
- 법정동 이름 검색·필터(R2).
- 주소 검색 후보의 시군구·법정동 이름(R3), 보류 목록 후보 이름(R4), 관리자 id → 이름 표시(R5), API.md 표기 정정(R6).
- 작성 중인 폼을 떠날 때 경고(뒤로가기·세션 만료로 입력 손실).
- 화면 403 시 `auth/me`를 다시 불러 메뉴 권한을 갱신하는 처리(지금은 새로고침해야 메뉴가 바뀜, FE-035 소관).
- 이관 미완료 시 재연결 재시도 버튼 → 227에서 재연결 이력 화면과 함께.
- 컴포넌트·E2E 테스트 도구 도입(Ask First 5).
- 하네스에 `admin/` 레이어 정식 추가(에이전트·스킬 정의, 권장안 3).
- (묶음 C를 빼기로 하면) 병합·이관 화면 전체.
