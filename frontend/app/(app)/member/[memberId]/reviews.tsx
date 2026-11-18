import Ionicons from '@expo/vector-icons/Ionicons';
import { useInfiniteQuery } from '@tanstack/react-query';
import { StatusBar } from 'expo-status-bar';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useState } from 'react';
import { ActivityIndicator, FlatList, Pressable, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { appAlert } from '@/components/AppDialog';
import {
  BORDER_COLOR,
  LIKE_ACCENT_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SCREEN_BACKGROUND_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import {
  CONTENT_REPORT_ENABLED,
  contentReportReceivedAlert,
  memberReviewTarget,
  type ContentReportTarget,
} from '@/features/contentReport/contentReport';
import { ContentReportSheet } from '@/features/contentReport/ContentReportSheet';
import { getMemberReviews, type MemberReview } from '@/features/member/api/myPage';
import { useAuthStore } from '@/store/authStore';

const PAGE_SIZE = 20;

function formatReviewedAt(value: string): string {
  const parsed = new Date(value);
  if (Number.isNaN(parsed.getTime())) return '';
  return new Intl.DateTimeFormat('ko-KR', {
    year: 'numeric',
    month: 'numeric',
    day: 'numeric',
    timeZone: 'Asia/Seoul',
  }).format(parsed);
}

/**
 * 받은 스터디원 평가 목록(FE-009). 마이페이지·다른 회원 프로필의 평가 요약에서 들어온다.
 * 익명 평가라 서버가 작성자 정보를 주지 않는다. 신고도 작성자 없이 reviewId 만 보낸다(BE-036).
 */
export default function MemberReviewsScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const params = useLocalSearchParams<{ memberId?: string | string[] }>();
  const rawMemberId = Array.isArray(params.memberId) ? params.memberId[0] : params.memberId;
  const memberId = Number(rawMemberId);
  const isValidMemberId = Number.isInteger(memberId) && memberId > 0;
  const sessionVersion = useAuthStore((state) => state.sessionVersion);
  const [reportTarget, setReportTarget] = useState<ContentReportTarget | null>(null);
  const reviewsQuery = useInfiniteQuery({
    queryKey: ['member', 'reviews', memberId, sessionVersion, { size: PAGE_SIZE }],
    queryFn: ({ pageParam }) => getMemberReviews(memberId, pageParam, PAGE_SIZE),
    initialPageParam: undefined as string | undefined,
    getNextPageParam: (lastPage) =>
      lastPage.hasNext && lastPage.nextCursor !== null ? lastPage.nextCursor : undefined,
    enabled: isValidMemberId,
  });
  const reviews = reviewsQuery.data?.pages.flatMap((page) => page.content) ?? [];
  const reviewCount = reviewsQuery.data?.pages[0]?.summary.reviewCount ?? 0;

  const openReviewMenu = (review: MemberReview) => {
    appAlert('받은 평가', undefined, [
      { text: '취소', style: 'cancel' },
      {
        text: '신고하기',
        style: 'destructive',
        onPress: () => setReportTarget(memberReviewTarget(review.reviewId)),
      },
    ]);
  };

  const goBack = () => {
    if (router.canGoBack()) {
      router.back();
      return;
    }
    router.replace('/(app)/(tabs)/my');
  };

  return (
    <View style={styles.screen}>
      <StatusBar style="dark" />
      <View style={[styles.header, { paddingTop: insets.top + 10 }]}>
        <Pressable
          accessibilityLabel="뒤로 가기"
          accessibilityRole="button"
          onPress={goBack}
          style={({ pressed }) => [styles.headerButton, pressed && styles.pressed]}
        >
          <Ionicons color={TEXT_COLOR} name="chevron-back" size={25} />
        </Pressable>
        <Text style={styles.headerTitle}>받은 평가</Text>
        <View style={styles.headerButton} />
      </View>

      {!isValidMemberId ? (
        <View style={styles.state}>
          <Text style={styles.stateTitle}>평가를 볼 수 없는 회원이에요</Text>
        </View>
      ) : reviewsQuery.isPending ? (
        <View style={styles.state}>
          <ActivityIndicator color={PRIMARY_COLOR} />
        </View>
      ) : reviewsQuery.isError ? (
        <View style={styles.state}>
          <Text style={styles.stateTitle}>평가를 불러오지 못했어요</Text>
          <Pressable
            accessibilityRole="button"
            onPress={() => void reviewsQuery.refetch()}
            style={({ pressed }) => [styles.retryButton, pressed && styles.pressed]}
          >
            <Text style={styles.retryText}>다시 시도</Text>
          </Pressable>
        </View>
      ) : (
        <FlatList
          contentContainerStyle={[styles.list, { paddingBottom: Math.max(insets.bottom, 20) + 20 }]}
          data={reviews}
          keyExtractor={(review) => review.reviewId.toString()}
          ListEmptyComponent={
            <View style={styles.state}>
              <Ionicons color={MUTED_TEXT_COLOR} name="chatbox-ellipses-outline" size={30} />
              <Text style={styles.stateTitle}>아직 받은 평가가 없어요</Text>
            </View>
          }
          ListFooterComponent={
            reviewsQuery.isFetchingNextPage ? (
              <ActivityIndicator color={PRIMARY_COLOR} style={styles.footerLoading} />
            ) : null
          }
          ListHeaderComponent={
            reviews.length > 0 ? (
              <Text style={styles.notice}>
                {`평가 ${reviewCount}개 · 함께 스터디한 멤버가 익명으로 남긴 평가예요.`}
              </Text>
            ) : null
          }
          onEndReached={() => {
            if (reviewsQuery.hasNextPage && !reviewsQuery.isFetchingNextPage) {
              void reviewsQuery.fetchNextPage();
            }
          }}
          onEndReachedThreshold={0.4}
          renderItem={({ item }) => (
            <View style={styles.card}>
              <View style={styles.cardTop}>
                <View style={styles.tags}>
                  {item.tags.map((tag) => (
                    <View key={tag.code} style={styles.tag}>
                      <Text style={styles.tagText}>{`${tag.emoji} ${tag.label}`}</Text>
                    </View>
                  ))}
                  {item.liked ? (
                    <View accessibilityLabel="좋아요" style={styles.like}>
                      <Ionicons color={LIKE_ACCENT_COLOR} name="heart" size={13} />
                    </View>
                  ) : null}
                </View>
                {CONTENT_REPORT_ENABLED ? (
                  <Pressable
                    accessibilityLabel="이 평가 메뉴 열기"
                    accessibilityRole="button"
                    hitSlop={8}
                    onPress={() => openReviewMenu(item)}
                    style={({ pressed }) => [styles.moreButton, pressed && styles.pressed]}
                  >
                    <Ionicons color={MUTED_TEXT_COLOR} name="ellipsis-horizontal" size={18} />
                  </Pressable>
                ) : null}
              </View>
              {item.content ? <Text style={styles.content}>{item.content}</Text> : null}
              <Text style={styles.date}>{formatReviewedAt(item.createdAt)}</Text>
            </View>
          )}
        />
      )}

      {CONTENT_REPORT_ENABLED && (
        <ContentReportSheet
          onClose={() => setReportTarget(null)}
          onReported={(_target, { duplicate }) => {
            setReportTarget(null);
            const alert = contentReportReceivedAlert(duplicate);
            appAlert(alert.title, alert.message);
          }}
          target={reportTarget}
        />
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  screen: { flex: 1, backgroundColor: SCREEN_BACKGROUND_COLOR },
  header: {
    minHeight: 66,
    paddingHorizontal: 12,
    backgroundColor: SCREEN_BACKGROUND_COLOR,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  headerButton: {
    width: 44,
    height: 44,
    borderRadius: 22,
    alignItems: 'center',
    justifyContent: 'center',
  },
  headerTitle: { color: TEXT_COLOR, fontSize: 19, fontWeight: '900', letterSpacing: -0.5 },
  list: { paddingHorizontal: 20, paddingTop: 12, flexGrow: 1 },
  notice: {
    marginBottom: 12,
    marginHorizontal: 4,
    color: MUTED_TEXT_COLOR,
    fontSize: 12,
    fontWeight: '600',
    lineHeight: 18,
  },
  card: {
    marginBottom: 10,
    paddingHorizontal: 16,
    paddingVertical: 14,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 20,
    backgroundColor: SURFACE_COLOR,
  },
  cardTop: { flexDirection: 'row', alignItems: 'flex-start' },
  tags: { flex: 1, flexDirection: 'row', flexWrap: 'wrap', gap: 6 },
  tag: {
    paddingHorizontal: 10,
    paddingVertical: 5,
    borderRadius: 14,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  tagText: { color: TEXT_COLOR, fontSize: 12, fontWeight: '700' },
  like: { paddingHorizontal: 4, paddingVertical: 5, justifyContent: 'center' },
  moreButton: {
    width: 32,
    height: 32,
    marginLeft: 6,
    borderRadius: 16,
    alignItems: 'center',
    justifyContent: 'center',
  },
  content: { marginTop: 10, color: TEXT_COLOR, fontSize: 14, fontWeight: '500', lineHeight: 20 },
  date: { marginTop: 8, color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '600' },
  state: { flex: 1, minHeight: 280, alignItems: 'center', justifyContent: 'center', gap: 10 },
  stateTitle: { color: TEXT_COLOR, fontSize: 16, fontWeight: '900' },
  retryButton: {
    minHeight: 40,
    paddingHorizontal: 18,
    borderRadius: 20,
    backgroundColor: SOFT_GREEN_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  retryText: { color: PRIMARY_COLOR, fontSize: 14, fontWeight: '800' },
  footerLoading: { marginVertical: 16 },
  pressed: { opacity: 0.65 },
});
