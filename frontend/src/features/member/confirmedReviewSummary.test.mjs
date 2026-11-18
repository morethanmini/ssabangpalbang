import assert from 'node:assert/strict';
import { test } from 'node:test';
import { confirmedReviewSummary } from './confirmedReviewSummary.ts';

const missing = { isSuccess: false, dataUpdatedAt: 0 };
const from = (reviewCount, dataUpdatedAt, isSuccess = true) => ({
  data: { reviewCount, topTags: [], likeReceivedCount: 0 }, dataUpdatedAt, isSuccess,
});

test('no summary, unsuccessful queries and invalid counts do not imply zero', () => {
  for (const candidate of [missing, from(0, 1, false), from(undefined, 1), from(-1, 1)]) {
    assert.equal(confirmedReviewSummary(candidate, missing), undefined);
  }
});
test('only explicit zero is empty; a positive count needs no tags', () => {
  const zero = from(0, 100), positive = from(3, 101);
  assert.equal(confirmedReviewSummary(missing, zero), zero.data);
  assert.equal(confirmedReviewSummary(positive, zero), positive.data);
  assert.equal(confirmedReviewSummary(zero, positive), positive.data);
});
test('use valid profile on failed review query, prefer review API on a tie', () => {
  const profile = from(4, 100), reviews = from(0, 100);
  assert.equal(confirmedReviewSummary(from(0, 101, false), profile), profile.data);
  assert.equal(confirmedReviewSummary(reviews, profile), reviews.data);
});
