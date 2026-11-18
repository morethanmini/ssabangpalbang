---
title: '아파트 수동 등록을 카카오 지도 장소 검색으로 간소화'
type: 'feature'
created: '2026-10-27'
status: 'done'
baseline_commit: 'a4755f4ab386885105316bb23c2f7cc504617316'
jira: 'S15P31F104-224 후속(이슈 번호 미정)'
context:
  - '_workspace/2026-10-27-place-search-register/00_input_request.md'
  - 'docs/review/spec-admin-apartment-web.md (224, done — 이 스펙이 등록 화면 배치·좌표 입력 방식만 바꾼다)'
  - 'docs/review/spec-admin-match-key-compare.md (같은 작업 트리에서 진행 중, 충돌 지점은 Code Map ⚠ 표시)'
  - 'docs/API.md "관리자 아파트 기준정보 API" 공통 정책(36388행~), 목록 조회(36446행~), 중복 확인(36593행~), 주소 좌표 검색(36696행~), 수동 등록(36753행~)'
  - 'admin/README.md "아파트 기준정보 (ADMIN-FE-001)"'
---

<frozen-after-approval reason="human-owned intent — do not modify unless human renegotiates">

## Intent

**Problem:** 지금 수동 등록은 관리자가 단지명·주소·법정동코드·시군구·법정동 이름·위도·경도·등록 근거를 거의 직접 채워야 하고, 좌표는 관리자가
알 방법이 없어 주소 검색 후보를 고르거나 지도를 찍어야 한다. K-apt에는 없어도 카카오 지도에는 대부분 있는 단지인데, 지도에서 이름으로 찾아
누르는 것만으로 등록할 수 없어 입력이 많고 실수가 생긴다.

**Approach:** 등록 화면 맨 위에 카카오 지도(웹 JavaScript SDK) 장소 검색창과 결과 목록·지도를 두고, 결과를 누르면 단지명·주소·법정동(코드·이름)·
시군구·좌표(핀)·등록 근거를 자동으로 채운 뒤(누를 때마다 덮어씀) 서버 중복 확인을 자동 실행한다. 채운 값은 모두 고칠 수 있고 선택 항목은 접어 둔다.
등록·중복 확인 API와 서버 검증은 그대로 쓰고(백엔드 변경 없음), SDK를 쓸 수 없으면 지금 등록 화면으로 그대로 동작한다.

## Boundaries & Constraints

**Always:**
- 범위는 `admin/`만이다. `backend/`·`frontend/`(Expo)·`ai/`·`infra/`는 바꾸지 않는다. REST 계약(`docs/API.md`)은 그대로다.
- admin 규칙(`admin/README.md`): Ant Design 6, `BRAND` 색, API는 `src/api/*.ts`의 `request()`만, 쿼리 키 `['admin','apartment',…]`, 변경 버튼 `useSingleFlight`.
- 카카오 지도 키는 Vite env **`VITE_KAKAO_MAP_APP_KEY`**(카카오 앱의 JavaScript 키)로만 받는다. `admin/.env.example`에는 이름과 설명만 둔다.
- SDK는 등록 화면에 들어올 때만 동적으로 불러온다(`index.html`에 넣지 않음):
  `https://dapi.kakao.com/v2/maps/sdk.js?appkey={키}&libraries=services&autoload=false` → `kakao.maps.load(cb)`. 한 번 성공하면 같은 탭에서 다시 받지 않는다.
- 카카오 SDK 좌표는 `x`=경도, `y`=위도(문자열)다. 폼에는 `latitude = Number(y)`, `longitude = Number(x)`, 지도는 `new kakao.maps.LatLng(위도, 경도)`.
  소수 7자리로 반올림한다(기존 Leaflet 지도와 같음).
- 결과 클릭(같은 결과 다시 클릭 포함)마다 **덮어쓰는 칸**은 정확히 다음 8개이고, 관리자가 고쳤는지와 관계없이 그 장소 값으로 바꾼다:
  `name`, `address`, `legalDongCode`, `districtName`, `dongName`, `latitude`, `longitude`, `sourceNote`.
  **건드리지 않는 칸:** `householdCount`, `completionYearMonth`, `parkingSpaceCount`. 장소에서 값을 얻지 못한 칸(법정동 등)은 이전 장소 값을 남기지 않고 빈 값으로 바꾼다.
- 덮어쓴 직후 이전 중복 확인 결과·별개 확인 체크·상단 등록 오류를 지우고 서버 중복 확인(`POST …/duplicate-check`)을 자동 실행한다. 판정 표시·등록 게이트
  규칙(`registrationGate`: `DUPLICATE_SUSPECTED`는 후보 전부 확인 체크, `KAPT_LOAD_FAILED`는 항상 차단, 입력이 바뀌면 다시 확인)은 224 그대로다.
- `address`에는 도로명 주소(`road_address_name`)를 우선 넣고 없으면 지번(`address_name`)을 넣는다(중복 확인 도로명 키 때문, 224 Design Notes와 같음).
  지번 주소는 화면에 참고로만 보여 주고 요청에 싣지 않는다(등록 API에 지번 필드가 없다).
- 법정동코드는 SDK `Geocoder.addressSearch(위 address 값)` 결과의 `address.b_code`, 법정동 이름은 같은 결과의 `address.region_3depth_name`(법정동)을 쓴다.
  `region_3depth_h_name`(행정동)은 쓰지 않는다. 서버가 등록 때 같은 주소 문자열을 카카오 주소 검색으로 다시 찾아 `b_code`를 비교하므로 출처를 맞춘다.
- 다른 화면의 지도(상세·수정·227 연결 상세·225·이관 등)와 `CoordinateMap`(Leaflet+OSM) 계약은 바꾸지 않는다(Ask First 2 권장안).
- SDK 키가 없거나 불러오기에 실패하면 화면이 깨지지 않고 지금(224) 등록 화면 그대로 동작한다: 기존 단지 찾기 카드, 주소 검색, Leaflet 지도와 위도·경도 입력칸.
- 225·227·목록에서 오는 진입·복귀 계약(`registerLink.ts`: `name`·`address`·`legalDongCode`·`dongName`·`aptSeq`·`returnTo` → `linkApartmentId`)은 그대로다.
- 카카오 지도 로고·저작권 표기는 SDK가 그리는 그대로 두고 가리거나 숨기지 않는다. 결과 목록에 "카카오맵 검색 결과"임을 밝히고 장소마다 카카오맵 링크(`place_url`, 새 탭)를 둔다.
- 순수 로직(결과 정리·덮어쓰기 값·등록 근거·검색어·등록됨 판단·법정동 고르기·SDK URL/키)은 `.ts`로 빼서 vitest 단위 테스트한다. 새 테스트 도구는 들이지 않는다.

**Ask First:**

> 2026-10-27 결정(사용자: "스펙 쓰고 바로 구현", 권장안 채택): 1 별도 직접 입력 모드 없음 — 모든 칸 수정 가능, 서버 주소 검색 버튼 유지, 핀 없을 때 지도 클릭으로 지정, SDK 실패 시에만 기존 224 화면, '기존 단지 찾기' 카드는 '이미 등록됨' 표시·중복 확인 후보로 대체. 2 다른 화면 지도는 Leaflet 유지. 3 서울 밖 결과는 회색으로 맨 뒤, 선택 불가. 4~6은 발생 시 멈추고 확인.

> 아래 1~3은 승인 때 사용자가 고른다(권장안 기본). 4~6은 구현 중 생기면 멈추고 묻는다.

1. **직접 입력 경로(권장안):** 별도 "직접 입력" 모드 전환은 두지 않는다. SDK가 동작하면 새 배치 안에서 모든 칸을 직접 고칠 수 있고, 주소 칸의
   "주소 검색"(서버 지오코딩) 버튼도 그대로 두며, 핀이 없을 때는 지도를 눌러 핀을 놓을 수 있다(카카오 지도에 없는 신축 대응). SDK를 못 쓸 때만 224 화면
   전체(기존 단지 찾기 카드·Leaflet 지도·위도/경도 칸)로 동작한다. "1. 기존 단지 찾기" 카드는 새 배치에서 빼고 결과 목록의 "이미 등록됨" 표시와 자동 중복
   확인 후보("이 단지 사용")로 대신한다. 대안: 새 배치에도 기존 단지 찾기 카드를 접어서 남김.
