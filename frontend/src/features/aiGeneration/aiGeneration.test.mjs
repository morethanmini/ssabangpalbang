import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  aiGenerationDisplay,
  canShowReportRetry,
  checklistItemSourceLabel,
  reportFailureAction,
  reportRetryErrorMessage,
} from './aiGeneration.ts';
import { AI_BADGE_COLORS, aiGenerationBadgeAppearance } from './aiGenerationBadgeStyle.ts';

// --- 배지 겉모양(AI-014 디자인 개선): 상태 판정은 그대로, 문구·아이콘·색만 ---
const AI = aiGenerationDisplay({ state: 'AI_GENERATED', aiCall: 'CALLED' });

test('AI로 만든 결과는 화면에 맞는 짧은 문구와 sparkles 아이콘을 쓴다', () => {
  assert.equal(aiGenerationBadgeAppearance(AI, 'checklist').label, 'AI 추천');
  assert.equal(aiGenerationBadgeAppearance(AI, 'report').label, 'AI 요약');
  assert.equal(aiGenerationBadgeAppearance(AI).label, 'AI 작성');
  assert.equal(aiGenerationBadgeAppearance(AI, 'report').icon, 'sparkles');
  assert.deepEqual(aiGenerationBadgeAppearance(AI).colors, AI_BADGE_COLORS.ai);
});

test('AI가 아닌 상태는 기존 문구를 그대로 쓰고 아이콘으로 구분한다', () => {
  const cases = [
    [{ state: 'DEFAULT_FORM', aiCall: 'CALLED' }, '기본 양식으로 제공됨', 'document-text-outline'],
    [{ state: 'REUSED', aiCall: 'UNKNOWN' }, '이전에 만든 결과', 'document-text-outline'],
    [{ state: 'FAILED', aiCall: 'UNKNOWN' }, '생성에 실패했어요', 'alert-circle-outline'],
    [{ state: 'UNKNOWN', aiCall: 'UNKNOWN' }, '이력을 확인할 수 없어요', 'help-circle-outline'],
  ];
  for (const [value, label, icon] of cases) {
    for (const context of [undefined, 'checklist', 'report']) {
      const look = aiGenerationBadgeAppearance(aiGenerationDisplay(value), context);
      assert.equal(look.label, label);
      assert.equal(look.icon, icon);
    }
  }
});

test('상태마다 색이 다르고, 모르는 톤은 이력 확인 불가 모양으로 둔다', () => {
  const backgrounds = new Set(Object.values(AI_BADGE_COLORS).map((c) => c.background));
  assert.equal(backgrounds.size, 4);
  const odd = aiGenerationBadgeAppearance({ label: 'x', tone: 'weird', detail: null });
  assert.equal(odd.icon, 'help-circle-outline');
  assert.deepEqual(odd.colors, AI_BADGE_COLORS.unknown);
});

test('배지 문구는 사실 확인·검증·보증으로 읽히지 않는다', () => {
  for (const state of ['AI_GENERATED', 'DEFAULT_FORM', 'REUSED', 'FAILED', 'UNKNOWN']) {
    for (const context of [undefined, 'checklist', 'report']) {
      const { label } = aiGenerationBadgeAppearance(
        aiGenerationDisplay({ state, aiCall: 'CALLED' }),
        context,
      );
      assert.doesNotMatch(label, /검증|확인됨|보증|정확|사실|신뢰/);
    }
  }
});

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
