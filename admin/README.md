# 싸방팔방 관리자 웹 (`admin/`)

운영자가 PC 브라우저로 쓰는 관리자 웹입니다. 이 폴더는 **공통 뼈대(FE-035)** 이고, 각 관리 화면은 담당자가 이 위에 추가합니다.

- 지라: S15P31F104-212 [FE-035] 관리자 웹 로그인·공통 레이아웃·권한별 메뉴
- 기술: Vite · React 19 · TypeScript · React Router · **Ant Design 6** · TanStack Query
- 운영 주소(예정): `https://ssabangpalbang.kr/admin/` — API 와 같은 주소라 관리자 세션 쿠키를 단순하게 씁니다.

## 실행

```bash
cd admin
npm install
cp .env.example .env.local   # VITE_ADMIN_AUTH_MODE=mock 이면 가짜 로그인
npm run dev                  # http://localhost:5174/admin/
```

`.env.local` 의 `VITE_KAKAO_MAP_APP_KEY` 에 카카오 앱 **JavaScript 키**를 넣으면 아파트 수동 등록 화면에서 카카오 지도 장소 검색을 씁니다(비우면 기존 등록 화면, 아래 "아파트 기준정보 > 지도").

| 명령                | 내용                                                                                                                        |
| ------------------- | --------------------------------------------------------------------------------------------------------------------------- |
| `npm run dev`       | 개발 서버 (`/api` 요청은 `VITE_DEV_API_TARGET`, 기본 `http://localhost:8080` 로 전달)                                       |
| `npm run typecheck` | 타입 검사                                                                                                                   |
| `npm test`          | 단위 테스트(권한·메뉴, 아파트 화면의 요청 변환·등록 게이트·오류 매핑·URL 계약·문구 금지어·병합/이관 판단, 검수·재연결 판단) |
| `npm run build`     | 타입 검사 후 `dist/` 생성                                                                                                   |

### 개발용 가짜 로그인 (`VITE_ADMIN_AUTH_MODE=mock`)

관리자 전용 로그인 API(BE-071)가 나오기 전 화면 개발용입니다. **개발 서버에서만 동작**하고 운영 빌드에는 들어가지 않습니다.

- `admin` / 아무 비밀번호 → 모든 메뉴
- `viewer` / 아무 비밀번호 → 커뮤니티 메뉴만 (403 화면 확인용)

## 구조

```
src/
├─ main.tsx            Ant Design 한국어·테마, TanStack Query, 라우터(basename /admin), 인증
├─ App.tsx             라우트 표 → 공통 레이아웃 + 화면마다 권한 문지기
├─ routes.tsx          ★ 화면 목록표 (화면 추가는 여기 한 줄)
├─ menu.ts             라우트 표 → 권한별 왼쪽 메뉴
├─ brand.ts            앱과 같은 브랜드 색 (색 하드코딩 금지, 여기서 가져다 쓰기)
├─ theme.ts            Ant Design 테마 (민트·그린 톤)
├─ api/
│  ├─ client.ts        ★ 공통 API 클라이언트 (쿠키 세션·응답 형식·401/403 처리)
│  ├─ auth.ts          관리자 로그인·내 정보·로그아웃
│  └─ mockAuth.ts      개발용 가짜 로그인
├─ auth/
│  ├─ types.ts         권한 목록(COMMUNITY·BM·APARTMENT·REVIEW·AI_OPS)
│  ├─ access.ts        접근 판단(허용·로그인 필요·403) — 문지기와 메뉴가 같은 기준 사용
│  ├─ AuthProvider.tsx 세션 복구(booting)·로그인·로그아웃·세션 만료 시 캐시 비우기
│  └─ RequireAccess.tsx 라우트 문지기
├─ components/         BrandMark(영문 로고)·PageHeader(화면 큰 제목)·FullPageSpinner·공용 조회 오류/확인 패널, apartment/ 아파트 공용
├─ layout/AdminLayout.tsx 왼쪽 메뉴 + 상단 바 + 본문
├─ hooks/              useSingleFlight(변경 요청 연타 방지)
├─ constants/          서울 25개 구 코드
├─ utils/format.ts     시각(Asia/Seoul)·숫자·"모름" 표시
└─ pages/              로그인·홈·403·404·준비 중 화면, apartments/ 아파트 기준정보, transactions/matches/ 매칭 검수·재연결
```

## 화면 추가하는 법 (담당자용)

### 1. API 함수 추가 — `src/api/<도메인>.ts`

```ts
import { request } from './client';

export interface AdCampaign {
  id: number;
  title: string;
  status: 'PENDING' | 'ACTIVE' | 'STOPPED';
}

export const getAdCampaigns = (page: number) =>
  request<{ content: AdCampaign[]; totalElements: number }>('/bm/ads', {
    query: { page, size: 20 },
  });

export const stopAdCampaign = (id: number) =>
  request<void>(`/bm/ads/${id}/stop`, { method: 'POST' });
```

