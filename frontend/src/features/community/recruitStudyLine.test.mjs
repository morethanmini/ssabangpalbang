import assert from 'node:assert/strict';
import { test } from 'node:test';

import { recruitStudyLine } from './recruitStudyLine.ts';

const base = {
  studyId: 1,
  title: '성동 임장',
  status: 'RECRUITING',
  capacity: 5,
  currentMemberCount: 2,
  scheduleStartAt: null,
  recruiting: true,
};

test('모집 중이면 인원을, 일정이 있으면 임장일을 붙인다', () => {
  assert.equal(recruitStudyLine(base), '모집 중 2/5명');
  assert.equal(
    recruitStudyLine({ ...base, scheduleStartAt: '2026-11-15T10:00:00+09:00' }),
    '모집 중 2/5명 · 11/15 임장',
  );
});

test('마감된 스터디는 모집 종료로 보인다', () => {
  assert.equal(
    recruitStudyLine({ ...base, status: 'CLOSED', currentMemberCount: 5, recruiting: false }),
    '모집 종료 5/5명',
  );
});
