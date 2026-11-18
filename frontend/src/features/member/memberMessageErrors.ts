/**
 * 쪽지 전송 실패 처리(FE 쪽지, BE-034 S15P31F104-147 차단 재확인 반영).
 * RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

export const MEMBER_MESSAGE_MAX_LENGTH = 500;

/** 차단 관계로 막혔을 때 문구. 누가 차단했는지는 드러내지 않는다. */
export const MEMBER_MESSAGE_BLOCKED_MESSAGE = '이 회원에게는 쪽지를 보낼 수 없어요.';

/** 같은 clientMessageId를 다른 회원에게 이미 쓴 경우. 새 id로 다시 보내면 된다. */
export const MEMBER_MESSAGE_RETRY_MESSAGE = '쪽지를 보내지 못했어요. 다시 보내 주세요.';

export interface MemberMessageErrorData {
  field?: string;
  reason?: string;
  maxLength?: number;
}

function isErrorData(data: unknown): data is MemberMessageErrorData {
  return typeof data === 'object' && data !== null;
}

/** 서버 400 data.field 가 clientMessageId 인지(다른 수신자에게 이미 쓴 멱등 키). */
export function isClientMessageIdConflict(code: string, field: string | undefined): boolean {
  return code === 'COMMON_INVALID_REQUEST' && field === 'clientMessageId';
}

/** 서버 오류 코드를 앱 문구로 바꾼다. 입력 오류의 data.reason 은 그대로 보여 준다. */
export function memberMessageErrorMessage(
  code: string,
  serverMessage: string | undefined,
  data: unknown,
): string {
  const field = isErrorData(data) && typeof data.field === 'string' ? data.field : undefined;
  if (isClientMessageIdConflict(code, field)) {
    return MEMBER_MESSAGE_RETRY_MESSAGE;
  }
  if (code === 'MEMBER_BLOCKED_RELATION') {
    return MEMBER_MESSAGE_BLOCKED_MESSAGE;
  }
  if (isErrorData(data) && typeof data.reason === 'string' && data.reason.trim()) {
    return data.reason;
  }

  switch (code) {
    case 'MEMBER_MESSAGE_SELF_NOT_ALLOWED':
      return '내게는 쪽지를 보낼 수 없어요.';
    case 'MEMBER_MESSAGE_CONTENT_REQUIRED':
      return '보낼 내용을 입력해 주세요.';
    case 'MEMBER_MESSAGE_CONTENT_TOO_LONG':
      return `쪽지는 ${MEMBER_MESSAGE_MAX_LENGTH}자까지 입력할 수 있어요.`;
    case 'MEMBER_MESSAGE_FOLLOW_REQUIRED':
      return '현재 팔로잉 중인 사용자에게만 쪽지를 보낼 수 있어요.';
    case 'MEMBER_NOT_FOUND':
      return '쪽지를 받을 사용자를 찾을 수 없어요.';
    default:
      return serverMessage?.trim() || '쪽지를 보내지 못했어요. 잠시 후 다시 시도해 주세요.';
  }
}

/**
 * 실패 뒤 화면이 할 일.
 * - UNAVAILABLE: 더는 보낼 수 없다(입력·전송 버튼을 잠그고 회원 정보를 다시 받는다).
 * - NEW_CLIENT_MESSAGE_ID: 다음 전송은 새 clientMessageId 로 보낸다.
 * - RETRY: 같은 clientMessageId 로 다시 보낼 수 있다(중복 탭·네트워크 재시도는 서버가 멱등 처리).
 */
export type MemberMessageFailureAction = 'UNAVAILABLE' | 'NEW_CLIENT_MESSAGE_ID' | 'RETRY';

export function memberMessageFailureAction(
  code: string,
  field: string | undefined,
): MemberMessageFailureAction {
  if (
    code === 'MEMBER_MESSAGE_FOLLOW_REQUIRED' ||
    code === 'MEMBER_BLOCKED_RELATION' ||
    code === 'MEMBER_MESSAGE_SELF_NOT_ALLOWED' ||
    code === 'MEMBER_NOT_FOUND'
  ) {
    return 'UNAVAILABLE';
  }
  if (isClientMessageIdConflict(code, field)) {
    return 'NEW_CLIENT_MESSAGE_ID';
  }
  return 'RETRY';
}