- 주소는 `/api/v1/admin` 뒤 부분만 씁니다. 쿠키·에러·401(세션 만료) 처리는 `client.ts` 가 알아서 합니다.
- API 주소 앞부분은 권한마다 정해져 있습니다. 서버가 이 앞부분으로 권한을 검사하므로(BE-071) 다른 앞부분을 쓰면 403 이 납니다.

  | 권한        | API 앞부분           | 예                                  |
  | ----------- | -------------------- | ----------------------------------- |
  | `COMMUNITY` | `/community/`        | `/community/reports`                |
  | `BM`        | `/bm/`               | `/bm/ads`                           |
  | `APARTMENT` | `/apartment/` (단수) | `/apartment/transactions/unmatched` |
  | `REVIEW`    | `/review/`           | `/review/verifications`             |
  | `AI_OPS`    | `/ai-ops/`           | `/ai-ops/runs`                      |

  화면 주소(`/apartments`, `/ai/runs` 등)와는 따로입니다.

- `fetch` 를 화면에서 직접 쓰지 마세요.

### 2. 화면 만들기 — `src/pages/<화면>.tsx`

```tsx
import { useQuery } from '@tanstack/react-query';
import { Table, Tag } from 'antd';
import { useState } from 'react';

import { getAdCampaigns } from '@/api/ads';

export function AdCampaignListPage() {
  const [page, setPage] = useState(0);
  const { data, isLoading } = useQuery({
    queryKey: ['admin', 'bm', 'ads', page],
    queryFn: () => getAdCampaigns(page),
  });

  return (
    <Table
      rowKey="id"
      loading={isLoading}
      dataSource={data?.content}
      columns={[
        { title: '제목', dataIndex: 'title' },
        { title: '상태', dataIndex: 'status', render: (s) => <Tag>{s}</Tag> },
      ]}
      pagination={{
        current: page + 1,
        pageSize: 20,
        total: data?.totalElements,
        onChange: (p) => setPage(p - 1),
      }}
    />
  );
}
```

- 표·폼·버튼은 Ant Design 컴포넌트를 그대로 씁니다. 직접 CSS 를 거의 쓰지 않아도 됩니다.
- 화면 맨 위 큰 제목은 `<PageHeader title="분양 광고" extra={<Button type="primary">등록</Button>} />` 로 통일합니다(앱 탭 제목과 같은 Noto Sans KR Black).
- 색은 `src/brand.ts` 의 `BRAND` 에서 가져다 씁니다. 화면에 색 코드를 직접 쓰지 마세요.
- 쿼리 키는 `['admin', <메뉴>, ...]` 로 시작합니다. 로그아웃·세션 만료 때 전부 비워집니다.

### 3. 라우트 표에 한 줄 — `src/routes.tsx`

```tsx
{ path: '/bm/ads', title: '분양 광고', access: 'BM', menu: 'bm', element: <AdCampaignListPage /> },
```

- 이미 "준비 중" 자리가 있는 화면은 `element` 만 바꾸면 됩니다.
- `access` 에 권한을 적으면 문지기(권한 검사)와 왼쪽 메뉴 노출이 자동으로 붙습니다.
- 상세·등록처럼 메뉴에 안 보일 화면은 `menu` 를 비웁니다.

### 주소 규칙

| 종류 | 형식                    | 예                       |
| ---- | ----------------------- | ------------------------ |
| 목록 | `/<메뉴>/<대상 복수형>` | `/bm/ads`, `/apartments` |
| 상세 | `/<메뉴>/<대상>/:id`    | `/bm/ads/12`             |
| 등록 | `/<메뉴>/<대상>/new`    | `/bm/ads/new`            |

숫자만 있는 주소(`/admin/1`)는 쓰지 않습니다. 브라우저 주소에는 앞에 `/admin` 이 붙습니다.

## 아파트 기준정보 (ADMIN-FE-001)

지라 S15P31F104-224. 짝 BE: 223(기준정보·수동 등록), 238(분할 단지 병합), 수동 단지 삭제·이관(D1). 스펙 `docs/review/spec-admin-apartment-web.md`.

### 화면 주소

| 주소                          | 화면                                                                                                         |
| ----------------------------- | ------------------------------------------------------------------------------------------------------------ |
| `/apartments`                 | 목록·검색(검색어·시군구·출처, URL 쿼리로 새로고침·뒤로가기 유지, 화면 페이지 1부터·API 0부터)                |
| `/apartments/new`             | 수동 등록: 지도 장소 검색 → 자동 채움·자동 중복 확인 → 등록(키 없거나 SDK 실패 시 기존 단계)                 |
| `/apartments/:id`             | 상세(지도 읽기 전용, K-apt 연결 결정·병합 별칭·연결된 실거래·병합 이력). 404 면 병합 이력으로 대표 단지 안내 |
| `/apartments/:id/edit`        | 수동 단지 수정(PATCH 전체 교체). K-apt 단지는 폼 대신 수정 불가 안내                                         |
| `/apartments/kapt-duplicates` | K-apt 보류 목록: 수동 단지로 전환 / 별개 단지로 확정                                                         |
| `/apartments/merge`           | 분할 단지 병합(K-apt 단지끼리, 미리보기 → 확인 → 실행)                                                       |
| `/apartments/:id/transfer`    | 수동 단지 삭제·이관(미리보기 → 확인 → 실행, 미완료면 수동 단지 유지)                                         |

