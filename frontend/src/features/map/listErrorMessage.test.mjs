import assert from 'node:assert/strict';
import { test } from 'node:test';

import { NETWORK_ERROR_MESSAGE, toListErrorMessage } from './listErrorMessage.ts';

test('네트워크가 끊겼을 때 fetch 원문 대신 연결 안내를 보여 준다', () => {
  for (const error of [
    new Error('fetch failed: java.net.UnknownHostException: Unable to resolve host "k15f104.p.ssafy.io"'),
    new TypeError('Network request failed'),
    new Error('java.net.SocketTimeoutException: timeout'),
  ]) {
    assert.equal(toListErrorMessage(error), NETWORK_ERROR_MESSAGE, error.message);
  }
});

test('요청 시간 초과(FetchTimeoutError)도 연결 안내로 바꾼다', () => {
  const error = new Error('요청 시간이 10000ms를 초과했습니다.');
  error.name = 'FetchTimeoutError';
  assert.equal(toListErrorMessage(error), NETWORK_ERROR_MESSAGE);
});

test('서버가 보낸 안내 문구는 그대로 보여 준다', () => {
  const message = '조회 영역이 너무 넓습니다. 지도를 확대해 주세요.';
  assert.equal(toListErrorMessage(new Error(message)), message);
});

test('문구가 없거나 Error 가 아니면 화면 기본 문구를 쓰도록 null 을 돌려준다', () => {
  assert.equal(toListErrorMessage(new Error('')), null);
  assert.equal(toListErrorMessage('oops'), null);
  assert.equal(toListErrorMessage(undefined), null);
});
