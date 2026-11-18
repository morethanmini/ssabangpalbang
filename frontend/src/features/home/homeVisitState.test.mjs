import assert from 'node:assert/strict';
import { test } from 'node:test';

import { HOME_VISIT_COPY, endedVisitSubtitle, resolveHomeVisitState } from './homeVisitState.ts';

const state = (overrides) =>
  resolveHomeVisitState({ isLoading: false, hasData: false, exists: false, hasError: false, ...overrides });

test('응답이 있고 임장이 있으면 예정 카드를 보여 준다', () => {
  assert.equal(state({ hasData: true, exists: true }), 'SCHEDULED');
  assert.equal(state({ hasData: true, exists: true, visitStatus: 'SCHEDULED' }), 'SCHEDULED');
});

test('서버가 임장이 없다고 답했을 때만 빈 상태를 보여 준다', () => {
  assert.equal(state({ hasData: true, exists: false }), 'EMPTY');
});

test('조회에 실패해 응답이 없으면 빈 상태가 아니라 오류다', () => {
  assert.equal(state({ hasError: true }), 'ERROR');
  assert.equal(state({ hasError: true, exists: true }), 'ERROR');
});

test('응답이 없고 로딩 중이거나 아직 시작 전이면 빈 상태가 아니라 로딩이다', () => {
  assert.equal(state({ isLoading: true }), 'LOADING');
  assert.equal(state({}), 'LOADING');
});

test('오류가 있어도 이전 응답이 남아 있으면 이미 잡힌 임장을 지우지 않는다', () => {
  assert.equal(state({ hasData: true, exists: true, hasError: true }), 'SCHEDULED');
  assert.equal(state({ hasData: true, exists: false, hasError: true }), 'EMPTY');
});

test('이미 예약된 임장이 있는 어떤 조합에서도 없음으로 안내하지 않는다', () => {
  for (const isLoading of [true, false]) {
    for (const hasError of [true, false]) {
      for (const endedToday of [true, false]) {
        const result = state({ isLoading, hasError, endedToday, hasData: true, exists: true });
        assert.notEqual(result, 'EMPTY');
        assert.notEqual(result, 'ENDED_TODAY');
      }
    }
  }
});

test('세션이 진행 중이면 진행 중으로 보여 준다', () => {
  assert.equal(state({ hasData: true, exists: true, visitStatus: 'IN_PROGRESS' }), 'IN_PROGRESS');
  // 진행 중이어도 응답이 없으면 진행 중이라고 단정하지 않는다.
  assert.equal(state({ hasError: true, exists: true, visitStatus: 'IN_PROGRESS' }), 'ERROR');
});

test('이전 서버처럼 상태를 보내지 않거나 모르는 값이면 예정으로 본다', () => {
  assert.equal(state({ hasData: true, exists: true, visitStatus: null }), 'SCHEDULED');
  assert.equal(state({ hasData: true, exists: true, visitStatus: 'SOMETHING_NEW' }), 'SCHEDULED');
});

test('다음 임장이 없고 오늘 마친 임장이 있으면 종료 안내를 보여 준다', () => {
  assert.equal(state({ hasData: true, exists: false, endedToday: true }), 'ENDED_TODAY');
});

test('오늘 마친 임장이 있어도 다음 임장이 있으면 다음 임장을 먼저 보여 준다', () => {
  assert.equal(state({ hasData: true, exists: true, endedToday: true }), 'SCHEDULED');
});

test('응답이 없으면 오늘 마친 임장 정보만으로 종료라고 하지 않는다', () => {
  assert.equal(state({ hasError: true, endedToday: true }), 'ERROR');
  assert.equal(state({ isLoading: true, endedToday: true }), 'LOADING');
});

test('빈 상태 문구는 준비를 유도하고 오류 문구는 재시도를 안내한다', () => {
  assert.match(HOME_VISIT_COPY.emptyTitle, /준비/);
  assert.doesNotMatch(HOME_VISIT_COPY.errorTitle, /없어요/);
  assert.equal(HOME_VISIT_COPY.retry, '다시 시도');
});

test('진행 중·종료 문구는 예정·없음 문구와 다르다', () => {
  assert.notEqual(HOME_VISIT_COPY.inProgressLabel, HOME_VISIT_COPY.scheduledLabel);
  assert.notEqual(HOME_VISIT_COPY.endedTitle, HOME_VISIT_COPY.emptyTitle);
  assert.doesNotMatch(HOME_VISIT_COPY.endedTitle, /없어요/);
});

test('종료 안내는 단지명이 있으면 넣고 없거나 공백이면 뺀다', () => {
  assert.equal(endedVisitSubtitle('금호대우'), '금호대우 임장, 수고하셨어요. 다음 임장도 계획해 보세요.');
  assert.equal(endedVisitSubtitle(null), '수고하셨어요. 다음 임장도 계획해 보세요.');
  assert.equal(endedVisitSubtitle('   '), '수고하셨어요. 다음 임장도 계획해 보세요.');
});
