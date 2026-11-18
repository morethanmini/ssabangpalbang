import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
const { listingPreviewAvailable, listingRouteDescriptor, listingSectionState } =
  await loadModule('listingAccess');
test('개발 플래그와 무관하게 release/core에서는 예시 화면을 허용하지 않는다', () => {
  assert.equal(listingPreviewAvailable(true, false), true);
  for (const [dev, core] of [
    [false, false],
    [true, true],
    [false, true],
    ['true', false],
  ])
    assert.equal(listingPreviewAvailable(dev, core), false);
});
test('추측한 ID도 앱 상세 요청일 뿐 예시로 폴백하지 않으며 core·무로그인은 요청하지 않는다', () => {
  const base = { rawId: '411', core: false, authenticated: true, enabled: true, sessionVersion: 7 };
  assert.deepEqual(listingRouteDescriptor(base), {
    kind: 'REQUEST',
    listingId: 411,
    queryKey: ['advertising', 'listing-detail', 7, 411],
  });
  assert.equal(listingRouteDescriptor({ ...base, core: true }).kind, 'CORE_BLOCKED');
  assert.equal(listingRouteDescriptor({ ...base, authenticated: false }).kind, 'AUTH_REQUIRED');
  assert.equal(listingRouteDescriptor({ ...base, enabled: false }).kind, 'INACTIVE');
  for (const rawId of ['0', '-1', '01', '9007199254740992', 'word', ['411', '412'], undefined])
    assert.equal(listingRouteDescriptor({ ...base, rawId }).kind, 'INVALID');
});
test('비노출은 빈 결과가 아니며 로딩과 실패를 성공 목록으로 꾸미지 않는다', () => {
  assert.equal(listingSectionState('DISABLED', 0), 'HIDDEN');
  assert.equal(listingSectionState('DISABLED', 2), 'HIDDEN');
  assert.equal(listingSectionState('READY', 0), 'EMPTY');
  assert.equal(listingSectionState('READY', 2), 'READY');
  assert.equal(listingSectionState('LOADING', 0), 'LOADING');
  assert.equal(listingSectionState('ERROR', 0), 'ERROR');
  assert.equal(listingSectionState('ADMIN_PREVIEW', 2), 'HIDDEN');
});
test('지도·목록·찜의 매물 영역은 데이터 유무·로딩·오류에 관계없이 숨긴다', () => {
  for (const placement of ['MAP', 'LIST', 'FAVORITES'])
    for (const mode of ['READY', 'LOADING', 'ERROR', 'DISABLED'])
      for (const count of [0, 2])
        assert.equal(listingSectionState(mode, count, placement), 'HIDDEN');
});
