import assert from 'node:assert/strict';
import { test } from 'node:test';
import { checkPhotosBeforeContinue } from './photoPreapprovalGate.ts';

test('정할 사진이 없고 기록 공개에 이미 동의했을 때만 선택 화면을 생략한다', async () => {
  const calls = [];
  await checkPhotosBeforeContinue({
    load: async () => ({ sessionId: 1, photos: [], publicationConsented: true }),
    review: () => calls.push('review'),
    continueVisit: () => calls.push('finish'),
  });
  assert.deepEqual(calls, ['finish']);
});

test('사진이 없어도 기록 공개에 아직 동의하지 않았으면 선택 화면을 연다', async () => {
  const calls = [];
  await checkPhotosBeforeContinue({
    load: async () => ({ sessionId: 1, photos: [], publicationConsented: false }),
    review: () => calls.push('review'),
    continueVisit: () => calls.push('finish'),
  });
  assert.deepEqual(calls, ['review']);
});

test('사진이 있으면 종료 API를 진행하지 않고 선택 화면을 연다', async () => {
  const calls = [];
  await checkPhotosBeforeContinue({
    load: async () => ({ sessionId: 1, photos: [{ fieldRecordId: 12 }] }),
    review: () => calls.push('review'),
    continueVisit: () => calls.push('finish'),
  });
  assert.deepEqual(calls, ['review']);
});

test('네트워크·권한·응답 오류이면 종료하지 않고 재시도 화면을 연다', async () => {
  for (const error of [new Error('offline'), new Error('403'), new SyntaxError('invalid JSON')]) {
    const calls = [];
    await checkPhotosBeforeContinue({
      load: async () => {
        throw error;
      },
      review: () => calls.push('review'),
      continueVisit: () => calls.push('finish'),
    });
    assert.deepEqual(calls, ['review']);
  }
});

test('조회가 끝나기 전에는 종료도 선택 확정도 하지 않는다', async () => {
  let resolve;
  const calls = [];
  const checking = checkPhotosBeforeContinue({
    load: () =>
      new Promise((done) => {
        resolve = done;
      }),
    review: () => calls.push('review'),
    continueVisit: () => calls.push('finish'),
  });
  assert.deepEqual(calls, []);
  resolve({ sessionId: 1, photos: [], publicationConsented: true });
  await checking;
  assert.deepEqual(calls, ['finish']);
});

test('성공 응답이라도 사진 목록이 누락되면 종료하지 않는다', async () => {
  for (const response of [null, undefined, {}, { sessionId: 1, photos: null }]) {
    const calls = [];
    await checkPhotosBeforeContinue({
      load: async () => response,
      review: () => calls.push('review'),
      continueVisit: () => calls.push('finish'),
    });
    assert.deepEqual(calls, ['review']);
  }
});