메뉴는 "아파트 기준정보" 하나이고 하위 화면은 헤더 버튼으로 들어갑니다(모두 `APARTMENT` 권한).
법정동 이름 검색은 목록 API 가 지원하지 않아 시군구 필터 + 검색어 + 결과 표의 법정동 열로 대신합니다.
목록 "연결 실거래" 열은 목록 응답의 `linked*` 필드만 쓰고(행마다 API 를 부르지 않음) `/apartments/:id#linked-transactions` 로 이어집니다.
상세 "연결된 실거래" 구역은 227 연결 목록 API(`apartmentId` 필터)를 쓰며, 응답에 다른 아파트 연결이 섞이면(필터를 모르는 서버) 표 대신 안내를 띄웁니다.

### 225(미매칭)·227(검수·재연결)이 가져다 쓰는 것

- `src/api/apartments.ts` — 타입·요청 함수·쿼리 키 `apartmentKeys`(모두 `['admin', 'apartment', ...]`).
  병합·이관·전환 뒤에는 사라진 id 의 `detail` 을 `removeQueries` 하고 `apartmentKeys.all` 을 무효화합니다.
- `src/api/apiErrors.ts` — `isIngestRunningError`, `hasErrorCode`, `getValidationError`, `getErrorData`,
  `describeApiError`(401 은 null, 403·실행 중 409·네트워크 문구), `toFormFieldErrors`(서버 `data.field` → 폼 칸).
  `client.ts` 의 `ApiError.data` 에 서버 실패 응답 `data` 가 실립니다(없으면 `null`).
  조회(GET) 실패 문구는 `describeQueryError` — 403 을 "권한이 없어요."로만 보여 주고(보안 토큰·새로고침 안내 없음) 그 밖은 `describeApiError` 와 같습니다.
- 공용 컴포넌트 — `QueryErrorResult`(403 재시도 없음·404·실패+다시 시도), `ServerWarningList`, `ImpactPreviewPanel`
  (확인 체크 + 중복 제출 방지 실행 버튼), `CompareCard`, `apartment/ApartmentSourceTag`, `apartment/ApartmentSearchSelect`,
  `apartment/CoordinateMap`, `apartment/ReferenceCountsTable`. 변경 버튼은 `hooks/useSingleFlight` 로 연타를 막습니다.
- 등록 화면 진입·복귀 계약 — `src/pages/apartments/registerLink.ts`

  ```ts
  // 225 → 등록 화면
  navigate(
    buildApartmentRegisterUrl(
      { name, address, legalDongCode, dongName, aptSeq },
      '/transactions/unmatched?aptSeq=11680-9999',
    ),
  );
  // 등록(또는 "이 단지 사용") 뒤 → /transactions/unmatched?aptSeq=11680-9999&linkApartmentId=4001
  // 225 복귀 화면: parseLinkApartmentId(location.search) 로 읽고 replace 로 주소에서 지웁니다.
  ```

  `returnTo` 는 `/transactions/` 로 시작하는 앱 내부 경로만 받고(그 밖은 무시하고 일반 등록처럼 동작), `legalDongCode` 는 숫자 10자리일 때만 채웁니다.
  `classifyReturnTo(returnTo)` 가 경로로 돌아갈 화면을 고릅니다: `/transactions/unmatched…` → "미매칭 화면", `/transactions/matches…`(227 재연결 포함) → "검수·재연결 화면", 그 밖 → "이전 화면". 등록 화면의 상단 안내·뒤로 버튼·성공 창 버튼 문구가 이 값을 씁니다.

### 지도

- Leaflet + OpenStreetMap 타일(`leaflet`, `react-leaflet` 5, `@types/leaflet`). 키·도메인 등록이 필요 없고 지도 오른쪽 아래에
  "© OpenStreetMap contributors" 를 표기합니다. 마커는 이미지 대신 `BRAND` 색 점(`L.divIcon`)입니다.
- 지도 코드는 `components/apartment/CoordinateMapView.tsx` 한 곳이고 `CoordinateMap` 이 `React.lazy` 로 처음 열 때만 불러옵니다.
  지도를 바꾸려면 이 두 파일과 의존성만 바꾸면 됩니다.
