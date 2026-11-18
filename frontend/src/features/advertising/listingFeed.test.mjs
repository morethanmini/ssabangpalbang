import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
import { detailContext, viewport, feedBody } from './testUtils/listingFixtures.mjs';
import { server, json } from './testUtils/listingHttp.mjs';
const { buildListingFeedRequest, fetchListingFeed, fetchListingDetailStatus } =
  await loadModule('listingFeed');

test('조회 URL은 화면 문맥과 정규화 필터만 전송하고 키에 세션·전체 필터를 반영한다', () => {
  const request = buildListingFeedRequest(
    detailContext,
    { tradeType: 'SALE', minSaleWon: '9007199254740993', minAreaM2: '84.00' },
    7,
  );
  assert.equal(
    request.path,
    '/api/v1/advertising/listings?placement=DETAIL&apartmentId=101&tradeType=SALE&minSaleWon=9007199254740993&minAreaM2=84&size=20',
  );
  assert.equal(
    buildListingFeedRequest({ placement: 'FAVORITES' }, {}, 7).path,
    '/api/v1/advertising/listings?placement=FAVORITES&size=20',
  );
  assert.equal(
    buildListingFeedRequest({ placement: 'MAP', bounds: viewport }, {}, 7).path,
    '/api/v1/advertising/listings?placement=MAP&west=127&south=37.53&east=127.03&north=37.55&size=20',
  );
  for (const changed of [
    buildListingFeedRequest(detailContext, {}, 8),
    buildListingFeedRequest({ placement: 'DETAIL', apartmentId: 102 }, {}, 7),
    buildListingFeedRequest(
      detailContext,
      { tradeType: 'SALE', maxSaleWon: '9007199254740994' },
      7,
    ),
  ])
    assert.notDeepEqual(request.queryKey, changed.queryKey);
  for (const context of [
    { placement: 'DETAIL', apartmentId: 0 },
    { placement: 'MAP', bounds: null },
    { placement: 'FAVORITES', memberId: 1 },
    { placement: 'MAP', bounds: viewport, apartmentId: 101 },
  ])
    assert.equal(buildListingFeedRequest(context, {}, 7), null);
  assert.equal(buildListingFeedRequest(detailContext, {}, -1), null);
});
test('실제 HTTP는 쿠키 없이 no-store로 조회하고 올바른 차단 응답만 정규화한다', async (t) => {
  const origin = await server(t, (req, res) => {
    assert.equal(req.url, '/api/v1/advertising/listings?placement=DETAIL&apartmentId=101&size=20');
    assert.equal(req.method, 'GET');
    assert.equal(req.headers.cookie, undefined);
    assert.equal(req.headers.accept, 'application/json');
    json(res, feedBody());
  });
  const result = await fetchListingFeed(
    buildListingFeedRequest(detailContext, {}, 7),
    (path, init, options) => {
      assert.equal(init.credentials, 'omit');
      assert.equal(init.cache, 'no-store');
      assert.equal(options.expectedSessionVersion, 7);
      return fetch(origin + path, init);
    },
  );
  assert.equal(result.mode, 'DISABLED');
  assert.equal(result.displayEnabled, false);
  assert.deepEqual(result.items, []);
  assert.deepEqual(result.context, {
    placement: 'DETAIL',
    apartmentId: 101,
    bounds: null,
    filters: {},
  });
});
test('활성·관리자·다른 문맥·민감 필드·잘못된 정책/응답은 실제 HTTP에서도 거부한다', async (t) => {
  const cases = [];
  for (const change of [
    (d) => (d.mode = 'ACTIVE'),
    (d) => (d.mode = 'ADMIN_PREVIEW'),
    (d) => (d.displayEnabled = true),
    (d) => d.items.push({ sourceEvidence: 'private' }),
    (d) => (d.context.apartmentId = 102),
    (d) => (d.asOf = 'invalid'),
    (d) => (d.policy.maxCount = 1),
    (d) => (d.sourceEvidence = 'private'),
    (d) => (d.context.bounds = { west: 127, south: 37.53, east: 127.03, north: 37.55 }),
  ]) {
    const b = feedBody();
    change(b.data);
    cases.push(b);
  }
  let current = 0;
  const origin = await server(t, (_req, res) => json(res, cases[current]));
  for (current = 0; current < cases.length; current++)
    await assert.rejects(
      fetchListingFeed(buildListingFeedRequest(detailContext, {}, 7), (path, init) =>
        fetch(origin + path, init),
      ),
    );
});
test('공개 상세는 예상한 404만 비노출로 처리하고 200 원본이나 잘못된 ID로 우회하지 않는다', async (t) => {
  let count = 0,
    expose = false;
  const origin = await server(t, (req, res) => {
    count++;
    assert.equal(req.url, '/api/v1/advertising/listings/411');
    json(
      res,
      expose
        ? { success: true, data: { sourceEvidence: 'private' } }
        : { success: false, code: 'LISTING_NOT_FOUND', data: null },
      expose ? 200 : 404,
    );
  });
  const transport = (path, init, options) => {
    assert.equal(options.expectedSessionVersion, 7);
    return fetch(origin + path, init);
  };
  assert.equal(await fetchListingDetailStatus(411, transport, 7), 'UNAVAILABLE');
  await assert.rejects(fetchListingDetailStatus(0, transport, 7));
  assert.equal(count, 1);
  expose = true;
  await assert.rejects(fetchListingDetailStatus(411, transport, 7));
  assert.equal(count, 2);
});
test('이미 취소된 요청은 네트워크를 시작하지 않는다', async () => {
  const c = new AbortController();
  c.abort();
  let sent = 0;
  await assert.rejects(
    fetchListingFeed(
      buildListingFeedRequest(detailContext, {}, 7),
      async () => {
        sent++;
        throw new Error('must not send');
      },
      c.signal,
    ),
    { name: 'AbortError' },
  );
  assert.equal(sent, 0);
});
