import Ionicons from '@expo/vector-icons/Ionicons';
import { useQuery } from '@tanstack/react-query';
import { Image } from 'expo-image';
import { StatusBar } from 'expo-status-bar';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useState } from 'react';
import { ActivityIndicator, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import {
  BORDER_COLOR,
  ERROR_BACKGROUND_COLOR,
  ERROR_COLOR,
  LIKE_ACCENT_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SCREEN_BACKGROUND_COLOR,
  SOFT_BACKGROUND_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import {
  getReportPublication,
  ReportPublicationApiError,
  reportPublicationQueryKey,
} from '@/features/report/api/reportPublication';
import {
  excludedPhotoLines,
  isPublicationGone,
  publicationErrorMessage,
  type PublicationCategory,
  type PublicationFeature,
  type ReportPublication,
} from '@/features/report/publication';
import { FullscreenImageViewer } from '@/features/community/PostImageGallery';
import {
  PUBLICATION_CATEGORY_EMPTY_MESSAGE,
  publicationSummaryCaption,
  publicationSummaryText,
  visiblePublicationCategories,
} from '@/features/report/publicationText';
import { ReportRatingCard } from '@/features/report/ReportRatingCard';

function formatKoreanDate(value: string | null): string | null {
  if (!value) return null;
  const parsed = new Date(value.length === 10 ? `${value}T00:00:00+09:00` : value);
  if (Number.isNaN(parsed.getTime())) return null;
  return new Intl.DateTimeFormat('ko-KR', {
    year: 'numeric',
    month: 'numeric',
    day: 'numeric',
    timeZone: 'Asia/Seoul',
  }).format(parsed);
}

function FeatureList({
  title,
  features,
  tone,
}: {
  title: string;
  features: PublicationFeature[];
  tone: 'positive' | 'caution';
}) {
  if (features.length === 0) return null;
  return (
    <View style={styles.section}>
      <Text style={styles.sectionTitle}>{title}</Text>
      {features.map((feature) => (
        <View key={`${feature.rank}-${feature.label}`} style={styles.featureRow}>
          <View style={[styles.rankBadge, tone === 'caution' && styles.rankBadgeCaution]}>
            <Text style={[styles.rankText, tone === 'caution' && styles.rankTextCaution]}>
              {feature.rank}
            </Text>
          </View>
          <View style={styles.featureBody}>
            <Text style={styles.featureLabel}>{feature.label}</Text>
            <Text style={styles.bodyText}>{feature.summary}</Text>
          </View>
        </View>
      ))}
    </View>
  );
}

function CategoryCard({ category }: { category: PublicationCategory }) {
  return (
    <View style={styles.card}>
      <View style={styles.cardHeader}>
        <Text style={styles.cardTitle}>{category.category}</Text>
        <Text style={styles.cardMeta}>
          긍정 {category.positiveOpinionCount} · 주의 {category.cautionOpinionCount}
        </Text>
      </View>
      {/* 의견이 부족하면 요약 문장(서버 대체 문장일 수 있음)을 보이지 않고 참여자 의견만 둔다. */}
      {category.dataSufficient ? <Text style={styles.bodyText}>{category.summary}</Text> : null}
      {category.participantOpinions.map((opinion, index) => (
        <View key={`${opinion.participantLabel}-${index}`} style={styles.opinionRow}>
          <View
            accessibilityLabel={opinion.opinionType === 'POSITIVE' ? '긍정 의견' : '주의 의견'}
            accessible
            style={[styles.toneDot, opinion.opinionType === 'CAUTION' && styles.toneDotCaution]}
          />
          <View style={styles.featureBody}>
            <Text style={styles.opinionLabel}>{opinion.participantLabel}</Text>
            <Text style={styles.bodyText}>{opinion.summary}</Text>
          </View>
        </View>
      ))}
    </View>
  );
}

function PublicationBody({ publication }: { publication: ReportPublication }) {
  const { content, photos } = publication;
  const [viewerStartIndex, setViewerStartIndex] = useState<number | null>(null);
  const viewablePhotos = photos.filter((photo) => photo.url);
  const viewableUrls = viewablePhotos.map((photo) => photo.url as string);
  const visitedOn = formatKoreanDate(publication.visitedOn);
  const summaryCaption = publicationSummaryCaption(content.summary, publication.summarySource);
  const summaryText = publicationSummaryText(content.summary, publication.summarySource);
  const visibleCategories = visiblePublicationCategories(content.categories);
  const excludedLines = excludedPhotoLines(publication.excludedPhotos);

  return (
    <>
      <View style={styles.hero}>
        <View style={styles.badgeRow}>
          <View style={styles.publicBadge}>
            <Text style={styles.publicBadgeText}>공개 리포트</Text>
          </View>
          <Text style={styles.cardMeta}>{publication.apartmentName}</Text>
        </View>
        <Text style={styles.heroTitle}>{content.title ?? '임장 리포트'}</Text>
        <Text style={styles.cardMeta}>{visitedOn ? `${visitedOn} 임장` : null}</Text>
        {summaryText ? <Text style={styles.heroSummary}>{summaryText}</Text> : null}
        {summaryCaption ? <Text style={styles.summaryCaption}>{summaryCaption}</Text> : null}
        <Text style={styles.notice}>
          함께 임장한 참여자 모두가 공개에 동의한 내용이에요. 참여자 이름과 원본 메모·녹음·사진은
          보여 주지 않아요.
        </Text>
      </View>

      <View style={styles.section}>
        <Text style={styles.sectionTitle}>{`공개 사진 ${photos.length}장`}</Text>
        {photos.length > 0 ? (
          <ScrollView horizontal showsHorizontalScrollIndicator={false} style={styles.photoStrip}>
            {photos.map((photo) =>
              photo.url ? (
                <Pressable
                  accessibilityLabel={`${photo.category} 사진, 눌러서 크게 보기`}
                  accessibilityRole="imagebutton"
                  key={photo.photoId}
                  onPress={() =>
                    setViewerStartIndex(
                      viewablePhotos.findIndex((item) => item.photoId === photo.photoId),
                    )
                  }
                >
                  <Image contentFit="cover" source={{ uri: photo.url }} style={styles.photo} />
                </Pressable>
              ) : (
                <View key={photo.photoId} style={[styles.photo, styles.photoMissing]}>
                  <Ionicons color={MUTED_TEXT_COLOR} name="image-outline" size={22} />
                  <Text style={styles.photoMissingText}>사진을 불러오지 못했어요</Text>
                </View>
              ),
            )}
          </ScrollView>
        ) : (
          <Text style={styles.mutedText}>공개된 사진이 없어요.</Text>
        )}
        {excludedLines.length > 0 ? (
          <Text style={styles.mutedText}>{`공개에서 빠진 사진: ${excludedLines.join(', ')}`}</Text>
        ) : null}
        <Text style={styles.mutedText}>
          얼굴·차량 번호판을 가린 사본이고, 찍은 사람이 공개를 승인한 사진만 보여요.
        </Text>
        <FullscreenImageViewer
          images={viewableUrls}
          key={viewerStartIndex ?? 'closed'}
          labelPrefix="공개 사진"
          onClose={() => setViewerStartIndex(null)}
          startIndex={viewerStartIndex}
        />
      </View>

      <FeatureList features={content.topPositiveFeatures} title="좋았던 점" tone="positive" />
      <FeatureList features={content.topCautionFeatures} title="주의할 점" tone="caution" />

      {content.categories.length > 0 ? (
        <View style={styles.section}>
          <Text style={styles.sectionTitle}>분야별 분석</Text>
          {visibleCategories.length > 0 ? (
            visibleCategories.map((category) => (
              <CategoryCard category={category} key={category.category} />
            ))
          ) : (
            <Text style={styles.bodyText}>{PUBLICATION_CATEGORY_EMPTY_MESSAGE}</Text>
          )}
        </View>
      ) : null}
    </>
  );
}

/**
 * 다른 회원의 공개 리포트(FE-005). 단지 상세 리포트 목록에서 공개본이 있는 리포트로 들어온다.
 * 공개본은 로그인 회원 누구나 볼 수 있고, 철회되면 서버가 404 를 준다.
 */
export default function ReportPublicationScreen() {
  const router = useRouter();
  const insets = useSafeAreaInsets();
  const params = useLocalSearchParams<{ publicationId?: string | string[] }>();
  const rawId = Array.isArray(params.publicationId)
    ? params.publicationId[0]
    : params.publicationId;
  const publicationId = Number(rawId);
  const query = useQuery({
    queryKey: reportPublicationQueryKey(publicationId),
    queryFn: () => getReportPublication(publicationId),
    retry: (failureCount, error) =>
      !(error instanceof ReportPublicationApiError && isPublicationGone(error.code)) &&
      failureCount < 2,
  });
  const errorCode = query.error instanceof ReportPublicationApiError ? query.error.code : undefined;

  const goBack = () => {
    if (router.canGoBack()) {
      router.back();
      return;
    }
    router.replace('/(app)/(tabs)/home');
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
        <Text style={styles.headerTitle}>공개 리포트</Text>
        <View style={styles.headerButton} />
      </View>

      {query.isPending ? (
        <View style={styles.state}>
          <ActivityIndicator color={PRIMARY_COLOR} />
        </View>
      ) : query.isError ? (
        <View style={styles.state}>
          <Ionicons color={ERROR_COLOR} name="alert-circle-outline" size={30} />
          <Text style={styles.stateTitle}>{publicationErrorMessage(errorCode)}</Text>
          {isPublicationGone(errorCode) ? null : (
            <Pressable
              accessibilityRole="button"
              onPress={() => void query.refetch()}
              style={({ pressed }) => [styles.retryButton, pressed && styles.pressed]}
            >
              <Text style={styles.retryText}>다시 시도</Text>
            </Pressable>
          )}
        </View>
      ) : (
        <ScrollView
          contentContainerStyle={[
            styles.content,
            { paddingBottom: Math.max(insets.bottom, 20) + 24 },
          ]}
          showsVerticalScrollIndicator={false}
        >
          <PublicationBody publication={query.data} />
          <ReportRatingCard publicationId={query.data.publicationId} />
        </ScrollView>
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
  content: { paddingHorizontal: 20, paddingTop: 8, gap: 14 },
  hero: {
    padding: 18,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 22,
    backgroundColor: SURFACE_COLOR,
    gap: 8,
  },
  badgeRow: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  publicBadge: {
    paddingHorizontal: 9,
    paddingVertical: 4,
    borderRadius: 10,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  publicBadgeText: { color: PRIMARY_COLOR, fontSize: 11, fontWeight: '800' },
  heroTitle: { color: TEXT_COLOR, fontSize: 20, fontWeight: '900', letterSpacing: -0.4 },
  heroSummary: { color: TEXT_COLOR, fontSize: 14, fontWeight: '500', lineHeight: 21 },
  // 리포트 상세 AI 요약 안내와 같은 작은 회색 글자(AI_CAPTION_COLOR, 흰 바탕 5.3:1).
  summaryCaption: { color: '#646C77', fontSize: 11, lineHeight: 15 },
  notice: {
    marginTop: 4,
    padding: 10,
    borderRadius: 12,
    backgroundColor: SOFT_BACKGROUND_COLOR,
    color: MUTED_TEXT_COLOR,
    fontSize: 12,
    fontWeight: '600',
    lineHeight: 18,
  },
  section: { gap: 10 },
  sectionTitle: { color: TEXT_COLOR, fontSize: 16, fontWeight: '900' },
  photoStrip: { flexGrow: 0 },
  photo: {
    width: 148,
    height: 148,
    marginRight: 10,
    borderRadius: 16,
    backgroundColor: SOFT_GREEN_COLOR,
  },
  photoMissing: { alignItems: 'center', justifyContent: 'center', gap: 6, padding: 10 },
  photoMissingText: {
    color: MUTED_TEXT_COLOR,
    fontSize: 11,
    fontWeight: '600',
    textAlign: 'center',
  },
  mutedText: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '600', lineHeight: 18 },
  featureRow: { flexDirection: 'row', gap: 10 },
  rankBadge: {
    width: 26,
    height: 26,
    borderRadius: 13,
    alignItems: 'center',
    justifyContent: 'center',
    backgroundColor: SOFT_GREEN_COLOR,
  },
  rankBadgeCaution: { backgroundColor: ERROR_BACKGROUND_COLOR },
  rankText: { color: PRIMARY_COLOR, fontSize: 12, fontWeight: '900' },
  rankTextCaution: { color: LIKE_ACCENT_COLOR },
  featureBody: { flex: 1, minWidth: 0, gap: 2 },
  featureLabel: { color: TEXT_COLOR, fontSize: 14, fontWeight: '800' },
  bodyText: { color: TEXT_COLOR, fontSize: 14, fontWeight: '500', lineHeight: 20 },
  card: {
    padding: 16,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 20,
    backgroundColor: SURFACE_COLOR,
    gap: 8,
  },
  cardHeader: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  cardTitle: { color: TEXT_COLOR, fontSize: 15, fontWeight: '900' },
  cardMeta: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '700' },
  opinionRow: { flexDirection: 'row', gap: 10, paddingTop: 6 },
  opinionLabel: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '800' },
  toneDot: { width: 8, height: 8, marginTop: 5, borderRadius: 4, backgroundColor: PRIMARY_COLOR },
  toneDotCaution: { backgroundColor: LIKE_ACCENT_COLOR },
  state: { flex: 1, minHeight: 280, alignItems: 'center', justifyContent: 'center', gap: 10 },
  stateTitle: { color: TEXT_COLOR, fontSize: 15, fontWeight: '800', textAlign: 'center' },
  retryButton: {
    minHeight: 40,
    paddingHorizontal: 18,
    borderRadius: 20,
    backgroundColor: SOFT_GREEN_COLOR,
    alignItems: 'center',
    justifyContent: 'center',
  },
  retryText: { color: PRIMARY_COLOR, fontSize: 14, fontWeight: '800' },
  pressed: { opacity: 0.65 },
});
