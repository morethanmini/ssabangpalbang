/**
 * 콘텐츠 신고(FE-009 게시글·댓글·스터디 채팅·공유 리포트, FE-013 AI 리포트 문구, FE-014 챗봇 답변).
 *
 * 신고는 서버 신고 API(docs/API.md "콘텐츠 신고 접수")로 보낸다. API가 운영 서버에 배포돼
 * (2026-10-27 확인) CONTENT_REPORT_ENABLED 를 켰다. 서버에서 문제가 생기면 이 값만 false 로
 * 돌리면 모든 신고 버튼이 다시 숨는다.
 * RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

import type { AdReportReason } from '../advertising/adModel';

/** true 면 모든 화면에 신고 버튼이 나타난다. false 로 돌리면 전부 숨는다. */
export const CONTENT_REPORT_ENABLED = true;

/**
 * 신고 대상. 서버 ContentReportTargetType 중 앱에서 보내는 것.
 * MESSAGE(받은 1:1 쪽지, BE-034)는 알림함에서 쪽지를 길게 눌러 신고한다.
 * MEMBER_REVIEW(스터디원 익명 평가, BE-036)는 받은 평가 목록 화면(member/[memberId]/reviews)의
 * ⋯ 메뉴로 신고한다. 익명 평가라 신고 화면에 작성자 정보나 차단 동작을 두지 않는다.
 */
export type ContentReportTargetType =
  | 'POST'
  | 'COMMENT'
  | 'CHAT_MESSAGE'
  | 'AI_REPORT'
  | 'CHATBOT_ANSWER'
  | 'APARTMENT_REVIEW'
  | 'MESSAGE'
  | 'MEMBER_REVIEW'
  | 'PRESALE_CAMPAIGN'
  | 'PARTNER_PROFILE'
  | 'PROPERTY_LISTING';

export interface ContentReportTarget {
  targetType: ContentReportTargetType;
  /**
   * postId·commentId·messageId·reportId·아파트 리뷰 reviewId·받은 쪽지의 notificationId·
   * 스터디원 평가 reviewId(작성자 정보 없이).
   */
  targetId: number;
  /** 리포트 안의 문구 위치(예: SUMMARY, CATEGORY:교통). 서버는 AI_REPORT 에만 받는다. 그 밖에는 null. */
  targetPart: string | null;
}

/** 서버 ContentReportReason 7종. */
export type ContentReportReason =
  'ABUSE' | 'SPAM' | 'SEXUAL_ILLEGAL' | 'IMPERSONATION' | 'PRIVACY' | 'MISINFORMATION' | 'OTHER';

export interface ContentReportReasonOption {
  value: ContentReportReason;
  label: string;
}

/** AI가 만든 내용용 5종. 근거 불일치는 MISINFORMATION + 설명으로 받는다. */
const AI_CONTENT_REASONS: ContentReportReasonOption[] = [
  { value: 'MISINFORMATION', label: '사실과 다르거나 근거(출처)가 맞지 않아요' },
  { value: 'SEXUAL_ILLEGAL', label: '음란하거나 불법·위험한 내용이 있어요' },
  { value: 'ABUSE', label: '욕설이나 괴롭히는 표현이 있어요' },
  { value: 'PRIVACY', label: '개인정보가 보여요' },
  { value: 'OTHER', label: '그 밖의 문제가 있어요' },
];

/** 사람이 쓴 글·댓글·메시지용 7종. */
const USER_CONTENT_REASONS: ContentReportReasonOption[] = [
  { value: 'ABUSE', label: '욕설·비하·괴롭힘이 있어요' },
  { value: 'SPAM', label: '광고·홍보·도배예요' },
  { value: 'SEXUAL_ILLEGAL', label: '음란하거나 불법·위험한 내용이 있어요' },
  { value: 'IMPERSONATION', label: '다른 사람인 척해요(사칭)' },
  { value: 'PRIVACY', label: '개인정보가 보여요' },
  { value: 'MISINFORMATION', label: '사실과 다른 정보예요' },
  { value: 'OTHER', label: '그 밖의 문제가 있어요' },
];

export function isAiContentTarget(targetType: ContentReportTargetType): boolean {
  return targetType === 'AI_REPORT' || targetType === 'CHATBOT_ANSWER';
}

export function contentReportReasons(
  targetType: ContentReportTargetType,
): ContentReportReasonOption[] {
  return isAiContentTarget(targetType) ? AI_CONTENT_REASONS : USER_CONTENT_REASONS;
}

export function contentReportTitle(targetType: ContentReportTargetType): string {
  return isAiContentTarget(targetType) ? 'AI 내용 신고' : '신고하기';
}

/** 설명(선택) 최대 글자 수. 서버 description 제한과 같다. */
export const CONTENT_REPORT_DETAIL_MAX_LENGTH = 500;

export interface ContentReportRequest {
  targetType: ContentReportTargetType;
  targetId: number;
  /** 문구 위치가 없으면 키를 보내지 않는다. */
  targetPart?: string;
  reason: ContentReportReason;
  description: string | null;
}

