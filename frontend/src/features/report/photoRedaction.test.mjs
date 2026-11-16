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
  releasableBoxes,
  releaseSheetAction,
  touchTarget,
  releaseResultMessage,
  reviewStatusMessage,
  toImageBox,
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
  assert.match(redactionResultMessage({ publicationWithdrawn: false }, false), /새 사본이 들어가요/);
  assert.match(redactionResultMessage({ publicationWithdrawn: false }, true), /확인했어요/);
});

test('가리기 취소는 사본을 볼 수 있을 때 releasable 상자만 고를 수 있다', () => {
  const review = {
    redactable: true,
    copyUrl: 'https://copy',
    detectedBoxes: [
      { kind: 'FACE', index: 0, box: [10, 10, 30, 20], releasable: true },
      { kind: 'FACE', index: 1, box: [50, 10, 30, 20], releasable: false },
      { kind: 'PLATE', index: 0, box: [1, 2, 0, 4], releasable: true },
    ],
  };
  assert.deepEqual(releasableBoxes(review).map((box) => `${box.kind}:${box.index}`), ['FACE:0']);
  assert.deepEqual(releasableBoxes({ ...review, copyUrl: null }), []);
  assert.deepEqual(releasableBoxes({ redactable: true, copyUrl: 'x' }), []);
  assert.deepEqual(toImageBox([1, 2, 3, 4]), { x: 1, y: 2, width: 3, height: 4 });
  assert.equal(toImageBox([1, 2, 3]), null);
});

test('가리기 취소 시트 사진은 줄여 불러오지 않아 점선 상자가 사본 픽셀과 맞다', async () => {
  const { readFileSync } = await import('node:fs');
  const source = readFileSync(new URL('./PhotoReleaseSheet.tsx', import.meta.url), 'utf8');
  assert.match(source, /allowDownscaling=\{false\}/);
});

test('가리기 취소 결과 문구', () => {
  const result = (released) => ({ kind: 'FACE', box: [0, 0, 1, 1], released, reason: null });
  assert.equal(releaseResultMessage(null), null);
  assert.match(releaseResultMessage({ pending: true, failed: false, results: [] }), /다시 보이게 하는 중/);
  assert.match(releaseResultMessage({ pending: false, failed: true, results: [] }), /원래대로 가려 두었어요/);
  assert.match(releaseResultMessage({ pending: false, failed: false, results: [result(true)] }), /1곳을 다시 보이게 했어요/);
  assert.match(releaseResultMessage({ pending: false, failed: false, results: [result(false)] }), /그대로 가려 두었어요/);
  assert.match(
    releaseResultMessage({ pending: false, failed: false, results: [result(true), result(false)] }),
    /1곳은 다시 보이게 했고, 1곳은/,
  );
});

test('가림 편집 사진은 줄여 불러오지 않아 onLoad 크기가 사본 실제 픽셀이다', async () => {
  // 줄여 불러오면 onLoad 가 줄어든 비트맵 크기(예: 731x975)를 줘서 고른 네모가
  // 실제 사본(1600x2133)에서 절반 크기·엉뚱한 위치에 칠해졌다(11-10 운영 확인).
  const { readFileSync } = await import('node:fs');
  const source = readFileSync(
    new URL('../../../app/(app)/report/[reportId]/photo/[fieldRecordId].tsx', import.meta.url),
    'utf8',
  );
  assert.match(source, /allowDownscaling=\{false\}/);
  assert.match(source, /setNatural\(\{ width: event\.source\.width, height: event\.source\.height \}\)/);
});

test('작은 상자는 가운데를 두고 누르기 쉬운 크기까지 넓힌다', () => {
  assert.deepEqual(touchTarget({ x: 100, y: 50, width: 10, height: 20 }), { x: 83, y: 38, width: 44, height: 44 });
  assert.deepEqual(touchTarget({ x: 0, y: 0, width: 80, height: 60 }), { x: 0, y: 0, width: 80, height: 60 });
});

test('가림 조정 주 버튼: 고른 곳이 있으면 보이게 하기, 없으면 확인한 사본을 그대로 승인', () => {
  const review = { derivativeId: 7, derivativeStatus: 'READY', copyUrl: 'https://copy' };
  const base = { picks: 0, review, copyLoaded: true, canApprove: true };
  assert.equal(releaseSheetAction({ ...base, picks: 2 }), 'release');
  assert.equal(releaseSheetAction(base), 'approve');
  // 확인 필요 사본도 스터디장이 보고 잘 가려졌다고 확인할 수 있다.
  assert.equal(
    releaseSheetAction({ ...base, review: { ...review, derivativeStatus: 'REVIEW_REQUIRED' } }),
    'approve',
  );
  // 사본을 다 불러와 보기 전, 승인할 수 없는 화면, 처리 중 사본은 승인하지 않는다.
  assert.equal(releaseSheetAction({ ...base, copyLoaded: false }), 'none');
  assert.equal(releaseSheetAction({ ...base, canApprove: false }), 'none');
  assert.equal(releaseSheetAction({ ...base, review: { ...review, derivativeStatus: 'PENDING' } }), 'none');
  assert.equal(releaseSheetAction({ ...base, review: { ...review, copyUrl: null } }), 'none');
  assert.equal(releaseSheetAction({ ...base, review: null }), 'none');
});
