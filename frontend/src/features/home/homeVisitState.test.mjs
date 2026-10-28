import assert from 'node:assert/strict';
import { test } from 'node:test';

import { HOME_VISIT_COPY, resolveHomeVisitState } from './homeVisitState.ts';

const state = (overrides) =>
  resolveHomeVisitState({ isLoading: false, hasData: false, exists: false, hasError: false, ...overrides });

test('응답이 있고 임장이 있으면 예정 카드를 보여 준다', () => {
  assert.equal(state({ hasData: true, exists: true }), 'SCHEDULED');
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
      assert.notEqual(state({ isLoading, hasError, hasData: true, exists: true }), 'EMPTY');
    }
  }
});

test('빈 상태 문구는 준비를 유도하고 오류 문구는 재시도를 안내한다', () => {
  assert.match(HOME_VISIT_COPY.emptyTitle, /준비/);
  assert.doesNotMatch(HOME_VISIT_COPY.errorTitle, /없어요/);
  assert.equal(HOME_VISIT_COPY.retry, '다시 시도');
});
