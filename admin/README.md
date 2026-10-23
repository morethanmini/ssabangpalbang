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

## 백엔드(BE-071)와 맞출 인증 계약 — 확정 전 가정

| 요청 | 응답 |
| --- | --- |
| `POST /api/v1/admin/auth/login` `{ loginId, password }` | 관리자 세션 쿠키(HttpOnly) 발급 + `{ adminId, name, permissions[] }` |
| `GET /api/v1/admin/auth/me` | 세션이 있으면 위와 같은 정보, 없으면 401 |
| `POST /api/v1/admin/auth/logout` | 세션 폐기 |

- 응답은 백엔드 공통 형식 `{ success, code, message, data }` 를 그대로 씁니다.
- 앱 토큰(Bearer)은 쓰지 않습니다. 모든 요청에 `credentials: 'include'`.
- CSRF: `XSRF-TOKEN` 쿠키가 있으면 변경 요청에 `X-XSRF-TOKEN` 헤더를 붙입니다(Spring 기본 이름). 방식이 다르면 `api/client.ts` 만 바꿉니다.

## 배포 (INF-007)

- `npm run build` 결과 `dist/` 를 `/admin/` 경로로 정적 서빙합니다(Vite `base: '/admin/'`).
- 새로고침·직접 주소 입력이 동작하려면 `/admin/` 아래 없는 파일 요청을 `index.html` 로 돌려야 합니다. nginx 예:

```nginx
location /admin/ {
    alias /var/www/ssabangpalbang-admin/;
    try_files $uri $uri/ /admin/index.html;
}
```

- 검색 노출 방지: `index.html` 에 `noindex` 를 넣어 두었습니다.
