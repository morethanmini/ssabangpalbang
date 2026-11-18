import Ionicons from '@expo/vector-icons/Ionicons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Stack, useFocusEffect, useLocalSearchParams, useRouter } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import {
  ActivityIndicator,
  AppState,
  Pressable,
  Share,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { appAlert } from '@/components/AppDialog';
import { GlassIconButton } from '@/components/GlassIconButton';
import { ChatbotModal } from '@/features/chatbot/ChatbotModal';
import type { TransactionLinkFilter } from '@/features/chatbot/chatbotTransactionLink';

import {
  DARK_GREEN_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SCREEN_BACKGROUND_COLOR,
  SOFT_GREEN_COLOR,
} from '@/constants/colors';
import { FloatingTabBar } from '@/components/FloatingTabBar';
import {
  getApartmentCumulativeReport,
  getApartmentDetail,
  getApartmentReports,
  getApartmentStudies,
  getApartmentTransactions,
  type ApartmentDetail,
} from '@/features/apartment/api/apartmentDetail';
import {
  ApartmentDetailListSheet,
  type ApartmentDetailPanel,
} from '@/features/apartment/components/detail/ApartmentDetailListSheet';
import { ApartmentDetailScene } from '@/features/apartment/components/detail/ApartmentDetailScene';
import { ApartmentTransactionSheet } from '@/features/apartment/components/detail/ApartmentTransactionSheet';
import { buildCumulativeHighlights } from '@/features/apartment/cumulativeReport';
import { ApartmentReviewFormSheet } from '@/features/apartmentReview/ApartmentReviewFormSheet';
import { ApartmentReviewSheet } from '@/features/apartmentReview/ApartmentReviewSheet';
import {
  apartmentReviewQueryKeys,
  getApartmentReviewSummary,
} from '@/features/apartmentReview/api/apartmentReviewApi';
import { favoriteApartment, unfavoriteApartment } from '@/features/member/api/favorites';
import { AuthSessionChangedError, AuthSessionExpiredError } from '@/lib/authenticatedFetch';
import { isCoreTrack } from '@/lib/releaseTrack';
import { usePartnerFeedStatus } from '@/features/advertising/usePartnerFeedStatus';
import { useListingFeedStatus } from '@/features/advertising/useListingFeedStatus';

/** 화면 내 목록 시트에서 한 번에 노출할 최대 건수. API 허용 범위(1~100) 안입니다. */
const LIST_SIZE = 100;

export const apartmentDetailQueryKey = (apartmentId: number) => ['apartment', apartmentId] as const;

function isSessionTransition(error: unknown): boolean {
  return error instanceof AuthSessionExpiredError || error instanceof AuthSessionChangedError;
}

function DetailState({
  isLoading = false,
  message,
  onBack,
  onRetry,
}: {
  isLoading?: boolean;
  message: string;
  onBack: () => void;
  onRetry?: () => void;
}) {
  const insets = useSafeAreaInsets();

  return (
    <View style={styles.stateScene}>
      <View style={[styles.stateHeader, { top: insets.top + 8 }]}>
        <GlassIconButton accessibilityLabel="뒤로 가기" onPress={onBack}>
          <Ionicons color={DARK_GREEN_COLOR} name="chevron-back" size={25} />
        </GlassIconButton>
      </View>

      <View style={styles.stateCard}>
        {isLoading ? (
          <View style={styles.loadingMark}>
            <ActivityIndicator color={PRIMARY_COLOR} />
          </View>
        ) : (
          <Ionicons color={MUTED_TEXT_COLOR} name="alert-circle-outline" size={30} />
        )}
        <Text style={styles.stateMessage}>{message}</Text>
        {onRetry !== undefined ? (
          <Pressable
            accessibilityRole="button"
            onPress={onRetry}
            style={({ pressed }) => [styles.retryButton, pressed && styles.pressed]}
          >
            <Text style={styles.retryText}>다시 시도</Text>
          </Pressable>
        ) : null}
      </View>
    </View>
  );
}

