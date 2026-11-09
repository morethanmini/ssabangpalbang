import {
  BuildOutlined,
  CommentOutlined,
  HomeOutlined,
  RobotOutlined,
  SafetyCertificateOutlined,
  ShopOutlined,
} from '@ant-design/icons';
import { lazy, Suspense, type ReactNode } from 'react';

import type { AdminPermission, RouteAccess } from '@/auth/types';
import { AiRunsPage } from '@/pages/ai/AiRunsPage';
import { ApartmentDetailPage } from '@/pages/apartments/ApartmentDetailPage';
import { ApartmentEditPage } from '@/pages/apartments/ApartmentEditPage';
import { ApartmentListPage } from '@/pages/apartments/ApartmentListPage';
import { ApartmentMergePage } from '@/pages/apartments/ApartmentMergePage';
import { ApartmentRegisterPage } from '@/pages/apartments/ApartmentRegisterPage';
import { ApartmentTransferPage } from '@/pages/apartments/ApartmentTransferPage';
import { KaptDuplicateListPage } from '@/pages/apartments/KaptDuplicateListPage';
import { CampaignListPage } from '@/pages/bm/ads/CampaignListPage';
import { BusinessListPage } from '@/pages/bm/businesses/BusinessListPage';
import { ListingAdminPage } from '@/pages/bm/listings/ListingAdminPage';
import { PartnerListPage } from '@/pages/bm/partners/PartnerListPage';
import { InquiryOperationsPage } from '@/pages/bm/InquiryOperationsPage';
import { PerformancePage } from '@/pages/bm/PerformancePage';
import { FieldVisitOverviewPage } from '@/pages/fieldVisit/FieldVisitOverviewPage';
import { HomePage } from '@/pages/HomePage';
import { PlaceholderPage } from '@/pages/PlaceholderPage';
import { LinkDetailPage } from '@/pages/transactions/matches/LinkDetailPage';
import { LinkReviewListPage } from '@/pages/transactions/matches/LinkReviewListPage';
import { RelinkHistoryDetailPage } from '@/pages/transactions/matches/RelinkHistoryDetailPage';
import { RelinkHistoryListPage } from '@/pages/transactions/matches/RelinkHistoryListPage';
import { RelinkPage } from '@/pages/transactions/matches/RelinkPage';
import { ExclusionListPage } from '@/pages/transactions/unmatched/ExclusionListPage';
import { UnmatchedPage } from '@/pages/transactions/unmatched/UnmatchedPage';
import { VerificationsPage } from '@/pages/verifications/VerificationsPage';

/**
 * 관리자 웹 화면 목록표 (앤테나 routes 패턴).
 *
 * 화면을 추가할 때는 여기에 한 줄만 추가하면 문지기(권한 검사)와 왼쪽 메뉴가 자동으로 붙습니다.
 * 주소 규칙: 목록 /메뉴/대상(복수형 영어), 상세 /메뉴/대상/:id, 등록 /메뉴/대상/new
 * (브라우저 주소는 앞에 /admin 이 붙습니다. 예: /admin/apartments)
 */
export type MenuGroupKey = 'community' | 'bm' | 'apartment' | 'review' | 'ai';

export interface MenuGroup {
  key: MenuGroupKey;
  label: string;
  icon: ReactNode;
  /** 이 묶음을 볼 수 있는 권한. 메뉴 묶음 하나 = 권한 하나 */
  permission: AdminPermission;
}

export const MENU_GROUPS: MenuGroup[] = [
  { key: 'community', label: '커뮤니티', icon: <CommentOutlined />, permission: 'COMMUNITY' },
  { key: 'bm', label: '수익 모델', icon: <ShopOutlined />, permission: 'BM' },
  { key: 'apartment', label: '아파트·실거래', icon: <BuildOutlined />, permission: 'APARTMENT' },
  { key: 'review', label: '리뷰·인증', icon: <SafetyCertificateOutlined />, permission: 'REVIEW' },
  { key: 'ai', label: 'AI 운영', icon: <RobotOutlined />, permission: 'AI_OPS' },
];

export interface AdminRoute {
  path: string;
  title: string;
  access: RouteAccess;
  element: ReactNode;
  /** 왼쪽 메뉴에 넣을 묶음. 없으면 메뉴에 안 보이는 화면(상세·등록 등) */
  menu?: MenuGroupKey;
}

function placeholder(title: string, owner: string, issue: string) {
  return <PlaceholderPage title={title} owner={owner} issue={issue} />;
}

