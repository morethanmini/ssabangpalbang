import Ionicons from '@expo/vector-icons/Ionicons';
import { useInfiniteQuery, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';
import {
  ActivityIndicator,
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { appAlert } from '@/components/AppDialog';
import {
  BORDER_COLOR,
  DARK_GREEN_COLOR,
  ERROR_COLOR,
  LABEL_COLOR,
  MODAL_SCRIM_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SOFT_BACKGROUND_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import {
  experienceTypeLabel,
  formatReviewRating,
  isCertifiedWhenWritten,
  ratingDistribution,
  reviewCertificationBadges,
  type ApartmentReview,
  type ApartmentReviewExperienceType,
  type ReviewCertificationBadge,
} from '@/features/apartmentReview/apartmentReview';
import {
  apartmentReviewQueryKeys,
  deleteMyApartmentReview,
  getApartmentReviewSummary,
  getApartmentReviews,
  getMyApartmentReview,
} from '@/features/apartmentReview/api/apartmentReviewApi';
import { REVIEW_STAR_COLOR, ReviewStars } from '@/features/apartmentReview/ReviewStars';
import { ContentReportSheet } from '@/features/contentReport/ContentReportSheet';
import {
  CONTENT_REPORT_ENABLED,
  contentReportReceivedAlert,
  type ContentReportTarget,
} from '@/features/contentReport/contentReport';
import { AuthSessionChangedError, AuthSessionExpiredError } from '@/lib/authenticatedFetch';

const FILTERS: { value: ApartmentReviewExperienceType | null; label: string }[] = [
  { value: null, label: '전체' },
  { value: 'VISITED', label: '방문 경험' },
  { value: 'RESIDENT', label: '거주 경험' },
];

function formatReviewDate(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return '';
  return `${date.getFullYear()}.${String(date.getMonth() + 1).padStart(2, '0')}.${String(
    date.getDate(),
  ).padStart(2, '0')}`;
}

function isSessionTransition(error: unknown): boolean {
  return error instanceof AuthSessionExpiredError || error instanceof AuthSessionChangedError;
}

/** 임장 인증·거주 인증 배지 줄. 인증이 없으면 아무것도 그리지 않는다(경험 유형만 보인다). */
function CertificationBadges({ badges }: { badges: ReviewCertificationBadge[] }) {
  if (badges.length === 0) return null;
  return (
    <View style={styles.badges}>
      {badges.map((badge) => {
        const current = badge.timing === 'CURRENT';
        return (
          <View
            key={badge.kind}
            accessibilityLabel={`${badge.label}. ${badge.description}`}
            accessible
            style={[styles.badge, !current && styles.badgeMuted]}
          >
            <Ionicons
              color={current ? PRIMARY_COLOR : MUTED_TEXT_COLOR}
              name={badge.kind === 'VISIT' ? 'walk-outline' : 'home-outline'}
              size={13}
            />
            <Text style={[styles.badgeText, !current && styles.badgeTextMuted]}>{badge.label}</Text>
          </View>
        );
      })}
    </View>
  );
}

interface ApartmentReviewSheetProps {
  visible: boolean;
  apartmentId: number;
  apartmentName: string;
  onClose: () => void;
  /** 작성·수정 시트를 연다. */
  onWrite: () => void;
}

/**
 * 아파트 리뷰 목록 시트(FE-037): 평균·개수·분포, 경험 유형 필터, 내 리뷰 수정·삭제, 남의 리뷰 신고.
 * 임장 인증·거주 인증 배지는 서버 값 그대로 그린다. "인증 리뷰만 보기"는 서버 필터가 없어
 * 불러온 목록에서만 거르고, 평균·개수는 전체 기준 그대로다.
 */
export function ApartmentReviewSheet({
  visible,
  apartmentId,
  apartmentName,
  onClose,
  onWrite,
}: ApartmentReviewSheetProps) {
  const insets = useSafeAreaInsets();
  const queryClient = useQueryClient();
  const [filter, setFilter] = useState<ApartmentReviewExperienceType | null>(null);
  const [certifiedOnly, setCertifiedOnly] = useState(false);
  const [reportTarget, setReportTarget] = useState<ContentReportTarget | null>(null);

  const summaryQuery = useQuery({
    queryKey: apartmentReviewQueryKeys.summary(apartmentId, filter),
    enabled: visible,
    queryFn: () => getApartmentReviewSummary(apartmentId, filter),
  });

  const myReviewQuery = useQuery({
    queryKey: apartmentReviewQueryKeys.mine(apartmentId),
    enabled: visible,
    queryFn: () => getMyApartmentReview(apartmentId),
  });

  const listQuery = useInfiniteQuery({
    queryKey: apartmentReviewQueryKeys.list(apartmentId, filter),
    enabled: visible,
    initialPageParam: null as number | null,
    queryFn: ({ pageParam }) => getApartmentReviews(apartmentId, filter, pageParam),
    getNextPageParam: (lastPage) => (lastPage.hasNext ? lastPage.nextCursor : undefined),
  });

  const deleteMutation = useMutation({
    mutationFn: () => deleteMyApartmentReview(apartmentId),
    onSuccess: () => {
      queryClient.setQueryData(apartmentReviewQueryKeys.mine(apartmentId), null);
      void queryClient.invalidateQueries({ queryKey: apartmentReviewQueryKeys.all(apartmentId) });
      appAlert('리뷰를 지웠어요', '다시 쓰면 새 리뷰로 올라가요.');
    },
    onError: (error) => {
      if (isSessionTransition(error)) return;
      appAlert('리뷰를 지우지 못했어요', '잠시 후 다시 시도해 주세요.');
    },
  });

  const confirmDelete = () => {
    appAlert('내 리뷰를 지울까요?', '지운 리뷰는 되돌릴 수 없어요.', [
      { text: '취소', style: 'cancel' },
      { text: '지우기', style: 'destructive', onPress: () => deleteMutation.mutate() },
    ]);
  };

  const myReview = myReviewQuery.data ?? null;
  const summary = summaryQuery.data;
  const reviews: ApartmentReview[] = listQuery.data?.pages.flatMap((page) => page.content) ?? [];
  const otherReviews = reviews.filter((review) => !review.mine);
  const shownReviews = certifiedOnly ? otherReviews.filter(isCertifiedWhenWritten) : otherReviews;
  const loadError = summaryQuery.isError || listQuery.isError;
  const loadErrorMessage =
    (summaryQuery.error ?? listQuery.error) instanceof Error
      ? (summaryQuery.error ?? listQuery.error)?.message
      : '리뷰를 불러오지 못했어요.';

  return (
    <Modal
      animationType="none"
      onRequestClose={onClose}
      statusBarTranslucent
      transparent
      visible={visible}
    >
      <View style={styles.modalRoot}>
        <Pressable accessibilityLabel="리뷰 닫기" onPress={onClose} style={styles.scrim} />
        <View
          accessibilityViewIsModal
          style={[styles.sheet, { paddingBottom: Math.max(18, insets.bottom + 12) }]}
        >
          <View style={styles.handle} />
          <View style={styles.header}>
            <View style={styles.headerText}>
              <Text numberOfLines={1} style={styles.eyebrow}>
                {apartmentName}
              </Text>
              <Text style={styles.title}>단지 리뷰</Text>
            </View>
            <Pressable
              accessibilityLabel="리뷰 닫기"
              accessibilityRole="button"
              hitSlop={8}
              onPress={onClose}
              style={({ pressed }) => [styles.close, pressed && styles.pressed]}
            >
              <Ionicons color={DARK_GREEN_COLOR} name="close" size={23} />
            </Pressable>
          </View>

          <ScrollView
            contentContainerStyle={styles.content}
            showsVerticalScrollIndicator={false}
            style={styles.scroll}
          >
            {summary ? (
              <View style={styles.summary}>
                <View style={styles.average}>
                  <Text style={styles.averageValue}>
                    {summary.averageRating === null
                      ? '-'
                      : formatReviewRating(summary.averageRating)}
                  </Text>
                  <ReviewStars rating={summary.averageRating} size={15} />
                  <Text style={styles.averageCount}>{`리뷰 ${summary.reviewCount}개`}</Text>
                </View>
                <View style={styles.distribution}>
                  {ratingDistribution(summary).map(({ score, count }) => (
                    <View key={score} style={styles.distributionRow}>
                      <Text style={styles.distributionScore}>{`${score}점`}</Text>
                      <View style={styles.bar}>
                        <View
                          style={[
                            styles.barFill,
                            {
                              width:
                                summary.reviewCount === 0
                                  ? '0%'
                                  : `${Math.round((count / summary.reviewCount) * 100)}%`,
                            },
                          ]}
                        />
                      </View>
                      <Text style={styles.distributionCount}>{count}</Text>
                    </View>
                  ))}
                </View>
              </View>
            ) : null}

            <View style={styles.filters}>
              {FILTERS.map((option) => {
                const selected = filter === option.value;
                return (
                  <Pressable
                    key={option.label}
                    accessibilityRole="button"
                    accessibilityState={{ selected }}
                    onPress={() => setFilter(option.value)}
                    style={({ pressed }) => [
                      styles.chip,
                      selected && styles.chipSelected,
                      pressed && styles.pressed,
                    ]}
                  >
                    <Text style={[styles.chipText, selected && styles.chipTextSelected]}>
                      {option.label}
                    </Text>
                  </Pressable>
                );
              })}
            </View>

            <Pressable
              accessibilityHint="쓸 때 임장 인증이나 거주 인증이 있던 리뷰만 보여요"
              accessibilityRole="checkbox"
              accessibilityState={{ checked: certifiedOnly }}
              onPress={() => setCertifiedOnly((value) => !value)}
              style={({ pressed }) => [styles.certifiedToggle, pressed && styles.pressed]}
            >
              <Ionicons
                color={certifiedOnly ? PRIMARY_COLOR : MUTED_TEXT_COLOR}
                name={certifiedOnly ? 'checkbox' : 'square-outline'}
                size={20}
              />
              <Text style={styles.certifiedToggleText}>인증 리뷰만 보기</Text>
            </Pressable>

            {myReviewQuery.isSuccess ? (
              myReview === null ? (
                <Pressable
                  accessibilityRole="button"
                  onPress={onWrite}
                  style={({ pressed }) => [styles.writeButton, pressed && styles.pressed]}
                >
                  <Ionicons color={SURFACE_COLOR} name="create-outline" size={17} />
                  <Text style={styles.writeButtonText}>이 단지 리뷰 남기기</Text>
                </Pressable>
              ) : (
                <View style={styles.myReview}>
                  <View style={styles.reviewHead}>
                    <Text style={styles.myLabel}>내 리뷰</Text>
                    <ReviewStars rating={myReview.rating} />
                    <Text style={styles.reviewMeta}>
                      {experienceTypeLabel(myReview.experienceType)}
                    </Text>
                  </View>
                  <CertificationBadges badges={reviewCertificationBadges(myReview)} />
                  {myReview.status === 'HIDDEN' ? (
                    <Text style={styles.hiddenNotice}>
                      운영 정책에 따라 숨겨진 리뷰예요. 나에게만 보여요.
                    </Text>
                  ) : null}
                  {myReview.content ? (
                    <Text style={styles.reviewContent}>{myReview.content}</Text>
                  ) : null}
                  {/* 숨긴 리뷰는 서버가 수정·삭제 모두 409로 막는다(지우고 다시 쓰면 숨김 우회). */}
                  {myReview.status !== 'HIDDEN' ? (
                    <View style={styles.myActions}>
                      <Pressable
                        accessibilityRole="button"
                        onPress={onWrite}
                        style={({ pressed }) => [styles.myAction, pressed && styles.pressed]}
                      >
                        <Text style={styles.myActionText}>수정</Text>
                      </Pressable>
                      <Pressable
                        accessibilityRole="button"
                        disabled={deleteMutation.isPending}
                        onPress={confirmDelete}
                        style={({ pressed }) => [styles.myAction, pressed && styles.pressed]}
                      >
                        <Text style={[styles.myActionText, styles.deleteText]}>삭제</Text>
                      </Pressable>
                    </View>
                  ) : null}
                </View>
              )
            ) : null}

            {loadError ? (
              <View style={styles.state}>
                <Ionicons color={ERROR_COLOR} name="alert-circle-outline" size={28} />
                <Text style={styles.stateText}>{loadErrorMessage}</Text>
                <Pressable
                  accessibilityRole="button"
                  onPress={() => {
                    void summaryQuery.refetch();
                    void listQuery.refetch();
                  }}
                  style={({ pressed }) => [styles.retry, pressed && styles.pressed]}
                >
                  <Text style={styles.retryText}>다시 시도</Text>
                </Pressable>
              </View>
            ) : listQuery.isPending ? (
              <View style={styles.state}>
                <ActivityIndicator color={PRIMARY_COLOR} />
              </View>
            ) : shownReviews.length === 0 ? (
              <View style={styles.state}>
                <Ionicons color={MUTED_TEXT_COLOR} name="chatbubble-ellipses-outline" size={28} />
                <Text style={styles.stateText}>
                  {certifiedOnly && otherReviews.length > 0
                    ? listQuery.hasNextPage
                      ? '지금까지 불러온 리뷰에는 인증 리뷰가 없어요. 더 불러와 보세요.'
                      : '다른 사람의 인증 리뷰는 아직 없어요.'
                    : myReview === null
                      ? '아직 리뷰가 없어요. 첫 리뷰를 남겨 주세요.'
                      : '아직 다른 사람의 리뷰가 없어요.'}
                </Text>
              </View>
            ) : (
              shownReviews.map((review) => (
                <View key={review.reviewId} style={styles.review}>
                  <View style={styles.reviewHead}>
                    <Text numberOfLines={1} style={styles.nickname}>
                      {review.author.nickname}
                    </Text>
                    <Text style={styles.reviewMeta}>
                      {[
                        experienceTypeLabel(review.experienceType),
                        formatReviewDate(review.createdAt),
                        review.edited ? '수정됨' : null,
                      ]
                        .filter(Boolean)
                        .join(' · ')}
                    </Text>
                    {CONTENT_REPORT_ENABLED ? (
                      <Pressable
                        accessibilityLabel={`${review.author.nickname}님의 리뷰 신고하기`}
                        accessibilityRole="button"
                        hitSlop={8}
                        onPress={() =>
                          setReportTarget({
                            targetType: 'APARTMENT_REVIEW',
                            targetId: review.reviewId,
                            targetPart: null,
                          })
                        }
                        style={({ pressed }) => [styles.reportButton, pressed && styles.pressed]}
                      >
                        <Ionicons color={MUTED_TEXT_COLOR} name="flag-outline" size={15} />
                      </Pressable>
                    ) : null}
                  </View>
                  <ReviewStars rating={review.rating} />
                  <CertificationBadges badges={reviewCertificationBadges(review)} />
                  {review.content ? (
                    <Text style={styles.reviewContent}>{review.content}</Text>
                  ) : null}
                </View>
              ))
            )}

            {listQuery.hasNextPage ? (
              <Pressable
                accessibilityRole="button"
                disabled={listQuery.isFetchingNextPage}
                onPress={() => void listQuery.fetchNextPage()}
                style={({ pressed }) => [styles.more, pressed && styles.pressed]}
              >
                {listQuery.isFetchingNextPage ? (
                  <ActivityIndicator color={PRIMARY_COLOR} />
                ) : (
                  <Text style={styles.moreText}>리뷰 더 보기</Text>
                )}
              </Pressable>
            ) : null}

            <Text style={styles.footnote}>
              경험 유형은 작성자가 고른 값이에요. 임장 인증은 이 단지 스터디 임장에 끝까지 참여한
              기록, 거주 인증은 운영자 심사를 거친 표시예요. 이름·동호수 같은 개인정보는 공개되지
              않아요.
            </Text>
          </ScrollView>
        </View>
      </View>

      {CONTENT_REPORT_ENABLED ? (
        <ContentReportSheet
          onClose={() => setReportTarget(null)}
          onReported={(_target, { duplicate }) => {
            setReportTarget(null);
            const alert = contentReportReceivedAlert(duplicate);
            appAlert(alert.title, alert.message);
          }}
          target={reportTarget}
        />
      ) : null}
    </Modal>
  );
}

const styles = StyleSheet.create({
  modalRoot: { flex: 1, justifyContent: 'flex-end' },
  scrim: {
    position: 'absolute',
    top: 0,
    right: 0,
    bottom: 0,
    left: 0,
    backgroundColor: MODAL_SCRIM_COLOR,
  },
  sheet: {
    height: '82%',
    overflow: 'hidden',
    borderTopLeftRadius: 28,
    borderTopRightRadius: 28,
    backgroundColor: SURFACE_COLOR,
  },
  handle: {
    alignSelf: 'center',
    width: 42,
    height: 4,
    marginTop: 10,
    borderRadius: 2,
    backgroundColor: BORDER_COLOR,
  },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 20,
    paddingTop: 12,
  },
  headerText: { flex: 1 },
  eyebrow: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '700' },
  title: { color: DARK_GREEN_COLOR, fontSize: 21, fontWeight: '800', letterSpacing: -0.5 },
  close: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 22,
  },
  scroll: { flex: 1 },
  content: { paddingHorizontal: 20, paddingBottom: 24, gap: 12 },
  summary: {
    flexDirection: 'row',
    gap: 18,
    marginTop: 8,
    padding: 16,
    borderRadius: 20,
    backgroundColor: SOFT_BACKGROUND_COLOR,
  },
  average: { alignItems: 'center', justifyContent: 'center', gap: 4, minWidth: 84 },
  averageValue: { color: TEXT_COLOR, fontSize: 32, fontWeight: '800' },
  averageCount: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '700' },
  distribution: { flex: 1, justifyContent: 'center', gap: 4 },
  distributionRow: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  distributionScore: { width: 26, color: LABEL_COLOR, fontSize: 12 },
  bar: { flex: 1, height: 6, borderRadius: 3, backgroundColor: BORDER_COLOR, overflow: 'hidden' },
  barFill: { height: 6, borderRadius: 3, backgroundColor: REVIEW_STAR_COLOR },
  distributionCount: { width: 22, color: MUTED_TEXT_COLOR, fontSize: 12, textAlign: 'right' },
  filters: { flexDirection: 'row', gap: 8 },
  chip: {
    minHeight: 36,
    justifyContent: 'center',
    paddingHorizontal: 14,
    borderRadius: 18,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
  },
  chipSelected: { borderColor: DARK_GREEN_COLOR, backgroundColor: DARK_GREEN_COLOR },
  chipText: { color: LABEL_COLOR, fontSize: 13, fontWeight: '700' },
  chipTextSelected: { color: SURFACE_COLOR },
  certifiedToggle: {
    minHeight: 44,
    flexDirection: 'row',
    alignItems: 'center',
    alignSelf: 'flex-start',
    gap: 8,
  },
  certifiedToggleText: { color: LABEL_COLOR, fontSize: 13, fontWeight: '700' },
  badges: { flexDirection: 'row', flexWrap: 'wrap', gap: 6 },
  badge: {
    minHeight: 26,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    paddingHorizontal: 9,
    borderRadius: 13,
    borderWidth: 1,
    borderColor: PRIMARY_COLOR,
    backgroundColor: SURFACE_COLOR,
  },
  badgeMuted: { borderColor: BORDER_COLOR, backgroundColor: SOFT_BACKGROUND_COLOR },
  badgeText: { color: DARK_GREEN_COLOR, fontSize: 12, fontWeight: '800' },
  badgeTextMuted: { color: MUTED_TEXT_COLOR },
  writeButton: {
    minHeight: 48,
    flexDirection: 'row',
    gap: 6,
    alignItems: 'center',
    justifyContent: 'center',
    borderRadius: 16,
    backgroundColor: DARK_GREEN_COLOR,
  },
  writeButtonText: { color: SURFACE_COLOR, fontSize: 15, fontWeight: '800' },
  myReview: {
    gap: 8,
    padding: 14,
    borderRadius: 18,
    borderWidth: 1,
    borderColor: PRIMARY_COLOR,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  myLabel: { color: DARK_GREEN_COLOR, fontSize: 14, fontWeight: '800' },
  hiddenNotice: { color: ERROR_COLOR, fontSize: 12, lineHeight: 18 },
  myActions: { flexDirection: 'row', justifyContent: 'flex-end', gap: 4 },
  myAction: { minHeight: 36, justifyContent: 'center', paddingHorizontal: 12 },
  myActionText: { color: DARK_GREEN_COLOR, fontSize: 13, fontWeight: '800' },
  deleteText: { color: ERROR_COLOR },
  review: {
    gap: 6,
    paddingVertical: 12,
    borderBottomWidth: 1,
    borderBottomColor: BORDER_COLOR,
  },
  reviewHead: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  nickname: { flexShrink: 1, color: TEXT_COLOR, fontSize: 14, fontWeight: '800' },
  reviewMeta: { flex: 1, color: MUTED_TEXT_COLOR, fontSize: 12 },
  reportButton: { width: 32, height: 32, alignItems: 'center', justifyContent: 'center' },
  reviewContent: { color: TEXT_COLOR, fontSize: 14, lineHeight: 21 },
  state: { alignItems: 'center', gap: 10, paddingVertical: 28 },
  stateText: { color: MUTED_TEXT_COLOR, fontSize: 14, lineHeight: 21, textAlign: 'center' },
  retry: {
    minHeight: 40,
    justifyContent: 'center',
    paddingHorizontal: 18,
    borderRadius: 20,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  retryText: { color: PRIMARY_COLOR, fontSize: 14, fontWeight: '800' },
  more: { minHeight: 44, alignItems: 'center', justifyContent: 'center' },
  moreText: { color: DARK_GREEN_COLOR, fontSize: 14, fontWeight: '800' },
  footnote: { color: MUTED_TEXT_COLOR, fontSize: 12, lineHeight: 18, marginTop: 4 },
  pressed: { opacity: 0.68 },
});