- 좌표는 주소 검색(카카오) 결과 WGS84 를 그대로 쓰고, 지도 클릭·마커 드래그와 위도·경도 칸이 서로 맞춰집니다.
- **등록 화면(`/apartments/new`)만 카카오 지도 웹 SDK** 를 씁니다(나머지 상세·수정·225·227·이관은 위 Leaflet 그대로).
  - 키: `VITE_KAKAO_MAP_APP_KEY`(카카오 앱 JavaScript 키, 백엔드 `KAKAO_REST_API_KEY` 와 다른 키). 브라우저 번들에 들어가는 공개 키라
    카카오 콘솔 Web 플랫폼 사이트 도메인으로 사용처를 제한합니다. 키·SDK URL 은 콘솔·화면·로그에 남기지 않습니다.
  - 지연 로드: 등록 화면에 들어올 때만 `components/apartment/kakao/kakaoMapsLoader.ts` 가 `dapi.kakao.com/v2/maps/sdk.js?…&libraries=services&autoload=false`
    를 붙이고 `kakao.maps.load` 를 기다립니다(10초 제한, 같은 탭에서 한 번만). 키가 없거나 실패하면 기존(224) 등록 화면 + 안내·[다시 시도].
  - 장소 검색(`Places.keywordSearch`, 서울 경계 사각형·15건) → 결과를 누르면 단지명·주소(도로명 우선)·법정동코드(`Geocoder.addressSearch` 의 `b_code`)·
    시군구·법정동 이름(`region_3depth_name`, 행정동 아님)·좌표(장소 좌표, 핀 드래그로 수정)·등록 근거 "카카오맵: 이름 (place_url)" 8칸을 덮어쓰고 중복 확인을 자동 실행합니다.
    서울 밖 결과는 흐리게 맨 뒤(선택 불가). "이미 등록됨"·"같은 주소 단지 있음"은 목록 API 로 본 참고 표시이고 최종 판단은 중복 확인입니다.
  - 카카오 로고·저작권 표기는 SDK 가 그리는 그대로 두고 가리지 않습니다. 순수 로직은 `pages/apartments/placeSearch.ts`(단위 테스트).

### 로컬 확인

- 주소 검색·등록·주소를 바꾼 수정은 서버가 카카오 주소 검색을 부르므로 백엔드에 유효한 `KAKAO_REST_API_KEY`(로컬 API 사용 설정)가 필요합니다.
  없거나 거절되면 503 `APARTMENT_GEOCODING_UNAVAILABLE` 이 나고 화면은 입력을 유지한 채 다시 시도를 안내합니다.
- 아파트 화면은 가짜 로그인(`mock`)·목업 응답으로 확인하지 않습니다. `VITE_ADMIN_AUTH_MODE=server` 로 실제 백엔드에 붙여 확인합니다.
- 등록 화면 지도 검색: `.env.local` 에 `VITE_KAKAO_MAP_APP_KEY`(JavaScript 키)를 넣고 `npm run dev` 를 다시 시작합니다. 카카오 콘솔 → 앱 → 플랫폼 → Web
  사이트 도메인에 `http://localhost:5174`(운영 `https://ssabangpalbang.kr`)가 있어야 합니다. 로컬 확인 주소는 `http://localhost:5174/admin/apartments/new` 입니다.
  개발 서버는 `localhost` 로 떠서 환경에 따라 IP 주소(127.0.0.1)로는 열리지 않고, 열리더라도 카카오에 등록한 도메인(`localhost`)과 달라 SDK 로드나 장소 검색이 실패합니다.

## 매칭 검수·재연결 (ADMIN-FE-003)

지라 S15P31F104-227. 짝 BE: 226(검수 목록·검수 상태·재연결 미리보기/실행/재시도·이력), 207(수동 매칭 규칙 목록). 스펙 `docs/review/spec-admin-transaction-link-review-web.md`.
화면 코드는 `src/pages/transactions/matches/`, 판단 로직은 같은 폴더의 순수 `.ts`(`*.test.ts` 로 검증)입니다.

### 화면 주소

| 주소                                                        | 화면                                                                                                                                             |
| ----------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------ |
| `/transactions/matches`                                     | 검수 목록. 맨 위 "의심 연결"(같은 주소 후보 여러 개, 별도 조회·자체 페이지) + 아래 전체 목록(서버 정렬 그대로). 필터·빠른 보기는 URL 쿼리와 맞춤 |
| `/transactions/matches/links/:aptSeq?aptDong=&apartmentId=` | 연결 상세: 원문 ↔ 현재 아파트·같은 주소 후보 비교(지도), 검수(완료·보류·취소), 저장 거래                                                         |
| `/transactions/matches/relink`                              | 재연결: 범위(단지 전체/특정 동, 명시 선택) → 목표 → 미리보기 → 확인 → 실행 → 결과·재시도                                                         |
| `/transactions/matches/relinks`                             | 재연결 이력 목록(aptSeq·상태 필터)                                                                                                               |
| `/transactions/matches/relinks/:historyId`                  | 재연결 이력 상세·항목·재시도                                                                                                                     |

메뉴는 "매칭 검수·재매칭" 하나이고 나머지는 헤더 버튼·상세에서 들어갑니다(모두 `APARTMENT` 권한).
검수 목록 정렬은 서버 고정(부분일치(v1) → 이름 일치 → 그 밖, 거래 수↓)이라 화면이 다시 정렬하지 않습니다. 계약 기간 필터는 아직 없습니다(BE 요청 R1·R2).

