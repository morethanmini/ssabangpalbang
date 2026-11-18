import Ionicons from '@expo/vector-icons/Ionicons';
import { useQueryClient } from '@tanstack/react-query';
import { router, useFocusEffect } from 'expo-router';
import { useCallback, useEffect, useState } from 'react';
import { Pressable, StyleSheet, Text, type StyleProp, type ViewStyle } from 'react-native';

import { ERROR_BACKGROUND_COLOR, ERROR_COLOR } from '@/constants/colors';
import { refetchOnFocusIfStale } from '@/lib/refetchOnFocusIfStale';
import { isCoreTrack } from '@/lib/releaseTrack';
import { useAuthStore } from '@/store/authStore';

import { restrictionBannerText } from './sanction';
import { mySanctionsQueryKey, useMySanctions } from './useMySanctions';

const TICK_MS = 60_000;

/**
 * 소통 제한 중일 때만 보이는 한 줄 안내(FE-011). 누르면 내 제재(사유·기간·이의제기)로 간다.
 * 남은 시간은 1분마다 다시 계산하고, 종료 시각이 지나면 다시 불러오지 않아도 배너가 사라진다.
 */
export function SanctionBanner({ style }: { style?: StyleProp<ViewStyle> }) {
  // core 는 소통 기능과 내 제재 화면이 없다.
  const { data } = useMySanctions(!isCoreTrack);
  const [now, setNow] = useState(() => Date.now());
  const queryClient = useQueryClient();
  const sessionVersion = useAuthStore((state) => state.sessionVersion);

  // 탭은 떠 있는 채로 남으므로, 다시 들어올 때 오래된 내역이면 새로 불러온다(운영자가 막 제한을 건 경우).
  useFocusEffect(
    useCallback(() => {
      setNow(Date.now());
      refetchOnFocusIfStale(queryClient, mySanctionsQueryKey(sessionVersion));
    }, [queryClient, sessionVersion]),
  );

  // 탭 화면은 오래 떠 있으므로 기준 시각을 1분마다 새로 잡는다(나중에 제한이 생겨도 오래된 시각으로 계산하지 않게).
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), TICK_MS);
    return () => clearInterval(timer);
  }, []);

  const text = restrictionBannerText(data, now);
  if (!text) return null;

  return (
    <Pressable
      accessibilityHint="사유·기간과 이의제기 방법을 봐요"
      accessibilityRole="button"
      onPress={() => router.push('/(app)/sanctions')}
      style={({ pressed }) => [styles.banner, pressed && styles.pressed, style]}
    >
      <Ionicons color={ERROR_COLOR} name="alert-circle" size={18} />
      <Text numberOfLines={1} style={styles.text}>
        {text}
      </Text>
      <Text style={styles.link}>자세히</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  banner: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    paddingHorizontal: 14,
    paddingVertical: 10,
    borderRadius: 14,
    backgroundColor: ERROR_BACKGROUND_COLOR,
  },
  pressed: { opacity: 0.75 },
  text: { flex: 1, color: ERROR_COLOR, fontSize: 13, fontWeight: '800' },
  link: { color: ERROR_COLOR, fontSize: 12, fontWeight: '800', textDecorationLine: 'underline' },
});
