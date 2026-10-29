import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  APARTMENT_REVIEW_CONTENT_MAX_LENGTH,
  APARTMENT_REVIEW_DRAFT_MAX_AGE_MS,
  EMPTY_APARTMENT_REVIEW_FORM,
  apartmentReviewErrorMessage,
  buildApartmentReviewRequest,
  canSubmitApartmentReview,
  findApartmentReviewDraft,
  formFromMyReview,
  formatReviewRating,
  isValidReviewRating,
  parseApartmentReviewDrafts,
  pendingForFieldSession,
  ratingDistribution,
  ratingFromStarPress,
  starFills,
  upsertApartmentReviewDraft,
} from './apartmentReview.ts';

test('별점은 1.0~5.0, 0.5 단위만 받는다', () => {
  for (const rating of [1, 1.5, 3, 4.5, 5]) assert.equal(isValidReviewRating(rating), true);
  for (const rating of [null, 0, 0.5, 5.5, 3.3, Number.NaN]) {
    assert.equal(isValidReviewRating(rating), false);
  }
});

test('별 왼쪽 반은 0.5점, 오른쪽 반은 1점을 더하고 최소 1점이다', () => {
  assert.equal(ratingFromStarPress(0, true), 1);
  assert.equal(ratingFromStarPress(0, false), 1);
  assert.equal(ratingFromStarPress(3, true), 3.5);
  assert.equal(ratingFromStarPress(4, false), 5);
});

test('별 채움: 처음엔 모두 비고, 4.5점은 별 4개와 반 개다', () => {
  assert.deepEqual(starFills(null), ['empty', 'empty', 'empty', 'empty', 'empty']);
  assert.deepEqual(starFills(4.5), ['full', 'full', 'full', 'full', 'half']);
  assert.deepEqual(starFills(1), ['full', 'empty', 'empty', 'empty', 'empty']);
  assert.equal(formatReviewRating(4), '4.0');
});

test('별점과 경험 유형이 있어야 제출할 수 있고 본문은 선택이다', () => {
  assert.equal(canSubmitApartmentReview(EMPTY_APARTMENT_REVIEW_FORM), false);
  assert.equal(canSubmitApartmentReview({ rating: 4, experienceType: null, content: '' }), false);
  assert.equal(
    canSubmitApartmentReview({ rating: null, experienceType: 'VISITED', content: '좋아요' }),
    false,
  );
  assert.equal(
    canSubmitApartmentReview({ rating: 4, experienceType: 'VISITED', content: '' }),
    true,
  );
  assert.equal(
    canSubmitApartmentReview({
      rating: 4,
      experienceType: 'VISITED',
      content: 'a'.repeat(APARTMENT_REVIEW_CONTENT_MAX_LENGTH + 1),
    }),
    false,
  );
});

test('제출 본문은 앞뒤 공백을 지우고 비었으면 null 이다', () => {
  assert.deepEqual(
    buildApartmentReviewRequest({
      rating: 4.5,
      experienceType: 'RESIDENT',
      content: '  조용해요 ',
    }),
    { rating: 4.5, content: '조용해요', experienceType: 'RESIDENT' },
  );
  assert.deepEqual(
    buildApartmentReviewRequest({ rating: 3, experienceType: 'VISITED', content: '   ' }),
    { rating: 3, content: null, experienceType: 'VISITED' },
  );
  assert.throws(() => buildApartmentReviewRequest(EMPTY_APARTMENT_REVIEW_FORM), RangeError);
});

test('내 리뷰가 있으면 그 값으로 폼을 채운다(재방문은 수정)', () => {
  assert.deepEqual(
    formFromMyReview({
      reviewId: 31,
      apartmentId: 15,
      rating: 4.5,
      content: null,
      experienceType: 'VISITED',
      status: 'PUBLISHED',
      edited: false,
      createdAt: '2026-10-29T01:00:00Z',
    }),
    { rating: 4.5, experienceType: 'VISITED', content: '' },
  );
});

test('임시 입력은 회원·단지별로 하나이고, 비우면 지운다', () => {
  const now = 1_000_000;
  const form = { rating: 4, experienceType: 'VISITED', content: '역이 가까워요' };
  let drafts = upsertApartmentReviewDraft([], 'member-7', 15, form, now);
  drafts = upsertApartmentReviewDraft(drafts, 'member-7', 15, { ...form, rating: 5 }, now);
  drafts = upsertApartmentReviewDraft(drafts, 'member-8', 15, form, now);

  assert.equal(drafts.length, 2);
  assert.deepEqual(findApartmentReviewDraft(drafts, 'member-7', 15), { ...form, rating: 5 });
  assert.equal(findApartmentReviewDraft(drafts, 'member-7', 16), null);

  drafts = upsertApartmentReviewDraft(drafts, 'member-7', 15, EMPTY_APARTMENT_REVIEW_FORM, now);
  assert.equal(findApartmentReviewDraft(drafts, 'member-7', 15), null);
  assert.equal(drafts.length, 1);
});

test('임시 입력 파일은 깨졌거나 오래됐거나 형식이 틀린 항목을 버린다', () => {
  const now = 10 * APARTMENT_REVIEW_DRAFT_MAX_AGE_MS;
  const valid = {
    memberKey: 'member-7',
    apartmentId: 15,
    savedAt: now - 1_000,
    rating: 4.5,
    experienceType: 'RESIDENT',
    content: '조용해요',
  };
  const raw = JSON.stringify([
    valid,
    { ...valid, apartmentId: 16, savedAt: now - APARTMENT_REVIEW_DRAFT_MAX_AGE_MS - 1 },
    { ...valid, apartmentId: 17, rating: 3.3 },
    { ...valid, apartmentId: 18, experienceType: 'OWNER' },
    'not-a-draft',
  ]);

  assert.deepEqual(parseApartmentReviewDrafts(raw, now), [valid]);
  assert.deepEqual(parseApartmentReviewDrafts('{broken', now), []);
  assert.deepEqual(parseApartmentReviewDrafts('{}', now), []);
});

test('이번 임장 세션의 작성 대기를 찾는다', () => {
  const pendings = [
    {
      pendingId: 1,
      apartmentId: 15,
      apartmentName: 'A',
      studyId: 8,
      fieldSessionId: 40,
      endedAt: 'x',
    },
    {
      pendingId: 2,
      apartmentId: 16,
      apartmentName: 'B',
      studyId: 9,
      fieldSessionId: 41,
      endedAt: 'y',
    },
  ];
  assert.equal(pendingForFieldSession(pendings, 41)?.pendingId, 2);
  assert.equal(pendingForFieldSession(pendings, 99), null);
});

test('서버 오류 코드는 앱 문구로 바꾸고 모르는 코드는 공통 실패 문구다', () => {
  assert.match(apartmentReviewErrorMessage('CONTENT_MODERATION_BLOCKED'), /올릴 수 없는 표현/);
  assert.match(apartmentReviewErrorMessage('APARTMENT_REVIEW_HIDDEN'), /숨겨진 리뷰/);
  assert.match(apartmentReviewErrorMessage(undefined), /저장하지 못했어요/);
});

test('분포는 5점부터 1점 순서이고 없는 점수는 0이다', () => {
  assert.deepEqual(
    ratingDistribution({ reviewCount: 3, averageRating: 3.2, ratingCounts: { 1: 1, 4: 2 } }),
    [
      { score: 5, count: 0 },
      { score: 4, count: 2 },
      { score: 3, count: 0 },
      { score: 2, count: 0 },
      { score: 1, count: 1 },
    ],
  );
});
