/**
 * AI가 만든 내용(챗봇 답변·AI 리포트 문구) 신고(FE-013·FE-014).
 *
 * 신고는 BE-019 신고 API로 보낸다. 서버가 붙기 전까지는 신고 버튼을 화면에 보이지 않게
 * 숨겨 둔다(가짜 성공 금지). 서버가 붙는 날 AI_CONTENT_REPORT_ENABLED 만 true 로 바꾼다.
 * RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

/** 신고 API가 운영 서버에 배포되기 전까지 false. true 가 되면 챗봇·리포트 화면에 신고 버튼이 나타난다. */
export const AI_CONTENT_REPORT_ENABLED = false;

/** 신고 대상. 서버 ContentReportTargetType(docs/API.md "콘텐츠 신고 접수") 중 AI 내용 두 가지. */
export type AiContentReportTargetType = 'CHATBOT_ANSWER' | 'AI_REPORT';

export interface AiContentReportTarget {
  targetType: AiContentReportTargetType;
  /** 챗봇 답변이면 messageId, 리포트면 reportId. */
  targetId: number;
  /** 리포트 안의 문구 위치(예: SUMMARY, CATEGORY:교통). 서버는 AI_REPORT 에만 받는다. 챗봇 답변은 null. */
  targetPart: string | null;
}

/** 서버 ContentReportReason 중 AI 내용에 맞는 것만 고른다. 근거 불일치는 MISINFORMATION + 설명으로 받는다. */
export type AiContentReportReason =
  'MISINFORMATION' | 'SEXUAL_ILLEGAL' | 'ABUSE' | 'PRIVACY' | 'OTHER';

export const AI_CONTENT_REPORT_REASONS: { value: AiContentReportReason; label: string }[] = [
  { value: 'MISINFORMATION', label: '사실과 다르거나 근거(출처)가 맞지 않아요' },
  { value: 'SEXUAL_ILLEGAL', label: '음란하거나 불법·위험한 내용이 있어요' },
  { value: 'ABUSE', label: '욕설이나 괴롭히는 표현이 있어요' },
  { value: 'PRIVACY', label: '개인정보가 보여요' },
  { value: 'OTHER', label: '그 밖의 문제가 있어요' },
];

/** 설명(선택) 최대 글자 수. 서버 description 제한과 같다. */
export const AI_CONTENT_REPORT_DETAIL_MAX_LENGTH = 500;

export interface AiContentReportRequest {
  targetType: AiContentReportTargetType;
  targetId: number;
  /** 문구 위치가 없으면 키를 보내지 않는다. */
  targetPart?: string;
  reason: AiContentReportReason;
  description: string | null;
}

/** 신고 요청 본문. 설명은 앞뒤 공백을 지우고, 비었으면 null, 최대 길이를 넘으면 자른다. */
export function buildAiContentReportRequest(
  target: AiContentReportTarget,
  reason: AiContentReportReason,
  detail: string,
): AiContentReportRequest {
  const trimmed = detail.trim().slice(0, AI_CONTENT_REPORT_DETAIL_MAX_LENGTH);
  return {
    targetType: target.targetType,
    targetId: target.targetId,
    ...(target.targetPart ? { targetPart: target.targetPart } : {}),
    reason,
    description: trimmed.length > 0 ? trimmed : null,
  };
}

/** 리포트에서 신고하는 AI 문구 위치. 요약 전체 또는 카테고리 하나(카테고리 요약과 그 의견 요약). */
export type AiReportContentPart = { kind: 'SUMMARY' } | { kind: 'CATEGORY'; category: string };

/** 리포트 AI 문구 신고 대상. targetPart 는 `SUMMARY` 또는 `CATEGORY:<카테고리>` 다. */
export function aiReportContentTarget(
  reportId: number,
  part: AiReportContentPart,
): AiContentReportTarget {
  return {
    targetType: 'AI_REPORT',
    targetId: reportId,
    targetPart: part.kind === 'SUMMARY' ? 'SUMMARY' : `CATEGORY:${part.category}`,
  };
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
