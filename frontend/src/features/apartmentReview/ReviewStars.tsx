import Ionicons from '@expo/vector-icons/Ionicons';
import { useMemo, useState } from 'react';
import { Platform, Pressable, StyleSheet, View } from 'react-native';
import { Gesture, GestureDetector } from 'react-native-gesture-handler';

import { BORDER_COLOR, LABEL_COLOR } from '@/constants/colors';
import {
  APARTMENT_REVIEW_MAX_RATING,
  APARTMENT_REVIEW_MIN_RATING,
  adjustReviewRating,
  formatReviewRating,
  ratingFromStarPress,
  ratingAtPosition,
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
 * 네이티브는 한 줄 전체에서 탭·드래그를 받는다. 스크린 리더는 같은 값을 증감한다.
 */
export function ReviewStarInput({
  rating,
  onChange,
  onTrackingChange,
  disabled = false,
  size = 36,
}: {
  rating: number | null;
  onChange: (rating: number) => void;
  onTrackingChange?: (tracking: boolean) => void;
  disabled?: boolean;
  size?: number;
}) {
  const fills = starFills(rating);
  const native = Platform.OS !== 'web';
  const [width, setWidth] = useState(0);
  const pan = useMemo(() => {
    const choose = (x: number) => {
      const next = ratingAtPosition(x, width);
      if (next !== null) onChange(next);
    };
    return Gesture.Pan().enabled(!disabled).runOnJS(true).minDistance(0)
      .shouldCancelWhenOutside(false)
      .onBegin(e => {
        onTrackingChange?.(true);
        choose(e.x);
      })
      .onUpdate(e => choose(e.x))
      .onEnd((e, success) => { if (success) choose(e.x); })
      .onFinalize(() => onTrackingChange?.(false));
  }, [disabled, width, onChange, onTrackingChange]);
  const control = (
    <View
      collapsable={false}
      accessible={native}
      accessibilityLabel="별점"
      accessibilityRole={native ? 'adjustable' : undefined}
      accessibilityHint="1점부터 5점까지 0.5점씩 조절할 수 있어요."
      accessibilityState={{ disabled }}
      accessibilityValue={{
        min: APARTMENT_REVIEW_MIN_RATING,
        max: APARTMENT_REVIEW_MAX_RATING,
        ...(rating === null ? {} : { now: rating }),
        text: rating === null ? '선택 전' : `${formatReviewRating(rating)}점`,
      }}
      accessibilityActions={[{ name: 'increment' }, { name: 'decrement' }]}
      onAccessibilityAction={(event) => {
        if (disabled) return;
        const action = event.nativeEvent.actionName;
        if (action === 'increment' || action === 'decrement')
          onChange(adjustReviewRating(rating, action));
      }}
      onLayout={(e) => setWidth(e.nativeEvent.layout.width)}
      style={styles.input}
    >
      <View
        pointerEvents={native ? 'none' : 'auto'}
        style={styles.starTargets}
        accessibilityElementsHidden={native}
        importantForAccessibility={native ? 'no-hide-descendants' : 'auto'}
      >
        {fills.map((fill, index) => {
          const next = ratingFromStarPress(index, rating);
          return (
            <Pressable
              key={index}
              accessible={!native}
              accessibilityRole="button"
              accessibilityLabel={`${index + 1}번째 별, ${formatReviewRating(next)}점 선택`}
              disabled={disabled}
              onPress={() => onChange(next)}
              style={({ pressed }) => [styles.starTarget, pressed && styles.pressed]}
            >
              <Ionicons
                accessible={false}
                color={fill === 'empty' ? LABEL_COLOR : '#A96C0A'}
                name={STAR_ICON[fill]}
                size={size}
              />
            </Pressable>
          );
        })}
      </View>
    </View>
  );
  return native ? <GestureDetector gesture={pan}>{control}</GestureDetector> : control;
}

const styles = StyleSheet.create({
  row: { flexDirection: 'row', alignItems: 'center', gap: 2 },
  input: { width: '100%', maxWidth: 300, alignSelf: 'flex-start' },
  starTargets: { flexDirection: 'row' },
  starTarget: { flex: 1, minHeight: 56, alignItems: 'center', justifyContent: 'center' },
  pressed: { opacity: 0.66 },
});