2. **다른 화면 지도(권장안: 유지):** 상세·수정·227·225·이관은 Leaflet+OSM 그대로(키 없는 환경·도메인 미등록 환경에서도 동작). 수정 화면까지 카카오로 바꾸려면 별도 스펙.
3. **서울 밖 결과(권장안: 선택 불가):** 검색 범위를 서울 경계 사각형으로 제한하고, 그래도 섞여 나오는 서울 밖 결과(부천·성남 등 경계 지역)는 목록 끝에
   "서울 밖" 태그와 함께 흐리게 보여 주고 고를 수 없게 한다(서비스·실거래 수집 대상이 서울 25개 구). 대안: 경고만 하고 허용.
4. 실제 SDK 동작이 이 스펙과 다를 때(예: 도메인 미등록인데 스크립트 `onerror`도 검색 `ERROR`도 나지 않고 빈 지도만 보임, `addressSearch` 결과에 `b_code`가 없음,
   `keywordSearch`가 `bounds` 옵션을 무시함). 화면에서 임의로 우회하지 말고 관찰한 동작을 적어 멈춘다.
5. 새 npm 의존성(예: `react-kakao-maps-sdk`, `kakao.maps.d.ts`)이 필요해 보일 때. 기본안은 의존성 없이 쓰는 API만 로컬 타입으로 선언한다.
6. 백엔드 변경이 필요해 보일 때(예: "이미 등록됨" 판단을 위한 일괄 조회 API, 지오코딩 응답에 이름 필드 추가). 기본안은 백엔드 변경 없음.

**Never:**
- 카카오 키를 콘솔·화면 메시지·로그·테스트 픽스처·커밋에 넣지 않는다(`admin/.env.local`은 커밋 금지, 스크립트 URL을 `console`에 찍지 않음). 실패 안내에는 env 이름과 현재 주소(origin)만 쓴다.
- 결과를 자동으로 고르거나(첫 결과 자동 선택 금지) 자동으로 등록하지 않는다. 등록은 [등록] 버튼으로만 한다.
- 검색 결과마다 서버 중복 확인을 부르지 않는다(중복 확인은 고른 장소 1건에만). "이미 등록됨"은 판정이 아니라 참고 표시다.
- `CoordinateMap`/`CoordinateMapView`의 props·동작, `registerLink.ts`의 함수 시그니처, `src/api/apartments.ts`, `ApartmentEditPage`의 폼 배치를 바꾸지 않는다.
- 이름 검색 실패·`NO_CANDIDATE`를 "미등재", "K-apt에 없는 단지", "등재되지 않음"으로 확정하는 문구를 쓰지 않는다(`copy.test.ts` 금지어).
- 선택 항목을 0·빈 문자열로 보내지 않는다(비우면 `null`, 224 그대로). 카카오 로고·저작권 영역을 CSS로 가리지 않는다.

## I/O & Edge-Case Matrix

