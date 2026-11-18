import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  APARTMENT_REVIEW_CONTENT_MAX_LENGTH,
  APARTMENT_REVIEW_DRAFT_MAX_AGE_MS,
  EMPTY_APARTMENT_REVIEW_FORM,
  adjustReviewRating,
  apartmentReviewErrorMessage,
  buildApartmentReviewRequest,
  canSubmitApartmentReview,
  findApartmentReviewDraft,
  formFromMyReview,
  formatReviewRating,
  isCertifiedWhenWritten,
  isValidReviewRating,
  parseApartmentReviewDrafts,
  pendingForFieldSession,
  ratingDistribution,
  ratingFromStarPress,
  ratingAtPosition,
  reviewCertificationBadges,
  starFills,
  upsertApartmentReviewDraft,
} from './apartmentReview.ts';

test('별점은 1.0~5.0, 0.5 단위만 받는다', () => {
  for (const rating of [1, 1.5, 3, 4.5, 5]) assert.equal(isValidReviewRating(rating), true);
  for (const rating of [null, 0, 0.5, 5.5, 3.3, Number.NaN]) {
    assert.equal(isValidReviewRating(rating), false);
  }
});

test('별 전체를 한 번 누르면 정수, 같은 별을 다시 누르면 반 점. 1점 미만은 만들지 않는다', () => {
  for (let index = 0; index < 5; index += 1) {
    const whole = ratingFromStarPress(index, null);
    const half = ratingFromStarPress(index, whole);
    assert.equal(whole, index + 1);
    assert.equal(half, Math.max(1, whole - 0.5));
    assert.equal(ratingFromStarPress(index, half), whole);
  }
  assert.equal(ratingFromStarPress(1, 4.5), 2);
  assert.equal(ratingFromStarPress(4, 1), 5);
});

test('별 위 탭과 왕복 드래그는 같은 좌표에서 같은 점수를 반환한다', () => {
  const points = [-50, 0, 21, 41, 61, 81, 101, 121, 141, 161, 181, 251];
  const values = [1, 1, 1, 1.5, 2, 2.5, 3, 3.5, 4, 4.5, 5, 5];
  assert.deepEqual(points.map(x => ratingAtPosition(x, 200)), values);
  assert.deepEqual(points.reverse().map(x => ratingAtPosition(x, 200)), values.reverse());
  assert.equal(ratingAtPosition(1, 0), null);
});

test('스크린리더 증감은 같은 9개 값만 만들고 양 끝을 넘지 않는다', () => {
  assert.equal(adjustReviewRating(null, 'increment'), 1);
  assert.equal(adjustReviewRating(null, 'decrement'), 1);
  for (let value = 1; value <= 5; value += 0.5) {
    assert.equal(adjustReviewRating(value, 'increment'), Math.min(5, value + 0.5));
    assert.equal(adjustReviewRating(value, 'decrement'), Math.max(1, value - 0.5));
  }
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

const CERT = (certifiedWhenWritten, certifiedNow) => ({ certifiedWhenWritten, certifiedNow });

test('인증이 없거나 응답에 필드가 없으면 배지가 없다', () => {
  assert.deepEqual(reviewCertificationBadges({}), []);
  assert.deepEqual(
    reviewCertificationBadges({ visitCertification: null, residenceCertification: null }),
    [],
  );
  assert.deepEqual(
    reviewCertificationBadges({
      visitCertification: CERT(false, false),
      residenceCertification: CERT(false, false),
    }),
    [],
  );
});

test('배지는 임장·거주 순서로 하나 또는 둘이 붙는다', () => {
  const visitOnly = reviewCertificationBadges({
    visitCertification: CERT(true, true),
    residenceCertification: CERT(false, false),
  });
  assert.deepEqual(
    visitOnly.map((badge) => [badge.kind, badge.timing, badge.label]),
    [['VISIT', 'CURRENT', '임장 인증']],
  );

  const both = reviewCertificationBadges({
    visitCertification: CERT(true, true),
    residenceCertification: CERT(true, true),
  });
  assert.deepEqual(
    both.map((badge) => badge.label),
    ['임장 인증', '거주 인증'],
  );
});

test('만료된 인증은 작성 당시, 나중에 받은 인증은 작성 후로 구분한다', () => {
  const [expired] = reviewCertificationBadges({ residenceCertification: CERT(true, false) });
  assert.equal(expired.timing, 'AT_WRITING');
  assert.equal(expired.label, '작성 당시 거주 인증');
  assert.match(expired.description, /지금은 인증 기간이 아니에요/);

  const [later] = reviewCertificationBadges({ visitCertification: CERT(false, true) });
  assert.equal(later.timing, 'AFTER_WRITING');
  assert.equal(later.label, '작성 후 임장 인증');
});

test('인증 리뷰만 보기는 쓸 때 인증이었던 리뷰만 남긴다', () => {
  assert.equal(isCertifiedWhenWritten({}), false);
  assert.equal(isCertifiedWhenWritten({ visitCertification: CERT(false, true) }), false);
  assert.equal(isCertifiedWhenWritten({ visitCertification: CERT(true, true) }), true);
  assert.equal(isCertifiedWhenWritten({ residenceCertification: CERT(true, false) }), true);
});
