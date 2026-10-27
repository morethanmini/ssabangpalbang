import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
import { detailContext, feedBody, viewport } from './testUtils/listingFixtures.mjs';
import { server, json, client, observe, waitFor, tick } from './testUtils/listingHttp.mjs';
import { apartmentFavoriteSuccessFactory } from './testUtils/componentContracts.mjs';
const { buildListingFeedRequest, canRequestListingFeed } = await loadModule('listingFeed');
const { listingFeedQueryOptions } = await loadModule('listingFeedQuery');
const descriptor = (context = detailContext, version = 7) =>
  buildListingFeedRequest(context, {}, version);

test('실제 단지 찜 추가·해제 콜백은 상세 캐시만 갱신하고 매물 캐시·요청을 건드리지 않는다', async (t) => {
  let sent = 0;
  const origin = await server(t, (_req, res) => {
    sent++;
    json(res, feedBody());
  });
  const c = client(t);
  const d = descriptor();
  const options = listingFeedQueryOptions(d, (path, init) => fetch(origin + path, init));
  const observer = observe(t, c, options);
  await waitFor(observer, (result) => result.isSuccess);
  const before = c.getQueryData(d.queryKey);
  const success = (await apartmentFavoriteSuccessFactory())(c, 101);
  c.setQueryData(['apartment', 101], { id: 101, favoritedByMe: false });
  for (const favoritedByMe of [true, false]) {
    success({ favoritedByMe });
    assert.equal(c.getQueryData(['apartment', 101]).favoritedByMe, favoritedByMe);
    assert.equal(c.getQueryState(d.queryKey).isInvalidated, false);
    assert.equal(c.getQueryData(d.queryKey), before);
  }
  observer.setOptions({ ...options, enabled: false });
  observe(t, c, options);
  await tick();
  assert.equal(sent, 1);
});

test('지도·지도 목록·찜·core·로그아웃·비활성에서는 observer가 있어도 매물을 요청하지 않는다', async (t) => {
  let sent = 0;
  const origin = await server(t, (_req, res) => {
    sent++;
    json(res, feedBody());
  });
  const c = client(t);
  const base = { core: false, authenticated: true, enabled: true, context: detailContext };
  for (const change of [
    { core: true },
    { authenticated: false },
    { enabled: false },
    { context: null },
    { context: { placement: 'MAP', bounds: viewport } },
    { context: { placement: 'LIST', bounds: viewport } },
    { context: { placement: 'FAVORITES' }, favoriteCount: 0 },
    { context: { placement: 'FAVORITES' }, favoriteCount: 1 },
    { context: { placement: 'FAVORITES' }, favoriteCount: 500 },
    { context: { placement: 'FAVORITES' } },
  ]) {
    const flags = { ...base, ...change };
    const d = canRequestListingFeed(flags) ? descriptor(flags.context) : null;
    const o = observe(
      t,
      c,
      listingFeedQueryOptions(d, (path, init) => fetch(origin + path, init)),
    );
    assert.equal(o.getCurrentResult().fetchStatus, 'idle');
  }
  await tick();
  assert.equal(sent, 0);
});
test('401은 자동 재시도하거나 빈 목록 성공으로 바꾸지 않는다', async (t) => {
  let sent = 0;
  const origin = await server(t, (_req, res) => {
    sent++;
    json(res, { success: false, code: 'AUTH_ACCESS_TOKEN_INVALID', data: null }, 401);
  });
  const o = observe(
    t,
    client(t),
    listingFeedQueryOptions(descriptor(), (path, init) => fetch(origin + path, init)),
  );
  const result = await waitFor(o, (r) => r.status === 'error');
  assert.equal(result.data, undefined);
  assert.equal(sent, 1);
});
test('다른 세션·단지로 전환하면 실제 전송 신호를 취소하고 지연 응답이 새 문맥을 덮지 않는다', async (t) => {
  let started;
  const oldStarted = new Promise((resolve) => (started = resolve));
  let release;
  const gate = new Promise((resolve) => (release = resolve));
  t.after(() => release());
  let oldAborted = false;
  const origin = await server(t, async (req, res) => {
    if (req.url.includes('apartmentId=101')) {
      started();
      await gate;
      json(res, feedBody(101, '2026-10-26T01:00:00Z'));
    } else json(res, feedBody(102, '2026-10-26T02:00:00Z'));
  });
  const transport = (path, init) => {
    if (path.includes('apartmentId=101'))
      init.signal.addEventListener('abort', () => (oldAborted = true));
    return fetch(origin + path, init);
  };
  const c = client(t),
    old = descriptor(),
    next = descriptor({ placement: 'DETAIL', apartmentId: 102 }, 8);
  const o = observe(t, c, listingFeedQueryOptions(old, transport));
  await oldStarted;
  o.setOptions(listingFeedQueryOptions(next, transport));
  const result = await waitFor(o, (r) => r.status === 'success');
  assert.equal(result.data.context.apartmentId, 102);
  assert.equal(oldAborted, true);
  release();
  await tick();
  assert.equal(o.getCurrentResult().data.context.apartmentId, 102);
  assert.equal(c.getQueryData(old.queryKey), undefined);
});
test('viewport와 모든 필터가 다른 요청은 공유 캐시를 사용하지 않는다', () => {
  const a = buildListingFeedRequest(
    { placement: 'MAP', bounds: viewport },
    { tradeType: 'SALE', minSaleWon: '1' },
    7,
  );
  for (const b of [
    buildListingFeedRequest(
      { placement: 'LIST', bounds: viewport },
      { tradeType: 'SALE', minSaleWon: '1' },
      7,
    ),
    buildListingFeedRequest(
      { placement: 'MAP', bounds: { ...viewport, ne: [127.04, 37.55] } },
      { tradeType: 'SALE', minSaleWon: '1' },
      7,
    ),
    buildListingFeedRequest(
      { placement: 'MAP', bounds: viewport },
      { tradeType: 'SALE', minSaleWon: '2' },
      7,
    ),
  ])
    assert.notDeepEqual(a.queryKey, b.queryKey);
});