| Scenario | Input / State | Expected Output / Behavior | Error Handling |
|---|---|---|---|
| 키 없음 | `VITE_KAKAO_MAP_APP_KEY` 비었거나 공백 | 스크립트 요청 없음. 맨 위 info 안내 "카카오 지도 키(VITE_KAKAO_MAP_APP_KEY)가 없어 지도 검색 없이 등록해요." + 224 등록 화면 그대로(기존 단지 찾기·주소 검색·Leaflet·위도/경도 칸) | — |
| SDK 로딩 중 | 키 있음, 스크립트 받는 중 | 검색 카드 자리에 스켈레톤, 아래 폼은 새 배치(선택 항목 접힘·좌표 칸 숨김)로 바로 입력 가능 | — |
| SDK 로드 실패 | 스크립트 `onerror`, 10초 안에 `kakao.maps.load` 콜백 없음, 로드 뒤 `window.kakao.maps.services` 없음 | warning 안내 "카카오 지도를 불러오지 못했어요. 네트워크, JavaScript 키, 카카오 콘솔 사이트 도메인 등록(지금 주소: {origin})을 확인해 주세요." + [다시 시도], 화면은 224 배치로 전환. 이미 입력한 폼 값은 유지 | [다시 시도]는 실패한 `<script>`를 지우고 다시 불러옴. 성공하면 새 배치로 |
| 도메인 미등록 | 키는 맞고 현재 origin이 콘솔 Web 플랫폼에 없음 | 스크립트 실패면 위 행, 스크립트는 받았는데 검색이 `Status.ERROR`면 아래 "검색 실패" 행(문구에 도메인 등록 확인 포함) | 둘 다 아니면 Ask First 4 |
| 첫 화면(일반 진입) | `/apartments/new`, prefill 없음, SDK 준비됨 | 맨 위 "지도에서 단지 찾기" 카드: 검색창(빈 값, placeholder "아파트 이름으로 찾기 (예: 역삼 래미안)") → 아래 왼쪽 결과 목록(비어 있음 안내) + 오른쪽 카카오 지도(서울시청 중심, level 8). 그 아래 등록 정보 폼, 접힌 "선택 항목", 중복 확인 패널(미확인), 등록 바(비활성) | — |
| 검색 실행 | 검색어 "개포 자이" Enter 또는 [검색] | `places.keywordSearch('개포 자이', cb, { bounds: 서울 경계, size: 15 })` 1회. 결과를 `arrangePlaces`로 정리: 서울 안 아파트 → 서울 안 주거시설(오피스텔·주상복합 등) → 서울 안 그 밖 → 서울 밖(선택 불가) 순, 같은 무리 안은 카카오 순서 유지. 지도에 결과 마커, 모든 결과가 보이게 `setBounds` | 공백만이면 검색하지 않음. 100자 초과 입력 막음 |
| 검색 결과 없음 | `Status.ZERO_RESULT` | "검색 결과가 없어요. 동 이름을 붙이거나 다른 표기로 찾아 보세요. 지도에 없는 신축이면 아래 칸을 직접 채우고 지도를 눌러 위치를 정해 주세요." 기존 마커 지움 | "미등재" 류 문구 금지 |
| 검색 실패 | `Status.ERROR` | "장소 검색에 실패했어요. 잠시 뒤 다시 시도하거나 카카오 콘솔 사이트 도메인 등록(지금 주소: {origin})을 확인해 주세요." + [다시 시도](같은 검색어) | 폼 입력 유지 |
| 결과 행 표시 | 장소 1건 | 단지명(굵게), 분류 태그(아파트=초록 계열 `BRAND`, 그 밖은 마지막 분류명 회색), 도로명 주소(없으면 지번), "카카오맵" 새 탭 링크, 등록됨 표시(아래 행). 서울 밖은 "서울 밖" 태그+흐림+클릭 불가 | — |
| 이미 등록됨 표시 | 서울 안·도로명 주소 있는 결과마다 | `searchApartments({ keyword: 시도 뗀 도로명 주소, page: 0, size: 5 })`(결과 15건이면 최대 15회, `useQueries`, staleTime 60초). 응답 항목 중 `addressMatchKey`가 같고 정제 단지명도 같으면 "이미 등록됨", 주소만 같으면 "같은 주소 단지 있음" 태그 + 항목마다 `#id 이름` 상세 링크(새 탭)·[이 단지 사용](최대 2개, 나머지는 "+N") | 조회 실패·로딩·도로명 없음 → 표시 없음(오류 안내 없음, 중복 확인이 최종 판단) |
| 이 단지 사용(등록됨 표시) | [이 단지 사용] | 224 `chooseExisting`과 같음: `returnTo` 있으면 `buildReturnUrl(returnTo, id)`, 없으면 `/apartments/{id}` | — |
| 결과 클릭 | 아래 픽스처 장소 P1 클릭(또는 지도 마커 클릭) | 행 로딩 표시 → `Geocoder.addressSearch('서울 강남구 개포로 310')` → 폼 덮어쓰기: `name='개포자이프레지던스'`, `address='서울 강남구 개포로 310'`, `legalDongCode='1168010300'`, `districtName='강남구'`, `dongName='개포동'`, `latitude=37.4797`, `longitude=127.0612`, `sourceNote='카카오맵: 개포자이프레지던스 (http://place.map.kakao.com/8238425)'`. 세대수·준공 연월·주차는 그대로. 지번 참고 줄 "지번: 서울 강남구 개포동 189". 지도 `panTo` + level 3, 선택 핀(BRAND 색, 드래그 가능) | — |
| 결과 클릭 뒤 중복 확인 | 위 덮어쓰기 완료 | 이전 판정·별개 체크·상단 등록 오류 지움 → `POST …/duplicate-check {name,address,legalDongCode}` 자동 1회 → 판정 패널 갱신(224 표시 그대로) | 400 필드 오류는 해당 칸 오류(스크롤 안 함), 그 밖 실패는 패널 오류 + [다시 확인] |
| 수정 후 같은/다른 결과 다시 클릭 | 관리자가 단지명을 "개포자이"로, 등록 근거를 고침, 세대수 1000 입력 → P1 또는 P2 다시 클릭 | 8개 칸은 그 장소 값으로 다시 바뀜(관리자 수정 사라짐), 세대수 1000은 그대로, 중복 확인 다시 자동 실행 | — |
| 빠른 연속 클릭 | P1 클릭 직후(지오코딩·중복 확인 끝나기 전) P2 클릭 | 마지막 클릭(P2)의 값·판정만 반영. P1의 늦은 지오코딩·중복 확인 응답은 버림 | 진행 중 확인이 있어도 P2 확인은 보냄(224 `isPending`이면 무시하던 처리를 자동 실행에는 적용하지 않음) |
| 법정동 찾기 실패 | `addressSearch`가 `ZERO_RESULT`/`ERROR`이거나 `b_code` 없음 | `coord2RegionCode(경도, 위도)`의 `region_type='B'` 결과로 코드·이름. 그것도 없으면 `legalDongCode`·`dongName`을 빈 값으로(시군구는 주소에서 추정 `deriveRegionNames`) + 법정동코드 칸 아래 "법정동을 찾지 못했어요. 직접 입력하거나 '주소 검색'을 눌러 주세요." 중복 확인은 검증에서 멈춤(요청 안 보냄, 패널 미확인) | — |
| 도로명 없는 장소 | `road_address_name=''` | `address`=지번, 지번 참고 줄 없음, 주소 칸 아래 "도로명 주소가 없어 중복 확인이 단지명으로만 기존 단지를 찾아요." | — |
| 핀 드래그 | 선택 핀을 끌어 놓음 | `latitude`·`longitude`만 바뀜(다른 칸·중복 확인 결과 그대로, 좌표는 확인 키가 아님). 지도 아래 "위도 37.4801234 · 경도 127.0609876" 표시 | 범위 밖이면 등록 바 "좌표를 범위 안으로 지정해 주세요." |
| 핀 없이 지도 클릭 | 좌표가 비어 있음(prefill만 있는 225 진입 등) | 누른 자리에 선택 핀을 놓고 좌표 채움. 좌표가 있으면 지도 클릭은 핀을 옮기지 않음(드래그로만) | — |
| 주소 검색 버튼(서버) | 새 배치에서 주소를 고쳐 "주소 검색" → 후보 선택 | 224 그대로 `address`·`legalDongCode`·좌표·시군구/법정동 채움, 카카오 지도 핀이 그 좌표로 이동 | 503 안내 224 그대로 |
| 선택 항목 | 처음 진입 | "선택 항목 (세대수·준공 연월·주차 대수) — 모르면 비워 두세요" 접힘. 비운 채 등록하면 세 값 `null` | 제출 검증·서버 400이 이 세 칸 중 하나면 자동으로 펼친 뒤 그 칸으로 스크롤 |
| 판정 `NO_CANDIDATE` | 자동 확인 결과 | 224 안내 + 설명 끝에 "K-apt 등록 여부는 확정할 수 없어요." 등록 바 "확인을 마쳤어요. 등록할 수 있어요." → [등록]만 누르면 됨 | — |
| 판정 `DUPLICATE_SUSPECTED` | 후보 1개 이상 | 224 그대로(후보 카드·"이 단지 사용"·"별개 단지임을 확인" 전부 체크해야 등록) | — |
| 판정 `KAPT_LOAD_FAILED` | 적재 실패 결손 | 224 그대로(등록 비활성, 동기화 재실행 안내) | — |
| 등록 성공 | 게이트 READY, [등록] | 224 그대로 `POST …/apartments`(지번·장소 id 등 추가 필드 없음, 선택값 비우면 `null`). 225/227 진입이면 결과 창 → `returnTo?…&linkApartmentId={id}`, 아니면 상세 | — |
| 등록 400 법정동 불일치 | `APARTMENT_LEGAL_DONG_MISMATCH`(좌표 기반 법정동을 썼거나 관리자가 주소·코드를 고친 경우) | 224 그대로 법정동코드 칸에 사유 + `geocodedLegalDongCodes` 목록, 스크롤 | 자동 교정하지 않음 |
| 등록 409·503 | `APARTMENT_DUPLICATE_SUSPECTED`·`APARTMENT_KAPT_LOAD_FAILED`·`ADMIN_APARTMENT_INGEST_RUNNING`·`APARTMENT_GEOCODING_UNAVAILABLE` | 224 그대로 | 입력 유지 |
| 225에서 진입 | `/apartments/new?returnTo=%2Ftransactions%2Funmatched%3FaptSeq%3D11680-9999&name=역삼미등록빌&address=강남구%20역삼로%20314&legalDongCode=1168010100&dongName=역삼동&aptSeq=11680-9999` | 상단 문맥 안내(224 그대로), 폼에 prefill(224 그대로), 검색창 값 "역삼동 역삼미등록빌"로 SDK 준비 직후 검색 1회 자동 실행(결과 자동 선택 없음). 결과를 고르면 prefill 값도 8개 칸 규칙대로 덮어씀 | SDK 실패면 224 화면(기존 단지 찾기 검색어=이름) |
| 227·목록에서 진입 | 227 `buildApartmentRegisterUrl({name: aptNm, dongName: umdNm, …}, relinkUrl)`, 목록 "수동 등록 전 확인" `{ name: keyword }` | 같은 규칙으로 검색어 만들어 자동 검색 | name 없고 address만 있으면 address로, 둘 다 없으면 자동 검색 안 함 |
| 등록 뒤 화면 | `created` 상태 | 검색창·결과 클릭·핀 드래그 비활성 | — |

픽스처(단위 테스트·위 표 공통, 값은 예시):
- P1 `{ id:'8238425', place_name:'개포자이프레지던스', category_name:'부동산 > 주거시설 > 아파트', address_name:'서울 강남구 개포동 189', road_address_name:'서울 강남구 개포로 310', x:'127.0612', y:'37.4797', place_url:'http://place.map.kakao.com/8238425' }`
- P1 지오코딩 `[{ address_name:'서울 강남구 개포로 310', address:{ address_name:'서울 강남구 개포동 189', b_code:'1168010300', region_1depth_name:'서울', region_2depth_name:'강남구', region_3depth_name:'개포동', region_3depth_h_name:'개포1동' }, road_address:{ address_name:'서울 강남구 개포로 310' } }]`

</frozen-after-approval>

## Code Map

관리자 웹 (`admin/`). ⚠ = 같은 작업 트리에서 227 매칭 키 비교 작업(`docs/review/spec-admin-match-key-compare.md`)이 수정 중인 파일. 이 기능은 그 작업 커밋 뒤에 시작한다.

