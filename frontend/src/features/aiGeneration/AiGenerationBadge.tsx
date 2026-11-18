import { StyleSheet, Text, View } from 'react-native';

import { DARK_GREEN_COLOR } from '@/constants/colors';

import {
  AI_GENERATION_NOTICE,
  type AiGeneration,
  aiGenerationDisplay,
  type AiGenerationTone,
} from './aiGeneration';

interface AiGenerationBadgeProps {
  value: AiGeneration | null | undefined;
  /** 품질 보증 아님 안내를 함께 보여 줄지. 화면에 한 번만 보이게 한다. */
  showNotice?: boolean;
  /** 어두운 배경 위(리포트 히어로)인지. */
  onDark?: boolean;
}

const TONE_COLORS: Record<AiGenerationTone, { background: string; text: string }> = {
  ai: { background: '#E7F7EF', text: '#0B7A4B' },
  default: { background: '#EEF1F4', text: '#3D4752' },
  failed: { background: '#FDECEC', text: '#B42318' },
  unknown: { background: '#F2F2F2', text: '#5F6368' },
};

/**
 * AI 생성 표시 배지(AI-014). 서버가 정한 상태만 보여 주고, 값이 없거나 생성 중이면 아무것도 그리지 않는다.
 */
export function AiGenerationBadge({
  value,
  showNotice = false,
  onDark = false,
}: AiGenerationBadgeProps) {
  const display = aiGenerationDisplay(value);
  if (!display) return null;
  const colors = TONE_COLORS[display.tone];
  return (
    <View accessibilityLabel={`생성 방식: ${display.label}`} style={styles.container}>
      <View style={styles.row}>
        <View style={[styles.badge, { backgroundColor: colors.background }]}>
          <Text style={[styles.badgeText, { color: colors.text }]}>{display.label}</Text>
        </View>
        {display.detail ? (
          <Text style={[styles.detail, onDark && styles.onDarkText]}>{display.detail}</Text>
        ) : null}
      </View>
      {showNotice ? (
        <Text style={[styles.notice, onDark && styles.onDarkText]}>{AI_GENERATION_NOTICE}</Text>
      ) : null}
    </View>
  );
}

const styles = StyleSheet.create({
  container: { gap: 2, marginTop: 4 },
  row: { flexDirection: 'row', alignItems: 'center', gap: 6, flexWrap: 'wrap' },
  badge: { borderRadius: 999, paddingHorizontal: 8, paddingVertical: 2, alignSelf: 'flex-start' },
  badgeText: { fontSize: 11, fontWeight: '700' },
  detail: { fontSize: 11, color: DARK_GREEN_COLOR },
  notice: { fontSize: 10, color: '#6B7280', lineHeight: 14 },
  onDarkText: { color: '#FFFFFF' },
});
