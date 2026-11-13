/**
 * AI 생성 표시(AI-014). 서버가 실행 기록·저장된 생성 방식으로 정한 상태를 그대로 보여 준다.
 * 화면은 상태를 추측하지 않는다. 모르는 값은 '이력 확인 불가'로 둔다.
 */
export type AiGenerationState =
  'AI_GENERATED' | 'DEFAULT_FORM' | 'REUSED' | 'FAILED' | 'IN_PROGRESS' | 'UNKNOWN';

export type AiCallDisclosure = 'CALLED' | 'NOT_CALLED' | 'UNKNOWN';

export interface AiGeneration {
  state: AiGenerationState;
  aiCall: AiCallDisclosure;
}

export type AiGenerationTone = 'ai' | 'default' | 'failed' | 'unknown';

export interface AiGenerationDisplay {
  label: string;
  tone: AiGenerationTone;
  /** 보조 문구. 없으면 null. */
  detail: string | null;
}

const LABELS: Record<
  Exclude<AiGenerationState, 'IN_PROGRESS'>,
  { label: string; tone: AiGenerationTone }
> = {
  AI_GENERATED: { label: 'AI로 생성됨', tone: 'ai' },
  DEFAULT_FORM: { label: '기본 양식으로 제공됨', tone: 'default' },
  REUSED: { label: '이전에 만든 결과', tone: 'default' },
  FAILED: { label: '생성에 실패했어요', tone: 'failed' },
  UNKNOWN: { label: '이력을 확인할 수 없어요', tone: 'unknown' },
};

/**
 * 상태별 원래 문구(문서·진단 기준). 화면에는 직접 그리지 않고 aiGenerationCaption이 골라 쓴다.
 * 생성 중이거나 값이 없으면 null.
 * AI를 호출했지만 결과를 쓰지 않은 기본 양식은 '미호출'로 보이지 않게 보조 문구를 붙인다.
 */
export function aiGenerationDisplay(
  value: AiGeneration | null | undefined,
): AiGenerationDisplay | null {
  if (!value || typeof value !== 'object') return null;
  if (value.state === 'IN_PROGRESS') return null;
  const base = Object.prototype.hasOwnProperty.call(LABELS, value.state)
    ? LABELS[value.state as keyof typeof LABELS]
    : LABELS.UNKNOWN;
  let detail: string | null = null;
  if (value.state === 'DEFAULT_FORM') {
    if (value.aiCall === 'CALLED') detail = 'AI 결과를 쓰지 않았어요';
    else if (value.aiCall === 'NOT_CALLED') detail = 'AI를 쓰지 않았어요';
  }
  return { label: base.label, tone: base.tone, detail };
}

/**
 * AI 안내 회색 글자 색. 흰 바탕 5.3:1, 리포트 상단(#EEF2F8) 4.7:1, 챗봇 민트 말풍선(#E4F4EA) 4.7:1로
 * 작은 글자 WCAG AA(4.5:1)를 넘기면서 보조 글자 톤을 유지한다.
 */
export const AI_CAPTION_COLOR = '#646C77';

/** 표시 문구를 고르는 화면. 지정하지 않으면 리포트 상세 문구를 쓴다. */
export type AiGenerationCaptionContext = 'checklist' | 'report';

/** 회원이 고른 우선순위와 목적(selectedPriorities, mappedPurpose)으로 AI가 항목을 고른 체크리스트. */
export const CHECKLIST_AI_CAPTION = '선택한 조건에 맞춰 AI가 체크리스트를 만들었어요.';
/** 스터디원의 체크리스트 응답과 기록을 입력으로 AI가 만든 리포트 요약. */
export const REPORT_AI_CAPTION = '스터디원의 임장 기록을 AI가 요약했어요.';
export const CHECKLIST_DEFAULT_CAPTION = '기본 체크리스트예요.';

/**
 * 화면에 작은 회색 글자로 보일 문구(2026-11-10 사용자 결정). 서버 상태 판정은 그대로 쓴다.
 * - AI 결과: 화면별 문구(체크리스트, 리포트)
 * - 체크리스트가 맞춤 생성 대신 기본 체크리스트로 바뀐 경우: 그 사실만 알린다(AI 미호출로 단정하지 않음)
 * - 그 밖의 내부 상태(이전 결과, 실패, 이력 확인 불가, 생성 중, 값 없음): 보이지 않는다
 */