기존(확인함):
- `admin/src/pages/apartments/ApartmentRegisterPage.tsx` -- 화면 배치·모드 결정(SDK 준비/실패), 결과 선택 처리(지오코딩 → 덮어쓰기 → 확인 상태 초기화 → 자동 중복 확인, 선택 순번으로 늦은 응답 버림), `runCheck`에 자동 실행 옵션(스크롤 안 함, 진행 중이어도 보냄), 선택 항목 펼침 상태, `FindExistingCard`는 실패 모드에서만. 227 작업과 겹치지 않음
- `admin/src/pages/apartments/ManualApartmentForm.tsx` -- `variant?: 'standard' | 'placeSearch'`(기본 `standard` = 지금 그대로, 수정 화면 영향 없음). `placeSearch`: 좌표 카드 대신 `latitude`·`longitude` 숨은 `Form.Item`(검증 유지), 선택 정보 카드를 `Collapse`(`forceRender`, 펼침 상태는 부모가 제어)로, 주소 아래 지번 참고 줄·도로명 없음 안내·법정동 못 찾음 안내 자리(`addressNote?: ReactNode`, `legalDongNote?: ReactNode`)
- `admin/src/pages/apartments/AddressGeocodeField.tsx` -- 변경 없음(두 배치 모두 그대로 사용)
- `admin/src/pages/apartments/DuplicateCheckPanel.tsx` -- 선택 prop `notCheckedText?: string`만 추가(새 배치 문구). 그 밖 변경 없음
- `admin/src/pages/apartments/apartmentForm.ts`, `apartmentForm.test.ts` -- `OPTIONAL_FIELDS`(`householdCount`·`completionYearMonth`·`parkingSpaceCount`) 상수와 `hasOptionalFieldError(names)` 추가. 기존 함수 변경 없음
- `admin/src/pages/apartments/copy.ts`, `copy.test.ts` -- `PLACE_SEARCH_COPY`(Contracts 문구), `DUPLICATE_CHECK_COPY.notCheckedPlace`, `VERDICT_COPY.NO_CANDIDATE.description` 끝에 "K-apt 등록 여부는 확정할 수 없어요." 추가(이 상수는 등록 화면 패널만 씀 — 225는 자기 `unmatched/copy.ts` 사용)
- `admin/src/pages/apartments/regionNames.ts` -- 변경 없음(`deriveRegionNames`를 법정동 못 찾을 때 시군구 추정에 재사용)
- `admin/src/pages/apartments/registerLink.ts` -- 변경 없음(`ApartmentRegisterPrefill` 타입만 import)
- `admin/src/constants/seoulDistricts.ts` -- 변경 없음(`findSeoulDistrictName` 재사용)
- `admin/src/api/apartments.ts` ⚠ -- **변경 없음.** `searchApartments`·`apartmentKeys.list`·`AdminApartmentListItem`의 기존 필드(`id`,`name`,`address`)만 쓴다. 227 작업이 optional `linked*` 필드를 더하는 중이라 충돌 없음
- `admin/src/components/apartment/CoordinateMap.tsx`, `CoordinateMapView.tsx` -- 변경 없음(실패 모드 등록 화면·상세·수정·227·225·이관이 계속 사용)
- `admin/src/vite-env.d.ts` -- `readonly VITE_KAKAO_MAP_APP_KEY?: string` 추가
- `admin/.env.example` -- `VITE_KAKAO_MAP_APP_KEY=`(빈 값)와 설명 주석 추가
- `admin/README.md` ⚠ -- 227 작업이 "매칭 검수·재연결"·"아파트 기준정보" 절을 고치는 중. 이 기능은 같은 파일의 실행 절(env 표), "아파트 기준정보 > 화면 주소" 표 `/apartments/new` 행, "지도"·"로컬 확인" 절을 고친다. 227 작업 커밋 뒤 편집해 충돌을 피한다
- `admin/src/pages/apartments/ApartmentListPage.tsx` ⚠, `ApartmentDetailPage.tsx` ⚠ -- **변경 없음**(목록 "수동 등록 전 확인" 버튼의 `buildApartmentRegisterUrl({ name })` 진입만 이 기능이 받는다)
- `admin/src/pages/transactions/unmatched/groupSummary.ts` ⚠ (`registerPrefill`), `transactions/matches/LinkComparePanel.tsx` ⚠·`RelinkPage.tsx` -- **변경 없음.** 이들이 만든 prefill(`name`=원문 단지명, `dongName`=원문 법정동)을 등록 화면이 `parseApartmentRegisterParams`로 읽어 검색어를 만든다

신규:
- `admin/src/components/apartment/kakao/kakaoTypes.ts` (신규) -- 쓰는 SDK API만 최소 타입 선언(`maps.load`, `Map`, `LatLng`, `LatLngBounds`, `Marker`, `MarkerImage`, `Size`, `event.addListener/removeListener`, `services.Places.keywordSearch`, `services.Geocoder.addressSearch/coord2RegionCode`, `services.Status`, 결과 타입 `KakaoPlace`·`KakaoAddressResult`·`KakaoRegionResult`). `window.kakao` 전역 선언
- `admin/src/components/apartment/kakao/kakaoMapsLoader.ts`, `kakaoMapsLoader.test.ts` (신규) -- 키 읽기·SDK URL·지연 로드(단일 Promise, 10초 시간 제한, 실패 사유, 재시도)
- `admin/src/components/apartment/kakao/useKakaoMaps.ts` (신규) -- `{ status: 'loading'|'ready'|'no-key'|'failed', kakao, failure, retry }` 훅
- `admin/src/pages/apartments/placeSearch.ts`, `placeSearch.test.ts` (신규) -- 순수 로직(Contracts "순수 함수")
- `admin/src/pages/apartments/kakaoPlaces.ts` (신규) -- SDK 콜백을 Promise로 감싼 얇은 함수 `searchPlaces`, `resolveLegalDong`(SDK 호출 + `placeSearch.ts` 함수 조합, 단위 테스트 대상 아님)
- `admin/src/pages/apartments/KakaoPlaceMap.tsx` (신규) -- 카카오 지도: 결과 마커, 선택 핀(드래그·핀 없을 때 클릭 배치), 외부 좌표 변경 따라가기, `relayout`
- `admin/src/pages/apartments/PlaceSearchPanel.tsx` (신규) -- 검색창·결과 목록(분류·서울 밖·등록됨 표시)·지도 묶음 카드

백엔드: 변경 없음. 등록 검증 근거 확인함 — `backend/src/main/java/com/ssafy/ssabangpalbang/apartment/admin/AdminApartmentService.java`(`register` → `geocodingService.verifyLegalDong(address, legalDongCode)`, 좌표 범위 33.0~38.7·124.5~131.9), `AdminGeocodingService.java`(카카오 주소 검색 결과 중 하나의 `b_code`가 같으면 통과, 결과 0건이면 검사 생략), `apartment/dataload/client/KakaoGeocodingClient.java`(`x`→경도, `y`→위도, `address.b_code`).

## Contracts

REST·Kafka·DB: **변경 없음.** 등록 요청 본문은 224와 같다(지번 주소·카카오 장소 id·URL은 별도 필드로 보내지 않고, URL은 `sourceNote` 문자열 안에만 들어간다).

### 환경 변수(admin, 빌드 시 주입)

| 이름 | 값 | 설명 |
|---|---|---|
| `VITE_KAKAO_MAP_APP_KEY` | 카카오 앱 **JavaScript 키** | 비었거나 없으면 SDK를 부르지 않고 224 등록 화면으로 동작. 브라우저 번들에 들어가는 공개 키라 카카오 콘솔의 Web 플랫폼 사이트 도메인으로 사용처를 제한한다. 백엔드 `KAKAO_REST_API_KEY`(REST 키)와 다른 키다 |

카카오 콘솔(같은 앱) Web 플랫폼 사이트 도메인: `http://localhost:5174`(개발), `https://ssabangpalbang.kr`(운영, `/admin/` 경로는 도메인 등록과 무관).

### SDK 사용 계약(frontend-dev)

- 로드: `https://dapi.kakao.com/v2/maps/sdk.js?appkey=${encodeURIComponent(key)}&libraries=services&autoload=false`, `<script async>`를 `document.head`에 1개만.
  `onload` → `window.kakao.maps.load(resolve)`. 실패 사유 `KakaoLoadFailure = 'NO_KEY' | 'SCRIPT_ERROR' | 'TIMEOUT' | 'SDK_MISSING'`(로드 뒤 `kakao.maps.services` 없음).
  시간 제한 10초. 실패하면 캐시한 Promise를 버리고 스크립트 태그를 지워 `retry()`가 처음부터 다시 받게 한다.
