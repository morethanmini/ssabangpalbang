import assert from 'node:assert/strict';
import test from 'node:test';
import { AbortController as NativeAbortController } from 'abort-controller';
import { loadModule } from './testUtils/loadModule.mjs';

const feed = await loadModule('presaleFeed');
const bounds = { ne: [127.03, 37.55], sw: [127, 37.53] };
const request = () => feed.buildPresaleFeedRequest({ placement: 'map', bounds }, 9);
const envelope = (overrides = {}) => ({
  success: true,
  code: 'CAMPAIGN_FEED_SUCCESS',
  message: '현재 앱 광고 노출은 비활성 상태입니다.',
  data: {
    mode: 'DISABLED',
    displayEnabled: false,
    asOf: '2026-10-24T01:00:00Z',
    items: [],
    nextCursor: null,
    hasMore: false,
    policy: { maxCount: null, minRepeatMs: null, listGap: null },
    ...overrides,
  },
});
const response = (body = envelope(), status = 200) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

test('core·비인증·화면 비활성·상세 문맥에서는 앱 피드를 요청할 수 없다', () => {
  const allowed = { core: false, authenticated: true, enabled: true, placement: 'map' };
  assert.equal(feed.canRequestPresaleFeed(allowed), true);
  assert.equal(feed.canRequestPresaleFeed({ ...allowed, placement: 'list' }), true);
  for (const change of [
    { core: true },
    { authenticated: false },
    { enabled: false },
    { placement: 'detail' },
    { placement: 'MAP' },
  ]) {
    assert.equal(feed.canRequestPresaleFeed({ ...allowed, ...change }), false);
  }
});

test('요청은 화면 bounds만 전송하며 token·찜·개인화·기기 위치는 버린다', () => {
  const result = feed.buildPresaleFeedRequest(
    {
      placement: 'map',
      bounds,
      token: 'never-send',
      deviceLocation: [128, 36],
      favoriteApartmentIds: [1],
      personalization: true,
      districtCode: '11680',
    },
    9,
  );
  assert.deepEqual(result, {
    path: '/api/v1/advertising/presale-campaigns?placement=MAP&west=127&south=37.53&east=127.03&north=37.55&size=20',
    queryKey: ['advertising', 'presale', 9, 'map', 127, 37.53, 127.03, 37.55],
    sessionVersion: 9,
  });
  assert.equal(
    feed.buildPresaleFeedRequest({ placement: 'list', bounds }, 9).path.includes('placement=LIST'),
    true,
  );
});

test('bounds 누락·역전·범위 초과·NaN·잘못된 세션은 요청을 만들지 않는다', () => {
  for (const context of [
    { placement: 'map' },
    { placement: 'detail', apartmentId: 1, districtCode: '11680' },
    { placement: 'map', bounds: { ne: [127, 37.53], sw: [127.03, 37.55] } },
    { placement: 'list', bounds: { ne: [181, 37.55], sw: [127, 37.53] } },
    { placement: 'map', bounds: { ne: [127.03, NaN], sw: [127, 37.53] } },
    { placement: 'map', bounds: { ne: [127.03, 37.55, 3], sw: [127, 37.53] } },
  ])
    assert.equal(feed.buildPresaleFeedRequest(context, 9), null);
  for (const version of [-1, NaN, 0.5])
    assert.equal(feed.buildPresaleFeedRequest({ placement: 'map', bounds }, version), null);
});

test('정상 비활성 응답은 허용 필드만 새로 반환한다', async () => {
  const result = await feed.fetchPresaleFeed(request(), async () =>
    response(
      envelope({
        internalContact: 'private',
        materialReference: 'private',
      }),
    ),
  );
  assert.deepEqual(result, {
    mode: 'DISABLED',
    displayEnabled: false,
    asOf: '2026-10-24T01:00:00Z',
    items: [],
    nextCursor: null,
    hasMore: false,
    policy: { maxCount: null, minRepeatMs: null, listGap: null },
  });
  assert.equal(JSON.stringify(result).includes('private'), false);
});