### 225(미매칭)가 가져다 쓰는 것

- `src/api/matchRules.ts` — 207 규칙 목록 `getMatchRules`·`matchRuleKeys`. 225 가 이 파일에 미리보기·적용·삭제를 더합니다.
- `src/api/transactionLinks.ts`(검수 목록·연결 거래·검수 저장), `src/api/relinks.ts`(재연결·이력) — 쿼리 키는 `['admin', 'apartment', 'transaction-links' | 'relinks', …]`.
- 재연결 화면 진입 계약 — `src/pages/transactions/matches/relinkLink.ts`(정본)

  ```ts
  // 207 적용 409(MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED·MATCH_RULE_CONFLICT)의 data.relinkRequest
  const prefill = relinkPrefillFromRequest(getErrorData(error, code)?.relinkRequest);
  if (prefill)
    navigate(
      buildRelinkUrl(prefill, {
        from: 'unmatched',
        returnTo: '/transactions/unmatched?aptSeq=11680-9999',
      }),
    );
  // → /transactions/matches/relink?aptSeq=11680-9999&scope=COMPLEX&type=RULE_APPLY&apartmentId=3382&from=unmatched&returnTo=…
  // 제외 409(relinkRequest 없음): buildRelinkUrl({ aptSeq, scope: { kind: 'COMPLEX' } }, { from: 'unmatched', returnTo })
  ```

  쿼리: `aptSeq`(≤20자), `scope`(`COMPLEX`|`DONG`, `DONG` 이면 `aptDong` ≤30자), `type`(`RULE_APPLY`|`RULE_UPDATE`|`RULE_RELEASE`|`REMATCH`),
  `apartmentId`·`ruleId`(양의 정수), `from`(`unmatched`|`review`|`history`), `returnTo`(224 `sanitizeReturnTo` 통과 값만, "돌아가기" 링크에만 사용).
  잘못된 값은 그 항목만 무시하고, `fromYm`·`toYm`·`reason` 은 읽지 않습니다. `scope` 가 없으면 범위를 관리자가 직접 고릅니다.

- "저장 거래 연결 보기" → `buildLinkListUrl({ aptSeq })`(`linkFilters.ts`) = `/transactions/matches?aptSeq=…`.

### 지켜야 하는 규칙

- 규칙 작업(`RULE_APPLY`·`RULE_UPDATE`·`RULE_RELEASE`)은 (aptSeq, 동) 전체에 걸리므로 요청에 `fromYm`·`toYm` 키를 넣지 않습니다(D2). 기간은 재판정(`REMATCH`)만, 비우면 전체.
- 목표 종류는 범위 키의 살아 있는 규칙 유무로 정합니다(없음 → 적용·재판정, 있음 → 변경·해제·재판정, `ruleId` 는 그 규칙으로 고정).
- 미리보기 → 확인 → 실행만 허용합니다. 사유를 뺀 입력이 바뀌면 다시 미리보기, 실행 응답을 받으면 같은 미리보기로 다시 실행하지 않고 재시도 API 로만 이어서 맞춥니다.
- 실행·재시도는 HTTP 200 이어도 `status !== 'SUCCEEDED'` 면 미완료입니다. 실행이 네트워크 오류·5xx 로 끝나면 자동 재요청하지 않고 이력 확인을 안내합니다.
- 실행 중 409 `RELINK_INGEST_RUNNING` 은 224 `INGEST_RUNNING_CODES` 에 없어 `relinkErrors.ts` 의 `isRelinkBlockedError` 가 함께 판별합니다.
- 차이 경고는 "확인 필요" 표시입니다. 경고 수를 합산하지 않고, 화면이 경고 규칙을 다시 계산하지 않습니다(`copy.test.ts` 가 금지어 검사).
- 부분일치 전환(`/relinks/name-partial-conversion`)은 운영 절차라 화면에서 부르지 않고 이력 표시만 합니다.
- 매칭 기준 값 비교(스펙 `docs/review/spec-admin-match-key-compare.md`, 227 연결 상세·225 작업 화면): 단지명·도로명 주소·법정동 행은
  서버가 매처와 같은 함수로 만든 정제 값(`matchKeys`, `matchKeyCompare`)의 `key` 문자열이 같으면 `BRAND.primary`, 다르면 `BRAND.error` 글자색이고
  원래 값은 툴팁입니다(흡수 별칭 키가 같아도 초록). 화면은 정제를 다시 하지 않고(`pages/transactions/matchKeyCompare.ts`), 키 행은 배경 강조를 하지 않습니다.
  새 필드가 없는 응답이면 색·결과 줄 없이 원래 값만 보여 줍니다. 224 아파트 상세에는 색 비교를 넣지 않습니다.

### 로컬 확인

