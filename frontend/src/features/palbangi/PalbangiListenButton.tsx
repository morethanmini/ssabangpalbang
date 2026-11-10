import Ionicons from '@expo/vector-icons/Ionicons';
import { ActivityIndicator, Pressable, StyleSheet, Text } from 'react-native';

import { DARK_GREEN_COLOR } from '@/constants/colors';

import { palbangiPaths } from './palbangiSpeechModel';
import { usePalbangiSpeech } from './usePalbangiSpeech';

/**
 * AI-019 리포트 요약 듣기. 화면을 열 때 미리 음성을 준비해 두고, 누르면 읽습니다.
 * 음성 기능이 꺼져 있거나 만들지 못하면 버튼을 숨깁니다.
 */
export function PalbangiListenButton({ reportId }: { reportId: number }) {
  const { available, preparing, play } = usePalbangiSpeech(palbangiPaths.reportSummary(reportId), {
    enabled: true,
    autoPlay: false,
  });
  if (!available) return null;

  return (
    <Pressable
      accessibilityLabel="팔방이 목소리로 리포트 요약 듣기"
      accessibilityRole="button"
      accessibilityState={{ busy: preparing }}
      disabled={preparing}
      hitSlop={8}
      onPress={play}
      style={({ pressed }) => [styles.button, pressed && styles.pressed]}
    >
      {preparing ? (
        <ActivityIndicator color={DARK_GREEN_COLOR} size="small" />
      ) : (
        <Ionicons color={DARK_GREEN_COLOR} name="volume-high" size={16} />
      )}
      <Text style={styles.text}>{preparing ? '팔방이 준비 중…' : '요약 듣기'}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  button: {
    minHeight: 36,
    marginTop: 6,
    alignSelf: 'flex-start',
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
  },
  text: {
    color: DARK_GREEN_COLOR,
    fontFamily: 'IBMPlexSansKR_700Bold',
    fontSize: 14,
  },
  pressed: {
    opacity: 0.6,
  },
});