export default function ApartmentDetailScreen() {
  const { id } = useLocalSearchParams<{ id?: string | string[] }>();
  const rawId = Array.isArray(id) ? id[0] : id;
  const apartmentId = Number(rawId);
  const isValidId = Number.isInteger(apartmentId) && apartmentId >= 1;
  const router = useRouter();
  const queryClient = useQueryClient();
  const [activePanel, setActivePanel] = useState<ApartmentDetailPanel | null>(null);
  const [isChatOpen, setIsChatOpen] = useState(false);
  const [isTransactionSheetOpen, setIsTransactionSheetOpen] = useState(false);
  // 챗봇 실거래 답변의 '실거래 보기'로 열 때만 값이 있다(AI-001).
  const [transactionLinkFilter, setTransactionLinkFilter] =
    useState<TransactionLinkFilter | null>(null);
  const [isReviewSheetOpen, setIsReviewSheetOpen] = useState(false);
  const [isReviewFormOpen, setIsReviewFormOpen] = useState(false);
  const [isAdvertisingFocused, setIsAdvertisingFocused] = useState(false);
  const [isAdvertisingForeground, setIsAdvertisingForeground] = useState(
    AppState.currentState === 'active',
  );
  useFocusEffect(
    useCallback(() => {
      setIsAdvertisingFocused(true);
      return () => setIsAdvertisingFocused(false);
    }, []),
  );
  useEffect(() => {
    const subscription = AppState.addEventListener('change', (state) =>
      setIsAdvertisingForeground(state === 'active'),
    );
    return () => subscription.remove();
  }, []);

  const detailQuery = useQuery({
    queryKey: apartmentDetailQueryKey(apartmentId),
    enabled: isValidId,
    queryFn: () => getApartmentDetail(apartmentId),
  });

  const transactionArea = detailQuery.data?.latestTransaction?.exclusiveArea ?? undefined;
  const transactionsQuery = useQuery({
    queryKey: ['apartment', apartmentId, 'transactions', 'trend', transactionArea] as const,
    enabled: isValidId && transactionArea !== undefined,
    queryFn: () =>
      getApartmentTransactions(apartmentId, {
        exclusiveArea: transactionArea,
        page: 0,
        size: 100,
        sort: 'DEAL_DATE_DESC',
      }),
  });

  const studiesQuery = useQuery({
    queryKey: ['apartment', apartmentId, 'studies', LIST_SIZE] as const,
    enabled: isValidId && activePanel === 'studies',
    queryFn: () => getApartmentStudies(apartmentId, 0, LIST_SIZE),
  });

  const reportsQuery = useQuery({
    queryKey: ['apartment', apartmentId, 'reports', LIST_SIZE] as const,
    enabled: isValidId && activePanel === 'reports',
    queryFn: () => getApartmentReports(apartmentId, 0, LIST_SIZE),
  });

  // MENTOR-05: 살아 있는 공개본이 있는 리포트만. 총 건수는 상세의 publishedReportCount와 같은 조건이다.
  const publishedReportsQuery = useQuery({
    queryKey: ['apartment', apartmentId, 'reports', 'published', LIST_SIZE] as const,
    enabled: isValidId && activePanel === 'publishedReports',
    queryFn: () => getApartmentReports(apartmentId, 0, LIST_SIZE, true),
  });

  // 공개본·리포트 화면에서 돌아오면 철회·숨김·삭제가 개수와 목록에 바로 보이게 다시 읽는다.
  const hasFocusedOnce = useRef(false);
  const refetchDetail = detailQuery.refetch;
  useFocusEffect(
    useCallback(() => {
      if (!hasFocusedOnce.current) {
        hasFocusedOnce.current = true;
        return;
      }
      void refetchDetail();
      void queryClient.invalidateQueries({ queryKey: ['apartment', apartmentId, 'reports'] });
    }, [apartmentId, queryClient, refetchDetail]),
  );

  // AI-011: 방문 리포트가 2개 이상일 때만 누적 요약을 읽는다. 실패하면 카드만 숨기고 목록은 그대로 보인다.
  const cumulativeQuery = useQuery({
    queryKey: ['apartment', apartmentId, 'reports', 'cumulative'] as const,
    enabled:
      isValidId && activePanel === 'reports' && (detailQuery.data?.completedReportCount ?? 0) >= 2,
    queryFn: () => getApartmentCumulativeReport(apartmentId),
  });

  // 단지 리뷰(FE-037)는 공개 UGC 라 gps 빌드에만 있습니다(core 범위 제외).
  const reviewSummaryQuery = useQuery({
    queryKey: apartmentReviewQueryKeys.summary(apartmentId, null),
    enabled: isValidId && !isCoreTrack,
    queryFn: () => getApartmentReviewSummary(apartmentId, null),
  });

  const detail = detailQuery.data;
  const listingFeed = useListingFeedStatus(
    { placement: 'DETAIL', apartmentId },
    {},
    isValidId &&
      detail?.apartmentId === apartmentId &&
      isAdvertisingFocused &&
      isAdvertisingForeground,
  );
  usePartnerFeedStatus(
    apartmentId,
    null,
    isValidId &&
      detail?.apartmentId === apartmentId &&
      isAdvertisingFocused &&
      isAdvertisingForeground,
  );

  const favoriteMutation = useMutation({
    mutationFn: () =>
      detail?.favoritedByMe === true
        ? unfavoriteApartment(apartmentId)
        : favoriteApartment(apartmentId),
    onSuccess: (result) => {
      queryClient.setQueryData<ApartmentDetail>(apartmentDetailQueryKey(apartmentId), (previous) =>
        previous === undefined ? previous : { ...previous, favoritedByMe: result.favoritedByMe },
      );
      void queryClient.invalidateQueries({
        queryKey: ['member', 'me', 'favorite-apartments'],
      });
    },
    onError: (error) => {
      // 공통 인증 계층이 로그인 화면 전환을 담당하므로 세션 전환 중에는 중복 경고를 띄우지 않습니다.
      if (isSessionTransition(error)) return;
      appAlert(
        '찜 상태를 바꾸지 못했어요',
        error instanceof Error ? error.message : '잠시 후 다시 시도해 주세요.',
      );
    },
  });

  const handleShare = async () => {
    if (detail === undefined) return;

    const message = [detail.name, detail.address].filter(Boolean).join('\n');
    try {
      await Share.share({ message, title: detail.name });
    } catch {
      appAlert('공유할 수 없어요', '잠시 후 다시 시도해 주세요.');
    }
  };

  const handleStudyPress = (studyId: number) => {
    setActivePanel(null);
    router.push({
      pathname: '/(app)/study/[id]',
      params: { id: String(studyId) },
    });
  };

  const handleReportPress = (reportId: number) => {
    setActivePanel(null);
    router.push({
      pathname: '/(app)/report/[reportId]',
      params: { reportId: String(reportId), fromTab: 'map' },
    });
  };

  const handlePublicationPress = (publicationId: number) => {
    setActivePanel(null);
    router.push({
      pathname: '/(app)/report-publication/[publicationId]',
      params: { publicationId: String(publicationId) },
    });
  };

  let content: ReactNode;

  if (!isValidId) {
    content = (
      <DetailState message="아파트 정보를 찾을 수 없습니다." onBack={() => router.back()} />
    );
  } else if (detailQuery.isPending) {
    content = (
      <DetailState
        isLoading
        message="단지 배치도와 정보를 불러오고 있어요."
        onBack={() => router.back()}
      />
    );
  } else if (detailQuery.isError || detail === undefined) {
    content = (
      <DetailState
        message={
          detailQuery.error instanceof Error
            ? detailQuery.error.message
            : '아파트 정보를 불러오지 못했습니다.'
        }
        onBack={() => router.back()}
        onRetry={() => void detailQuery.refetch()}
      />
    );
  } else {
    const isStudiesPanel = activePanel === 'studies';
    const isPublishedPanel = activePanel === 'publishedReports';
    const activeQuery = isStudiesPanel
      ? studiesQuery
      : isPublishedPanel
        ? publishedReportsQuery
        : reportsQuery;
    const activeItems = activeQuery.data?.content ?? [];
    const totalElements =
      activeQuery.data?.totalElements ??
      (isStudiesPanel
        ? (detail.recruitingStudyCount ?? 0)
        : isPublishedPanel
          ? (detail.publishedReportCount ?? 0)
          : (detail.completedReportCount ?? 0));

    content = (
      <>
        <ApartmentDetailScene
          motionActive={isAdvertisingFocused && isAdvertisingForeground && !activePanel && !isChatOpen && !isTransactionSheetOpen && !isReviewSheetOpen && !isReviewFormOpen}
          listingFeed={listingFeed}
          detail={detail}
          favoritePending={favoriteMutation.isPending}
          onBack={() => router.back()}
          // core 빌드는 AI 챗봇·스터디·리포트가 없어 해당 진입점을 넘기지 않습니다.
          onOpenChatbot={isCoreTrack ? undefined : () => setIsChatOpen(true)}
          onOpenReports={isCoreTrack ? undefined : () => setActivePanel('reports')}
          onOpenStudies={isCoreTrack ? undefined : () => setActivePanel('studies')}
          onOpenTransactions={() => {
            setTransactionLinkFilter(null);
            setIsTransactionSheetOpen(true);
          }}
          onOpenReviews={isCoreTrack ? undefined : () => setIsReviewSheetOpen(true)}
          reviewSummary={reviewSummaryQuery.data ?? null}
          onRetryTransactions={() => void transactionsQuery.refetch()}
          onShare={() => void handleShare()}
          onToggleFavorite={() => favoriteMutation.mutate()}
          transactions={transactionsQuery.data?.content ?? []}
          transactionsFailed={transactionsQuery.isError}
        />

        <ApartmentTransactionSheet
          apartmentId={apartmentId}
          apartmentName={detail.name}
          initialFilter={transactionLinkFilter}
          latestArea={transactionArea ?? null}
          onClose={() => setIsTransactionSheetOpen(false)}
          visible={isTransactionSheetOpen}
        />

        {!isCoreTrack && (
          <>
            <ApartmentReviewSheet
              apartmentId={apartmentId}
              apartmentName={detail.name}
              onClose={() => setIsReviewSheetOpen(false)}
              onWrite={() => setIsReviewFormOpen(true)}
              visible={isReviewSheetOpen}
            />
            <ApartmentReviewFormSheet
              apartmentId={apartmentId}
              apartmentName={detail.name}
              onClose={() => setIsReviewFormOpen(false)}
              visible={isReviewFormOpen}
            />
          </>
        )}

        <ApartmentDetailListSheet
          apartmentName={detail.name}
          cumulative={buildCumulativeHighlights(cumulativeQuery.data)}
          isError={activeQuery.isError}
          isPending={activeQuery.isPending}
          items={activeItems}
          onClose={() => setActivePanel(null)}
          onPublicationPress={handlePublicationPress}
          onReportFilterChange={setActivePanel}
          onReportPress={handleReportPress}
          onRetry={() => void activeQuery.refetch()}
          onStudyPress={handleStudyPress}
          panel={activePanel}
          totalElements={totalElements}
        />
      </>
    );
  }

  return (
    <View style={styles.container}>
      <Stack.Screen options={{ headerShown: false }} />
      <StatusBar style="dark" />
      {content}
      <FloatingTabBar activeTab="map" />

      {!isCoreTrack && (
        <ChatbotModal
          apartmentId={apartmentId}
          apartmentName={detail?.name}
          onClose={() => setIsChatOpen(false)}
          onOpenTransactions={(filter) => {
            setIsChatOpen(false);
            setTransactionLinkFilter(filter);
            setIsTransactionSheetOpen(true);
          }}
          open={isChatOpen}
        />
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  container: { flex: 1, backgroundColor: SCREEN_BACKGROUND_COLOR },
  stateScene: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: 24,
    backgroundColor: '#E7EBE6',
  },
  stateHeader: { position: 'absolute', left: 16 },
  stateCard: {
    width: '100%',
    maxWidth: 320,
    alignItems: 'center',
    gap: 13,
    paddingHorizontal: 24,
    paddingVertical: 28,
    borderRadius: 24,
    borderWidth: 1,
    borderColor: 'rgba(255,255,255,0.82)',
    backgroundColor: 'rgba(255,255,255,0.78)',
  },
  loadingMark: {
    width: 52,
    height: 52,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 26,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  stateMessage: {
    fontSize: 15,
    lineHeight: 22,
    fontWeight: '600',
    color: MUTED_TEXT_COLOR,
    textAlign: 'center',
  },
  retryButton: {
    minHeight: 44,
    justifyContent: 'center',
    paddingHorizontal: 21,
    borderRadius: 22,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  retryText: { fontSize: 14, fontWeight: '800', color: PRIMARY_COLOR },
  pressed: { opacity: 0.68 },
});
