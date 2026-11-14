import assert from 'node:assert/strict';
import { test } from 'node:test';
import { visitCalendarState } from './visitCalendarState.ts';

test('첫 응답 없음·실패·성공 0건을 구분한다', () => {
  assert.equal(visitCalendarState(true, undefined, false), 'loading');
  assert.equal(visitCalendarState(true, undefined, true), 'error');
  assert.equal(visitCalendarState(true, 0, false), 'ready');
});

test('갱신 실패는 마지막 정상 응답을 보존하고 로그인하지 않은 화면에는 노출하지 않는다', () => {
  for (const count of [0, 2]) {
    assert.equal(visitCalendarState(true, count, true), 'stale');
    assert.equal(visitCalendarState(true, count, false), 'ready');
    assert.equal(visitCalendarState(false, count, true), 'disabled');
  }
});
