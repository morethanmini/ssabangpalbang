import assert from 'node:assert/strict';
import { test } from 'node:test';

import { locationPermissionMessage } from './locationPermissionCopy.ts';

test('gps 안내는 임장 중 경로 기록과 서버 미전송을 알린다', () => {
  const message = locationPermissionMessage('gps');

  assert.match(message, /이동 경로를 기록/);
  assert.match(message, /임장 기록 중/);
  assert.match(message, /서버로 보내지 않아요/);
});

test('iOS gps 안내는 없는 알림 대신 위치 사용 표시를 말한다', () => {
  const message = locationPermissionMessage('gps', 'ios');

  assert.match(message, /이동 경로를 기록/);
  assert.match(message, /위치 사용 표시/);
  assert.doesNotMatch(message, /임장 기록 중/);
  assert.match(message, /서버로 보내지 않아요/);
});

test('core 안내는 경로 기록을 말하지 않는다', () => {
  const message = locationPermissionMessage('core');

  assert.match(message, /지도에 표시/);
  assert.doesNotMatch(message, /경로/);
});

test('어느 트랙도 실제 동작과 다른 "저장하지 않아요"를 쓰지 않는다', () => {
  for (const track of ['gps', 'core']) {
    assert.doesNotMatch(locationPermissionMessage(track), /저장하지 않아요/, track);
  }
});