test('인증 transport에 no-store·쿠키 제외·세션 버전·동일 취소 signal을 전달한다', async () => {
  const controller = new AbortController();
  const calls = [];
  await feed.fetchPresaleFeed(
    request(),
    async (...args) => {
      calls.push(args);
      return response();
    },
    controller.signal,
  );
  assert.equal(calls.length, 1);
  assert.equal(
    calls[0][0],
    '/api/v1/advertising/presale-campaigns?placement=MAP&west=127&south=37.53&east=127.03&north=37.55&size=20',
  );
  assert.deepEqual(calls[0][1], {
    method: 'GET',
    headers: { Accept: 'application/json' },
    cache: 'no-store',
    credentials: 'omit',
    signal: controller.signal,
  });
  assert.deepEqual(calls[0][2], { expectedSessionVersion: 9 });
});

test('관리자 preview·활성 광고·후속 커서·미정 아닌 정책은 성공으로 취급하지 않는다', async () => {
  for (const invalid of [
    { mode: 'ADMIN_PREVIEW' },
    { mode: 'ENABLED' },
    { displayEnabled: true },
    { items: [{ id: 'private-ad' }] },
    { nextCursor: 12 },
    { hasMore: true },
    { policy: { maxCount: 3, minRepeatMs: null, listGap: null } },
    { policy: { maxCount: null, minRepeatMs: 0, listGap: null } },
    { policy: { maxCount: null, minRepeatMs: null, listGap: 4 } },
    { asOf: 'broken' },
    { asOf: null },
    { policy: null },
    { items: null },
    { hasMore: undefined },
  ])
    await assert.rejects(
      feed.fetchPresaleFeed(request(), async () => response(envelope(invalid))),
      { message: '광고 조회 응답을 확인하지 못했습니다.' },
    );
});

test('HTTP 실패·오류 envelope·본문 누락·HTML 오류의 원문을 노출하지 않는다', async () => {
  for (const invalid of [
    response({ ...envelope(), message: 'secret', success: false }),
    response({ ...envelope(), code: 'CAMPAIGN_PREVIEW_SUCCESS' }),
    response({ ...envelope(), data: null }),
    response(null),
    response({ message: 'secret' }, 403),
    response(envelope(), 500),
    new Response('<html>secret</html>', { status: 200 }),
  ])
    await assert.rejects(
      feed.fetchPresaleFeed(request(), async () => invalid),
      { message: '광고 조회 응답을 확인하지 못했습니다.' },
    );
});

test('이미 취소된 요청은 전송하지 않고 전송/본문 처리 중 취소도 전파한다', async () => {
  const controller = new AbortController();
  controller.abort();
  let sent = false;
  await assert.rejects(
    feed.fetchPresaleFeed(
      request(),
      async () => {
        sent = true;
        return response();
      },
      controller.signal,
    ),
    { name: 'AbortError' },
  );
  assert.equal(sent, false);
  const during = new AbortController();
  await assert.rejects(
    feed.fetchPresaleFeed(
      request(),
      async () => {
        during.abort();
        return response();
      },
      during.signal,
    ),
    { name: 'AbortError' },
  );
});

test('인증 세션 변경·네트워크 오류를 숨기거나 다른 경로로 재시도하지 않는다', async () => {
  for (const error of [
    new Error('network'),
    Object.assign(new Error('changed'), { name: 'AuthSessionChangedError' }),
  ]) {
    let count = 0;
    await assert.rejects(
      feed.fetchPresaleFeed(request(), async () => {
        count++;
        throw error;
      }),
      (actual) => actual === error,
    );
    assert.equal(count, 1);
  }
});

test('React Native AbortSignal의 throwIfAborted 부재에도 정상 조회·취소가 동작한다', async () => {
  const native = new NativeAbortController();
  assert.equal(native.signal.throwIfAborted, undefined);
  const result = await feed.fetchPresaleFeed(request(), async () => response(), native.signal);
  assert.deepEqual(result.items, []);
  native.abort();
  let sent = false;
  await assert.rejects(feed.fetchPresaleFeed(request(), async () => {
    sent = true; return response();
  }, native.signal), { name: 'AbortError' });
  assert.equal(sent, false);
  const during = new NativeAbortController();
  await assert.rejects(feed.fetchPresaleFeed(request(), async () => {
    during.abort(); return response();
  }, during.signal), { name: 'AbortError' });
});
