import Ionicons from '@expo/vector-icons/Ionicons';
import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { ActivityIndicator, Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';

import {
  BORDER_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SOFT_GREEN_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';
import { useDistricts } from '@/features/region/api/useRegions';

import { getReportRanking, type RankingScope, reportRankingQueryKey } from './api/reportRating';
import { formatScore, insufficientRankingMessage } from './reportRating';

const ALL_SCOPE: RankingScope = { cityCode: null, districtCode: null };

/**
 * MENTOR-02 공개 리포트 TOP10. 커뮤니티 리포트 탭 위에 둔다. 전체·서울·서울 구 단위로 바꿔 보고,
 * 누르면 공개본 화면으로 간다. 평가가 모자라면 순위를 만들지 않고 안내만 한다.
 */
export function ReportRankingSection({
  onOpenPublication,
}: {
  onOpenPublication: (publicationId: number) => void;
}) {
  const [scope, setScope] = useState<RankingScope>(ALL_SCOPE);
  const districtsQuery = useDistricts();
  const rankingQuery = useQuery({
    queryKey: reportRankingQueryKey(scope),
    queryFn: () => getReportRanking(scope),
  });
  const cityCode = districtsQuery.data?.cityCode ?? null;
  const chips: { key: string; label: string; scope: RankingScope }[] = [
    { key: 'ALL', label: '전체', scope: ALL_SCOPE },
    ...(cityCode
      ? [
          {
            key: cityCode,
            label: districtsQuery.data?.cityName ?? '서울',
            scope: { cityCode, districtCode: null },
          },
        ]
      : []),
    ...(districtsQuery.data?.districts ?? []).map((district) => ({
      key: district.districtCode,
      label: district.districtName,
      scope: { cityCode: null, districtCode: district.districtCode },
    })),
  ];
  const isSelected = (chipScope: RankingScope) =>
    chipScope.cityCode === scope.cityCode && chipScope.districtCode === scope.districtCode;

  return (
    <View style={styles.section}>
      <Text style={styles.title}>평가 좋은 임장 리포트 TOP10</Text>
      <ScrollView
        horizontal
        showsHorizontalScrollIndicator={false}
        contentContainerStyle={styles.chips}
      >
        {chips.map((chip) => {
          const selected = isSelected(chip.scope);
          return (
            <Pressable
              accessibilityRole="button"
              accessibilityState={{ selected }}
              key={chip.key}
              onPress={() => setScope(chip.scope)}
              style={[styles.chip, selected && styles.chipSelected]}
            >
              <Text style={[styles.chipText, selected && styles.chipTextSelected]}>
                {chip.label}
              </Text>
            </Pressable>
          );
        })}
      </ScrollView>

      {rankingQuery.isPending ? (
        <ActivityIndicator color={PRIMARY_COLOR} style={styles.state} />
      ) : rankingQuery.isError ? (
        <Pressable accessibilityRole="button" onPress={() => void rankingQuery.refetch()}>
          <Text style={styles.mutedText}>순위를 불러오지 못했어요. 눌러서 다시 시도</Text>
        </Pressable>
      ) : rankingQuery.data.insufficient ? (
        <Text style={styles.mutedText}>
          {insufficientRankingMessage(rankingQuery.data.minRatingCount)}
        </Text>
      ) : (
        rankingQuery.data.items.map((item) => (
          <Pressable
            accessibilityLabel={`${item.rank}위 ${item.title ?? '임장 리포트'}, 평균 ${formatScore(item.averageScore)}점, 평가 ${item.ratingCount}건`}
            accessibilityRole="button"
            key={item.publicationId}
            onPress={() => onOpenPublication(item.publicationId)}
            style={({ pressed }) => [styles.row, pressed && styles.pressed]}
          >
            <Text style={styles.rank}>{item.rank}</Text>
            <View style={styles.rowBody}>
              <Text numberOfLines={1} style={styles.rowTitle}>
                {item.title ?? '임장 리포트'}
              </Text>
              <Text numberOfLines={1} style={styles.mutedText}>
                {[item.apartmentName, item.districtName].filter(Boolean).join(' · ')}
              </Text>
            </View>
            <View style={styles.score}>
              <Ionicons color={PRIMARY_COLOR} name="star" size={13} />
              <Text style={styles.scoreText}>{formatScore(item.averageScore)}</Text>
              <Text style={styles.mutedText}>{`(${item.ratingCount})`}</Text>
            </View>
          </Pressable>
        ))
      )}
    </View>
  );
}

const styles = StyleSheet.create({
  section: {
    marginBottom: 18,
    padding: 16,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 20,
    backgroundColor: SURFACE_COLOR,
    gap: 10,
  },
  title: { color: TEXT_COLOR, fontSize: 16, fontWeight: '900' },
  chips: { gap: 6 },
  chip: {
    paddingHorizontal: 12,
    paddingVertical: 6,
    borderRadius: 14,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
  },
  chipSelected: { backgroundColor: SOFT_GREEN_COLOR, borderColor: PRIMARY_COLOR },
  chipText: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '700' },
  chipTextSelected: { color: PRIMARY_COLOR, fontWeight: '800' },
  state: { paddingVertical: 12 },
  row: { flexDirection: 'row', alignItems: 'center', gap: 10, paddingVertical: 6 },
  rank: { width: 22, color: PRIMARY_COLOR, fontSize: 15, fontWeight: '900', textAlign: 'center' },
  rowBody: { flex: 1, minWidth: 0, gap: 2 },
  rowTitle: { color: TEXT_COLOR, fontSize: 14, fontWeight: '800' },
  score: { flexDirection: 'row', alignItems: 'center', gap: 3 },
  scoreText: { color: TEXT_COLOR, fontSize: 13, fontWeight: '800' },
  mutedText: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '600', lineHeight: 18 },
  pressed: { opacity: 0.65 },
});