- 장소 검색: `new kakao.maps.services.Places().keywordSearch(keyword, cb, { bounds: SEOUL_BOUNDS, size: 15 })`, 첫 페이지만(최대 15건).
  `SEOUL_BOUNDS = new LatLngBounds(new LatLng(37.4133, 126.7341), new LatLng(37.7151, 127.2693))`.
  `cb(data: KakaoPlace[], status, pagination)`, `status`는 `OK`·`ZERO_RESULT`·`ERROR`.
  `KakaoPlace`에서 쓰는 필드: `id`, `place_name`, `category_name`, `address_name`(지번), `road_address_name`(빈 문자열 가능), `x`(경도 문자열), `y`(위도 문자열), `place_url`.
- 법정동: `new kakao.maps.services.Geocoder().addressSearch(address, cb)` → `KakaoAddressResult[]`의 `address.b_code`·`address.region_2depth_name`·`address.region_3depth_name`·`address.address_name`(`address`는 null 가능).
  대체: `coord2RegionCode(경도, 위도, cb)` → `KakaoRegionResult[]`에서 `region_type === 'B'`인 항목의 `code`·`region_2depth_name`·`region_3depth_name`.
- 지도: `new kakao.maps.Map(el, { center: new LatLng(37.5665, 126.978), level: 8 })`. 결과 마커는 기본 `Marker`(클릭 → 선택), 선택 핀은 `BRAND.primary` 색 SVG data URL `MarkerImage`,
  `draggable: !readOnly`, `zIndex` 결과 마커보다 큼. `dragend` → `getPosition().getLat()/getLng()` 반올림 7자리. 컨테이너 크기가 바뀌거나 처음 보일 때 `map.relayout()`.

### 순수 함수(`admin/src/pages/apartments/placeSearch.ts`)

```ts
export type PlaceKind = 'APARTMENT' | 'RESIDENTIAL' | 'OTHER';
export interface ArrangedPlace { place: KakaoPlace; kind: PlaceKind; categoryLabel: string; seoul: boolean; selectable: boolean }
export const PLACE_OVERWRITE_FIELDS = ['name','address','legalDongCode','districtName','dongName','latitude','longitude','sourceNote'] as const;
export const SEARCH_KEYWORD_MAX = 100;

isSeoulAddress(address: string | null | undefined): boolean          // /^서울(특별시)?(\s|$)/
classifyPlace(categoryName: string): { kind: PlaceKind; label: string } // '>'로 나눈 조각: '아파트' 포함 → APARTMENT(label '아파트'),
                                                                         // '주거시설' 또는 /오피스텔|주상복합|빌라|연립|다세대|도시형생활주택/ → RESIDENTIAL(label 마지막 조각), 그 밖 OTHER(label 마지막 조각, 없으면 '기타')
arrangePlaces(places: KakaoPlace[]): ArrangedPlace[]                  // 서울 APARTMENT → 서울 RESIDENTIAL → 서울 OTHER → 서울 밖(selectable=false), 무리 안 원래 순서(안정 정렬)
                                                                         // 서울 판정은 road_address_name, 비면 address_name
placeSearchKeyword(prefill: ApartmentRegisterPrefill): string | null  // name 있으면: dongName이 있고 name에 포함되지 않으면 `${dongName} ${name}`, 아니면 name
                                                                         // name 없으면 address, 둘 다 없으면 null. 연속 공백 1칸, 앞뒤 공백 제거, 100자 자름
placeAddress(place): string                                            // road_address_name.trim() || address_name.trim()
buildPlaceSourceNote(place): string                                    // `카카오맵: ${place_name.trim()} (${place_url})`, 500자 넘으면 이름을 잘라 500자 이하
pickLegalDong(results: KakaoAddressResult[], place: KakaoPlace): LegalDongPick | null
  // LegalDongPick = { code: string; districtName: string | null; dongName: string | null }
  // address?.b_code가 /^[0-9]{10}$/인 결과만. address.address_name(공백 정리)이 place.address_name과 같은 것을 우선, 없으면 첫 결과
  // districtName = findSeoulDistrictName(code.slice(0,5)) ?? address.region_2depth_name ?? null, dongName = address.region_3depth_name || null
legalDongFromRegions(results: KakaoRegionResult[]): LegalDongPick | null // region_type 'B'이고 code가 10자리 숫자인 첫 항목
placeFillValues(place, legalDong: LegalDongPick | null): Pick<ApartmentFormValues, typeof PLACE_OVERWRITE_FIELDS[number]>
  // name = place_name.trim().slice(0, 200), address = placeAddress, legalDongCode = legalDong?.code ?? '',
  // districtName = legalDong?.districtName ?? deriveRegionNames({legalDongCode:null, jibunAddress: address_name, roadAddress: road_address_name}).districtName ?? '',
  // dongName = legalDong?.dongName ?? '', latitude = round7(Number(y)), longitude = round7(Number(x)) (숫자가 아니면 null), sourceNote = buildPlaceSourceNote
applyPlaceFill(current: ApartmentFormValues, fill): ApartmentFormValues // PLACE_OVERWRITE_FIELDS만 바꾸고 나머지(선택 항목) 유지
registeredLookupKeyword(place): string | null                          // 서울이고 road_address_name 있을 때 시도 토큰(서울·서울특별시) 뗀 값, 아니면 null
addressMatchKey(address: string | null | undefined): string | null     // 시도 토큰 뗀 뒤 첫 /(구|군|시)$/ 토큰(없으면 ''), 첫 /(로|길)$/ 토큰과 바로 다음 /^[0-9]+(-[0-9]+)?$/ 토큰 → `${구}|${도로}|${번호}`. 도로·번호 없으면 null
hintNameKey(name: string): string                                      // 공백·괄호·'아파트' 제거 후 소문자(표시용 힌트, 매처 키 아님)
registeredMatches(place, items: Pick<AdminApartmentListItem,'id'|'name'|'address'>[]): { sameName: Item[]; sameAddressOnly: Item[] }
                                                                         // addressMatchKey가 같은 항목만, 그중 hintNameKey(place_name)과 같으면 sameName
```

`admin/src/components/apartment/kakao/kakaoMapsLoader.ts`:

```ts
export const KAKAO_LOAD_TIMEOUT_MS = 10_000;
readKakaoMapKey(env: { VITE_KAKAO_MAP_APP_KEY?: string }): string | null   // trim, 빈 값이면 null
kakaoSdkUrl(key: string): string                                         // 위 URL, key는 encodeURIComponent
loadKakaoMaps(): Promise<KakaoNamespace>                                 // 키 없음은 reject(KakaoLoadError('NO_KEY')), 같은 탭에서 한 번만 받음
resetKakaoMapsLoader(): void                                             // 실패 뒤 재시도·테스트용
```

### 화면 문구(`copy.ts` `PLACE_SEARCH_COPY`, 금지어 검사 대상)

- `title`: '지도에서 단지 찾기'
- `placeholder`: '아파트 이름으로 찾기 (예: 역삼 래미안)'
- `idle`: '단지 이름을 검색하고 결과를 누르면 아래 칸이 채워져요. 다시 누르면 고친 값도 그 장소 값으로 바뀌어요(선택 항목은 그대로).'
- `empty`: '검색 결과가 없어요. 동 이름을 붙이거나 다른 표기로 찾아 보세요. 지도에 없는 신축이면 아래 칸을 직접 채우고 지도를 눌러 위치를 정해 주세요.'
- `searchFailed(origin)`: `장소 검색에 실패했어요. 잠시 뒤 다시 시도하거나 카카오 콘솔 사이트 도메인 등록(지금 주소: ${origin})을 확인해 주세요.`
- `noKey`: '카카오 지도 키(VITE_KAKAO_MAP_APP_KEY)가 없어 지도 검색 없이 등록해요.'
- `loadFailed(origin)`: `카카오 지도를 불러오지 못했어요. 네트워크, JavaScript 키, 카카오 콘솔 사이트 도메인 등록(지금 주소: ${origin})을 확인해 주세요.`
- `outsideSeoul`: '서울 밖'
- `registered`: '이미 등록됨', `sameAddress`: '같은 주소 단지 있음'
- `source`: '카카오맵 검색 결과', `openKakao`: '카카오맵'
- `jibun(address)`: `지번: ${address} (참고, 저장하지 않아요)`
- `noRoadAddress`: '도로명 주소가 없어 중복 확인이 단지명으로만 기존 단지를 찾아요.'
- `legalDongNotFound`: "법정동을 찾지 못했어요. 직접 입력하거나 '주소 검색'을 눌러 주세요."
- `pinHint`: '핀을 끌어 위치를 고칠 수 있어요. 핀이 없으면 지도를 눌러 놓아 주세요.'
- `optionalTitle`: '선택 항목 (세대수·준공 연월·주차 대수) — 모르면 비워 두세요'
- `DUPLICATE_CHECK_COPY.notCheckedPlace`: '지도 검색 결과를 고르면 중복 확인을 자동으로 해요. 직접 입력했다면 이름·주소·법정동코드를 채운 뒤 "중복 확인"을 눌러 주세요.'