test('같은 단지에서 세션만 바뀌어도 이전 요청을 취소하고 늦은 응답을 새 세션에 노출하지 않는다', async (t) => {
  let started, release;
  const oldStarted = new Promise((resolve) => (started = resolve));
  const gate = new Promise((resolve) => (release = resolve));
  t.after(() => release());
  let calls = 0,
    oldAborted = false;
  const versions = [];
  const origin = await server(t, async (_req, res) => {
    calls++;
    if (calls === 1) {
      started();
      await gate;
      json(res, feedBody(101, '2026-10-26T01:00:00Z'));
    } else json(res, feedBody(101, '2026-10-26T02:00:00Z'));
  });
  const transport = (path, init, session) => {
    versions.push(session.expectedSessionVersion);
    if (versions.length === 1) init.signal.addEventListener('abort', () => (oldAborted = true));
    return fetch(origin + path, init);
  };
  const c = client(t),
    old = descriptor(detailContext, 7),
    next = descriptor(detailContext, 8);
  const o = observe(t, c, listingFeedQueryOptions(old, transport));
  await oldStarted;
  o.setOptions(listingFeedQueryOptions(next, transport));
  const result = await waitFor(o, (r) => r.status === 'success');
  assert.deepEqual(versions, [7, 8]);
  assert.equal(oldAborted, true);
  assert.equal(result.data.asOf, '2026-10-26T02:00:00Z');
  release();
  await tick();
  assert.equal(o.getCurrentResult().data.asOf, '2026-10-26T02:00:00Z');
  assert.equal(c.getQueryData(old.queryKey), undefined);
});
test('찜한 단지가 없어도 단지 상세의 매물 비노출 계약은 정상 조회한다', async (t) => {
  let count = 0;
  const origin = await server(t, (req, res) => {
    count++;
    assert.equal(req.url, '/api/v1/advertising/listings?placement=DETAIL&apartmentId=101&size=20');
    json(res, feedBody());
  });
  assert.equal(
    canRequestListingFeed({
      core: false,
      authenticated: true,
      enabled: true,
      context: detailContext,
      favoriteCount: 0,
    }),
    true,
  );
  const o = observe(
    t,
    client(t),
    listingFeedQueryOptions(descriptor(), (path, init) => fetch(origin + path, init)),
  );
  const result = await waitFor(o, (r) => r.status === 'success');
  assert.equal(result.data.mode, 'DISABLED');
  assert.deepEqual(result.data.items, []);
  assert.equal(result.data.context.apartmentId, 101);
  assert.equal(count, 1);
});
