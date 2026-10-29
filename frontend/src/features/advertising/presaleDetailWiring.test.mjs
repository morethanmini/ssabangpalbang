import assert from 'node:assert/strict';
import test from 'node:test';
import {
  presaleImageSourceContract,
  presaleImageForwarding,
  renderPresaleLiveBranch,
  presaleCurrentGuard,
} from './testUtils/componentContracts.mjs';
test('실제 인라인/전체화면 Image는 검증된 인증 source를 사용하고 기본 이미지는 기존 URI를 사용', async () => {
  const source = await presaleImageSourceContract(),
    photo = { id: 'a', url: 'https://api.example.test/content' };
  const authenticated = {
    uri: photo.url,
    headers: { Authorization: 'Bearer test-only' },
    cache: 'reload',
  };
  assert.deepEqual(
    source(photo, () => authenticated),
    authenticated,
  );
  assert.deepEqual(source(photo, undefined), { uri: photo.url });
  assert.equal(
    source(photo, () => null),
    undefined,
  );
});
test('React 이탈 커밋 이전에도 background/화면 blur 즉시 사진·링크 권한을 닫는다', async () => {
  const factory = await presaleCurrentGuard(),
    mounted = { current: true },
    screenLive = { current: true },
    AppState = { currentState: 'active' };
  const auth = { status: 'authenticated', sessionVersion: 7, accessToken: 'test-only' },
    store = { getState: () => auth };
  const current = factory(mounted, screenLive, AppState, store, 7);
  assert.equal(current(), true);
  AppState.currentState = 'background';
  assert.equal(current(), false);
  AppState.currentState = 'active';
  screenLive.current = false;
  assert.equal(current(), false);
  screenLive.current = true;
  auth.sessionVersion = 8;
  assert.equal(current(), false);
});
test('실제 갤러리의 인라인·전체화면 중간 노드가 인증 source를 빠뜨리지 않는다', async () => {
  const resolve = () => ({ uri: 'https://api.example.test/x' }),
    forward = await presaleImageForwarding();
  const values = forward(resolve);
  assert.ok(values.length >= 5);
  assert.ok(values.every((v) => v === resolve));
});
test('실제 ID route는 검증된 LIVE에서만 기존 Scene·사진·공식 재검증 callback을 연결', async () => {
  const render = await renderPresaleLiveBranch(),
    React = { createElement: (type, props, ...children) => ({ type, props, children }) };
  const item = { campaignId: 12 },
    live = { item, serverNow: 123 },
    imageSource = () => null,
    follow = async () => {},
    back = () => {};
  const output = render(React, live, () => item, imageSource, follow, back);
  assert.equal(output.type, 'scene');
  assert.equal(output.props.item, item);
  assert.equal(output.props.imageSource, imageSource);
  assert.equal(output.props.onFollowOfficial, follow);
  assert.equal(output.props.nowMs, 123);
  assert.equal(output.props.onBack, back);
  assert.equal(
    render(React, null, () => item, imageSource, follow, back),
    null,
  );
});