### 레이어별 맞출 곳

- frontend-dev(admin): 위 전부. backend-dev·ai-dev: 없음.
- 사용자: JavaScript 키를 `admin/.env.local`에 넣고, 콘솔 Web 플랫폼 도메인 등록(아래 Design Notes "사용자 준비").

## Tasks & Acceptance

**Execution:** (모두 227 매칭 키 비교 작업 커밋 뒤 시작. backend 작업 없음)
- [ ] [frontend] `admin/src/vite-env.d.ts`, `admin/.env.example` -- `VITE_KAKAO_MAP_APP_KEY` 타입·예시(빈 값, "카카오 앱 JavaScript 키. 비우면 지도 검색 없이 기존 등록 화면. 콘솔 Web 플랫폼에 http://localhost:5174 등록 필요" 주석)
- [ ] [frontend] `admin/src/components/apartment/kakao/kakaoTypes.ts` (신규) -- Code Map의 최소 타입. 새 npm 의존성 없음(Ask First 5)
- [ ] [frontend] `admin/src/components/apartment/kakao/kakaoMapsLoader.ts`, `kakaoMapsLoader.test.ts` (신규) -- Contracts 시그니처. 테스트는 `readKakaoMapKey`(undefined·''·'  '→null, ' abc '→'abc'), `kakaoSdkUrl`(정확한 URL, `libraries=services`, `autoload=false`, 키 인코딩)만. 로드 상태 기계는 수동 확인
- [ ] [frontend] `admin/src/components/apartment/kakao/useKakaoMaps.ts` (신규) -- 마운트 시 `loadKakaoMaps()`, 상태·실패 사유·`retry`(reset 후 다시 로드). 언마운트 뒤 setState 안 함
- [ ] [frontend] `admin/src/pages/apartments/placeSearch.ts`, `placeSearch.test.ts` (신규) -- Contracts 순수 함수. 테스트는 Acceptance의 구체 값 전부
- [ ] [frontend] `admin/src/pages/apartments/kakaoPlaces.ts` (신규) -- `searchPlaces(kakao, keyword): Promise<{status:'OK',places}|{status:'ZERO'}|{status:'ERROR'}>`(bounds·size 15), `resolveLegalDong(kakao, place): Promise<LegalDongPick|null>`(addressSearch(placeAddress) → `pickLegalDong`, null이면 coord2RegionCode → `legalDongFromRegions`, 콜백 예외·ERROR는 null)
- [ ] [frontend] `admin/src/pages/apartments/KakaoPlaceMap.tsx` (신규) -- props `{ kakao, places: ArrangedPlace[], selectedPlaceId, latitude, longitude, onPinMove?, onPlaceClick?, readOnly?, height=400 }`. 결과 바뀌면 마커 다시 그림·`setBounds`(선택 가능한 결과 기준), 선택 시 `panTo`+level 3, 외부 좌표 변경 시 핀 이동(화면 밖일 때만 이동), 핀 없을 때만 지도 클릭으로 `onPinMove`, 언마운트 시 마커·리스너 정리. 로고·저작권 영역을 덮는 요소 두지 않음
- [ ] [frontend] `admin/src/pages/apartments/PlaceSearchPanel.tsx` (신규) -- 카드 제목 `PLACE_SEARCH_COPY.title`·부제 `source`. `Input.Search`(maxLength 100), `initialKeyword`가 있으면 준비 직후 1회 자동 검색. 왼쪽 결과 목록(md 이상 2열, xs 세로), 행 클릭/마커 클릭 → `onSelect(place)`, 선택 중 행 `loading`, 선택된 행 `BRAND.softGreen`. 등록됨 표시는 `useQueries`(`apartmentKeys.list({ keyword, page:0, size:5 })`, `staleTime: 60_000`)·`registeredMatches`, [이 단지 사용] → `onUseExisting(id)`. `disabled`면 검색·클릭·드래그 막음
- [ ] [frontend] `admin/src/pages/apartments/ManualApartmentForm.tsx` -- `variant`·`optionalOpen`·`onOptionalOpenChange`·`addressNote`·`legalDongNote` 선택 props. `standard`는 지금 출력과 같아야 함(수정 화면 무변경)
- [ ] [frontend] `admin/src/pages/apartments/apartmentForm.ts`, `apartmentForm.test.ts` -- `OPTIONAL_FIELDS`, `hasOptionalFieldError`
- [ ] [frontend] `admin/src/pages/apartments/DuplicateCheckPanel.tsx` -- `notCheckedText?` prop
- [ ] [frontend] `admin/src/pages/apartments/ApartmentRegisterPage.tsx` -- `useKakaoMaps()` 결과로 배치 결정(`ready`·`loading` → 새 배치, `no-key`·`failed` → 224 배치 + 안내/재시도). 새 배치 순서: PageHeader → 문맥 안내 → `PlaceSearchPanel` → 폼(`variant="placeSearch"`) → 중복 확인 패널 → 등록 바. `onSelectPlace`: 선택 순번 증가 → `resolveLegalDong` → (최신 순번일 때만) `applyPlaceFill`로 `form.setFieldsValue`, 덮어쓴 칸 오류 지우고 `validateFields(PLACE_OVERWRITE_FIELDS)` → `setCheck(null)`·`setConfirmedIds(new Set())`·`setCandidatesChanged(false)`·`setFormError(null)` → `runCheck({ auto: true, seq })`(검증 실패면 요청 안 함, 응답이 최신 순번이 아니면 버림, 스크롤 안 함). 핀 이동은 `latitude`·`longitude`만 설정. 제출·서버 400 오류가 `OPTIONAL_FIELDS`면 선택 항목 펼친 뒤 스크롤. 검색어는 `placeSearchKeyword(prefill)`
- [ ] [frontend] `admin/src/pages/apartments/copy.ts`, `copy.test.ts` -- `PLACE_SEARCH_COPY`(함수형 문구는 테스트에서 'http://localhost:5174'로 생성해 금지어 검사에 포함), `notCheckedPlace`, `NO_CANDIDATE` 설명 추가 문구. 기존 단언(`'표기가 다르면 못 찾을 수 있어요'`) 유지
- [ ] [docs] `admin/README.md` ⚠ -- 실행 절에 `VITE_KAKAO_MAP_APP_KEY` 한 줄, "아파트 기준정보 > 화면 주소" `/apartments/new` 행을 "지도 장소 검색 → 자동 채움·자동 중복 확인 → 등록(키 없거나 SDK 실패 시 기존 단계)"로, "지도" 절에 "등록 화면만 카카오 지도 SDK(지연 로드, 키·도메인 필요, 로고·저작권 표기 유지), 나머지는 Leaflet" 추가, "로컬 확인"에 키·도메인 준비와 `127.0.0.1`로 열면 도메인 불일치로 실패함, "배포"에 운영 빌드 때 env 주입·CSP를 붙일 경우 카카오 도메인 허용 필요. 227 작업 커밋 뒤 편집

