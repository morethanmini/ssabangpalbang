import Ionicons from '@expo/vector-icons/Ionicons';
import { StyleSheet, Text, View } from 'react-native';

import { DARK_GREEN_COLOR } from '@/constants/colors';

import { AI_GENERATION_NOTICE, type AiGeneration, aiGenerationDisplay } from './aiGeneration';
import { type AiGenerationBadgeContext, aiGenerationBadgeAppearance } from './aiGenerationBadgeStyle';

interface AiGenerationBadgeProps {
  value: AiGeneration | null | undefined;
  /** 품질 보증 아님 안내를 함께 보여 줄지. 화면에 한 번만 보이게 한다. */
  showNotice?: boolean;
  /** 어두운 배경 위(리포트 히어로)인지. */
  onDark?: boolean;
  /** 배지가 놓인 화면. AI로 만든 결과의 문구만 화면에 맞게 바뀐다(체크리스트 'AI 추천', 리포트 'AI 요약'). */
  context?: AiGenerationBadgeContext;
}

/**
 * AI 생성 표시 배지(AI-014). 서버가 정한 상태만 보여 주고, 값이 없거나 생성 중이면 아무것도 그리지 않는다.
 * 겉모양(문구·아이콘·색)은 aiGenerationBadgeStyle.ts 에서 정한다.
 */
export function AiGenerationBadge({
  value,
  showNotice = false,
  onDark = false,
  context,
}: AiGenerationBadgeProps) {
  const display = aiGenerationDisplay(value);
  if (!display) return null;
  const { label, icon, colors } = aiGenerationBadgeAppearance(display, context);
  return (
    // 스크린리더는 화면 문구('AI 추천' 등) 대신 만든 방식 원문('AI로 생성됨' 등)을 읽는다.
    <View accessibilityLabel={`생성 방식: ${display.label}`} style={styles.container}>
      <View style={styles.row}>
        <View
          style={[styles.badge, { backgroundColor: colors.background, borderColor: colors.border }]}
        >
          <Ionicons accessible={false} color={colors.text} name={icon} size={11} />
          <Text style={[styles.badgeText, { color: colors.text }]}>{label}</Text>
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
  container: { gap: 3, marginTop: 4 },
  row: { flexDirection: 'row', alignItems: 'center', gap: 6, flexWrap: 'wrap' },
  badge: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 3,
    borderRadius: 999,
    borderWidth: StyleSheet.hairlineWidth,
    paddingHorizontal: 8,
    paddingVertical: 3,
    alignSelf: 'flex-start',
  },
  badgeText: { fontSize: 11, fontWeight: '600', letterSpacing: -0.1 },
  detail: { fontSize: 11, color: DARK_GREEN_COLOR },
  notice: { fontSize: 10, color: '#6B7280', lineHeight: 14 },
  onDarkText: { color: '#FFFFFF' },
});
