import { StyleSheet, Text } from 'react-native';

import {
  AI_CAPTION_COLOR,
  type AiGeneration,
  aiGenerationCaption,
  type AiGenerationCaptionContext,
} from './aiGeneration';

interface AiGenerationBadgeProps {
  value: AiGeneration | null | undefined;
  /** 문구를 고를 화면. 지정하지 않으면 리포트 상세 문구를 쓴다. 체크리스트면 기본 체크리스트 대체도 알린다. */
  context?: AiGenerationCaptionContext;
  /**
   * 더 이상 쓰지 않는다(정확성 안내 문장을 없앴다). 호출부를 고치지 않아도 되도록 받기만 한다.
   * @deprecated
   */
  showNotice?: boolean;
  /** 어두운 배경 위인지. */
  onDark?: boolean;
}

/**
 * AI 생성 표시(AI-014). 배지 모양 없이 작은 회색 글자 하나만 그린다.
 * 서버가 정한 상태로 문구를 고르고, 보여 줄 문구가 없으면 아무것도 그리지 않는다.
 */
export function AiGenerationBadge({ value, context, onDark = false }: AiGenerationBadgeProps) {
  const caption = aiGenerationCaption(value, context);
  if (!caption) return null;
  return <Text style={[styles.caption, onDark && styles.onDarkText]}>{caption}</Text>;
}

const styles = StyleSheet.create({
  caption: { marginTop: 4, fontSize: 11, lineHeight: 15, color: AI_CAPTION_COLOR },
  onDarkText: { color: '#FFFFFF' },
});
