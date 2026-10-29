import assert from 'node:assert/strict';
import { once } from 'node:events';
import { createServer } from 'node:http';
import test from 'node:test';
import { QueryClient, QueryObserver } from '@tanstack/react-query';
import { loadModule } from './testUtils/loadModule.mjs';

const { buildPresaleFeedRequest, canRequestPresaleFeed } = await loadModule('presaleFeed');
const { presaleFeedQueryOptions } = await loadModule('presaleFeedQuery');
const { currentPresaleFeed } = await loadModule('presaleSession');
const bounds = { ne: [127.03, 37.55], sw: [127, 37.53] };
const request = (version = 9, placement = 'map', viewport = bounds) =>
  buildPresaleFeedRequest({ placement, bounds: viewport }, version);
const body = (asOf = '2026-10-24T01:00:00Z') => ({
  success: true,
  code: 'CAMPAIGN_FEED_SUCCESS',
  message: '비활성',
  data: {
    mode: 'DISABLED',
    displayEnabled: false,
    asOf,
    items: [],
    nextCursor: null,
    hasMore: false,
    policy: { maxCount: null, minRepeatMs: null, listGap: null },
  },
});
const json = (res, value = body(), status = 200) => {
  res.writeHead(status, { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' });
  res.end(JSON.stringify(value));
};
async function server(t, handler) {
  const instance = createServer(handler);
  instance.listen(0, '127.0.0.1');
  await once(instance, 'listening');
  t.after(async () => {
    instance.closeAllConnections();
    await new Promise((resolve) => instance.close(resolve));
  });
  return `http://127.0.0.1:${instance.address().port}`;
}
function queryClient(t) {
  const client = new QueryClient({ defaultOptions: { queries: { retry: 3, retryDelay: 1 } } });
  t.after(() => client.clear());
  return client;
}
function observe(t, client, options) {
  const observer = new QueryObserver(client, options);
  const unsubscribe = observer.subscribe(() => {});
  t.after(unsubscribe);
  return observer;
}
function waitFor(observer, predicate) {
  const current = observer.getCurrentResult();
  if (predicate(current)) return Promise.resolve(current);
  return new Promise((resolve, reject) => {
    let unsubscribe = () => {};
    const timer = setTimeout(() => {
      unsubscribe();
      reject(new Error('query result timeout'));
    }, 2000);
    unsubscribe = observer.subscribe((result) => {
      if (!predicate(result)) return;
      clearTimeout(timer);
      unsubscribe();
      resolve(result);
    });
  });
}
const transportAt = (origin) => (path, init) => fetch(`${origin}${path}`, init);

test('LIVE만20초에 재검증해30초 신선도에 여유를 두고 DISABLED·비활성 화면은 polling하지 않는다', () => {
  const options = presaleFeedQueryOptions(request(), async () => new Response());
  assert.equal(options.refetchInterval({ state: { data: { mode: 'LIVE' } } }), 20000);
  assert.equal(options.refetchInterval({ state: { data: { mode: 'DISABLED' } } }), false);
  assert.equal(
    presaleFeedQueryOptions(null, async () => new Response()).refetchInterval({
      state: { data: { mode: 'LIVE' } },
    }),
    false,
  );
  assert.equal(options.refetchIntervalInBackground, false);
});

test('실제 HTTP LIVE 캐시는 안전 DTO만 보관하고 재검증 실패 시 화면 후보를 제거한다', async (t) => {
  let fail = false;
  const origin = await server(t, (_req, res) =>
    json(
      res,
      fail
        ? {}
        : {
            success: true,
            code: 'CAMPAIGN_FEED_SUCCESS',
            data: {
              mode: 'LIVE',
              displayEnabled: true,
              asOf: '2026-10-29T01:00:00Z',
              items: [],
              nextCursor: null,
              hasMore: false,
              policy: { maxCount: 3, minRepeatMs: 600000, listGap: 6 },
              internalContact: 'private',
            },
          },
      fail ? 503 : 200,
    ),
  );
  const client = queryClient(t);
  client.setQueryData(['ordinary-apartments'], [{ id: 1 }]);
  const observer = observe(t, client, presaleFeedQueryOptions(request(), transportAt(origin)));
  const live = await waitFor(observer, (r) => r.isSuccess);
  assert.equal(live.data.mode, 'LIVE');
  assert.equal(JSON.stringify(live.data).includes('private'), false);
  assert.notEqual(currentPresaleFeed(live.data, true, live.isError, Date.now()), null);
  fail = true;
  await observer.refetch();
  const failed = observer.getCurrentResult();
  assert.equal(failed.isError, true);
  assert.equal(currentPresaleFeed(failed.data, true, failed.isError, Date.now()), null);
  assert.deepEqual(client.getQueryData(['ordinary-apartments']), [{ id: 1 }]);
});

test('조회 gate가 닫히거나 bounds가 없으면 observer가 있어도 요청하지 않는다', async (t) => {
  let sent = 0;
  const origin = await server(t, (_req, res) => {
    sent++;
    json(res);
  });
  const client = queryClient(t);
  const allowed = { core: false, authenticated: true, enabled: true, placement: 'map' };
  for (const change of [
    { core: true },
    { authenticated: false },
    { enabled: false },
    { placement: 'detail' },
  ]) {
    const descriptor = canRequestPresaleFeed({ ...allowed, ...change }) ? request() : null;
    const observer = observe(t, client, presaleFeedQueryOptions(descriptor, transportAt(origin)));
    assert.equal(observer.getCurrentResult().fetchStatus, 'idle');
  }
  const invalid = buildPresaleFeedRequest({ placement: 'map', bounds: null }, 9);
  const observer = observe(t, client, presaleFeedQueryOptions(invalid, transportAt(origin)));
  assert.equal(observer.getCurrentResult().fetchStatus, 'idle');
  await new Promise(setImmediate);
  assert.equal(sent, 0);
});

test('로컬 HTTP 응답을 실제 Query 캐시에 비활성 safe DTO로 보관한다', async (t) => {
  const urls = [];
  const origin = await server(t, (req, res) => {
    urls.push(req.url);
    assert.equal(req.headers.cookie, undefined);
    json(res, { ...body(), data: { ...body().data, contractReference: 'private' } });
  });
  const client = queryClient(t);
  const observer = observe(t, client, presaleFeedQueryOptions(request(), transportAt(origin)));
  const result = await waitFor(observer, (state) => state.isSuccess);
  assert.deepEqual(urls, [
    '/api/v1/advertising/presale-campaigns?placement=MAP&west=127&south=37.53&east=127.03&north=37.55&size=20',
  ]);
  assert.equal(result.data.displayEnabled, false);
  assert.deepEqual(result.data.items, []);
  assert.equal(JSON.stringify(client.getQueryData(request().queryKey)).includes('private'), false);
});

test('광고 404는 재시도하지 않고 기존 일반 단지 데이터는 그대로 둔다', async (t) => {
  let sent = 0;
  const origin = await server(t, (_req, res) => {
    sent++;
    json(res, { message: 'private error' }, 404);
  });
  const client = queryClient(t);
  client.setQueryData(['apartments', 'viewport'], [{ id: 7, name: '기존 단지' }]);
  const observer = observe(t, client, presaleFeedQueryOptions(request(), transportAt(origin)));
  const result = await waitFor(observer, (state) => state.isError);
  assert.equal(sent, 1);
  assert.equal(result.error.message, '광고 조회 응답을 확인하지 못했습니다.');
  assert.equal(result.data, undefined);
  assert.deepEqual(client.getQueryData(['apartments', 'viewport']), [{ id: 7, name: '기존 단지' }]);
});

test('같은 화면은 중복 요청을 합치고 세션·placement·bounds는 다른 캐시를 쓴다', async (t) => {
  let sent = 0;
  const origin = await server(t, (_req, res) => {
    sent++;
    json(res, body(`2026-10-24T01:00:0${sent}Z`));
  });
  const client = queryClient(t);
  const transport = transportAt(origin);
  const first = observe(t, client, presaleFeedQueryOptions(request(), transport));
  const duplicate = observe(t, client, presaleFeedQueryOptions(request(), transport));
  await Promise.all([waitFor(first, (s) => s.isSuccess), waitFor(duplicate, (s) => s.isSuccess)]);
  assert.equal(sent, 1);
  const nextDescriptors = [
    request(10),
    request(9, 'list'),
    request(9, 'map', { ne: [127.04, 37.55], sw: [127, 37.53] }),
  ];
  for (const descriptor of nextDescriptors) {
    const observer = observe(t, client, presaleFeedQueryOptions(descriptor, transport));
    assert.equal(observer.getCurrentResult().data, undefined);
    await waitFor(observer, (s) => s.isSuccess);
  }
  assert.equal(sent, 4);
  assert.equal(client.getQueryData(request().queryKey).asOf, '2026-10-24T01:00:01Z');
  assert.equal(client.getQueryData(request(10).queryKey).asOf, '2026-10-24T01:00:02Z');
});

test(
  '새 viewport로 바뀌면 과거 요청을 취소하고 늦은 응답을 섞지 않는다',
  { timeout: 5000 },
  async (t) => {
    let markFirst;
    const firstArrived = new Promise((resolve) => {
      markFirst = resolve;
    });
    let oldResponse;
    const signals = [];
    const origin = await server(t, (req, res) => {
      if (req.url.includes('east=127.03')) {
        oldResponse = res;
        markFirst();
      } else json(res, body('2026-10-24T02:00:00Z'));
    });
    const transport = (path, init) => {
      signals.push(init.signal);
      return fetch(`${origin}${path}`, init);
    };
    const client = queryClient(t);
    const observer = observe(t, client, presaleFeedQueryOptions(request(), transport));
    await firstArrived;
    const next = request(9, 'map', { ne: [127.04, 37.55], sw: [127, 37.53] });
    observer.setOptions(presaleFeedQueryOptions(next, transport));
    assert.equal(signals[0].aborted, true);
    assert.equal(observer.getCurrentResult().data, undefined);
    const result = await waitFor(observer, (s) => s.isSuccess);
    json(oldResponse, body('2026-10-24T01:00:00Z'));
    await new Promise(setImmediate);
    assert.equal(result.data.asOf, '2026-10-24T02:00:00Z');
    assert.equal(observer.getCurrentResult().data.asOf, '2026-10-24T02:00:00Z');
  },
);

test('로그아웃·화면 이탈 gate 전환 시 진행 중 signal을 취소한다', { timeout: 5000 }, async (t) => {
  let arrived;
  const arrival = new Promise((resolve) => {
    arrived = resolve;
  });
  let signal;
  const origin = await server(t, () => {
    arrived();
  });
  const client = queryClient(t);
  const transport = (path, init) => {
    signal = init.signal;
    return fetch(`${origin}${path}`, init);
  };
  const observer = observe(t, client, presaleFeedQueryOptions(request(), transport));
  await arrival;
  observer.setOptions(presaleFeedQueryOptions(null, transport));
  assert.equal(signal.aborted, true);
  assert.equal(observer.getCurrentResult().fetchStatus, 'idle');
  assert.equal(observer.getCurrentResult().data, undefined);
});
