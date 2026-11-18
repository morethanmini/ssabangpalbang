import assert from 'node:assert/strict';
import { test } from 'node:test';

import { formatScore, insufficientRankingMessage, ratingErrorMessage } from './reportRating.ts';

test('평균 별점은 소수 첫째 자리까지, 없으면 대시', () => {
  assert.equal(formatScore(4.25), '4.3');
  assert.equal(formatScore(5), '5.0');
  assert.equal(formatScore(null), '-');
  assert.equal(formatScore(undefined), '-');
  assert.equal(formatScore(Number.NaN), '-');
});

test('평가가 모자라면 최소 평가 수를 안내한다', () => {
  assert.equal(
    insufficientRankingMessage(3),
    '아직 충분한 평가가 없어요. 평가 3건 이상인 리포트부터 순위에 올라요.',
  );
});

test('자기 스터디 리포트 평가 거절과 내려간 공개본을 구분해 안내한다', () => {
  assert.equal(
    ratingErrorMessage('REPORT_PUBLICATION_FORBIDDEN'),
    '함께 임장한 스터디의 리포트는 평가할 수 없어요.',
  );
  assert.equal(ratingErrorMessage('REPORT_NOT_FOUND'), '공개가 내려간 리포트예요.');
  assert.equal(ratingErrorMessage('SOMETHING'), '별점을 처리하지 못했어요.');
});