1. 백엔드 local + `VITE_ADMIN_AUTH_MODE=server` 로 띄우고 로그인합니다(224 와 같음).
2. `/admin/transactions/matches` → 필터·빠른 보기·페이지가 URL 에 반영되고 새로고침 뒤에도 같은 요청을 보내는지 DevTools Network 로 봅니다.
3. 연결을 열어 원문 비교·후보 카드·검수 저장(완료·보류·취소)을 확인합니다. 저장 거래에 aptSeq 가 없는 옛 적재분은 목록에 나오지 않습니다.
4. 재연결은 **로컬 복제 DB 에서만** 실행합니다(되돌리기 없음). 미리보기 요청 본문에서 규칙 작업의 `fromYm`·`toYm` 키가 없는지 확인합니다.

## 미매칭 실거래 (ADMIN-FE-002)

매칭에 실패한 실거래(결손, `ingest_gap` PENDING)를 aptSeq 단위로 모아 원문과 후보 단지를 비교하고, 범위를 골라 연결 규칙을 적용하거나 제외합니다(짝 BE 207·226).

### 화면 주소

| 주소                                                         | 화면                                                                                         |
| ------------------------------------------------------------ | -------------------------------------------------------------------------------------------- |
| `/transactions/unmatched?districtCode=&reasonCode=&page=`    | 묶음 목록(메뉴 "미매칭 실거래"). 맨 위 "부분일치 확인 필요" 구역(`reviewPage`) + 전체 묶음   |
| `/transactions/unmatched?aptSeq=11680-9999`(+ 목록 조건)     | aptSeq 작업 화면. 범위 복원 `scope=COMPLEX\|DONG`·`aptDong`, 224 등록 복귀 `linkApartmentId` |
| `/transactions/unmatched/exclusions?aptSeq=&includeDeleted=` | 제외 규칙 목록·해제(메뉴 없음, 헤더 버튼으로 진입)                                           |

- 묶음 목록은 서버 순서(미매칭 건수↓, aptSeq↑) 그대로이고 순위는 페이지를 이어서 매깁니다. 사유 필터를 쓰면 건수·동·기간·사유 집계도 그 사유 결손만 센 값입니다.
- 작업 화면 요약은 묶음 조회 aptSeq 필터 `GET /apartment/transaction-gaps/groups?aptSeq=…`(정확 일치, 0 또는 1행, 2026-10-27 BE 추가)만 씁니다. 0행이면 "남은 미매칭 거래가 없어요" + 검수·제외 목록 링크입니다.
  응답 묶음 aptSeq 가 주소의 aptSeq 와 다르면(이 필터가 없는 백엔드는 쿼리를 무시하고 전체 1위 묶음을 돌려줌) 그 묶음을 쓰지 않고 "서버가 aptSeq 필터를 지원하지 않아요" 오류 화면을 보여 줍니다.
  규칙 미리보기·적용, 단지 제외, 224 등록 prefill, 재연결·검수 링크의 aptSeq 는 모두 주소 값입니다. 이 화면은 BE aptSeq 필터 MR 이 먼저 머지돼야 씁니다.
- aptSeq 가 1~20자가 아니면 API 를 부르지 않고 404 화면입니다. 허용 밖 쿼리 값은 무시합니다(`unmatchedFilters.ts`).

### 판정 구분

부분일치 확인 필요(`REVIEW_REQUIRED`) · 후보 여러 개(`AMBIGUOUS_MATCH`) · 기존 단지를 찾지 못함(`APARTMENT_NOT_FOUND`) · 원문 값 오류(`INVALID_FIELD`·`PARSE_ERROR`) ·
K-apt 수집 실패 단지와 같음(224 중복 확인 `KAPT_LOAD_FAILED`) · 미등재 의심(후보 없음 + 224 중복 확인 `NO_CANDIDATE`일 때만, 항상 "K-apt 등록 여부는 확정할 수 없어요"와 함께) ·
원문 미보관(최근 결손 100건 표본의 `sourceRecordIds=[]`, 표본이면 표본 기준임을 밝힘) · 동 정보 없음(`countsByDong[""]`).
224 중복 확인(`POST duplicate-check`)은 매처 후보가 없는 묶음의 작업 화면에서만 부르고 목록 행마다 부르지 않습니다. 문구 금지어는 `copy.test.ts` 가 검사합니다.

### 연결 규칙·제외 규칙

- 범위는 "단지 전체"/"특정 동" 라디오를 **둘 다 선택 안 된 상태**로 시작합니다. "특정 동"인데 동이 비면 요청을 만들지 않습니다(단지 전체로 바꾸지 않음). 단지 전체만 `aptDong: ''`.
- 규칙 적용은 영향 미리보기 → 확인 체크 → 적용만 허용합니다. 적용 본문은 미리보기와 같은 `{aptSeq, aptDong, apartmentId}` 이고, 범위·대상이 바뀌면 다시 미리보기입니다.
  적용이 곧 범위 안 PENDING 결손 재처리이고 이후 수집도 규칙을 따릅니다(결손 선택 재처리 기능은 두지 않음).
