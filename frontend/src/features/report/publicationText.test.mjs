import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  hiddenTextFieldKeysOf,
  shouldShowTextRiskCard,
  textFieldLabel,
  textOverrideErrorMessage,
  textRiskReasonLine,
  textRisksOf,
} from './publicationText.ts';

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
