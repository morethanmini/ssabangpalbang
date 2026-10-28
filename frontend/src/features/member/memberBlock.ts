/**
 * 회원 차단(FE-010). 서버 차단 API(BE-023)와 차단 반영(BE-024, 스터디 채팅 BE-035).
 *
 * 차단 API가 운영 서버에 배포돼(2026-10-27 확인) MEMBER_BLOCK_ENABLED 를 켰다.
 * 서버에서 문제가 생기면 이 값만 false 로 돌리면 차단 메뉴·목록이 다시 숨는다.
 * RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

/** true 면 프로필 차단 메뉴·차단 목록이 보인다. false 로 돌리면 전부 숨는다. */
export const MEMBER_BLOCK_ENABLED = true;

/** 내 차단 목록 쿼리 키. 차단·해제 후 이 키로 무효화한다. */
export const MY_BLOCKS_QUERY_KEY = ['member', 'me', 'blocks'] as const;

export type MemberBlockAction = 'block' | 'unblock';

/** 서버 오류 코드를 앱 문구로 바꾼다. 서버 문구는 그대로 보여 주지 않는다. */
export function memberBlockErrorMessage(
  action: MemberBlockAction,
  code: string | undefined,
): string {
  switch (code) {
    case 'MEMBER_SELF_BLOCK_NOT_ALLOWED':
      return '나 자신은 차단할 수 없어요.';
    case 'MEMBER_NOT_FOUND':
      return '탈퇴했거나 찾을 수 없는 회원이에요.';
    default:
      return action === 'block'
        ? '차단하지 못했어요. 잠시 후 다시 시도해 주세요.'
        : '차단을 해제하지 못했어요. 잠시 후 다시 시도해 주세요.';
  }
}

/**
 * 실시간으로 들어온 채팅 메시지 중 내가 차단한 회원이 보낸 것을 뺀다.
 * 지난 이력은 서버가 이미 빼서 주지만, 실시간 메시지는 방 전체에 한 번에 전달되므로 앱이 거른다.
 * 시스템 메시지(sender 없음)는 그대로 둔다.
 */
export function hideBlockedSenders<T extends { sender: { memberId: number } | null }>(
  messages: T[],
  blockedMemberIds: ReadonlySet<number>,
): T[] {
  if (blockedMemberIds.size === 0) return messages;
  return messages.filter(
    (message) => message.sender === null || !blockedMemberIds.has(message.sender.memberId),
  );
}

/** 이 채팅방 멤버 중 내가 차단한 사람 수. 0보다 크면 "차단한 회원의 메시지는 보이지 않아요"를 띄운다. */
export function countBlockedMembers(
  memberIds: readonly number[],
  blockedMemberIds: ReadonlySet<number>,
): number {
  return memberIds.filter((memberId) => blockedMemberIds.has(memberId)).length;
}