- 결과는 `reprocess` 로 성공/일부/실패/건너뜀을 나누고, 성공이 아니면 "다시 처리"(같은 본문 재적용 → 서버가 `created=false` + 재처리)를 줍니다. 네트워크 오류·5xx 는 자동 재요청 없이 규칙·결손을 다시 불러옵니다.
- 저장 거래를 바꿔야 하는 경우는 이 화면에서 바꾸지 않고 227 재연결 화면으로 넘깁니다(`buildRelinkUrl(…, { from: 'unmatched', returnTo })`):
  미리보기 `EXISTING_TRANSACTIONS_AFFECTED` → `RULE_APPLY`, 같은 범위 다른 아파트 규칙 → `RULE_UPDATE`, 적용 409 → `data.relinkRequest`,
  단지 제외 409 → 범위만, 규칙 삭제 미리보기 `attachedTransactions>0` → `RULE_RELEASE`.
- 제외는 개별 거래(`TRANSACTION`, 결손 목록 행)·단지/동(`COMPLEX`, 헤더 버튼) 둘이고 사유가 필수입니다. 해제는 제외 목록에서 확인 창만 두고 사유를 받지 않습니다(API 본문 없음).
- 새 단지 등록은 224 `buildApartmentRegisterUrl(registerPrefill(묶음), 현재 작업 화면 URL)` 이고, 돌아오면 `linkApartmentId` 를 대상으로 고른 뒤 주소에서 지웁니다.

### API 모듈

- `src/api/transactionGaps.ts` — 묶음(`aptSeq` 필터 포함)·결손·원문 조회, 원문 재수집. 쿼리 키 `['admin', 'apartment', 'transaction-gaps', …]`
- `src/api/exclusions.ts` — 제외 생성·목록·해제. 쿼리 키 `['admin', 'apartment', 'exclusions', …]`
- `src/api/matchRules.ts` — 227 목록 조회에 미리보기·적용·삭제 미리보기·삭제를 더함
- 변경 성공·일부·409 충돌 뒤 `invalidateQueries({ queryKey: ['admin', 'apartment'] })` 한 번으로 묶음·결손·규칙·제외·227·224 캐시를 함께 갱신합니다.

### 로컬 확인

1. 백엔드 local + `VITE_ADMIN_AUTH_MODE=server` 로 띄우고 로그인합니다(224 와 같음).
2. 결손 사례 찾기:
   `SELECT payload->>'aptSeq' AS apt_seq, reason_code, count(*) FROM ingest_gap WHERE data_type='TRANSACTION' AND status='PENDING' GROUP BY 1,2 ORDER BY 3 DESC LIMIT 30;`
3. 규칙 적용·제외·해제는 **로컬 복제 DB 에서만** 실행합니다(되돌리기 어려움). 원문 재수집은 공공데이터를 호출하므로 키·호출량을 확인한 뒤 작은 범위(1구·1개월)로만 합니다.

## 권한과 보안

- 메뉴 묶음 하나 = 권한 하나: 커뮤니티 `COMMUNITY`, 수익 모델 `BM`, 아파트·실거래 `APARTMENT`, 리뷰·인증 `REVIEW`, AI 운영 `AI_OPS`
- 화면 숨김·403 화면은 **보조 UX** 입니다. 실제 차단은 서버가 모든 관리자 API 에서 다시 검사합니다(BE-071).
- 로그아웃·세션 만료 시 화면 조회 캐시를 모두 비우고, 뒤로가기(bfcache)로 이전 화면이 보이면 새로 불러옵니다.
- 로그인 후에는 막혔던 주소가 아니라 항상 홈에서 시작합니다.

## 백엔드(BE-071) 인증 계약

| 요청                                                    | 응답                                                                 |
| ------------------------------------------------------- | -------------------------------------------------------------------- |
| `POST /api/v1/admin/auth/login` `{ loginId, password }` | 관리자 세션 쿠키(HttpOnly) 발급 + `{ adminId, name, permissions[] }` |
| `GET /api/v1/admin/auth/me`                             | 세션이 있으면 위와 같은 정보, 없으면 401                             |
| `POST /api/v1/admin/auth/logout`                        | 세션 폐기                                                            |

- 응답은 백엔드 공통 형식 `{ success, code, message, data }` 를 그대로 씁니다.
- 앱 토큰(Bearer)은 쓰지 않습니다. 모든 요청에 `credentials: 'include'`.
- CSRF: 서버가 `XSRF-TOKEN` 쿠키를 내려 주고, `client.ts` 가 변경 요청(POST 등)에 `X-XSRF-TOKEN` 헤더로 돌려보냅니다.
- 세션은 요청이 없으면 30분, 로그인 후 최대 8시간에 끝나고, 같은 아이디로 5번 틀리면 15분 잠깁니다(서버 기본값, 환경변수로 변경 가능).
- 2026-10-23 develop 기준 로컬 백엔드로 로그인·권한별 메뉴·403·새로고침·세션 만료·로그아웃을 확인했습니다.

### 로컬 백엔드로 실제 로그인해 보기