/** 신고 요청 본문. 설명은 앞뒤 공백을 지우고, 비었으면 null, 최대 길이를 넘으면 자른다. */
export function buildContentReportRequest(
  target: ContentReportTarget,
  reason: ContentReportReason,
  detail: string,
): ContentReportRequest {
  const trimmed = detail.trim().slice(0, CONTENT_REPORT_DETAIL_MAX_LENGTH);
  return {
    targetType: target.targetType,
    targetId: target.targetId,
    ...(target.targetPart ? { targetPart: target.targetPart } : {}),
    reason,
    description: trimmed.length > 0 ? trimmed : null,
  };
}

/** 광고 카드 id 접두사(presale-·partner-·listing-)별 서버 신고 대상(BE-043). */
const SPONSORED_TARGET_TYPES: Record<string, ContentReportTargetType> = {
  presale: 'PRESALE_CAMPAIGN',
  partner: 'PARTNER_PROFILE',
  listing: 'PROPERTY_LISTING',
};

/** 광고 카드 신고 사유를 서버 사유로 바꾼다. 지역 불일치는 허위 정보로 보내되 설명으로 구분한다. */
const SPONSORED_REASONS: Record<AdReportReason, { reason: ContentReportReason; description: string | null }> = {
  MISLEADING: { reason: 'MISINFORMATION', description: null },
  INAPPROPRIATE: { reason: 'ABUSE', description: null },
  WRONG_REGION: { reason: 'MISINFORMATION', description: '지역이나 단지 정보가 달라요' },
  OTHER: { reason: 'OTHER', description: null },
};

/** 광고 카드 신고 요청 본문. 모르는 id 형식이면 null(성공처럼 보이지 않게 호출 쪽이 실패로 처리한다). */
export function sponsoredContentReportRequest(
  contentId: string,
  adReason: AdReportReason,
): ContentReportRequest | null {
  const match = /^(presale|partner|listing)-([1-9]\d*)$/.exec(contentId);
  const targetType = match ? SPONSORED_TARGET_TYPES[match[1] ?? ''] : undefined;
  if (!match || !targetType) return null;
  const { reason, description } = SPONSORED_REASONS[adReason];
  return { targetType, targetId: Number(match[2]), reason, description };
}

const REPORT_FAILED_MESSAGE = '신고를 보내지 못했어요. 다시 시도해 주세요.';

/** 서버 오류 코드를 앱 문구로 바꾼다. 서버 문구(예: "요청한 리소스를 찾을 수 없습니다.")는 그대로 보여 주지 않는다. */
export function contentReportErrorMessage(code: string | undefined): string {
  switch (code) {
    case 'CONTENT_REPORT_TARGET_NOT_FOUND':
      return '이미 삭제됐거나 볼 수 없는 내용이에요.';
    case 'CONTENT_REPORT_SELF_TARGET':
      return '내가 쓴 내용은 신고할 수 없어요.';
    case 'COMMON_TOO_MANY_REQUESTS':
      return '신고를 너무 많이 보냈어요. 잠시 후 다시 시도해 주세요.';
    default:
      return REPORT_FAILED_MESSAGE;
  }
}

/** 접수 후 안내. 같은 대상을 다시 신고하면 서버가 기존 신고를 돌려준다(duplicate). */
export function contentReportReceivedAlert(duplicate: boolean): { title: string; message: string } {
  return {
    title: duplicate ? '이미 신고한 내용이에요' : '신고를 보냈어요',
    message: '운영자가 확인할게요.',
  };
}

/**
 * 리포트에서 신고하는 위치. 리포트 전체, 요약, 카테고리 하나(카테고리 요약과 그 의견 요약).
 * 리포트 전체는 문구 위치 없이 보낸다.
 */
export type AiReportContentPart =
  { kind: 'REPORT' } | { kind: 'SUMMARY' } | { kind: 'CATEGORY'; category: string };

/** 리포트 신고 대상. targetPart 는 없음(전체), `SUMMARY`, `CATEGORY:<카테고리>` 중 하나다. */
export function aiReportContentTarget(
  reportId: number,
  part: AiReportContentPart,
): ContentReportTarget {
  return {
    targetType: 'AI_REPORT',
    targetId: reportId,
    targetPart:
      part.kind === 'REPORT'
        ? null
        : part.kind === 'SUMMARY'
          ? 'SUMMARY'
          : `CATEGORY:${part.category}`,
  };
}

/**
 * 알림함 항목 중 신고할 수 있는 것: 다른 회원이 보낸 1:1 쪽지(type MESSAGE, 보낸 사람 있음)만.
 * 서버는 notification.type='MESSAGE' 만 쪽지 신고로 받는다(BE-034).
 */
export function isReportableMessageNotification(notification: {
  type: string;
  actor: { memberId: number } | null;
}): boolean {
  return notification.type === 'MESSAGE' && notification.actor !== null;
}

/** 받은 쪽지 신고 대상. targetId 는 쪽지가 담긴 알림의 notificationId 다. */
export function messageNotificationTarget(notificationId: number): ContentReportTarget {
  return { targetType: 'MESSAGE', targetId: notificationId, targetPart: null };
}

/** 스터디원 익명 평가 신고 대상. 작성자 정보 없이 reviewId 만 보낸다(BE-036). */
export function memberReviewTarget(reviewId: number): ContentReportTarget {
  return { targetType: 'MEMBER_REVIEW', targetId: reviewId, targetPart: null };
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
