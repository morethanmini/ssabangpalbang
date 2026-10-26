/**
 * AI가 만든 내용(챗봇 답변·AI 리포트 문구) 신고(FE-013·FE-014).
 *
 * 신고는 BE-019 신고 API로 보낸다. 서버가 붙기 전까지는 신고 버튼을 화면에 보이지 않게
 * 숨겨 둔다(가짜 성공 금지). 서버가 붙는 날 AI_CONTENT_REPORT_ENABLED 만 true 로 바꾼다.
 * RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

/** BE-019 신고 API 연결 전까지 false. true 가 되면 챗봇·리포트 화면에 신고 버튼이 나타난다. */
export const AI_CONTENT_REPORT_ENABLED = false;

/** 신고 대상. 2026-10-26 BE-019 에 제안한 모양이며, 확정되면 서버 값에 맞춘다. */
export type AiContentReportTargetType = 'CHATBOT_MESSAGE' | 'AI_REPORT_CONTENT';

export interface AiContentReportTarget {
  targetType: AiContentReportTargetType;
  /** 챗봇 답변이면 messageId, 리포트면 reportId. */
  targetId: string;
  /** 리포트 안의 문구 위치(예: SUMMARY, CATEGORY:교통). 챗봇 답변은 null. */
  targetPart: string | null;
}

/** BE-019 신고 사유 중 AI 내용에 맞는 것만 고른다. */
export type AiContentReportReason =
  'FALSE_INFO' | 'ILLEGAL_OR_HARMFUL' | 'HARASSMENT' | 'PRIVACY' | 'OTHER';

export const AI_CONTENT_REPORT_REASONS: { value: AiContentReportReason; label: string }[] = [
  { value: 'FALSE_INFO', label: '사실과 다르거나 근거(출처)가 맞지 않아요' },
  { value: 'ILLEGAL_OR_HARMFUL', label: '위험하거나 부적절한 내용이 있어요' },
  { value: 'HARASSMENT', label: '욕설이나 혐오 표현이 있어요' },
  { value: 'PRIVACY', label: '개인정보가 보여요' },
  { value: 'OTHER', label: '그 밖의 문제가 있어요' },
];

/** 설명(선택) 최대 글자 수. */
export const AI_CONTENT_REPORT_DETAIL_MAX_LENGTH = 500;

export interface AiContentReportRequest extends AiContentReportTarget {
  reason: AiContentReportReason;
  detail: string | null;
}

/** 신고 요청 본문. 설명은 앞뒤 공백을 지우고, 비었으면 null, 최대 길이를 넘으면 자른다. */
export function buildAiContentReportRequest(
  target: AiContentReportTarget,
  reason: AiContentReportReason,
  detail: string,
): AiContentReportRequest {
  const trimmed = detail.trim().slice(0, AI_CONTENT_REPORT_DETAIL_MAX_LENGTH);
  return { ...target, reason, detail: trimmed.length > 0 ? trimmed : null };
}

/** 챗봇 메시지 중 신고할 수 있는 것: 내용이 있는 완료된 AI 답변만. */
export function isReportableChatbotAnswer(message: {
  role: string;
  status: string;
  content: string | null;
}): boolean {
  return (
    message.role === 'ASSISTANT' &&
    message.status === 'COMPLETED' &&
    typeof message.content === 'string' &&
    message.content.trim().length > 0
  );
}
