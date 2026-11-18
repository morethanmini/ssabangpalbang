import Ionicons from '@expo/vector-icons/Ionicons';
import { useQuery } from '@tanstack/react-query';
import { useState } from 'react';
import { Pressable, StyleSheet, Text } from 'react-native';

import { DARK_GREEN_COLOR } from '@/constants/colors';
import type { ApartmentReviewPending } from '@/features/apartmentReview/apartmentReview';
import { ApartmentReviewFormSheet } from '@/features/apartmentReview/ApartmentReviewFormSheet';
import {
  apartmentReviewQueryKeys,
  getApartmentReviewPendings,
} from '@/features/apartmentReview/api/apartmentReviewApi';
import { isCoreTrack } from '@/lib/releaseTrack';

/**
 * 임장을 마치고 아직 리뷰를 쓰지 않은 단지가 있으면 홈에 다시 알려 준다(FE-037 재진입 안내).
 * 서버 작성 대기(BE-073)가 기준이라 앱을 껐다 켜도 이어진다. 리뷰를 내면 서버가 대기를 지워 사라진다.
 * 공개 UGC 라 core 빌드에서는 그리지 않는다.
 */
export function ApartmentReviewPendingPrompt() {
  const [target, setTarget] = useState<ApartmentReviewPending | null>(null);
  const pendingsQuery = useQuery({
    queryKey: apartmentReviewQueryKeys.pendings,
    enabled: !isCoreTrack,
    queryFn: getApartmentReviewPendings,
    staleTime: 60_000,
  });

  if (isCoreTrack) return null;

  const pendings = (pendingsQuery.data ?? []).filter((p) => p.apartmentName?.trim());
  const first = pendings[0] ?? null;

  return (
    <>
      {first !== null ? (
        <Pressable
          accessibilityLabel={`지난 임장, ${first.apartmentName}, 리뷰 남기기`}
          accessibilityHint="리뷰 작성 화면을 열어요"
          accessibilityRole="button"
          hitSlop={{ top: 6, bottom: 10, left: 4, right: 4 }}
          onPress={() => setTarget(first)}
          style={({ pressed }) => [styles.prompt, pressed && styles.pressed]}
        >
          <Ionicons color="#97630A" name="star" size={14} />
          <Text numberOfLines={1} style={styles.text}>{first.apartmentName}{pendings.length > 1 ? ` 외 ${pendings.length - 1}곳` : ''}</Text>
          <Text style={styles.action}>리뷰 남기기</Text>
          <Ionicons color={DARK_GREEN_COLOR} name="chevron-forward" size={13} />
        </Pressable>
      ) : null}
      <ApartmentReviewFormSheet
        apartmentId={target?.apartmentId ?? 0}
        apartmentName={target?.apartmentName ?? null}
        onClose={() => setTarget(null)}
        visible={target !== null}
      />
    </>
  );
}

const styles = StyleSheet.create({
  prompt: {
    alignSelf: 'flex-start',
    maxWidth: '100%',
    minHeight: 32,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 5,
    marginBottom: 12,
    paddingHorizontal: 8,
    borderRadius: 16,
    backgroundColor: 'rgba(255,255,255,0.72)',
  },
  text: { flexShrink: 1, color: DARK_GREEN_COLOR, fontSize: 13, fontWeight: '600' },
  action: { color: DARK_GREEN_COLOR, fontSize: 13, fontWeight: '700' },
  pressed: { opacity: 0.68 },
});
