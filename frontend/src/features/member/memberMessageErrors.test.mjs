import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  MEMBER_MESSAGE_BLOCKED_MESSAGE,
  MEMBER_MESSAGE_RETRY_MESSAGE,
  memberMessageErrorMessage,
  memberMessageFailureAction,
} from './memberMessageErrors.ts';

test('차단 관계로 막히면 누가 차단했는지 드러내지 않는 문구를 쓰고 전송을 잠근다', () => {
  assert.equal(MEMBER_MESSAGE_BLOCKED_MESSAGE, '이 회원에게는 쪽지를 보낼 수 없어요.');
  assert.equal(
    memberMessageErrorMessage(
      'MEMBER_BLOCKED_RELATION',
      '이 회원과는 팔로우하거나 쪽지를 주고받을 수 없습니다.',
      null,
    ),
    MEMBER_MESSAGE_BLOCKED_MESSAGE,
  );
  assert.equal(memberMessageFailureAction('MEMBER_BLOCKED_RELATION', undefined), 'UNAVAILABLE');
});

test('팔로우가 없거나 본인·없는 회원이면 전송을 잠근다', () => {
  for (const code of [
    'MEMBER_MESSAGE_FOLLOW_REQUIRED',
    'MEMBER_MESSAGE_SELF_NOT_ALLOWED',
    'MEMBER_NOT_FOUND',
  ]) {
    assert.equal(memberMessageFailureAction(code, undefined), 'UNAVAILABLE');
  }
  assert.equal(
    memberMessageErrorMessage('MEMBER_MESSAGE_FOLLOW_REQUIRED', undefined, null),
    '현재 팔로잉 중인 사용자에게만 쪽지를 보낼 수 있어요.',
  );
});

test('다른 회원에게 이미 쓴 clientMessageId 면 서버 사유 대신 앱 문구를 쓰고 새 id 로 다시 보낸다', () => {
  const data = {
    field: 'clientMessageId',
    reason: '다른 회원에게 이미 사용한 clientMessageId입니다.',
  };
  assert.equal(
    memberMessageErrorMessage('COMMON_INVALID_REQUEST', '입력값을 확인해 주세요.', data),
    MEMBER_MESSAGE_RETRY_MESSAGE,
  );
  assert.equal(
    memberMessageFailureAction('COMMON_INVALID_REQUEST', 'clientMessageId'),
    'NEW_CLIENT_MESSAGE_ID',
  );
});

test('그 밖의 입력 오류는 서버 사유를 보여 주고 같은 id 로 다시 보낼 수 있다', () => {
  assert.equal(
    memberMessageErrorMessage('COMMON_INVALID_REQUEST', '입력값을 확인해 주세요.', {
      field: 'content',
      reason: '내용을 입력해 주세요.',
    }),
    '내용을 입력해 주세요.',
  );
  assert.equal(memberMessageFailureAction('COMMON_INVALID_REQUEST', 'content'), 'RETRY');
  assert.equal(memberMessageFailureAction('NETWORK_ERROR', undefined), 'RETRY');
  assert.equal(
    memberMessageErrorMessage('UNKNOWN', undefined, null),
    '쪽지를 보내지 못했어요. 잠시 후 다시 시도해 주세요.',
  );
});
