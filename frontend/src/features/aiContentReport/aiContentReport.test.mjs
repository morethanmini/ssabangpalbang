import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  AI_CONTENT_REPORT_DETAIL_MAX_LENGTH,
  AI_CONTENT_REPORT_ENABLED,
  AI_CONTENT_REPORT_REASONS,
  buildAiContentReportRequest,
  isReportableChatbotAnswer,
} from './aiContentReport.ts';

const chatbotTarget = { targetType: 'CHATBOT_MESSAGE', targetId: '42', targetPart: null };

test('서버(BE-019)가 붙기 전에는 신고 버튼이 꺼져 있다', () => {
  assert.equal(AI_CONTENT_REPORT_ENABLED, false);
});

test('사유는 BE-019 사유 중 AI 내용용 5개이고 값이 겹치지 않는다', () => {
  const values = AI_CONTENT_REPORT_REASONS.map((reason) => reason.value);
  assert.deepEqual(values, ['FALSE_INFO', 'ILLEGAL_OR_HARMFUL', 'HARASSMENT', 'PRIVACY', 'OTHER']);
  assert.equal(new Set(values).size, values.length);
});

test('설명은 앞뒤 공백을 지우고, 비면 null 이다', () => {
  assert.deepEqual(buildAiContentReportRequest(chatbotTarget, 'FALSE_INFO', '  출처가 달라요 '), {
    ...chatbotTarget,
    reason: 'FALSE_INFO',
    detail: '출처가 달라요',
  });
  assert.equal(buildAiContentReportRequest(chatbotTarget, 'OTHER', '   ').detail, null);
});

test('설명은 최대 길이를 넘으면 자른다', () => {
  const long = '가'.repeat(AI_CONTENT_REPORT_DETAIL_MAX_LENGTH + 20);
  const request = buildAiContentReportRequest(chatbotTarget, 'OTHER', long);
  assert.equal(request.detail.length, AI_CONTENT_REPORT_DETAIL_MAX_LENGTH);
});

test('리포트 문구 신고는 문구 위치를 그대로 보낸다', () => {
  const target = { targetType: 'AI_REPORT_CONTENT', targetId: '7', targetPart: 'SUMMARY' };
  assert.equal(buildAiContentReportRequest(target, 'PRIVACY', '').targetPart, 'SUMMARY');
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
