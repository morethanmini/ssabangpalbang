import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  aiGenerationCaption,
  aiGenerationDisplay,
  canShowReportRetry,
  checklistItemSourceLabel,
  reportFailureAction,
  reportRetryErrorMessage,
} from './aiGeneration.ts';

test('AI로 생성된 결과는 AI 배지를 보여 준다', () => {
  assert.deepEqual(aiGenerationDisplay({ state: 'AI_GENERATED', aiCall: 'CALLED' }), {
    label: 'AI로 생성됨',
    tone: 'ai',
    detail: null,
  });
});

test('AI를 호출했지만 결과를 쓰지 않은 기본 양식은 미호출로 보이지 않는다', () => {
  const display = aiGenerationDisplay({ state: 'DEFAULT_FORM', aiCall: 'CALLED' });
  assert.equal(display.label, '기본 양식으로 제공됨');
  assert.equal(display.detail, 'AI 결과를 쓰지 않았어요');
});

test('AI를 부르지 않은 기본 양식과 호출 여부를 모르는 기본 양식을 구분한다', () => {
  assert.equal(
    aiGenerationDisplay({ state: 'DEFAULT_FORM', aiCall: 'NOT_CALLED' }).detail,
    'AI를 쓰지 않았어요',
  );
  assert.equal(aiGenerationDisplay({ state: 'DEFAULT_FORM', aiCall: 'UNKNOWN' }).detail, null);
});

test('실패·이력 없음은 각각 표시하고 생성 중이거나 값이 없으면 배지를 그리지 않는다', () => {
  assert.equal(aiGenerationDisplay({ state: 'FAILED', aiCall: 'UNKNOWN' }).tone, 'failed');
  assert.equal(
    aiGenerationDisplay({ state: 'UNKNOWN', aiCall: 'UNKNOWN' }).label,
    '이력을 확인할 수 없어요',
  );
  assert.equal(aiGenerationDisplay({ state: 'IN_PROGRESS', aiCall: 'UNKNOWN' }), null);
  assert.equal(aiGenerationDisplay(null), null);
  assert.equal(aiGenerationDisplay(undefined), null);
});

test('모르는 상태 값은 이력 확인 불가로 둔다', () => {
  assert.equal(
    aiGenerationDisplay({ state: 'SOMETHING_NEW', aiCall: 'CALLED' }).label,
    '이력을 확인할 수 없어요',
  );
  assert.equal(
    aiGenerationDisplay({ state: 'toString', aiCall: 'CALLED' }).label,
    '이력을 확인할 수 없어요',
  );
});

test('체크리스트는 직접 추가한 항목만 출처를 따로 표시한다', () => {
  assert.equal(checklistItemSourceLabel('USER_ADDED'), '직접 추가');
  assert.equal(checklistItemSourceLabel('AI_SELECTED'), null);
  assert.equal(checklistItemSourceLabel('DEFAULT_TEMPLATE'), null);
  assert.equal(checklistItemSourceLabel(null), null);
});

test('재생성 버튼은 재시도 가능한 실패 리포트의 스터디장에게만 보인다', () => {
  assert.equal(
    canShowReportRetry({ status: 'FAILED', retryAvailable: true, canRequestRetry: true }),
    true,
  );
  assert.equal(
    canShowReportRetry({ status: 'FAILED', retryAvailable: true, canRequestRetry: false }),
    false,
  );
  assert.equal(
    canShowReportRetry({ status: 'FAILED', retryAvailable: false, canRequestRetry: true }),
    false,
  );
  assert.equal(
    canShowReportRetry({ status: 'DONE', retryAvailable: false, canRequestRetry: false }),
    false,
  );
  // 구버전 서버(canRequestRetry 없음)에는 버튼을 보이지 않는다.
  assert.equal(canShowReportRetry({ status: 'FAILED', retryAvailable: true }), false);
  assert.equal(canShowReportRetry(null), false);
});

test('재생성 오류 코드를 안내 문구로 바꾼다', () => {
  assert.equal(
    reportRetryErrorMessage('REPORT_RETRY_ACCESS_DENIED'),
    '스터디장만 리포트를 다시 만들 수 있어요.',
  );
  assert.equal(
    reportRetryErrorMessage('REPORT_RETRY_NOT_RETRYABLE'),
    '지금은 다시 만들 수 없는 리포트예요.',
  );
  assert.equal(
    reportRetryErrorMessage('UNKNOWN'),
    '리포트를 다시 만들지 못했어요. 잠시 후 다시 시도해 주세요.',
  );
});

