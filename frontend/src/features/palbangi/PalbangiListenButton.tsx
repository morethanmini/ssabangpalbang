import Ionicons from '@expo/vector-icons/Ionicons';
import { useFocusEffect } from 'expo-router';
import { useCallback } from 'react';
import { ActivityIndicator, Pressable, StyleSheet, Text, View } from 'react-native';

import { BORDER_COLOR, DARK_GREEN_COLOR, PRIMARY_COLOR } from '@/constants/colors';

import { formatClock, palbangiPaths, progressRatio } from './palbangiSpeechModel';
import { stopPalbangiFor, usePalbangiSpeech } from './usePalbangiSpeech';

/**
 * AI-019 리포트 요약 듣기. 화면을 열 때 미리 음성을 준비해 두고, 누르면 재생/일시정지합니다.
 * 리포트 화면을 떠나면 멈춥니다. 음성 기능이 꺼져 있거나 만들지 못하면 버튼을 숨깁니다.
 */
export function PalbangiListenButton({ reportId }: { reportId: number }) {
  const path = palbangiPaths.reportSummary(reportId);
  const { available, preparing, toggle, playback } = usePalbangiSpeech(path, {
    enabled: true,
    autoPlay: false,
  });

  useFocusEffect(useCallback(() => () => stopPalbangiFor(path), [path]));

  if (!available) return null;

  const started = playback.owner !== null;
  const label = preparing ? '음성 준비 중…' : playback.playing ? '일시정지' : started ? '이어 듣기' : '요약 듣기';

  return (
    <View style={styles.container}>
      <Pressable
        accessibilityLabel={playback.playing ? '리포트 요약 음성 일시정지' : '음성으로 리포트 요약 듣기'}
        accessibilityRole="button"
        accessibilityState={{ busy: preparing }}
        disabled={preparing}
        hitSlop={8}
        onPress={toggle}
        style={({ pressed }) => [styles.button, pressed && styles.pressed]}
      >
        {preparing ? (
          <ActivityIndicator color={DARK_GREEN_COLOR} size="small" />
        ) : (
          <Ionicons color={DARK_GREEN_COLOR} name={playback.playing ? 'pause' : 'play'} size={16} />
        )}
        <Text style={styles.text}>{label}</Text>
      </Pressable>
      {started ? (
        <View style={styles.progressRow}>
          <View
            accessibilityLabel="재생 위치"
            accessibilityRole="progressbar"
            accessibilityValue={{ min: 0, max: Math.round(playback.duration), now: Math.round(playback.position) }}
            style={styles.track}
          >
            <View style={[styles.fill, { width: `${progressRatio(playback.position, playback.duration) * 100}%` }]} />
          </View>
          <Text style={styles.time}>
            {formatClock(playback.position)} / {formatClock(playback.duration)}
          </Text>
        </View>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  container: {
    marginTop: 6,
    gap: 4,
  },
  button: {
    minHeight: 36,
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
  progressRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  track: {
    flex: 1,
    height: 4,
    borderRadius: 2,
    backgroundColor: BORDER_COLOR,
    overflow: 'hidden',
  },
  fill: {
    height: 4,
    backgroundColor: PRIMARY_COLOR,
  },
  time: {
    color: DARK_GREEN_COLOR,
    fontSize: 12,
    fontVariant: ['tabular-nums'],
  },
  pressed: {
    opacity: 0.6,
  },
});
