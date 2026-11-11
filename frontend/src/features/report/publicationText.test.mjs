import assert from 'node:assert/strict';
import { test } from 'node:test';

import { readFileSync } from 'node:fs';

import {
  hiddenTextFieldKeysOf,
  PUBLICATION_AI_CAPTION,
  PUBLICATION_CATEGORY_EMPTY_MESSAGE,
  PUBLICATION_FALLBACK_SUMMARY,
  publicationSummaryCaption,
  publicationSummaryText,
  shouldShowTextRiskCard,
  visiblePublicationCategories,
  textFieldLabel,
  textOverrideErrorMessage,
  textOverrideFailureCode,
  textOverrideRequest,
  textRiskCardCopy,
  textRiskReasonLine,
  textRisksOf,
} from './publicationText.ts';
import { publicationFlowErrorMessage } from './publicationFlow.ts';

test('가리기는 HIDE 본문의 PUT, 되돌리기는 필드 키를 인코딩한 DELETE 쿼리다', () => {
  const hide = textOverrideRequest(12, 'hide', 'categories.0.participantOpinions.1.summary');
  assert.equal(hide.path, '/api/v1/reports/12/publication/text-overrides');
  assert.equal(hide.init.method, 'PUT');
  assert.deepEqual(JSON.parse(hide.init.body), {
    fieldKey: 'categories.0.participantOpinions.1.summary',
    action: 'HIDE',
  });

  const unhide = textOverrideRequest(12, 'unhide', 'summary&x=1 #');
  assert.equal(unhide.init.method, 'DELETE');
  assert.equal(unhide.init.body, undefined);
  assert.equal(
    unhide.path,
    '/api/v1/reports/12/publication/text-overrides?fieldKey=summary%26x%3D1%20%23',
  );
});

test('응답 해석: 성공이면 null, 실패면 서버 코드, 본문이 없거나 깨졌으면 UNKNOWN', () => {
  assert.equal(textOverrideFailureCode(true, { success: true, code: 'X_SUCCESS' }), null);
  assert.equal(
    textOverrideFailureCode(false, {
      success: false,
      code: 'REPORT_PUBLICATION_TEXT_OVERRIDE_NOT_ALLOWED',
    }),
    'REPORT_PUBLICATION_TEXT_OVERRIDE_NOT_ALLOWED',
  );
  assert.equal(textOverrideFailureCode(true, { success: false, code: 'FAIL' }), 'FAIL');
  assert.equal(textOverrideFailureCode(false, null), 'UNKNOWN');
  assert.equal(textOverrideFailureCode(false, { success: false }), 'UNKNOWN');
  assert.equal(textOverrideFailureCode(true, 'not json'), 'UNKNOWN');
});

test('잘못된 필드 키 오류는 사진용 공통 문구가 아니라 문장용 새로 고침 안내다', () => {
  const message = textOverrideErrorMessage('COMMON_INVALID_REQUEST');
  assert.match(message, /새로 고친/);
  assert.notEqual(message, publicationFlowErrorMessage('COMMON_INVALID_REQUEST'));
  assert.equal(textOverrideErrorMessage('INVALID_INPUT_VALUE'), message);
});

test('가릴 문장이 남았을 때와 가린 문장만 남았을 때 카드 문구가 다르다', () => {
  const blocking = textRiskCardCopy(2);
  assert.equal(blocking.title, '개인정보 확인이 필요한 문장');
  assert.match(blocking.description, /공개할 수 없어요/);
  const resolved = textRiskCardCopy(0);
  assert.equal(resolved.title, '공개본에서 가린 문장');
  assert.doesNotMatch(resolved.description, /공개할 수 없어요/);
  assert.match(resolved.description, /비공개 처리됨/);
});

test('서버 필드 키를 1부터 세는 위치 문구로 바꾼다', () => {
  assert.equal(textFieldLabel('title'), '제목');
  assert.equal(textFieldLabel('summary'), '전체 요약');
  assert.equal(textFieldLabel('topPositiveFeatures.0.label'), '좋은 점 1 제목');
  assert.equal(textFieldLabel('topCautionFeatures.2.summary'), '주의할 점 3 설명');
  assert.equal(textFieldLabel('commonOpinions.1.label'), '공통 의견 2 제목');
  assert.equal(textFieldLabel('conflictingOpinions.0.summary'), '엇갈린 의견 1 설명');
  assert.equal(textFieldLabel('categories.0.summary'), '카테고리 1 요약');
  assert.equal(
    textFieldLabel('categories.3.participantOpinions.1.summary'),
    '카테고리 4 참여자 의견 2',
  );
});

