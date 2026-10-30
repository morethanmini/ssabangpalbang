import assert from 'node:assert/strict';
import { test } from 'node:test';

import { selectDisplayPhotos } from './chatbotPhotos.ts';

const NOW = Date.parse('2026-10-30T09:00:00.000Z');
const photo = (id, extra = {}) => ({
  photoId: id,
  url: `https://media.example/${id}`,
  urlExpiresAt: '2026-10-30T10:00:00Z',
  category: '주차',
  reportId: 48,
  apartmentId: 15,
  visitedOn: '2026-10-20',
  caption: '주차 임장 사진 · 2026-10-20',
  ...extra,
});

test('photos가 없거나 배열이 아니면 빈 목록이다', () => {
  assert.deepEqual(selectDisplayPhotos(undefined, NOW), []);
  assert.deepEqual(selectDisplayPhotos(null, NOW), []);
  assert.deepEqual(selectDisplayPhotos([], NOW), []);
});

test('유효한 사진은 주소와 캡션을 그대로 보여 준다', () => {
  assert.deepEqual(selectDisplayPhotos([photo(1)], NOW), [
    { photoId: 1, url: 'https://media.example/1', caption: '주차 임장 사진 · 2026-10-20' },
  ]);
});

test('주소가 없거나 만료된 사진은 뺀다', () => {
  const result = selectDisplayPhotos(
    [photo(1, { url: null }), photo(2, { urlExpiresAt: '2026-10-30T08:59:59Z' }), photo(3)],
    NOW,
  );
  assert.deepEqual(result.map((p) => p.photoId), [3]);
});

test('같은 사진 ID는 한 번만 보여 주고 만료 시각이 없으면 유효하다', () => {
  const result = selectDisplayPhotos([photo(1), photo(1), photo(2, { urlExpiresAt: null })], NOW);
  assert.deepEqual(result.map((p) => p.photoId), [1, 2]);
});
