/**
 * AI 생성 표시 배지의 겉모양(AI-014 디자인 개선). 상태 판정은 aiGeneration.ts 의 aiGenerationDisplay 그대로 쓰고,
 * 여기서는 화면 맥락에 맞는 짧은 문구·아이콘·색만 정한다. RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 * 문구는 만든 방식만 알린다. 사실 확인·검증·보증으로 읽히는 표현은 쓰지 않는다.
 */
import type { AiGenerationDisplay, AiGenerationTone } from './aiGeneration';

/** 배지가 놓이는 화면. 미지정이면 맥락 없는 기본 문구를 쓴다(챗봇 답변 등). */
export type AiGenerationBadgeContext = 'checklist' | 'report';

/** @expo/vector-icons Ionicons 이름 중 이 배지가 쓰는 것만. */
export type AiGenerationBadgeIcon =
  | 'sparkles'
  | 'document-text-outline'
  | 'alert-circle-outline'
  | 'help-circle-outline';

export interface AiGenerationBadgeColors {
  background: string;
  border: string;
  text: string;
}

export interface AiGenerationBadgeAppearance {
  label: string;
  icon: AiGenerationBadgeIcon;
  colors: AiGenerationBadgeColors;
}

/** AI로 만든 결과의 화면별 문구. 실제 기능(체크리스트 추천, 리포트 요약)에 맞춘다. */
const AI_LABELS: Record<AiGenerationBadgeContext | 'default', string> = {
  checklist: 'AI 추천',
  report: 'AI 요약',
  default: 'AI 작성',
};

const ICONS: Record<AiGenerationTone, AiGenerationBadgeIcon> = {
  ai: 'sparkles',
  default: 'document-text-outline',
  failed: 'alert-circle-outline',
  unknown: 'help-circle-outline',
};

/**
 * 차분한 네이비·블루 계열. 실패만 구분되도록 낮은 채도의 적색을 쓰고,
 * 이력 확인 불가는 기본 양식과 색으로도 구분되게 흰 바탕 테두리형으로 둔다.
 */
export const AI_BADGE_COLORS: Record<AiGenerationTone, AiGenerationBadgeColors> = {
  ai: { background: '#EAF0FB', border: '#C9D6EE', text: '#1E3A6E' },
  default: { background: '#EDF1F7', border: '#D5DEEA', text: '#3E4C63' },
  failed: { background: '#FDF1F0', border: '#F4D3CF', text: '#A6332A' },
  unknown: { background: '#FFFFFF', border: '#C4CAD3', text: '#5B6472' },
};

export function aiGenerationBadgeAppearance(
  display: AiGenerationDisplay,
  context?: AiGenerationBadgeContext,
): AiGenerationBadgeAppearance {
  const tone: AiGenerationTone = Object.prototype.hasOwnProperty.call(ICONS, display.tone)
    ? display.tone
    : 'unknown';
  const label = tone === 'ai' ? AI_LABELS[context ?? 'default'] : display.label;
  return { label, icon: ICONS[tone], colors: AI_BADGE_COLORS[tone] };
}