export const ADMIN_ROUTES: AdminRoute[] = [
  { path: '/', title: '홈', access: 'authenticated', element: <HomePage /> },

  // 커뮤니티
  {
    path: '/community/reports',
    title: '신고함·콘텐츠 조회',
    access: 'COMMUNITY',
    menu: 'community',
    element: placeholder('신고함·콘텐츠 조회', '이상민', 'BE-021'),
  },

  // 수익 모델
  {
    path: '/bm/inquiries',
    title: '상담 문의',
    access: 'BM',
    menu: 'bm',
    element: <InquiryOperationsPage />,
  },
  {
    path: '/bm/performance',
    title: '광고·제휴 성과',
    access: 'BM',
    menu: 'bm',
    element: <PerformancePage />,
  },
  {
    path: '/bm/businesses',
    title: '사업자 관리',
    access: 'BM',
    menu: 'bm',
    element: <BusinessListPage />,
  },
  {
    path: '/bm/ads',
    title: '분양 광고',
    access: 'BM',
    menu: 'bm',
    element: <CampaignListPage />,
  },
  {
    path: '/bm/partners',
    title: '이사·인테리어 제휴',
    access: 'BM',
    menu: 'bm',
    element: <PartnerListPage />,
  },
  {
    path: '/bm/listings',
    title: '중개사·매물',
    access: 'BM',
    menu: 'bm',
    element: <ListingAdminPage />,
  },

  // 임장 현황(MENTOR-12): 서버 admin.field-visit-overview.enabled 가 꺼져 있으면 404 라서
  // 빌드 값 VITE_FIELD_VISIT_OVERVIEW=true(또는 개발 서버)일 때만 등록한다.
  ...(import.meta.env.DEV || import.meta.env.VITE_FIELD_VISIT_OVERVIEW === 'true'
    ? [
        {
          path: '/apartment/field-visits',
          title: '임장 현황',
          access: 'APARTMENT' as const,
          menu: 'apartment' as const,
          element: <FieldVisitOverviewPage />,
        },
      ]
    : []),

  // 아파트·실거래
  ...(import.meta.env.DEV
    ? [
        {
          path: '/bm/photo-preview',
          title: '사진 관리 미리보기',
          access: 'BM' as const,
          menu: 'bm' as const,
          element: (
            <Suspense fallback={null}>
              {(() => {
                const Preview = lazy(() => import('@/features/bm/photos/BmPhotoPreviewPage'));
                return <Preview />;
              })()}
            </Suspense>
          ),
        },
      ]
    : []),
  {
    path: '/apartments',
    title: '아파트 기준정보',
    access: 'APARTMENT',
    menu: 'apartment',
    element: <ApartmentListPage />,
  },
  // 아파트 기준정보 하위 화면(메뉴 없음, 헤더 버튼으로 진입). 고정 경로가 :id 보다 먼저 맞습니다.
  {
    path: '/apartments/new',
    title: '아파트 수동 등록',
    access: 'APARTMENT',
    element: <ApartmentRegisterPage />,
  },
  {
    path: '/apartments/kapt-duplicates',
    title: 'K-apt 보류 목록',
    access: 'APARTMENT',
    element: <KaptDuplicateListPage />,
  },
  {
    path: '/apartments/merge',
    title: '분할 단지 병합',
    access: 'APARTMENT',
    element: <ApartmentMergePage />,
  },
  {
    path: '/apartments/:id',
    title: '아파트 상세',
    access: 'APARTMENT',
    element: <ApartmentDetailPage />,
  },
  {
    path: '/apartments/:id/edit',
    title: '수동 단지 수정',
    access: 'APARTMENT',
    element: <ApartmentEditPage />,
  },
  {
    path: '/apartments/:id/transfer',
    title: '수동 단지 삭제·이관',
    access: 'APARTMENT',
    element: <ApartmentTransferPage />,
  },
  {
    path: '/transactions/unmatched',
    title: '미매칭 실거래',
    access: 'APARTMENT',
    menu: 'apartment',
    element: <UnmatchedPage />,
  },
  // 미매칭 하위 화면(메뉴 없음, 목록·작업 화면 헤더 버튼으로 진입). 작업 화면은 같은 경로의 ?aptSeq= 입니다.
  {
    path: '/transactions/unmatched/exclusions',
    title: '제외 규칙 목록',
    access: 'APARTMENT',
    element: <ExclusionListPage />,
  },
  {
    path: '/transactions/matches',
    title: '매칭 검수·재매칭',
    access: 'APARTMENT',
    menu: 'apartment',
    element: <LinkReviewListPage />,
  },
  // 매칭 검수·재연결 하위 화면(메뉴 없음, 목록 헤더 버튼·상세에서 진입)
  {
    path: '/transactions/matches/links/:aptSeq',
    title: '연결 상세',
    access: 'APARTMENT',
    element: <LinkDetailPage />,
  },
  {
    path: '/transactions/matches/relink',
    title: '재연결',
    access: 'APARTMENT',
    element: <RelinkPage />,
  },
  {
    path: '/transactions/matches/relinks',
    title: '재연결 이력',
    access: 'APARTMENT',
    element: <RelinkHistoryListPage />,
  },
  {
    path: '/transactions/matches/relinks/:historyId',
    title: '재연결 이력 상세',
    access: 'APARTMENT',
    element: <RelinkHistoryDetailPage />,
  },

  // 리뷰·인증
  {
    path: '/verifications',
    title: '거주 증빙 심사',
    access: 'REVIEW',
    menu: 'review',
    element: <VerificationsPage />,
  },

  // AI 운영
  {
    path: '/ai/runs',
    title: 'AI 실행 모니터링',
    access: 'AI_OPS',
    menu: 'ai',
    element: <AiRunsPage />,
  },
];

export const HOME_MENU_ICON = <HomeOutlined />;
