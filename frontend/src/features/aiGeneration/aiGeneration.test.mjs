import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';

import {
  aiGenerationCaption,
  aiGenerationDisplay,
  canShowReportRetry,
  checklistItemSourceLabel,
  checklistSummarySegments,
  isFallbackReportSummary,
  isStaticReportSummary,
  participantAvatarSlots,
  REPORT_CATEGORY_EMPTY_MESSAGE,
  REPORT_FALLBACK_SUMMARY,
  reportFailureAction,
  reportListSummaryText,
  reportRetryErrorMessage,
  showReportCategorySummary,
  visibleReportCategories,
} from './aiGeneration.ts';

const joinSegments = (segments) => segments.map((segment) => segment.text).join('');

test('리포트 요약: AI 요약 없이 만든 리포트(DEFAULT_FORM)만 고정 요약 자리 문구로 바꾼다', () => {
  assert.equal(REPORT_FALLBACK_SUMMARY, '아직 의견이 충분하지 않아 요약은 제공하지 않았어요.');
  for (const aiCall of ['CALLED', 'NOT_CALLED', 'UNKNOWN']) {
    assert.equal(isFallbackReportSummary({ state: 'DEFAULT_FORM', aiCall }), true);
  }
  for (const state of ['AI_GENERATED', 'REUSED', 'FAILED', 'UNKNOWN', 'IN_PROGRESS']) {
    assert.equal(isFallbackReportSummary({ state, aiCall: 'CALLED' }), false, state);
  }
  assert.equal(isFallbackReportSummary(null), false);
  assert.equal(isFallbackReportSummary(undefined), false);
  // 고정 요약 자리 문구에는 기술 용어·부정 표현이 없다.
  for (const word of ['TEXT', 'STT', '분석 가능한', '단정적', '체크리스트 통계']) {
    assert.ok(!REPORT_FALLBACK_SUMMARY.includes(word), word);
  }
});

test('카테고리 카드: 참여자 의견이 없는 카테고리만 숨기고 순서는 그대로 둔다', () => {
  const categories = [
    { category: '주차', dataSufficient: false, participantOpinions: [] },
    { category: '생활', dataSufficient: true, participantOpinions: [{ summary: '편리' }] },
    { category: '소음', dataSufficient: false, participantOpinions: [{ summary: '조용' }] },
    { category: '교육', dataSufficient: true, participantOpinions: [] },
  ];
  assert.deepEqual(
    visibleReportCategories(categories).map((category) => category.category),
    ['생활', '소음'],
  );
  assert.deepEqual(visibleReportCategories([]), []);
});

test('카테고리 카드: 요약 문장은 서버가 의견이 충분하다고 본 경우만 보인다', () => {
  assert.equal(showReportCategorySummary({ dataSufficient: true, participantOpinions: [1] }), true);
  assert.equal(
    showReportCategorySummary({ dataSufficient: false, participantOpinions: [1] }),
    false,
  );
  assert.equal(
    REPORT_CATEGORY_EMPTY_MESSAGE,
    '아직 의견이 충분하지 않아 카테고리별 요약은 준비되지 않았어요.',
  );
});

