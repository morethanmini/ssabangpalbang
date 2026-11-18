import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  CONTENT_REPORT_DETAIL_MAX_LENGTH,
  CONTENT_REPORT_ENABLED,
  aiReportContentTarget,
  buildContentReportRequest,
  contentReportErrorMessage,
  contentReportReasons,
  contentReportReceivedAlert,
  contentReportTitle,
  isReportableChatbotAnswer,
  isReportableMessageNotification,
  memberReviewTarget,
  messageNotificationTarget,
  sponsoredContentReportRequest,
} from './contentReport.ts';

const chatbotTarget = { targetType: 'CHATBOT_ANSWER', targetId: 42, targetPart: null };

test('신고 API가 운영에 배포돼 신고 버튼이 켜져 있다', () => {
  assert.equal(CONTENT_REPORT_ENABLED, true);
});

test('AI 내용은 서버 사유 중 5개, 사람이 쓴 내용은 7개 전부를 쓴다', () => {
  for (const targetType of ['AI_REPORT', 'CHATBOT_ANSWER']) {
    assert.deepEqual(
      contentReportReasons(targetType).map((reason) => reason.value),
      ['MISINFORMATION', 'SEXUAL_ILLEGAL', 'ABUSE', 'PRIVACY', 'OTHER'],
    );
    assert.equal(contentReportTitle(targetType), 'AI 내용 신고');
  }
  for (const targetType of [
    'POST',
    'COMMENT',
    'CHAT_MESSAGE',
    'APARTMENT_REVIEW',
    'MESSAGE',
    'MEMBER_REVIEW',
  ]) {
    const values = contentReportReasons(targetType).map((reason) => reason.value);
    assert.deepEqual(values, [
      'ABUSE',
      'SPAM',
      'SEXUAL_ILLEGAL',
      'IMPERSONATION',
      'PRIVACY',
      'MISINFORMATION',
      'OTHER',
    ]);
    assert.equal(new Set(values).size, values.length);
    assert.equal(contentReportTitle(targetType), '신고하기');
  }
});

test('챗봇 답변 신고는 문구 위치 없이 숫자 id 와 description 으로 보낸다', () => {
  assert.deepEqual(buildContentReportRequest(chatbotTarget, 'MISINFORMATION', '  출처가 달라요 '), {
    targetType: 'CHATBOT_ANSWER',
    targetId: 42,
    reason: 'MISINFORMATION',
    description: '출처가 달라요',
  });
  assert.equal(buildContentReportRequest(chatbotTarget, 'OTHER', '   ').description, null);
});

test('게시글·댓글·채팅 신고도 문구 위치 없이 보낸다', () => {
  for (const targetType of ['POST', 'COMMENT', 'CHAT_MESSAGE', 'APARTMENT_REVIEW']) {
    const request = buildContentReportRequest(
      { targetType, targetId: 5, targetPart: null },
      'SPAM',
      '',
    );
    assert.deepEqual(request, { targetType, targetId: 5, reason: 'SPAM', description: null });
  }
});

test('설명은 최대 길이를 넘으면 자른다', () => {
  const long = '가'.repeat(CONTENT_REPORT_DETAIL_MAX_LENGTH + 20);
  const request = buildContentReportRequest(chatbotTarget, 'OTHER', long);
  assert.equal(request.description.length, CONTENT_REPORT_DETAIL_MAX_LENGTH);
});

test('리포트 신고는 전체면 문구 위치 없이, 요약·카테고리면 위치를 담는다', () => {
  assert.deepEqual(aiReportContentTarget(7, { kind: 'REPORT' }), {
    targetType: 'AI_REPORT',
    targetId: 7,
    targetPart: null,
  });
  assert.equal(
    'targetPart' in
      buildContentReportRequest(aiReportContentTarget(7, { kind: 'REPORT' }), 'OTHER', ''),
    false,
  );
  assert.deepEqual(aiReportContentTarget(7, { kind: 'SUMMARY' }), {
    targetType: 'AI_REPORT',
    targetId: 7,
    targetPart: 'SUMMARY',
  });
  assert.deepEqual(aiReportContentTarget(7, { kind: 'CATEGORY', category: '교통' }), {
    targetType: 'AI_REPORT',
    targetId: 7,
    targetPart: 'CATEGORY:교통',
  });
});

test('서버 오류는 앱 문구로 바꾸고, 모르는 오류는 접수됐다고 하지 않는다', () => {
  assert.equal(
    contentReportErrorMessage('CONTENT_REPORT_TARGET_NOT_FOUND'),
    '이미 삭제됐거나 볼 수 없는 내용이에요.',
  );
  assert.equal(
    contentReportErrorMessage('CONTENT_REPORT_SELF_TARGET'),
    '내가 쓴 내용은 신고할 수 없어요.',
  );
  assert.equal(
    contentReportErrorMessage('COMMON_TOO_MANY_REQUESTS'),
    '신고를 너무 많이 보냈어요. 잠시 후 다시 시도해 주세요.',
  );
  for (const code of [undefined, 'NETWORK_ERROR', 'COMMON_INVALID_REQUEST']) {
    assert.equal(contentReportErrorMessage(code), '신고를 보내지 못했어요. 다시 시도해 주세요.');
  }
});

