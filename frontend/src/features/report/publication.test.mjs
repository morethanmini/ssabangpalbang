import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  detailPublicPhotos,
  excludedPhotoLines,
  hasPublication,
  isPublicationGone,
  publicationErrorMessage,
} from './publication.ts';

test('살아 있는 공개본 id 만 열 수 있다', () => {
  assert.equal(hasPublication(4), true);
  assert.equal(hasPublication(null), false);
  assert.equal(hasPublication(undefined), false);
  assert.equal(hasPublication(0), false);
  assert.equal(hasPublication(-1), false);
  assert.equal(hasPublication(1.5), false);
});

test('빠진 사진은 사유별로 안내하고 0건은 뺀다', () => {
  assert.deepEqual(
    excludedPhotoLines([
      { reason: 'NOT_APPROVED', count: 2 },
      { reason: 'MASKING_PENDING', count: 0 },
      { reason: 'MASKING_FAILED', count: 1 },
    ]),
    ['찍은 사람이 공개를 승인하지 않음 2장', '가리기 실패 1장'],
  );
});

test('모르는 사유는 그 밖의 이유로 합친다', () => {
  assert.deepEqual(
    excludedPhotoLines([
      { reason: 'NEW_REASON_A', count: 1 },
      { reason: 'NEW_REASON_B', count: 2 },
    ]),
    ['그 밖의 이유 3장'],
  );
  assert.deepEqual(excludedPhotoLines([]), []);
});

test('철회·없음은 다시 시도해도 같은 결과라 별도 문구를 쓴다', () => {
  assert.equal(publicationErrorMessage('REPORT_NOT_FOUND'), '공개가 내려갔거나 볼 수 없는 리포트예요.');
  assert.equal(isPublicationGone('REPORT_NOT_FOUND'), true);
  assert.equal(isPublicationGone('COMMON_INTERNAL_ERROR'), false);
  assert.equal(publicationErrorMessage(undefined), '공개 리포트를 불러오지 못했어요.');
});

test('리포트 상세 공개 사진은 살아 있는 공개본에 사진이 있을 때만 보인다', () => {
  const photo = { photoId: 501, category: '교통', url: 'https://media.test/501.jpg', expiresAt: null };
  assert.deepEqual(detailPublicPhotos({ publicationId: 31, photos: [photo] }), {
    publicationId: 31,
    photos: [photo],
  });
  assert.equal(detailPublicPhotos({ publicationId: 31, photos: [] }), null);
  assert.equal(detailPublicPhotos(null), null);
  assert.equal(detailPublicPhotos(undefined), null);
  assert.equal(detailPublicPhotos({ publicationId: 0, photos: [photo] }), null);
});