test('체크 통계: 완료 체크 수만 말하고(체크한 인원은 API에 없어 말하지 않음), 체크가 없으면 없다고만 한다', () => {
  assert.equal(joinSegments(checklistSummarySegments(8)), '총 8개 항목을 체크했어요.');
  assert.deepEqual(
    checklistSummarySegments(8)
      .filter((segment) => segment.emphasis)
      .map((s) => s.text),
    ['8개 항목'],
  );
  assert.ok(!joinSegments(checklistSummarySegments(3)).includes('명'));
  assert.equal(joinSegments(checklistSummarySegments(0)), '아직 체크된 항목이 없어요.');
  assert.equal(joinSegments(checklistSummarySegments(-1)), '아직 체크된 항목이 없어요.');
  assert.equal(joinSegments(checklistSummarySegments(Number.NaN)), '아직 체크된 항목이 없어요.');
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

test('화면 표시: AI 결과는 화면마다 기록을 어떻게 썼는지 알리는 문구로 보인다', () => {
  const value = { state: 'AI_GENERATED', aiCall: 'CALLED' };
  assert.equal(
    aiGenerationCaption(value, 'checklist'),
    '선택한 조건에 맞춰 AI가 체크리스트를 만들었어요.',
  );
  assert.equal(aiGenerationCaption(value, 'report'), '스터디원의 임장 기록을 AI가 요약했어요.');
  // 리포트 상세 호출부는 화면을 지정하지 않는다.
  assert.equal(aiGenerationCaption(value), '스터디원의 임장 기록을 AI가 요약했어요.');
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
      '기본 체크리스트예요.',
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
  const banned = [
    'AI 결과를 쓰지 않았어요',
    'AI를 쓰지 않았어요',
    '기본 양식으로 제공됨',
    '이력을 확인할 수 없어요',
    '이전에 만든 결과',
    '생성에 실패했어요',
    '정확성',
    'AI로 생성됨',
    '·',
  ];
  const states = ['AI_GENERATED', 'DEFAULT_FORM', 'REUSED', 'FAILED', 'UNKNOWN', 'IN_PROGRESS'];
  for (const state of states) {
    for (const aiCall of ['CALLED', 'NOT_CALLED', 'UNKNOWN']) {
      for (const context of [undefined, 'checklist', 'report']) {
        const caption = aiGenerationCaption({ state, aiCall }, context) ?? '';
        for (const word of banned)
          assert.ok(!caption.includes(word), `${state}/${aiCall}/${context}: ${word}`);
      }
    }
  }
});

function aiServerStaticSummary() {
  const source = readFileSync(
    new URL('../../../../ai/app/services/report_generation.py', import.meta.url),
    'utf8',
  );
  const block = source.match(/INSUFFICIENT_REPORT_SUMMARY = \(([\s\S]*?)\n\)/);
  assert.ok(block, 'INSUFFICIENT_REPORT_SUMMARY 를 찾지 못함');
  return [...block[1].matchAll(/"([^"]*)"/g)].map((part) => part[1]).join('');
}

test('목록 요약: 서버 summarySource가 STATIC이면 상세와 같은 문구, 아니면 서버 요약 그대로, 없으면 null', () => {
  const staticSummary = aiServerStaticSummary();
  assert.equal(reportListSummaryText(staticSummary, 'STATIC'), REPORT_FALLBACK_SUMMARY);
  // 판단은 서버 값으로만 한다(문장은 보지 않는다).
  assert.equal(reportListSummaryText('아무 문장', 'STATIC'), REPORT_FALLBACK_SUMMARY);
  assert.equal(reportListSummaryText(staticSummary, 'AI'), staticSummary);
  assert.equal(reportListSummaryText(staticSummary, undefined), staticSummary);
  for (const source of ['AI', 'UNKNOWN', null, undefined]) {
    assert.equal(
      reportListSummaryText('  주차가 편하다는 의견이 많았어요.\n', source),
      '주차가 편하다는 의견이 많았어요.',
    );
  }
  assert.equal(reportListSummaryText('', 'STATIC'), null);
  assert.equal(reportListSummaryText('   ', 'AI'), null);
  assert.equal(reportListSummaryText(null, 'STATIC'), null);
  assert.equal(reportListSummaryText(undefined, undefined), null);
});

test('상세 요약: 서버 summarySource STATIC 또는 실행 기록 DEFAULT_FORM이면 고정 요약으로 본다', () => {
  assert.equal(isStaticReportSummary('STATIC'), true);
  for (const source of ['AI', 'UNKNOWN', null, undefined]) {
    assert.equal(isStaticReportSummary(source), false, String(source));
  }
  // 실행 기록이 없는 옛 리포트(UNKNOWN)여도 서버가 STATIC이라고 알려 주면 고정 요약이다.
  assert.equal(isFallbackReportSummary({ state: 'UNKNOWN', aiCall: 'UNKNOWN' }, 'STATIC'), true);
  assert.equal(isFallbackReportSummary(null, 'STATIC'), true);
  assert.equal(isFallbackReportSummary({ state: 'AI_GENERATED', aiCall: 'CALLED' }, 'AI'), false);
  assert.equal(
    isFallbackReportSummary({ state: 'DEFAULT_FORM', aiCall: 'NOT_CALLED' }, undefined),
    true,
  );
});

test('참여자 아바타: 의견 없는 참여자는 빈 아바타로 채우고 +N은 3명 초과분만', () => {
  // 1명 참여·의견 0건: 예전에는 아바타 없이 '+1'만 보였다.
  assert.deepEqual(participantAvatarSlots(1, []), { labeled: [], unlabeled: 1, hidden: 0 });
  assert.deepEqual(participantAvatarSlots(1, ['참여자 1']), {
    labeled: ['참여자 1'],
    unlabeled: 0,
    hidden: 0,
  });
  assert.deepEqual(participantAvatarSlots(3, ['참여자 1']), {
    labeled: ['참여자 1'],
    unlabeled: 2,
    hidden: 0,
  });
  assert.deepEqual(participantAvatarSlots(5, ['A', 'B']), {
    labeled: ['A', 'B'],
    unlabeled: 1,
    hidden: 2,
  });
  assert.deepEqual(participantAvatarSlots(4, ['A', 'B', 'C', 'D']), {
    labeled: ['A', 'B', 'C'],
    unlabeled: 0,
    hidden: 1,
  });
  assert.deepEqual(participantAvatarSlots(0, []), { labeled: [], unlabeled: 0, hidden: 0 });
  // 서버 참여자 수가 라벨 수보다 작게 오더라도 라벨을 잃지 않는다.
  assert.deepEqual(participantAvatarSlots(1, ['A', 'B']), {
    labeled: ['A', 'B'],
    unlabeled: 0,
    hidden: 0,
  });
  assert.deepEqual(participantAvatarSlots(Number.NaN, ['A']), {
    labeled: ['A'],
    unlabeled: 0,
    hidden: 0,
  });
});