test('모르는 키 형식은 키를 그대로 보여 주지 않고 기타 문장으로 둔다', () => {
  for (const key of [
    '',
    'categories',
    'categories.x.summary',
    'categories.0.label',
    'topPositiveFeatures.0.other',
    'unknownGroup.0.summary',
    'categories.0.participantOpinions.0.label',
    'categories.-1.summary',
    'categories.1234.summary',
    'constructor.0.label',
    'toString.0.summary',
    'topPositiveFeatures.0.constructor',
  ]) {
    assert.equal(textFieldLabel(key), '기타 문장', key);
  }
});

test('사유 코드는 문구로 바꾸고 중복·모르는 값을 정리한다', () => {
  assert.equal(textRiskReasonLine(['PHONE', 'UNIT_NUMBER']), '전화번호, 동·호수');
  assert.equal(textRiskReasonLine(['HELD']), '개인정보 확인이 필요해 보류된 문장');
  assert.equal(textRiskReasonLine(['HARMFUL']), '공개하기 어려운 홍보·링크 표현');
  assert.equal(textRiskReasonLine(['NEW_CODE', 'OTHER']), '확인 필요');
  assert.equal(textRiskReasonLine(['toString', 'constructor']), '확인 필요');
  assert.equal(textRiskReasonLine([]), '확인 필요');
});

test('구버전 서버나 잘못된 값이면 빈 목록으로 본다', () => {
  assert.deepEqual(textRisksOf({}), []);
  assert.deepEqual(textRisksOf({ textRisks: null }), []);
  assert.deepEqual(
    textRisksOf({
      textRisks: [{ fieldKey: 'summary', reasons: ['PHONE'] }, { fieldKey: 1 }, null, 'x'],
    }),
    [{ fieldKey: 'summary', reasons: ['PHONE'] }],
  );
  assert.deepEqual(hiddenTextFieldKeysOf({}), []);
  assert.deepEqual(hiddenTextFieldKeysOf({ hiddenTextFieldKeys: ['title', 3, null] }), ['title']);
});

test('가리기 카드는 스터디장에게, 가릴 문장이나 되돌릴 가림이 있을 때만 보인다', () => {
  const risk = [{ fieldKey: 'summary', reasons: ['PHONE'] }];
  assert.equal(shouldShowTextRiskCard(true, risk, []), true);
  assert.equal(shouldShowTextRiskCard(true, [], ['title']), true);
  assert.equal(shouldShowTextRiskCard(true, [], []), false);
  assert.equal(shouldShowTextRiskCard(false, risk, ['title']), false);
});

test('가리기 전용 오류만 문구를 정하고 나머지는 공통 문구에 맡긴다', () => {
  assert.match(
    textOverrideErrorMessage('REPORT_PUBLICATION_TEXT_OVERRIDE_NOT_ALLOWED'),
    /새로 고쳐/,
  );
  assert.match(textOverrideErrorMessage('COMMUNICATION_RESTRICTED'), /소통 제한/);
  assert.match(textOverrideErrorMessage('UGC_RULES_AGREEMENT_REQUIRED'), /이용 규칙/);
  assert.equal(textOverrideErrorMessage('REPORT_PUBLICATION_FORBIDDEN'), null);
  assert.equal(textOverrideErrorMessage(undefined), null);
});

/** AI 서버의 고정 요약 원문(두 줄 문자열 이어 붙이기)을 읽는다. 상수가 바뀌면 이 테스트가 알린다. */
function staticReportSummaryFromAiService() {
  const source = readFileSync(
    new URL('../../../../ai/app/services/report_generation.py', import.meta.url),
    'utf8',
  );
  const block = source.match(/INSUFFICIENT_REPORT_SUMMARY = \(([\s\S]*?)\n\)/);
  assert.ok(block, 'INSUFFICIENT_REPORT_SUMMARY 를 찾지 못함');
  return [...block[1].matchAll(/"([^"]*)"/g)].map((part) => part[1]).join('');
}