**Acceptance Criteria:**
- Given `readKakaoMapKey({ VITE_KAKAO_MAP_APP_KEY: '  ' })`, then `null`이고 `kakaoSdkUrl('ab c')`는 `https://dapi.kakao.com/v2/maps/sdk.js?appkey=ab%20c&libraries=services&autoload=false`다.
- Given P1·P1 지오코딩 픽스처, when `placeFillValues(P1, pickLegalDong(지오코딩, P1))`, then `{ name:'개포자이프레지던스', address:'서울 강남구 개포로 310', legalDongCode:'1168010300', districtName:'강남구', dongName:'개포동', latitude:37.4797, longitude:127.0612, sourceNote:'카카오맵: 개포자이프레지던스 (http://place.map.kakao.com/8238425)' }`이다(`dongName`은 `개포1동`이 아님).
- Given 현재 값 `{ name:'개포자이', sourceNote:'직접 씀', householdCount:1000, completionYearMonth:'2023-02', parkingSpaceCount:null, … }`, when `applyPlaceFill(현재, P1 채움)`, then 8개 칸은 P1 값이고 `householdCount=1000`·`completionYearMonth='2023-02'`·`parkingSpaceCount=null`은 그대로다.
- Given P1에서 `road_address_name:''`인 장소, then `placeAddress`는 `'서울 강남구 개포동 189'`이고 `registeredLookupKeyword`는 `null`이다.
- Given `pickLegalDong([], P1)`과 `legalDongFromRegions([{ region_type:'H', code:'1168066000', … }, { region_type:'B', code:'1168010300', region_2depth_name:'강남구', region_3depth_name:'개포동' }])`, then 앞은 `null`, 뒤는 `{ code:'1168010300', districtName:'강남구', dongName:'개포동' }`이다.
- Given `placeFillValues(P1, null)`, then `legalDongCode=''`, `dongName=''`, `districtName='강남구'`(주소 추정)이다.
- Given 결과 `[카페(서울, '음식점 > 카페'), P1(아파트), 오피스텔(서울, '부동산 > 주거시설 > 오피스텔'), 아파트(경기 부천, address '경기 부천시 …')]`, when `arrangePlaces`, then 순서는 P1 → 오피스텔 → 카페 → 부천이고 부천만 `selectable=false`, 오피스텔 `categoryLabel='오피스텔'`, P1 `kind='APARTMENT'`다.
- Given `placeSearchKeyword({ name:'역삼미등록빌', dongName:'역삼동' })` → `'역삼동 역삼미등록빌'`, `({ name:'역삼동 래미안', dongName:'역삼동' })` → `'역삼동 래미안'`, `({ name:'역삼미등록빌' })` → `'역삼미등록빌'`, `({ address:'강남구 역삼로 314' })` → `'강남구 역삼로 314'`, `({ aptSeq:'11680-9999' })` → `null`.
- Given `addressMatchKey('서울특별시 강남구 개포로 311')`와 `addressMatchKey('서울 강남구 개포로 311 (개포동)')`, then 둘 다 `'강남구|개포로|311'`이고, `addressMatchKey('서울 강남구 개포로 3110')`은 다르며, `addressMatchKey('서울 강남구 개포동 12')`는 `null`이다.
- Given 장소 `{ place_name:'개포 주공 6단지 아파트', road_address_name:'서울 강남구 개포로 311' }`와 목록 항목 `[{id:1201, name:'개포주공7단지', address:'서울특별시 강남구 개포로 311'}, {id:3382, name:'개포주공6단지', address:'서울특별시 강남구 개포로 311'}, {id:9, name:'개포자이', address:'서울특별시 강남구 개포로 3110'}]`, when `registeredMatches`, then `sameName=[3382]`, `sameAddressOnly=[1201]`이고 9는 어디에도 없다.
- Given 이름 210자 장소, then `buildPlaceSourceNote` 길이는 500 이하이고 `카카오맵: `로 시작해 `(place_url)`로 끝나며, `placeFillValues`의 `name`은 200자다.
- Given `hasOptionalFieldError(['latitude'])` → `false`, `(['name','parkingSpaceCount'])` → `true`.
- Given `PLACE_SEARCH_COPY`의 모든 문구(함수형 포함), then `FORBIDDEN_PHRASES`('미등재'·'등재되지 않'·'K-apt에 없')가 없고, `VERDICT_COPY.NO_CANDIDATE.description`은 '표기가 다르면 못 찾을 수 있어요'와 'K-apt 등록 여부는 확정할 수 없어요'를 모두 포함한다.
- Given 키 없음, when `/apartments/new`, then Network에 `dapi.kakao.com` 요청이 없고 화면은 224 배치(기존 단지 찾기 카드·위도/경도 칸·Leaflet 지도)이며 등록이 224와 같이 된다(수동).
- Given SDK 준비·P1 같은 실제 결과 클릭, then 8개 칸이 채워지고 Network에 `duplicate-check` 요청이 정확히 1건 생기며, 관리자가 단지명을 고친 뒤 같은 결과를 다시 누르면 단지명이 장소 값으로 돌아오고 `duplicate-check`가 1건 더 생긴다(수동).
- Given 225 진입 URL(I/O 표), when 화면이 열리면, then `keywordSearch`가 '역삼동 역삼미등록빌'로 1회 실행되고 어떤 결과도 자동 선택되지 않으며, 등록 성공 뒤 `/admin/transactions/unmatched?aptSeq=11680-9999&linkApartmentId={id}`로 간다(수동).
- Given 수정 화면 `/apartments/{id}/edit`, then 지금과 같이 Leaflet 지도·위도/경도 칸·선택 정보 카드(펼친 상태)가 보이고 카카오 SDK를 부르지 않는다(수동).
- `npm run typecheck`, `npm test`, `npm run build`가 모두 성공한다.

## Spec Change Log

- 2026-10-27 구현 완료(출처 `_workspace/2026-10-27-place-search-register/03`). 실제 화면 확인: SDK 로드·검색·자동 채움·재클릭 덮어쓰기·자동 중복 확인·이미 등록됨·225 진입·키 없음·도메인 미등록 폴백. 후속: '이미 등록됨/같은 주소 단지 있음' 태그는 아파트·주거 분류 결과에만, README 로컬 주소 localhost.

## Design Notes

- **왜 백엔드 변경이 없나:** 등록 API는 이미 `address`·`legalDongCode`·이름·좌표·`sourceNote`만 받고, 서버는 `address`를 카카오 주소 검색으로 다시 찾아 `b_code`를 비교한다.
  화면이 SDK `addressSearch`에 **등록할 `address`와 같은 문자열**을 넣어 `b_code`를 얻으므로 같은 출처(카카오 로컬)라 불일치가 거의 없다. 불일치는 `coord2RegionCode` 대체값을 썼거나
  관리자가 값을 고친 경우뿐이고, 그때는 224 오류 처리(법정동코드 칸 + 서버가 찾은 코드 목록)가 그대로 안내한다. 화면이 자동 교정하지 않는 이유는 관리자가 고친 값을 덮지 않기 위해서다.
- **법정동 이름:** 입력 메모의 `region_3depth_h_name`은 행정동(예: 개포1동)이다. DB `dong_name`·225 원문 `umdNm`·중복 확인 `NAME` 키는 법정동 기준이라 `region_3depth_name`을 쓴다.
- **좌표는 장소 좌표:** 주소 검색 좌표(건물 입구)가 아니라 장소(`place.x/y`) 좌표를 핀으로 쓴다. 단지 지도 표시 지점에 더 가깝고, 핀 드래그로 고칠 수 있다.
  위도·경도 칸은 숨기되 `Form.Item`은 남겨 224 검증·게이트(`INVALID_COORDINATE`)를 그대로 쓴다.
- **덮어쓰기 범위에 `sourceNote`가 포함됨:** 요청의 "자동 채움 목록"에 등록 근거 기본값이 있어 8개 칸에 넣었다. 관리자가 근거를 덧붙인 뒤 결과를 다시 누르면 그 글도 사라지므로
  결과 목록 위 `idle` 문구로 "다시 누르면 고친 값도 바뀐다"를 미리 알린다.
- **자동 중복 확인과 경쟁:** 224 `runCheck`는 확인 중이면 새 요청을 무시했다. 결과를 빠르게 바꿔 누르면 마지막 장소가 확인되지 않으므로, 자동 실행은 선택 순번으로 늦은 응답을 버리고
  진행 중이어도 새 요청을 보낸다. 관리자 수동 [다시 확인]은 224 동작 그대로다. 이름·주소·법정동을 손으로 고치면 224처럼 "다시 확인" 상태가 되고 자동 재확인은 하지 않는다(입력마다 요청 폭주 방지).
