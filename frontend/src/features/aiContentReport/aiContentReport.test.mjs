import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  AI_CONTENT_REPORT_DETAIL_MAX_LENGTH,
  AI_CONTENT_REPORT_ENABLED,
  AI_CONTENT_REPORT_REASONS,
  aiReportContentTarget,
  buildAiContentReportRequest,
  isReportableChatbotAnswer,
} from './aiContentReport.ts';

const chatbotTarget = { targetType: 'CHATBOT_ANSWER', targetId: 42, targetPart: null };

test('신고 API가 운영에 배포되기 전에는 신고 버튼이 꺼져 있다', () => {
  assert.equal(AI_CONTENT_REPORT_ENABLED, false);
});

test('사유는 서버 신고 사유 중 AI 내용용 5개이고 값이 겹치지 않는다', () => {
  const values = AI_CONTENT_REPORT_REASONS.map((reason) => reason.value);
  assert.deepEqual(values, ['MISINFORMATION', 'SEXUAL_ILLEGAL', 'ABUSE', 'PRIVACY', 'OTHER']);
  assert.equal(new Set(values).size, values.length);
});

test('챗봇 답변 신고는 문구 위치 없이 숫자 id 와 description 으로 보낸다', () => {
  assert.deepEqual(
    buildAiContentReportRequest(chatbotTarget, 'MISINFORMATION', '  출처가 달라요 '),
    {
      targetType: 'CHATBOT_ANSWER',
      targetId: 42,
      reason: 'MISINFORMATION',
      description: '출처가 달라요',
    },
  );
  assert.equal(buildAiContentReportRequest(chatbotTarget, 'OTHER', '   ').description, null);
});

test('설명은 최대 길이를 넘으면 자른다', () => {
  const long = '가'.repeat(AI_CONTENT_REPORT_DETAIL_MAX_LENGTH + 20);
  const request = buildAiContentReportRequest(chatbotTarget, 'OTHER', long);
  assert.equal(request.description.length, AI_CONTENT_REPORT_DETAIL_MAX_LENGTH);
});

test('리포트 문구 신고는 문구 위치를 그대로 보낸다', () => {
  const target = { targetType: 'AI_REPORT', targetId: 7, targetPart: 'SUMMARY' };
  assert.equal(buildAiContentReportRequest(target, 'PRIVACY', '').targetPart, 'SUMMARY');
});

test('리포트 요약·카테고리 신고는 리포트 id 와 문구 위치를 담는다', () => {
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