test('공개 리포트 요약 아래에는 리포트 상세와 같은 AI 요약 안내가 한 번 붙는다', () => {
  assert.equal(PUBLICATION_AI_CAPTION, '스터디원의 임장 기록을 AI가 요약했어요.');
  assert.equal(
    publicationSummaryCaption('주차가 편하고 소음은 적다는 의견이 많았어요.'),
    PUBLICATION_AI_CAPTION,
  );
});

test('요약이 없거나 가려졌으면 안내를 붙이지 않는다', () => {
  for (const summary of [null, undefined, '', '   ', '[비공개 처리됨]', ' [비공개 처리됨] ']) {
    assert.equal(publicationSummaryCaption(summary), null);
  }
});

/** 서버가 가린 문장을 바꾸는 고정 문구(HIDDEN_TEXT)를 읽는다. 상수가 바뀌면 이 테스트가 알린다. */
function hiddenTextFromBackend() {
  const source = readFileSync(
    new URL(
      '../../../../backend/src/main/java/com/ssafy/ssabangpalbang/report/domain/ReportPublicationTextFields.java',
      import.meta.url,
    ),
    'utf8',
  );
  const match = source.match(/HIDDEN_TEXT = "([^"]*)"/);
  assert.ok(match, 'HIDDEN_TEXT 를 찾지 못함');
  return match[1];
}

test('서버가 가린 요약 고정 문구 아래에는 AI 요약 안내를 붙이지 않는다', () => {
  assert.equal(publicationSummaryCaption(hiddenTextFromBackend()), null);
});

test('AI 없이 만든 고정 요약 리포트에는 AI가 요약했다고 쓰지 않는다', () => {
  const staticSummary = staticReportSummaryFromAiService();
  assert.ok(staticSummary.length > 20);
  assert.equal(publicationSummaryCaption(staticSummary), null);
  assert.equal(publicationSummaryCaption(`  ${staticSummary}  `), null);
});

test('공개 리포트 요약: AI 없이 만든 고정 요약은 짧은 문구로 바꾸고 AI 안내는 붙이지 않는다', () => {
  const staticSummary = staticReportSummaryFromAiService();
  assert.equal(PUBLICATION_FALLBACK_SUMMARY, '아직 의견이 충분하지 않아 요약은 제공하지 않았어요.');
  assert.equal(publicationSummaryText(staticSummary), PUBLICATION_FALLBACK_SUMMARY);
  assert.equal(publicationSummaryText(`  ${staticSummary}  `), PUBLICATION_FALLBACK_SUMMARY);
  assert.equal(publicationSummaryCaption(staticSummary), null);
  for (const word of ['TEXT', 'STT', '분석 가능한', '체크리스트 통계']) {
    assert.ok(!PUBLICATION_FALLBACK_SUMMARY.includes(word), word);
  }
});

test('공개 리포트 요약: 일반 요약과 가린 요약은 그대로 두고, 요약이 없으면 보이지 않는다', () => {
  const summary = '주차가 편하고 소음은 적다는 의견이 많았어요.';
  assert.equal(publicationSummaryText(summary), summary);
  assert.equal(publicationSummaryText('[비공개 처리됨]'), '[비공개 처리됨]');
  for (const empty of [null, undefined, '', '   ']) {
    assert.equal(publicationSummaryText(empty), null);
  }
});

test('공개 리포트 분야별 카드: 참여자 의견이 없는 분야만 숨기고 순서는 그대로 둔다', () => {
  const categories = [
    { category: '주차', dataSufficient: false, participantOpinions: [] },
    { category: '생활', dataSufficient: true, participantOpinions: [{ summary: '편리' }] },
    { category: '소음', dataSufficient: false, participantOpinions: [{ summary: '조용' }] },
  ];
  assert.deepEqual(
    visiblePublicationCategories(categories).map((category) => category.category),
    ['생활', '소음'],
  );
  assert.equal(
    PUBLICATION_CATEGORY_EMPTY_MESSAGE,
    '아직 의견이 충분하지 않아 카테고리별 요약은 준비되지 않았어요.',
  );
});