export function aiGenerationCaption(
  value: AiGeneration | null | undefined,
  context: AiGenerationCaptionContext = 'report',
): string | null {
  const display = aiGenerationDisplay(value);
  if (!display) return null;
  if (display.tone === 'ai') {
    return context === 'checklist' ? CHECKLIST_AI_CAPTION : REPORT_AI_CAPTION;
  }
  if (context === 'checklist' && value?.state === 'DEFAULT_FORM') return CHECKLIST_DEFAULT_CAPTION;
  return null;
}

/** 쓸 만한 의견이 없어 AI 요약 없이 만든 리포트의 요약 자리 문구(2026-11-11 사용자 확정). */
export const REPORT_FALLBACK_SUMMARY = '아직 의견이 충분하지 않아 요약은 제공하지 않았어요.';

/**
 * 요약을 쓴 주체(서버 `summarySource`, AI-014). 서버가 `report.generation_json.mode`로 정한다.
 * STATIC = 쓸 만한 의견이 없어 AI 없이 만든 고정 요약(원문은 기술 문구라 화면에 그대로 보이지 않는다).
 * 화면은 요약 문장을 비교하지 않고 이 값만 본다. 값이 없으면(옛 서버) 고정 요약이 아니라고 본다.
 */
export type ReportSummarySource = 'AI' | 'STATIC' | 'UNKNOWN';

/** 서버가 고정 요약(STATIC)이라고 알려 준 요약인지. */
export function isStaticReportSummary(source: ReportSummarySource | null | undefined): boolean {
  return source === 'STATIC';
}

/**
 * 상세 화면: AI 요약 없이 만든 리포트인지. 서버 요약 주체(STATIC) 또는 실행 기록 상태(DEFAULT_FORM)로만
 * 판단하고 요약 문장은 보지 않는다. 이때 요약 자리는 REPORT_FALLBACK_SUMMARY로 바꾸고 AI 안내·요약 신고를 숨긴다.
 */
export function isFallbackReportSummary(
  value: AiGeneration | null | undefined,
  summarySource?: ReportSummarySource | null,
): boolean {
  if (isStaticReportSummary(summarySource)) return true;
  return !!value && typeof value === 'object' && value.state === 'DEFAULT_FORM';
}

/**
 * 목록 카드의 요약 줄. 요약이 없으면 null(줄을 그리지 않음), 서버가 고정 요약(STATIC)이라고 알려 주면
 * 상세 화면과 같은 REPORT_FALLBACK_SUMMARY, 그 밖에는 서버 요약 그대로.
 */
export function reportListSummaryText(
  summary: string | null | undefined,
  summarySource: ReportSummarySource | null | undefined,
): string | null {
  const text = typeof summary === 'string' ? summary.trim() : '';
  if (text.length === 0) return null;
  return isStaticReportSummary(summarySource) ? REPORT_FALLBACK_SUMMARY : text;
}

/** 참여자 아바타 줄: 보이는 자리(최대 3)와 '+N'으로 묶을 인원. */
export interface ParticipantAvatarSlots {
  /** 의견을 남긴 참여자 라벨. 앞에서부터 첫 글자로 그린다. */
  labeled: string[];
  /** 라벨이 없는(의견을 남기지 않은) 참여자 자리 수. 빈 아바타로 그린다. */
  unlabeled: number;
  /** 보이는 자리를 넘는 인원. 0이면 '+N'을 그리지 않는다. */
  hidden: number;
}

/**
 * 참여자 수와 의견을 남긴 참여자 라벨로 아바타 자리를 정한다. 라벨은 의견이 있어야 생기므로
 * 의견 없는 참여자를 '+N'으로 세면 1명 참여·의견 0건에서 아바타 없이 '+1'만 보인다.
 */
export function participantAvatarSlots(
  participantCount: number,
  labels: readonly string[],
  maxVisible = 3,
): ParticipantAvatarSlots {
  const count = Number.isFinite(participantCount) ? Math.max(0, Math.floor(participantCount)) : 0;
  const total = Math.max(count, labels.length);
  const visible = Math.min(maxVisible, total);
  const labeled = labels.slice(0, visible);
  return { labeled, unlabeled: visible - labeled.length, hidden: total - visible };
}

/** 카테고리 카드 판단에 필요한 서버 값(리포트 상세 응답의 categories 항목). */
export interface ReportCategoryState {
  dataSufficient: boolean;
  participantOpinions: readonly unknown[];
}

