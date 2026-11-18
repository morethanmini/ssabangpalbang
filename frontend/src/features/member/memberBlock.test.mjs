import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  MEMBER_BLOCK_ENABLED,
  MEMBER_BLOCK_INVALIDATE_KEYS,
  MY_BLOCKS_QUERY_KEY,
  countBlockedMembers,
  hideBlockedSenders,
  memberBlockErrorMessage,
} from './memberBlock.ts';

test('차단 API가 운영에 배포돼 차단 메뉴가 켜져 있다', () => {
  assert.equal(MEMBER_BLOCK_ENABLED, true);
});

test('서버 오류는 앱 문구로 바꾸고, 모르는 오류는 동작별 실패 문구다', () => {
  assert.equal(
    memberBlockErrorMessage('block', 'MEMBER_SELF_BLOCK_NOT_ALLOWED'),
    '나 자신은 차단할 수 없어요.',
  );
  assert.equal(
    memberBlockErrorMessage('block', 'MEMBER_NOT_FOUND'),
    '탈퇴했거나 찾을 수 없는 회원이에요.',
  );
  assert.equal(
    memberBlockErrorMessage('block', undefined),
    '차단하지 못했어요. 잠시 후 다시 시도해 주세요.',
  );
  assert.equal(
    memberBlockErrorMessage('unblock', 'NETWORK_ERROR'),
    '차단을 해제하지 못했어요. 잠시 후 다시 시도해 주세요.',
  );
});

test('실시간 채팅에서 차단한 회원 메시지만 빼고 시스템 메시지는 남긴다', () => {
  const messages = [
    { messageId: 1, sender: { memberId: 10 } },
    { messageId: 2, sender: { memberId: 20 } },
    { messageId: 3, sender: null },
  ];
  assert.deepEqual(
    hideBlockedSenders(messages, new Set([20])).map((message) => message.messageId),
    [1, 3],
  );
  assert.equal(hideBlockedSenders(messages, new Set()), messages);
});

test('채팅방 멤버 중 차단한 사람 수를 센다', () => {
  assert.equal(countBlockedMembers([10, 20, 30], new Set([20, 99])), 1);
  assert.equal(countBlockedMembers([10], new Set()), 0);
});

const startsWith = (queryKey, prefix) => prefix.every((part, index) => queryKey[index] === part);

test('차단_변경_뒤_알림과_홈_요약도_다시_받는다', () => {
  assert.deepEqual(MEMBER_BLOCK_INVALIDATE_KEYS, [
    ['member', 'me'],
    ['member', 'public-profile'],
    ['notifications'],
    ['home', 'summary'],
  ]);
  // 실제 쿼리 키(세션 버전·위치가 뒤에 붙는다)가 앞부분 일치로 무효화되는지 본다.
  const actualKeys = [
    ['notifications', 3],
    ['home', 'summary', 3, 'no-location'],
    [...MY_BLOCKS_QUERY_KEY, 3, { size: 20 }],
    ['member', 'public-profile', 7, 'FOLLOWINGS'],
  ];
  for (const queryKey of actualKeys) {
    assert.ok(
      MEMBER_BLOCK_INVALIDATE_KEYS.some((prefix) => startsWith(queryKey, prefix)),
      JSON.stringify(queryKey),
    );
  }
});
