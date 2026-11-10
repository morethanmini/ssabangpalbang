import Ionicons from '@expo/vector-icons/Ionicons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { ActivityIndicator, Pressable, StyleSheet, Text, View } from 'react-native';

import {
  BORDER_COLOR,
  ERROR_COLOR,
  MUTED_TEXT_COLOR,
  PRIMARY_COLOR,
  SURFACE_COLOR,
  TEXT_COLOR,
} from '@/constants/colors';

import {
  getReportRating,
  rateReport,
  ReportRatingApiError,
  reportRatingQueryKey,
  unrateReport,
} from './api/reportRating';
import { formatScore, RATING_SCORES, type ReportRating } from './reportRating';

/** MENTOR-02 공개 리포트 별점. 같은 별을 다시 누르면 지운다. 그 스터디 사람은 평가하지 못한다. */
export function ReportRatingCard({ publicationId }: { publicationId: number }) {
  const queryClient = useQueryClient();
  const queryKey = reportRatingQueryKey(publicationId);
  const query = useQuery({ queryKey, queryFn: () => getReportRating(publicationId) });
  const mutation = useMutation({
    mutationFn: (score: number | null) =>
      score === null ? unrateReport(publicationId) : rateReport(publicationId, score),
    onSuccess: (rating: ReportRating) => {
      queryClient.setQueryData(queryKey, rating);
      void queryClient.invalidateQueries({ queryKey: ['report-publication', 'rankings'] });
    },
  });

  if (query.isPending) {
    return <ActivityIndicator color={PRIMARY_COLOR} style={styles.card} />;
  }
  if (query.isError) {
    return null;
  }
  const rating = query.data;
  const errorMessage =
    mutation.error instanceof ReportRatingApiError ? mutation.error.message : null;

  return (
    <View style={styles.card}>
      <View style={styles.header}>
        <Text style={styles.title}>이 리포트 평가</Text>
        <Text style={styles.meta}>
          {rating.ratingCount > 0
            ? `평균 ${formatScore(rating.averageScore)} · ${rating.ratingCount}명`
            : '아직 평가가 없어요'}
        </Text>
      </View>
      {rating.canRate ? (
        <View style={styles.stars}>
          {RATING_SCORES.map((score) => {
            const filled = rating.myScore !== null && score <= rating.myScore;
            return (
              <Pressable
                accessibilityLabel={
                  rating.myScore === score ? `${score}점 평가 지우기` : `${score}점 주기`
                }
                accessibilityRole="button"
                disabled={mutation.isPending}
                hitSlop={6}
                key={score}
                onPress={() => mutation.mutate(rating.myScore === score ? null : score)}
              >
                <Ionicons
                  color={filled ? PRIMARY_COLOR : BORDER_COLOR}
                  name={filled ? 'star' : 'star-outline'}
                  size={30}
                />
              </Pressable>
            );
          })}
        </View>
      ) : (
        <Text style={styles.meta}>함께 임장한 스터디의 리포트는 평가할 수 없어요.</Text>
      )}
      {errorMessage ? <Text style={styles.error}>{errorMessage}</Text> : null}
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    padding: 16,
    borderWidth: 1,
    borderColor: BORDER_COLOR,
    borderRadius: 20,
    backgroundColor: SURFACE_COLOR,
    gap: 10,
  },
  header: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  title: { color: TEXT_COLOR, fontSize: 15, fontWeight: '900' },
  meta: { color: MUTED_TEXT_COLOR, fontSize: 12, fontWeight: '700' },
  stars: { flexDirection: 'row', gap: 8 },
  error: { color: ERROR_COLOR, fontSize: 12, fontWeight: '700' },
});
