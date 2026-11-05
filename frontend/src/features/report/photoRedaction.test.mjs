import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  canAddBox,
  canConfirmNoMasking,
  dragToImageBox,
  fitImage,
  imageBoxToView,
  MAX_REDACTION_BOXES,
  redactionResultMessage,
  reviewStatusMessage,
} from './photoRedaction.ts';

// 가로 4000 x 세로 3000 사진을 300 x 300 틀에 contain: 배율 0.075, 위아래 여백 37.5
const frame = { frameWidth: 300, frameHeight: 300, naturalWidth: 4000, naturalHeight: 3000 };

test('contain 배치는 긴 쪽에 맞추고 남는 쪽을 가운데에 둔다', () => {
  const fitted = fitImage(frame);
  assert.equal(fitted.scale, 0.075);
  assert.equal(fitted.offsetX, 0);
  assert.equal(fitted.offsetY, 37.5);
  assert.equal(fitImage({ ...frame, naturalWidth: 0 }), null);
});

test('화면에서 끈 네모를 사본 픽셀 좌표로 바꾼다(거꾸로 끌어도 같다)', () => {
  const box = dragToImageBox({ x: 30, y: 67.5 }, { x: 60, y: 97.5 }, frame);
  assert.deepEqual(box, { x: 400, y: 400, width: 400, height: 400 });
  assert.deepEqual(dragToImageBox({ x: 60, y: 97.5 }, { x: 30, y: 67.5 }, frame), box);
});

test('이미지 밖(여백)으로 나간 부분은 잘라 내고, 여백에만 그으면 버린다', () => {
  assert.deepEqual(dragToImageBox({ x: 270, y: 240 }, { x: 330, y: 300 }, frame), {
    x: 3600,
    y: 2700,
    width: 400,
    height: 300,
  });
  assert.equal(dragToImageBox({ x: 10, y: 0 }, { x: 100, y: 30 }, frame), null);
});

test('손가락이 스친 정도로 작은 네모는 버린다', () => {
  assert.equal(dragToImageBox({ x: 50, y: 100 }, { x: 55, y: 140 }, frame), null);
});

test('사본 좌표를 화면 네모로 되돌리면 그은 자리와 같다', () => {
  assert.deepEqual(imageBoxToView({ x: 400, y: 400, width: 400, height: 400 }, frame), {
    x: 30,
    y: 67.5,
    width: 30,
    height: 30,
  });
});

test('영역은 서버 최대 개수까지만 더할 수 있다', () => {
  const box = { x: 0, y: 0, width: 1, height: 1 };
  assert.equal(canAddBox(Array(MAX_REDACTION_BOXES - 1).fill(box)), true);
  assert.equal(canAddBox(Array(MAX_REDACTION_BOXES).fill(box)), false);
});

test('가릴 곳 없음 확인은 확인 필요 사본에서만 된다', () => {
  const review = { redactable: true, derivativeStatus: 'REVIEW_REQUIRED' };
  assert.equal(canConfirmNoMasking(review), true);
  assert.equal(canConfirmNoMasking({ ...review, derivativeStatus: 'READY' }), false);
  assert.equal(canConfirmNoMasking({ ...review, redactable: false }), false);
});

test('사본 상태와 결과 안내 문구', () => {
  assert.match(reviewStatusMessage({ derivativeStatus: 'FAILED' }), /공개 리포트에서 빠져요/);
  assert.match(reviewStatusMessage({ derivativeStatus: null }), /사본이 없어요/);
  assert.match(redactionResultMessage({ publicationWithdrawn: true }, false), /공개를 내렸어요/);
  assert.match(redactionResultMessage({ publicationWithdrawn: false }, false), /다시 승인/);
  assert.match(redactionResultMessage({ publicationWithdrawn: false }, true), /확인했어요/);
});
