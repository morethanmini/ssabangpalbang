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

| 명령 | 내용 |
| --- | --- |
| `npm run dev` | 개발 서버 (`/api` 요청은 `VITE_DEV_API_TARGET`, 기본 `http://localhost:8080` 로 전달) |
| `npm run typecheck` | 타입 검사 |
| `npm test` | 권한·메뉴 규칙 단위 테스트 |
| `npm run build` | 타입 검사 후 `dist/` 생성 |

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
├─ components/         BrandMark(영문 로고)·PageHeader(화면 큰 제목)·FullPageSpinner
├─ layout/AdminLayout.tsx 왼쪽 메뉴 + 상단 바 + 본문
└─ pages/              로그인·홈·403·404·준비 중 화면
```

## 화면 추가하는 법 (담당자용)

### 1. API 함수 추가 — `src/api/<도메인>.ts`

```ts
import { request } from './client';

export interface AdCampaign { id: number; title: string; status: 'PENDING' | 'ACTIVE' | 'STOPPED' }

export const getAdCampaigns = (page: number) =>
  request<{ content: AdCampaign[]; totalElements: number }>('/bm/ads', { query: { page, size: 20 } });

export const stopAdCampaign = (id: number) => request<void>(`/bm/ads/${id}/stop`, { method: 'POST' });
```

- 주소는 `/api/v1/admin` 뒤 부분만 씁니다. 쿠키·에러·401(세션 만료) 처리는 `client.ts` 가 알아서 합니다.
- API 주소 앞부분은 권한마다 정해져 있습니다. 서버가 이 앞부분으로 권한을 검사하므로(BE-071) 다른 앞부분을 쓰면 403 이 납니다.

  | 권한 | API 앞부분 | 예 |
  | --- | --- | --- |
  | `COMMUNITY` | `/community/` | `/community/reports` |
  | `BM` | `/bm/` | `/bm/ads` |
  | `APARTMENT` | `/apartment/` (단수) | `/apartment/transactions/unmatched` |
  | `REVIEW` | `/review/` | `/review/verifications` |
  | `AI_OPS` | `/ai-ops/` | `/ai-ops/runs` |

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
      pagination={{ current: page + 1, pageSize: 20, total: data?.totalElements, onChange: (p) => setPage(p - 1) }}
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

| 종류 | 형식 | 예 |
| --- | --- | --- |
| 목록 | `/<메뉴>/<대상 복수형>` | `/bm/ads`, `/apartments` |
| 상세 | `/<메뉴>/<대상>/:id` | `/bm/ads/12` |
| 등록 | `/<메뉴>/<대상>/new` | `/bm/ads/new` |

숫자만 있는 주소(`/admin/1`)는 쓰지 않습니다. 브라우저 주소에는 앞에 `/admin` 이 붙습니다.

## 권한과 보안

- 메뉴 묶음 하나 = 권한 하나: 커뮤니티 `COMMUNITY`, 수익 모델 `BM`, 아파트·실거래 `APARTMENT`, 리뷰·인증 `REVIEW`, AI 운영 `AI_OPS`
- 화면 숨김·403 화면은 **보조 UX** 입니다. 실제 차단은 서버가 모든 관리자 API 에서 다시 검사합니다(BE-071).
- 로그아웃·세션 만료 시 화면 조회 캐시를 모두 비우고, 뒤로가기(bfcache)로 이전 화면이 보이면 새로 불러옵니다.
- 로그인 후에는 막혔던 주소가 아니라 항상 홈에서 시작합니다.

## 백엔드(BE-071) 인증 계약

| 요청 | 응답 |
| --- | --- |
| `POST /api/v1/admin/auth/login` `{ loginId, password }` | 관리자 세션 쿠키(HttpOnly) 발급 + `{ adminId, name, permissions[] }` |
| `GET /api/v1/admin/auth/me` | 세션이 있으면 위와 같은 정보, 없으면 401 |
| `POST /api/v1/admin/auth/logout` | 세션 폐기 |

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

nginx 예:

```nginx
location = /admin {
    return 301 /admin/;
}

location /admin/ {
    alias /var/www/ssabangpalbang-admin/;
    try_files $uri $uri/ /admin/index.html;
}
```

- 검색 노출 방지: `index.html` 에 `noindex` 를 넣어 두었습니다.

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
