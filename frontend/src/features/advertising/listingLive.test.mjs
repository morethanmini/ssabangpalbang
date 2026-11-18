import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
import { server, json, client, waitFor, tick } from './testUtils/listingHttp.mjs';
import { InfiniteQueryObserver, QueryObserver } from '@tanstack/react-query';
import { detailContext } from './testUtils/listingFixtures.mjs';
import { liveFeed, publicItem, detailBody, photoId } from './testUtils/listingLiveFixtures.mjs';
import { listingComponent, hookState } from './testUtils/listingWiring.mjs';
const { buildListingFeedRequest, fetchListingFeed } = await loadModule('listingFeed');

// Break caught: treating a legitimate current public LIVE response as the old DISABLED-only contract.
test('승인 LIVE 매물은 정밀 금액을 보존하며 현재 단지 공개 카드만 반환한다', async (t) => {
  const origin = await server(t, (_req, res) =>
    json(
      res,
      liveFeed([
        publicItem({
          price: { saleWon: '9007199254740993', depositWon: null, monthlyRentWon: null },
        }),
      ]),
    ),
  );
  const value = await fetchListingFeed(buildListingFeedRequest(detailContext, {}, 7), (p, i) =>
    fetch(origin + p, i),
  );
  assert.equal(value.mode, 'LIVE');
  assert.equal(value.items[0].price.saleWon, '9007199254740993');
  assert.equal(value.items[0].apartmentId, 101);
  assert.equal(value.items[0].listingId, 411);
  assert.ok(Number.isFinite(value.requestStartedAt));
});
test('후속 빈 후보 페이지도 cursor가 진행하면 정상 LIVE 빈 결과로 처리한다', async (t) => {
  const origin = await server(t, (_req, res) =>
    json(res, liveFeed([], { nextCursor: 300, hasMore: true })),
  );
  const req = buildListingFeedRequest(detailContext, {}, 7, 400);
  assert.ok(req.path.endsWith('&beforeId=400'));
  const value = await fetchListingFeed(req, (p, i) => fetch(origin + p, i));
  assert.deepEqual(value.items, []);
  assert.equal(value.nextCursor, 300);
  assert.equal(value.hasMore, true);
});
test('private·다른 단지·승인 해제·수치 금액·만료·사진 URL이 섞인 LIVE는 거부한다', async (t) => {
  let body;
  const origin = await server(t, (_req, res) => json(res, body));
  for (const change of [
    { sourceEvidence: 'private' },
    { apartmentId: 102 },
    { status: 'PENDING' },
    { businessActive: false },
    { revision: 0 },
    { validUntil: '2026-10-30T00:59:59Z' },
    { price: { saleWon: 1450000000 } },
    { imageUri: 'https://example.com/a.jpg' },
  ]) {
    body = liveFeed([publicItem(change)]);
    await assert.rejects(
      fetchListingFeed(buildListingFeedRequest(detailContext, {}, 7), (p, i) =>
        fetch(origin + p, i),
      ),
    );
  }
});
test('중복·정렬 역행·커서 역행·타 문맥 LIVE는 공개 목록으로 사용하지 않는다', async (t) => {
  let body;
  const origin = await server(t, (_req, res) => json(res, body));
  for (body of [
    liveFeed([publicItem(), publicItem()]),
    liveFeed([publicItem({ listingId: 410 }), publicItem({ listingId: 411 })]),
    liveFeed([], { nextCursor: 500, hasMore: true }),
    liveFeed([publicItem()], {
      context: { placement: 'FAVORITES', bounds: null, apartmentId: null, filters: {} },
    }),
  ])
    await assert.rejects(
      fetchListingFeed(buildListingFeedRequest(detailContext, {}, 7, 500), (p, i) =>
        fetch(origin + p, i),
      ),
    );
});
test('공개 상세는 exact404와 LIVE 검수 사진을 구분하고 원본 경로를 거부한다', async (t) => {
  const live = await loadModule('listingLive');
  assert.equal(typeof live.fetchListingDetail, 'function');
  let body = detailBody(),
    status = 200;
  const origin = await server(t, (_req, res) => json(res, body, status));
  const transport = (p, i, o) => {
    assert.equal(i.credentials, 'omit');
    assert.equal(i.cache, 'no-store');
    assert.equal(o.expectedSessionVersion, 7);
    return fetch(origin + p, i);
  };
  const result = await live.fetchListingDetail(411, transport, 7);
  assert.equal(result.mode, 'LIVE');
  assert.equal(result.photos[0].id, photoId);
  for (const change of [
    { item: publicItem({ listingId: 412 }) },
    { sourceEvidence: 'private' },
    { representativePhotoId: 'wrong' },
    {
      photos: [
        {
          ...detailBody().data.photos[0],
          contentPath: `/api/v1/advertising/listings/412/photos/${photoId}/content`,
        },
      ],
    },
    {
      photos: [{ ...detailBody().data.photos[0], contentPath: 'https://example.com/original.jpg' }],
    },
    { photos: [{ ...detailBody().data.photos[0], storageKey: 'private' }] },
    { photoRevision: -1 },
  ]) {
    body = detailBody(change);
    await assert.rejects(live.fetchListingDetail(411, transport, 7));
  }
  status = 404;
  body = { success: false, code: 'LISTING_NOT_FOUND', data: null };
  assert.equal((await live.fetchListingDetail(411, transport, 7)).mode, 'UNAVAILABLE');
  body.code = 'AUTH_ACCESS_TOKEN_INVALID';
  await assert.rejects(live.fetchListingDetail(411, transport, 7));
});
test('사진 인증은 현재 상세의 정확한 https 콘텐츠 경로에만 전달한다', async () => {
  const live = await loadModule('listingLive');
  assert.equal(typeof live.listingPhotoSource, 'function');
  const value = { ...detailBody().data, mode: 'LIVE', requestStartedAt: 1000 };
  const base = 'https://ssabangpalbang.kr';
  const url = base + value.photos[0].contentPath;
  assert.deepEqual(live.listingPhotoSource(url, value, base, 'test-token', true), {
    uri: url,
    headers: { Authorization: 'Bearer test-token' },
    cache: 'reload',
  });
  for (const [uri, token, active] of [
    [url, null, true],
    [url, 'test-token', false],
    [url + '?x=1', 'test-token', true],
    ['https://other.example.com' + value.photos[0].contentPath, 'test-token', true],
  ])
    assert.equal(live.listingPhotoSource(uri, value, base, token, active), null);
  assert.equal(
    live.listingPhotoSource(url, value, 'http://ssabangpalbang.kr', 'test-token', true),
    null,
  );
  const media = live.listingDetailMedia(value, base);
  assert.deepEqual(media.photos, [{ id: photoId, url }]);
  assert.equal(JSON.stringify(media).includes('test-token'), false);
});
test('요청 시작 신선도와 서버 유효기간·현재 단지·에러가 표시를 차단한다', async () => {
  const live = await loadModule('listingLive');
  assert.equal(typeof live.currentListingFeed, 'function');
  const page = { ...liveFeed().data, requestStartedAt: 1000 };
  assert.equal(live.currentListingFeed([page], true, false, 1001, 101).items[0].listingId, 411);
  for (const [active, error, now, apt] of [
    [false, false, 1001, 101],
    [true, true, 1001, 101],
    [true, false, 31001, 101],
    [true, false, 999, 101],
    [true, false, 1001, 102],
  ])
    assert.equal(live.currentListingFeed([page], active, error, now, apt), null);
  const value = {
    ...detailBody().data,
    mode: 'LIVE',
    requestStartedAt: 1000,
    item: publicItem({ validUntil: '2026-10-30T01:00:02Z' }),
  };
  assert.equal(live.currentListingDetail(value, true, false, 2999).item.listingId, 411);
  assert.equal(live.currentListingDetail(value, true, false, 3000), null);
  assert.equal(
    live.currentListingDetail({ ...value, mode: 'UNAVAILABLE' }, true, false, 1001),
    null,
  );
  const { normalizeListingCard } = await loadModule('listingModel');
  assert.equal(normalizeListingCard(live.listingCardForDisplay(value.item)).listingId, 411);
});
function watch(t, c, options, Detail = false) {
  const observer = Detail ? new QueryObserver(c, options) : new InfiniteQueryObserver(c, options);
  const stop = observer.subscribe(() => {});
  t.after(stop);
  return observer;
}
test('실제 목록 hook의 재시도는 최초503 이후 같은 화면에서 LIVE를 복구하며 비활성에서는 요청하지 않는다', async (t) => {
  const create = await listingComponent('../useListingFeedStatus.ts', 'useListingFeedStatus', [
    'useAuthStore',
    'canRequestListingFeed',
    'isCoreTrack',
    'buildListingFeedRequest',
    'useId',
    'useState',
    'useCallback',
    'useEffect',
    'useInfiniteQuery',
    'listingLiveQueryOptions',
    'authenticatedFetch',
    'currentListingFeed',
    'listingCardForDisplay',
  ]);
  let fail = true,
    requests = 0;
  const origin = await server(t, (_req, res) => {
    requests++;
    if (fail) json(res, { success: false, code: 'SYSTEM_ERROR', data: null }, 503);
    else json(res, liveFeed());
  });
  const hooks = hookState(),
    c = client(t);
  let observer;
  const hook = create({
    ...(await loadModule('listingFeed')),
    ...(await loadModule('listingFeedQuery')),
    ...(await loadModule('listingLive')),
    ...hooks,
    isCoreTrack: false,
    useAuthStore: (select) =>
      select({ status: 'authenticated', accessToken: 'fixture', sessionVersion: 7 }),
    useId: () => 'retry-epoch',
    useCallback: (fn) => fn,
    useEffect: () => {},
    authenticatedFetch: (p, i) => fetch(origin + p, i),
    useInfiniteQuery: (options) => {
      if (!observer) {
        observer = watch(t, c, options);
      } else observer.setOptions(options);
      return observer.getCurrentResult();
    },
  });
  const draw = (active = true) => {
    hooks.begin();
    return hook(detailContext, {}, active);
  };
  draw();
  await waitFor(observer, (r) => r.isError);
  let result = draw();
  assert.equal(result.mode, 'ERROR');
  assert.equal(typeof result.retry, 'function');
  fail = false;
  result.retry();
  await waitFor(observer, (r) => r.isSuccess);
  result = draw();
  assert.equal(result.mode, 'READY');
  assert.equal(result.items[0].listingId, 411);
  assert.equal(requests, 2);
  result = draw(false);
  result.retry();
  await tick();
  assert.equal(requests, 2);
});
test('실제 무한 Query는 빈 페이지 다음 cursor를 조회하고 매물을 순서대로 연결한다', async (t) => {
  const { listingLiveQueryOptions } = await loadModule('listingFeedQuery');
  assert.equal(typeof listingLiveQueryOptions, 'function');
  const urls = [];
  const origin = await server(t, (req, res) => {
    urls.push(req.url);
    if (!req.url.includes('beforeId=')) json(res, liveFeed([], { nextCursor: 400, hasMore: true }));
    else if (req.url.includes('beforeId=400'))
      json(res, liveFeed([publicItem({ listingId: 380 })], { nextCursor: 350, hasMore: true }));
    else json(res, liveFeed([publicItem({ listingId: 300 })]));
  });
  const o = watch(
    t,
    client(t),
    listingLiveQueryOptions(buildListingFeedRequest(detailContext, {}, 7), (p, i) =>
      fetch(origin + p, i),
    ),
  );
  await waitFor(o, (r) => r.isSuccess);
  assert.equal(o.getCurrentResult().hasNextPage, true);
  await o.fetchNextPage();
  await o.fetchNextPage();
  const { currentListingFeed } = await loadModule('listingLive');
  const result = currentListingFeed(o.getCurrentResult().data.pages, true, false, Date.now(), 101);
  assert.deepEqual(
    result.items.map((i) => i.listingId),
    [380, 300],
  );
  assert.equal(o.getCurrentResult().hasNextPage, false);
  assert.deepEqual(
    urls.map((url) => new URL(url, 'http://fixture').searchParams.get('beforeId')),
    [null, '400', '350'],
  );
});
test('실제 Query의 새 세션·활성 회차는 이전 응답을 취소하고 재조회 실패 시 성공 캐시를 표시하지 않는다', async (t) => {
  const { listingLiveQueryOptions } = await loadModule('listingFeedQuery');
  assert.equal(typeof listingLiveQueryOptions, 'function');
  let started,
    release,
    fail = false,
    aborted = false;
  const firstStarted = new Promise((r) => (started = r)),
    gate = new Promise((r) => (release = r));
  t.after(() => release());
  const origin = await server(t, async (req, res) => {
    if (req.url.includes('apartmentId=101')) {
      started();
      await gate;
      json(res, liveFeed());
    } else if (fail) json(res, { success: false, code: 'SYSTEM_ERROR', data: null }, 503);
    else
      json(
        res,
        liveFeed([publicItem({ apartmentId: 102 })], {
          context: { placement: 'DETAIL', apartmentId: 102, bounds: null, filters: {} },
        }),
      );
  });
  const transport = (p, i) => {
    if (p.includes('apartmentId=101')) i.signal.addEventListener('abort', () => (aborted = true));
    return fetch(origin + p, i);
  };
  const old = buildListingFeedRequest(detailContext, {}, 7);
  old.queryKey = [...old.queryKey, 'activation-a'];
  const next = buildListingFeedRequest({ placement: 'DETAIL', apartmentId: 102 }, {}, 8);
  next.queryKey = [...next.queryKey, 'activation-b'];
  const c = client(t),
    o = watch(t, c, listingLiveQueryOptions(old, transport));
  await firstStarted;
  o.setOptions(listingLiveQueryOptions(next, transport));
  const r = await waitFor(o, (v) => v.isSuccess);
  assert.equal(r.data.pages[0].items[0].apartmentId, 102);
  assert.equal(aborted, true);
  release();
  await tick();
  assert.equal(c.getQueryData(old.queryKey), undefined);
  fail = true;
  await o.refetch();
  const { currentListingFeed } = await loadModule('listingLive');
  assert.equal(
    currentListingFeed(
      o.getCurrentResult().data?.pages,
      true,
      o.getCurrentResult().isError,
      Date.now(),
      102,
    ),
    null,
  );
});
test('상세 Query도 같은 ID 재진입 회차에서는 이전 성공 프레임을 전달하지 않는다', async (t) => {
  const { listingDetailQueryOptions } = await loadModule('listingFeedQuery');
  assert.equal(typeof listingDetailQueryOptions, 'function');
  let release,
    slow = false;
  const gate = new Promise((r) => (release = r));
  t.after(() => release());
  const origin = await server(t, async (_req, res) => {
    if (slow) await gate;
    json(res, detailBody());
  });
  const transport = (p, i) => fetch(origin + p, i),
    c = client(t);
  const request = (epoch) => ({
    listingId: 411,
    sessionVersion: 7,
    queryKey: ['advertising', 'listing-detail', 7, 411, epoch],
  });
  const o = watch(t, c, listingDetailQueryOptions(request('a'), transport), true);
  await waitFor(o, (r) => r.isSuccess);
  slow = true;
  o.setOptions(listingDetailQueryOptions(request('b'), transport));
  assert.equal(o.getCurrentResult().data, undefined);
  release();
  await waitFor(o, (r) => r.isSuccess);
});