test('같은 대상 재신고(duplicate)면 이미 신고했다고 안내한다', () => {
  assert.equal(contentReportReceivedAlert(false).title, '신고를 보냈어요');
  assert.equal(contentReportReceivedAlert(true).title, '이미 신고한 내용이에요');
});

test('신고 버튼은 내용이 있는 완료된 AI 답변에만 붙는다', () => {
  const answer = {
    role: 'ASSISTANT',
    status: 'COMPLETED',
    content: '편의점은 300m 거리에 있어요.',
  };
  assert.equal(isReportableChatbotAnswer(answer), true);
  assert.equal(isReportableChatbotAnswer({ ...answer, role: 'USER' }), false);
  for (const status of ['PENDING', 'PROCESSING', 'FAILED']) {
    assert.equal(isReportableChatbotAnswer({ ...answer, status }), false);
  }
  for (const content of [null, '', '   ']) {
    assert.equal(isReportableChatbotAnswer({ ...answer, content }), false);
  }
});

test('쪽지는_사람이_쓴_글_사유_7종을_쓴다', () => {
  assert.equal(contentReportReasons('MESSAGE').length, 7);
  assert.equal(contentReportTitle('MESSAGE'), '신고하기');
});

test('받은 쪽지 신고는 notificationId 를 대상 id 로, 문구 위치 없이 보낸다', () => {
  assert.deepEqual(
    buildContentReportRequest(
      { targetType: 'MESSAGE', targetId: 81, targetPart: null },
      'ABUSE',
      '',
    ),
    { targetType: 'MESSAGE', targetId: 81, reason: 'ABUSE', description: null },
  );
});

test('알림함에서는 다른 회원이 보낸 쪽지만 신고할 수 있다', () => {
  const actor = { memberId: 7 };
  assert.equal(isReportableMessageNotification({ type: 'MESSAGE', actor }), true);
  assert.equal(isReportableMessageNotification({ type: 'MESSAGE', actor: null }), false);
  assert.equal(isReportableMessageNotification({ type: 'FOLLOW', actor }), false);
  assert.equal(isReportableMessageNotification({ type: 'STUDY_JOINED', actor }), false);
});

test('받은 쪽지 신고 대상은 알림 id 를 문구 위치 없이 쓴다', () => {
  assert.deepEqual(messageNotificationTarget(81), {
    targetType: 'MESSAGE',
    targetId: 81,
    targetPart: null,
  });
});

test('스터디원 평가 신고 대상은 reviewId 만 쓴다', () => {
  assert.deepEqual(memberReviewTarget(120), {
    targetType: 'MEMBER_REVIEW',
    targetId: 120,
    targetPart: null,
  });
});

test('스터디원 평가는 사람이 쓴 글 사유 7종을 쓴다', () => {
  assert.equal(contentReportReasons('MEMBER_REVIEW').length, 7);
  assert.equal(contentReportTitle('MEMBER_REVIEW'), '신고하기');
});

test('스터디원 평가 신고는 reviewId 만 대상 id 로, 문구 위치·작성자 정보 없이 보낸다', () => {
  const request = buildContentReportRequest(
    { targetType: 'MEMBER_REVIEW', targetId: 120, targetPart: null },
    'ABUSE',
    '',
  );
  assert.deepEqual(request, {
    targetType: 'MEMBER_REVIEW',
    targetId: 120,
    reason: 'ABUSE',
    description: null,
  });
});

test('광고 카드 신고는 id 접두사로 BM 신고 대상을 고르고 앱 사유를 서버 사유로 바꾼다', () => {
  assert.deepEqual(sponsoredContentReportRequest('presale-12', 'MISLEADING'), {
    targetType: 'PRESALE_CAMPAIGN', targetId: 12, reason: 'MISINFORMATION', description: null,
  });
  assert.deepEqual(sponsoredContentReportRequest('listing-7', 'WRONG_REGION'), {
    targetType: 'PROPERTY_LISTING', targetId: 7, reason: 'MISINFORMATION', description: '지역이나 단지 정보가 달라요',
  });
  assert.deepEqual(sponsoredContentReportRequest('partner-3', 'INAPPROPRIATE'), {
    targetType: 'PARTNER_PROFILE', targetId: 3, reason: 'ABUSE', description: null,
  });
  for (const id of ['campaign-1', 'listing-0', 'listing-1a', 'presale-']) {
    assert.equal(sponsoredContentReportRequest(id, 'OTHER'), null);
  }
});