/** 보일 카테고리 카드. 참여자 의견이 하나도 없는 카테고리는 숨긴다(순서 유지). */
export function visibleReportCategories<T extends ReportCategoryState>(
  categories: readonly T[],
): T[] {
  return categories.filter((category) => category.participantOpinions.length > 0);
}

/** 카테고리 요약 문장을 보일지. 의견이 충분하다고 서버가 판단한 경우만(부족하면 의견 목록만 보인다). */
export function showReportCategorySummary(category: ReportCategoryState): boolean {
  return category.dataSufficient === true;
}

/** 보일 카테고리 카드가 하나도 없을 때 섹션에 한 번만 보이는 문구(2026-11-11 사용자 확정). */
export const REPORT_CATEGORY_EMPTY_MESSAGE =
  '아직 의견이 충분하지 않아 카테고리별 요약은 준비되지 않았어요.';

/** 체크 통계 한 줄의 조각. emphasis 조각(개수)은 강조색으로 보인다. */
export interface ChecklistSummarySegment {
  text: string;
  emphasis: boolean;
}

/**
 * 체크 통계 한 줄(2026-11-13 사용자 정정: 확인 가능한 정보만).
 * completedCount = 참여자 개인 체크리스트에서 완료로 체크한 항목 수의 합(metrics.completedChecklistItemCount).
 * 실제로 체크한 사람 수는 API에 없어 인원은 말하지 않는다(참여 인원은 아래 '스터디원 N명' 줄에 있다).
 */
export function checklistSummarySegments(completedCount: number): ChecklistSummarySegment[] {
  if (!Number.isFinite(completedCount) || completedCount <= 0) {
    return [{ text: '아직 체크된 항목이 없어요.', emphasis: false }];
  }
  return [
    { text: '총 ', emphasis: false },
    { text: `${Math.floor(completedCount)}개 항목`, emphasis: true },
    { text: '을 체크했어요.', emphasis: false },
  ];
}

export type ChecklistItemSource = 'AI_SELECTED' | 'DEFAULT_TEMPLATE' | 'USER_ADDED';

/** 체크리스트 항목 출처 표시. 사용자가 직접 추가한 항목만 따로 표시하고, 나머지는 체크리스트 배지로 충분하다. */
export function checklistItemSourceLabel(
  source: ChecklistItemSource | null | undefined,
): string | null {
  return source === 'USER_ADDED' ? '직접 추가' : null;
}

export interface ReportRetryStatus {
  status: string;
  retryAvailable: boolean;
  canRequestRetry?: boolean;
}

/** 실패한 리포트를 다시 만들 수 있는지(스터디장, 재시도 가능 실패). 서버가 권한을 다시 확인한다. */
export function canShowReportRetry(status: ReportRetryStatus | null | undefined): boolean {
  return (
    !!status &&
    status.status === 'FAILED' &&
    status.retryAvailable === true &&
    status.canRequestRetry === true
  );
}

/** 재생성 요청 오류 코드 → 안내 문구. */
export function reportRetryErrorMessage(code: string | null | undefined): string {
  switch (code) {
    case 'REPORT_RETRY_ACCESS_DENIED':
      return '스터디장만 리포트를 다시 만들 수 있어요.';
    case 'REPORT_RETRY_NOT_ALLOWED':
    case 'REPORT_RETRY_NOT_RETRYABLE':
      return '지금은 다시 만들 수 없는 리포트예요.';
    case 'REPORT_SOURCE_DATA_INSUFFICIENT':
      return '리포트를 만들 임장 기록이 부족해요.';
    default:
      return '리포트를 다시 만들지 못했어요. 잠시 후 다시 시도해 주세요.';
  }
}

export interface ReportFailureAction {
  label: string;
  kind: 'retry' | 'back' | 'refresh';
  disabled: boolean;
}

/**
 * 리포트 생성 화면 하단 버튼. 재생성 가능하면(또는 요청 중이면) "리포트 다시 만들기"를 유지하고,
 * 요청 중에는 비활성화한다(돌아가기로 바뀌지 않게).
 */
export function reportFailureAction(input: {
  canRetry: boolean;
  isRetrying: boolean;
  isGenerationFailure: boolean;
}): ReportFailureAction {
  if (input.canRetry || input.isRetrying) {
    return { label: '리포트 다시 만들기', kind: 'retry', disabled: input.isRetrying };
  }
  if (input.isGenerationFailure) {
    return { label: '돌아가기', kind: 'back', disabled: false };
  }
  return { label: '다시 확인', kind: 'refresh', disabled: false };
}