1. 백엔드 실행 환경에 첫 관리자 계정 값을 넣고 띄웁니다. 계정이 없을 때 한 번만 모든 권한으로 만들어집니다.
   `SSABANGPALBANG_ADMIN_BOOTSTRAP_LOGIN_ID`, `SSABANGPALBANG_ADMIN_BOOTSTRAP_PASSWORD`(선택 `SSABANGPALBANG_ADMIN_BOOTSTRAP_NAME`)
2. 관리자 웹을 가짜 로그인 없이 띄웁니다: `.env.local` 의 `VITE_ADMIN_AUTH_MODE` 를 `server` 로 바꾸고 `npm run dev`
3. `http://localhost:5174/admin/` 에서 위 계정으로 로그인합니다.

## 배포 (INF-007)

- `npm run build` 결과 `dist/` 를 `/admin/` 경로로 정적 서빙합니다(Vite `base: '/admin/'`).
- 새로고침·직접 주소 입력이 동작하려면 `/admin/` 아래 없는 파일 요청을 `index.html` 로 돌려야 합니다.
- 끝 슬래시 없는 `/admin` 도 `/admin/` 으로 넘겨야 합니다. 라우터가 홈 주소를 `/admin` 으로 만들어서, 빠지면 홈에서 새로고침·뒤로가기를 할 때 화면이 안 뜹니다(개발 서버는 `vite.config.ts` 가 같은 처리를 합니다).

운영 nginx 설정·릴리즈 설치·롤백·산출물 점검·smoke는 [docs/ops/ADMIN_WEB_RELEASE.md](../docs/ops/ADMIN_WEB_RELEASE.md)가 기준입니다
(스니펫 `infra/nginx/snippets/ssabangpalbang-admin-web.conf`, 설치 `infra/nginx/install-admin-web.sh`). 빌드 env는 `VITE_KAKAO_MAP_APP_KEY`,
`VITE_FIELD_VISIT_OVERVIEW`만 허용하고, 빌드 뒤 `sh ../infra/nginx/install-admin-web.sh check --dist dist` 로 점검합니다.

- 검색 노출 방지: `index.html` 에 `noindex` 를 넣어 두었습니다.
- 등록 화면 카카오 지도: 운영 빌드(`npm run build`) 때 `VITE_KAKAO_MAP_APP_KEY` 를 env 로 주입해야 번들에 들어갑니다(없으면 기존 등록 화면).
  CSP 헤더를 붙이면 `script-src`·`img-src`·`connect-src` 에 `dapi.kakao.com`, `*.daumcdn.net`·`*.kakaocdn.net`(지도 타일·SDK 본체·이미지)을 허용해야 합니다.

## BM 공통 사진 편집기 (FE-036 연결용)

`BmPhotoManager`는 세 BM 유형의 **저장된 초안**에 끼우는 공통 모듈입니다. 전체 BM 폼 구현은 아닙니다.

```tsx
<BmPhotoManager
  target={savedId ? { resource: 'presale-campaigns', id: savedId } : null}
  onApplied={(result) => {
    setTargetVersion(result.targetVersion);
    setDetailsRevision(result.detailsRevision);
    // 부모 폼의 기존 검수/상태 조회도 무효화: 사진 변경은 DRAFT + 승인 해제입니다.
    queryClient.invalidateQueries({ queryKey: ['admin', 'bm', 'campaign', savedId] });
  }}
/>
```

- `resource`: `presale-campaigns` / `partners` / `listings`. 미저장 ID로 업로드하지 않습니다.
- 적용 응답의 새 version을 부모에 반드시 반영한 후 다음 수정/검수 요청에 사용합니다.
- 업로드 완료(READY)와 목록 적용은 별개입니다. 실패한 파일은 적용하지 않으며 409를 자동 덮어쓰지 않습니다.
- JSON·인증 사진 조회는 기존 쿠키 세션/CSRF·401 캐시 정리 경로를 공유합니다. 외부 PUT에는 관리자 인증 정보를 넣지 않습니다.
- 저장소 준비 전 503이며 기본 비활성입니다. `contracts/bm-ad-image-storage-v1.md`와 INF-008 실파일 E2E가 별도 선행 조건입니다.
- 개발 서버의 `/admin/bm/photo-preview`에서 실제 공통 컴포넌트를 예시 어댑터로 확인할 수 있습니다. production에는 경로/예시 코드가 들어가지 않습니다. 기존 BM 준비 중 경로는 유지합니다.
- JPEG/PNG 최대 20장, 장당 10MiB/24MP, 사용권 근거 500자. 미사용 업로드는 24시간 후 정리 대상이며 과거 적용 이력은 임의 삭제하지 않습니다.
- 재시도는 성공한 PUT 단계를 보존해 같은 assetId/completeId의 완료 확인부터 재개합니다. 완료 응답만 유실돼도 PREPARE로 되돌아가지 않습니다. 미사용 grant가 만료됐으면 기존 자산 취소 후 새 요청 UUID로 준비하고, 준비 응답 유실 뒤 만료 재응답도 구분합니다.