test('재생성 요청 중에는 라벨을 유지하고 버튼만 비활성화한다', () => {
  assert.deepEqual(
    reportFailureAction({ canRetry: true, isRetrying: false, isGenerationFailure: true }),
    { label: '리포트 다시 만들기', kind: 'retry', disabled: false },
  );
  // 요청 중 상태 응답이 바뀌어 canRetry가 false가 돼도 돌아가기로 바뀌지 않는다.
  assert.deepEqual(
    reportFailureAction({ canRetry: false, isRetrying: true, isGenerationFailure: true }),
    { label: '리포트 다시 만들기', kind: 'retry', disabled: true },
  );
  assert.deepEqual(
    reportFailureAction({ canRetry: false, isRetrying: false, isGenerationFailure: true }),
    { label: '돌아가기', kind: 'back', disabled: false },
  );
  assert.deepEqual(
    reportFailureAction({ canRetry: false, isRetrying: false, isGenerationFailure: false }),
    { label: '다시 확인', kind: 'refresh', disabled: false },
  );
});

test('화면 표시: AI 결과는 화면마다 기록을 어떻게 썼는지 알리는 문구로 보인다', () => {
  const value = { state: 'AI_GENERATED', aiCall: 'CALLED' };
  assert.equal(
    aiGenerationCaption(value, 'checklist'),
    '선택한 조건을 바탕으로 AI가 체크리스트를 구성했어요.',
  );
  assert.equal(aiGenerationCaption(value, 'report'), '스터디원의 임장 기록을 바탕으로 AI가 요약했어요.');
  // 리포트 상세 호출부는 화면을 지정하지 않는다(리포트 파일은 이 변경에서 고치지 않음).
  assert.equal(aiGenerationCaption(value), '스터디원의 임장 기록을 바탕으로 AI가 요약했어요.');
});

test('화면 표시: 기본 체크리스트에는 AI가 구성했다는 문구가 나오지 않는다', () => {
  for (const aiCall of ['CALLED', 'NOT_CALLED', 'UNKNOWN']) {
    const caption = aiGenerationCaption({ state: 'DEFAULT_FORM', aiCall }, 'checklist');
    assert.ok(!caption.includes('AI'), caption);
  }
});

test('화면 표시: 체크리스트가 기본 체크리스트로 바뀐 경우만 알리고 AI 미호출로 단정하지 않는다', () => {
  for (const aiCall of ['CALLED', 'NOT_CALLED', 'UNKNOWN']) {
    assert.equal(
      aiGenerationCaption({ state: 'DEFAULT_FORM', aiCall }, 'checklist'),
      '기본 체크리스트예요',
    );
    assert.equal(aiGenerationCaption({ state: 'DEFAULT_FORM', aiCall }, 'report'), null);
    assert.equal(aiGenerationCaption({ state: 'DEFAULT_FORM', aiCall }), null);
  }
});

test('화면 표시: 이전 결과·실패·이력 확인 불가·생성 중·모르는 값·값 없음은 보이지 않는다', () => {
  for (const state of ['REUSED', 'FAILED', 'UNKNOWN', 'IN_PROGRESS', 'SOMETHING_NEW', 'toString']) {
    for (const context of [undefined, 'checklist', 'report']) {
      assert.equal(aiGenerationCaption({ state, aiCall: 'UNKNOWN' }, context), null, state);
    }
  }
  assert.equal(aiGenerationCaption(null, 'checklist'), null);
  assert.equal(aiGenerationCaption(undefined), null);
});

test('화면 표시: 내부 처리 설명 문구는 화면에 나오지 않는다', () => {
  const banned = ['AI 결과를 쓰지 않았어요', 'AI를 쓰지 않았어요', '기본 양식으로 제공됨', '이력을 확인할 수 없어요', '이전에 만든 결과', '생성에 실패했어요', '정확성', 'AI로 생성됨', '·'];
  const states = ['AI_GENERATED', 'DEFAULT_FORM', 'REUSED', 'FAILED', 'UNKNOWN', 'IN_PROGRESS'];
  for (const state of states) {
    for (const aiCall of ['CALLED', 'NOT_CALLED', 'UNKNOWN']) {
      for (const context of [undefined, 'checklist', 'report']) {
        const caption = aiGenerationCaption({ state, aiCall }, context) ?? '';
        for (const word of banned) assert.ok(!caption.includes(word), `${state}/${aiCall}/${context}: ${word}`);
      }
    }
  }
});