- **"이미 등록됨" 판단:** 백엔드 변경 없이 목록 API(`keyword` 부분 일치)를 결과마다 시도 뗀 도로명 주소로 부르고, 화면에서 `구|도로명|번호`를 정확히 비교해 "3110"이 "311"에 걸리는 부분 일치를 걸러 낸다.
  같은 도로명 주소의 다른 단지(개포주공6·7단지)가 있으므로 이름까지 같을 때만 "이미 등록됨", 주소만 같으면 "같은 주소 단지 있음"으로 낮춰 말한다. 이 비교는 표시용 힌트라 매처 키를 다시 만드는 것이
  아니며(227 "화면은 정제를 다시 하지 않는다" 원칙과 충돌하지 않음), 최종 판단은 고른 장소의 서버 중복 확인이다. 지번만 있는 K-apt 주소는 놓칠 수 있다(중복 확인 `NAME`이 잡음).
  검색 1회에 목록 조회가 최대 15건 늘지만 관리자 화면·캐시(60초)라 허용한다. 느리면 일괄 조회 API를 Deferred로 둔다.
- **검색 범위:** `bounds`를 서울 경계 사각형으로 주면 전국 동명 단지에 15건이 밀리는 문제를 줄인다. 사각형 모서리에 걸리는 경기 결과는 `isSeoulAddress`로 걸러 선택을 막는다(Ask First 3).
  아파트 분류를 숨김 조건으로 쓰지 않는 이유: 수동 등록 대상(소규모·주상복합)은 카카오 분류가 "아파트"가 아닐 수 있다. 그래서 정렬만 하고 모두 보여 준다.
- **실패 모드:** SDK는 외부 스크립트라 키 없음·도메인 미등록·광고 차단·네트워크로 실패할 수 있다. 실패하면 224 화면 전체로 돌아가 지금 할 수 있는 일이 줄지 않게 한다.
  폼 컴포넌트는 같은 `Form` 인스턴스를 계속 쓰므로(antd `preserve` 기본값) 배치가 바뀌어도 입력값이 남는다.
- **225 연결:** 225·227이 넘기는 `name`은 실거래 원문 단지명, `dongName`은 원문 법정동이다. 카카오 검색은 동 이름을 앞에 붙이면 정확도가 높아 `'{동} {단지명}'`으로 검색만 하고 자동 선택은 하지 않는다
  (원문 단지명이 카카오 이름과 다를 수 있어 관리자가 눈으로 고른다). prefill 값은 224처럼 폼에 먼저 들어가고, 장소를 고르면 덮어써진다.
- **카카오 데이터 저장:** 장소 이름·주소·좌표를 DB에 저장하는 것은 이미 백엔드가 카카오 주소 검색 좌표를 적재(아파트 동기화·수동 등록)하는 것과 같은 수준이고, 관리자가 확인·수정한 값을 저장한다.
- **사용자 준비:** (1) 카카오 개발자 콘솔 → 기존 앱 → 앱 키의 **JavaScript 키**를 `admin/.env.local`의 `VITE_KAKAO_MAP_APP_KEY`에. (2) 같은 앱 → 플랫폼 → **Web** 사이트 도메인에
  `http://localhost:5174`, `https://ssabangpalbang.kr` 등록(관리자 웹은 `127.0.0.1`이 아니라 `localhost`로 연다). (3) 콘솔에 카카오맵(지도) 사용 설정 항목이 있으면 켜져 있는지 확인.
  (4) 운영 빌드 때도 같은 env를 주입해야 번들에 들어간다(관리자 웹 배포 파이프라인은 아직 없음, README "배포" 절).

## Verification

**Commands:**
- `cd admin && npm run typecheck` -- 오류 0
- `cd admin && npm test` -- 기존 테스트 + 신규 `placeSearch.test.ts`·`kakaoMapsLoader.test.ts`, 갱신 `copy.test.ts`·`apartmentForm.test.ts` 전부 통과
- `cd admin && npm run build` -- 성공(새 의존성 없음, `package.json`·lockfile 변경 없음)

**Manual checks (로컬 실제 백엔드, 224 Verification 준비 1~3과 같음 + `admin/.env.local`에 `VITE_KAKAO_MAP_APP_KEY`):**
- P1 키 없음: env 줄을 지우고 `npm run dev` 재시작 → `/admin/apartments/new` 안내 + 224 화면, Network에 `dapi.kakao.com` 없음, 224 S2 흐름으로 등록 가능.
- P2 SDK 로드: 키를 넣고 재시작 → 지도·검색창 표시, 지도 왼쪽 아래 카카오 로고·저작권 표시가 가려지지 않음. Console에 키·SDK URL 출력 없음.
- P3 도메인 미등록: `http://127.0.0.1:5174/admin/apartments/new`로 열어(콘솔에 미등록 주소) 실제 동작 기록 → 로드 실패 안내 또는 검색 실패 안내 중 하나가 보여야 함. 둘 다 아니면 Ask First 4.
- P4 검색·정리: "개포 자이" 등으로 검색 → 아파트 결과 먼저, 서울 밖 결과는 끝에 흐리게·클릭 불가. 결과 0건 검색어로 빈 문구 확인.
- P5 선택·자동 채움: 결과 클릭 → 8개 칸·지번 참고 줄·핀, Network `duplicate-check` 1건, 판정 패널 갱신. 법정동코드가 SDK 결과의 `b_code`이고 법정동 이름이 "○○동"(행정동 "○○1동" 아님)인지 확인.
- P6 다시 클릭 덮어쓰기: 단지명·등록 근거 수정, 세대수 입력 → 같은 결과 다시 클릭 → 단지명·근거 복원, 세대수 유지, 확인 1건 추가. 다른 결과를 빠르게 두 번 연속 클릭 → 마지막 장소 값·판정만 남음.
- P7 핀 드래그: 핀 이동 → 좌표 표시만 바뀌고 판정 유지, 등록 가능.
- P8 이미 등록됨: DB에 있는 K-apt 단지 이름으로 검색 → "이미 등록됨" 또는 "같은 주소 단지 있음" 태그와 `#id` 링크, [이 단지 사용] → 상세(또는 returnTo 복귀). 그 결과를 누르면 중복 확인 `DUPLICATE_SUSPECTED`.
- P9 등록: 후보 없는 장소(또는 별개 확인) → [등록] → 상세에서 이름·주소·법정동·좌표·등록 근거 "카카오맵: …" 확인. 선택 항목 비움 → "모름".
- P10 225 진입: 224 Acceptance의 225 진입 URL에 `dongName=역삼동` 추가 → 자동 검색 1회·자동 선택 없음 → 결과 선택·등록 → `linkApartmentId` 복귀.
- P11 선택 항목 오류: 선택 항목을 펼쳐 준공 연월 "2023-13" 입력 후 접고 [등록] → 자동으로 펼쳐지고 그 칸으로 스크롤.
- P12 다른 화면 무변경: 상세·수정·227 연결 상세·225 작업 화면 지도가 Leaflet 그대로이고 Network에 `dapi.kakao.com` 요청이 없음(등록 화면을 먼저 열었던 탭은 SDK가 이미 로드돼 있어도 됨).

## Deferred

- 수정 화면(`/apartments/:id/edit`)도 카카오 장소 검색으로 바꾸기(Ask First 2 권장안으로 이번 범위 밖).
- 장소 검색 다음 페이지(16~45건) 보기 — 지금은 첫 15건과 "동 이름을 붙여 찾기" 안내만.
- "이미 등록됨" 판단용 백엔드 일괄 조회(도로명 키 여러 개 → 아파트) API — 결과마다 목록 API를 부르는 지금 방식이 느리거나 지번 주소 K-apt를 놓치는 문제가 커지면.
- 관리자 웹 운영 배포 파이프라인과 nginx `/admin/` 위치·CSP(붙일 경우 `dapi.kakao.com`·`*.daumcdn.net` 허용 필요) — INF-007 소관, 현재 저장소 nginx에 `/admin/` 위치 없음.
- 작성 중인 폼을 떠날 때 경고(224 Deferred와 같음).
