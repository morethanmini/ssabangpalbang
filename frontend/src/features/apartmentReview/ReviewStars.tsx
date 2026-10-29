import Ionicons from '@expo/vector-icons/Ionicons';
import { Pressable, StyleSheet, View } from 'react-native';

import { BORDER_COLOR } from '@/constants/colors';
import {
  APARTMENT_REVIEW_MAX_RATING,
  formatReviewRating,
  ratingFromStarPress,
  starFills,
} from '@/features/apartmentReview/apartmentReview';

/** 별 색. 앱 강조색(초록)과 구분되는 따뜻한 노랑. */
export const REVIEW_STAR_COLOR = '#F5B83D';

const STAR_ICON = { full: 'star', half: 'star-half', empty: 'star-outline' } as const;

/** 읽기 전용 별점. */
export function ReviewStars({ rating, size = 14 }: { rating: number | null; size?: number }) {
  return (
    <View
      accessibilityLabel={rating === null ? '별점 없음' : `별점 ${formatReviewRating(rating)}점`}
      accessible
      style={styles.row}
    >
      {starFills(rating).map((fill, index) => (
        <Ionicons
          key={index}
          color={fill === 'empty' ? BORDER_COLOR : REVIEW_STAR_COLOR}
          name={STAR_ICON[fill]}
          size={size}
        />
      ))}
    </View>
  );
}

/**
 * 별점 입력. 별마다 왼쪽 반·오른쪽 반 두 영역을 둬 0.5 점 단위로 고른다.
 * 처음에는 아무 별도 선택되지 않은 상태다(FE-037 "초기 미선택").
 */
export function ReviewStarInput({
  rating,
  onChange,
  disabled = false,
  size = 36,
}: {
  rating: number | null;
  onChange: (rating: number) => void;
  disabled?: boolean;
  size?: number;
}) {
  const fills = starFills(rating);
  return (
    <View
      accessibilityLabel={
        rating === null ? '별점 선택 안 함' : `별점 ${formatReviewRating(rating)}점 선택됨`
      }
      accessibilityRole="adjustable"
      accessibilityActions={[{ name: 'increment' }, { name: 'decrement' }]}
      onAccessibilityAction={(event) => {
        if (disabled) return;
        const current = rating ?? 0;
        const next = event.nativeEvent.actionName === 'increment' ? current + 0.5 : current - 0.5;
        onChange(Math.min(APARTMENT_REVIEW_MAX_RATING, Math.max(1, next)));
      }}
      style={styles.row}
    >
      {fills.map((fill, index) => (
        <View key={index} style={{ width: size, height: size }}>
          <Ionicons
            color={fill === 'empty' ? BORDER_COLOR : REVIEW_STAR_COLOR}
            name={STAR_ICON[fill]}
            size={size}
          />
          <View style={StyleSheet.absoluteFill}>
            <View style={styles.halves}>
              <Pressable
                accessible={false}
                disabled={disabled}
                onPress={() => onChange(ratingFromStarPress(index, true))}
                style={styles.half}
              />
              <Pressable
                accessible={false}
                disabled={disabled}
                onPress={() => onChange(ratingFromStarPress(index, false))}
                style={styles.half}
              />
            </View>
          </View>
        </View>
      ))}
    </View>
  );
}

const styles = StyleSheet.create({
  row: { flexDirection: 'row', alignItems: 'center', gap: 2 },
  halves: { flex: 1, flexDirection: 'row' },
  half: { flex: 1 },
});
