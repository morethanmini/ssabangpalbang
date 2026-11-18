import assert from 'node:assert/strict';
import test from 'node:test';
import { AbortController as NativeAbortController } from 'abort-controller';
import { loadModule } from './testUtils/loadModule.mjs';
const feed = await loadModule('partnerFeed');
const request = () => feed.buildPartnerFeedRequest(7, null, 9);
const envelope = (change = {}) => ({
  success: true,
  code: 'PARTNER_FEED_SUCCESS',
  data: {
    mode: 'DISABLED',
    displayEnabled: false,
    asOf: '2026-10-26T03:00:00Z',
    apartmentId: 7,
    districtCode: '11680',
    items: [],
    nextCursor: null,
    hasMore: false,
    policy: { maxCount: null, minRepeatMs: null },
    ...change,
  },
});
const response = (body = envelope(), status = 200) =>
  new Response(JSON.stringify(body), { status });

test('선택 단지와 업종만 전송하고 세션·단지·업종별 키를 만든다', () => {
  assert.deepEqual(request(), {
    path: '/api/v1/advertising/partners?apartmentId=7&size=20',
    apartmentId: 7,
    sessionVersion: 9,
    queryKey: ['advertising', 'partners', 9, 7, 'ALL'],
  });
  assert.deepEqual(feed.buildPartnerFeedRequest(8, 'INTERIOR_PARTNER', 10), {
    path: '/api/v1/advertising/partners?apartmentId=8&serviceType=INTERIOR_PARTNER&size=20',
    apartmentId: 8,
    sessionVersion: 10,
    queryKey: ['advertising', 'partners', 10, 8, 'INTERIOR_PARTNER'],
  });
});
test('유효하지 않은 단지·세션·업종은 요청하지 않고 core·비로그인·비활성 gate를 지킨다', () => {
  for (const id of [0, -1, NaN, Infinity, 1.5, Number.MAX_SAFE_INTEGER + 1])
    assert.equal(feed.buildPartnerFeedRequest(id, null, 9), null);
  for (const version of [-1, NaN, 0.5])
    assert.equal(feed.buildPartnerFeedRequest(7, null, version), null);
  for (const type of ['MOVING', 'REAL_ESTATE_BROKER', 'ALL', undefined])
    assert.equal(feed.buildPartnerFeedRequest(7, type, 9), null);
  const allowed = { core: false, authenticated: true, enabled: true };
  assert.equal(feed.canRequestPartnerFeed(allowed), true);
  for (const change of [{ core: true }, { authenticated: false }, { enabled: false }])
    assert.equal(feed.canRequestPartnerFeed({ ...allowed, ...change }), false);
});
test('비활성 응답만 허용 필드로 정규화하고 사적인 추가 필드를 캐시에 보존하지 않는다', async () => {
  const result = await feed.fetchPartnerFeed(request(), async () =>
    response(envelope({ contactPhone: 'private', contract: 'private' })),
  );
  assert.deepEqual(result, {
    mode: 'DISABLED',
    displayEnabled: false,
    asOf: '2026-10-26T03:00:00Z',
    apartmentId: 7,
    districtCode: '11680',
    items: [],
    nextCursor: null,
    hasMore: false,
    policy: { maxCount: null, minRepeatMs: null },
  });
  assert.equal(JSON.stringify(result).includes('private'), false);
});
test('관리자·활성 응답과 다른 단지·서울 외/가짜 구 코드·확정 정책을 거부한다', async () => {
  for (const change of [
    { mode: 'ADMIN_PREVIEW' },
    { displayEnabled: true },
    { items: [{ id: 'partner-1' }] },
    { apartmentId: 8 },
    { districtCode: '26110' },
    { districtCode: '11999' },
    { districtCode: '11' },
    { nextCursor: 1 },
    { hasMore: true },
    { policy: { maxCount: 2, minRepeatMs: null } },
    { policy: { maxCount: null, minRepeatMs: 0 } },
    { policy: null },
    { items: null },
    { asOf: 'broken' },
  ])
    await assert.rejects(
      feed.fetchPartnerFeed(request(), async () => response(envelope(change))),
      { message: '제휴 업체 조회 응답을 확인하지 못했습니다.' },
    );
});
test('쿠키 제외·no-store·세션 버전·취소 signal을 실제 transport에 전달한다', async () => {
  const c = new AbortController();
  let args;
  await feed.fetchPartnerFeed(
    request(),
    async (...a) => {
      args = a;
      return response();
    },
    c.signal,
  );
  assert.equal(args[0], '/api/v1/advertising/partners?apartmentId=7&size=20');
  assert.deepEqual(args[1], {
    method: 'GET',
    headers: { Accept: 'application/json' },
    cache: 'no-store',
    credentials: 'omit',
    signal: c.signal,
  });
  assert.deepEqual(args[2], { expectedSessionVersion: 9 });
});
test('실패/HTML/잘못된 envelope에서 내부 오류 원문을 드러내지 않는다', async () => {
  for (const r of [
    response(envelope(), 500),
    response({ success: false, message: 'secret' }),
    response({ ...envelope(), code: 'PARTNER_PREVIEW_SUCCESS' }),
    response({ ...envelope(), data: null }),
    new Response('<html>secret</html>'),
  ])
    await assert.rejects(
      feed.fetchPartnerFeed(request(), async () => r),
      { message: '제휴 업체 조회 응답을 확인하지 못했습니다.' },
    );
});
test('네이티브 AbortSignal에서도 전송 전·후·본문 처리 중 취소를 전파한다', async () => {
  const c = new NativeAbortController();
  c.abort();
  let sent = 0;
  await assert.rejects(
    feed.fetchPartnerFeed(
      request(),
      async () => {
        sent++;
        return response();
      },
      c.signal,
    ),
    { name: 'AbortError' },
  );
  assert.equal(sent, 0);
  const during = new NativeAbortController();
  await assert.rejects(
    feed.fetchPartnerFeed(
      request(),
      async () => {
        during.abort();
        return response();
      },
      during.signal,
    ),
    { name: 'AbortError' },
  );
  const reading = new NativeAbortController();
  await assert.rejects(
    feed.fetchPartnerFeed(
      request(),
      async () => ({
        ok: true,
        json: async () => {
          reading.abort();
          return envelope();
        },
      }),
      reading.signal,
    ),
    { name: 'AbortError' },
  );
});
test('세션 전환·통신 오류는 다른 경로나 임의 재시도로 숨기지 않는다', async () => {
  const expected = Object.assign(new Error('changed'), { name: 'AuthSessionChangedError' });
  let sent = 0;
  await assert.rejects(
    feed.fetchPartnerFeed(request(), async () => {
      sent++;
      throw expected;
    }),
    (e) => e === expected,
  );
  assert.equal(sent, 1);
});
