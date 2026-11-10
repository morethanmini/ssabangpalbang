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
export const CHECKLIST_AI_CAPTION = '선택한 조건을 바탕으로 AI가 체크리스트를 구성했어요.';
/** 스터디원의 체크리스트 응답과 기록을 입력으로 AI가 만든 리포트 요약. */
export const REPORT_AI_CAPTION = '스터디원의 임장 기록을 바탕으로 AI가 요약했어요.';
export const CHECKLIST_DEFAULT_CAPTION = '기본 체크리스트예요';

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
