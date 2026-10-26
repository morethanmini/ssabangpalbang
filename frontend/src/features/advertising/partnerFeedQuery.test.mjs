import assert from 'node:assert/strict';
import { once } from 'node:events';
import { createServer } from 'node:http';
import test from 'node:test';
import { QueryClient, QueryObserver } from '@tanstack/react-query';
import { loadModule } from './testUtils/loadModule.mjs';
const { buildPartnerFeedRequest, canRequestPartnerFeed } = await loadModule('partnerFeed');
const { partnerFeedQueryOptions } = await loadModule('partnerFeedQuery');
const req = (id = 7, type = null, session = 9) => buildPartnerFeedRequest(id, type, session);
const body = (id) => ({
  success: true,
  code: 'PARTNER_FEED_SUCCESS',
  data: {
    mode: 'DISABLED',
    displayEnabled: false,
    asOf: '2026-10-26T03:00:00Z',
    apartmentId: id,
    districtCode: '11680',
    items: [],
    hasMore: false,
    nextCursor: null,
    policy: { maxCount: null, minRepeatMs: null },
    privateContact: 'secret',
  },
});
async function server(t, handler) {
  const s = createServer(handler);
  s.listen(0, '127.0.0.1');
  await once(s, 'listening');
  t.after(async () => {
    s.closeAllConnections();
    await new Promise((r) => s.close(r));
  });
  return `http://127.0.0.1:${s.address().port}`;
}
function client(t) {
  const c = new QueryClient({ defaultOptions: { queries: { retry: 3, retryDelay: 1 } } });
  t.after(() => c.clear());
  return c;
}
function watch(t, c, options) {
  const o = new QueryObserver(c, options);
  t.after(o.subscribe(() => {}));
  return o;
}
function wait(o, p) {
  if (p(o.getCurrentResult())) return Promise.resolve(o.getCurrentResult());
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => {
      unsub();
      reject(new Error('query timeout'));
    }, 2000);
    const unsub = o.subscribe((r) => {
      if (p(r)) {
        clearTimeout(timer);
        unsub();
        resolve(r);
      }
    });
  });
}
const transport = (origin) => (path, init) => fetch(origin + path, init);
const json = (res, id) => {
  res.writeHead(200, { 'Content-Type': 'application/json' });
  res.end(JSON.stringify(body(id)));
};

test('gate가 닫히면 observer가 있어도 요청하지 않는다', async (t) => {
  let sent = 0;
  const origin = await server(t, (_, res) => {
    sent++;
    json(res, 7);
  });
  const c = client(t);
  const allowed = { core: false, authenticated: true, enabled: true };
  for (const change of [{ core: true }, { authenticated: false }, { enabled: false }]) {
    const r = canRequestPartnerFeed({ ...allowed, ...change }) ? req() : null;
    const o = watch(t, c, partnerFeedQueryOptions(r, transport(origin)));
    assert.equal(o.getCurrentResult().fetchStatus, 'idle');
  }
  await new Promise(setImmediate);
  assert.equal(sent, 0);
});
test('실제 HTTP 응답의 안전 DTO만 저장하고 다른 단지/업종/세션은 분리한다', async (t) => {
  const calls = [];
  const origin = await server(t, (r, res) => {
    const p = new URL(r.url, 'http://local');
    calls.push(p.search);
    assert.equal(r.headers.cookie, undefined);
    json(res, Number(p.searchParams.get('apartmentId')));
  });
  const c = client(t);
  const o = watch(t, c, partnerFeedQueryOptions(req(), transport(origin)));
  await wait(o, (r) => r.isSuccess);
  const same = watch(t, c, partnerFeedQueryOptions(req(), transport(origin)));
  assert.equal(same.getCurrentResult().isSuccess, true);
  for (const r of [req(8), req(7, 'MOVING_PARTNER'), req(7, null, 10)]) {
    const n = watch(t, c, partnerFeedQueryOptions(r, transport(origin)));
    await wait(n, (s) => s.isSuccess);
  }
  assert.equal(calls.length, 4);
  assert.equal(JSON.stringify(c.getQueryData(req().queryKey)).includes('secret'), false);
  assert.deepEqual(calls, [
    '?apartmentId=7&size=20',
    '?apartmentId=8&size=20',
    '?apartmentId=7&serviceType=MOVING_PARTNER&size=20',
    '?apartmentId=7&size=20',
  ]);
});
test('광고 실패는 재시도하지 않고 일반 단지 캐시를 변경하지 않는다', async (t) => {
  let sent = 0;
  const origin = await server(t, (_, res) => {
    sent++;
    res.writeHead(404);
    res.end();
  });
  const c = client(t);
  c.setQueryData(['apartment', 7], { name: '기존 단지' });
  const o = watch(t, c, partnerFeedQueryOptions(req(), transport(origin)));
  await wait(o, (r) => r.isError);
  assert.equal(sent, 1);
  assert.deepEqual(c.getQueryData(['apartment', 7]), { name: '기존 단지' });
});
test(
  '단지·업종 변경 시 과거 요청을 취소하고 늦은 응답을 섞지 않는다',
  { timeout: 5000 },
  async (t) => {
    let firstResponse;
    let firstArrived;
    const arrived = new Promise((r) => (firstArrived = r));
    const origin = await server(t, (r, res) => {
      if (r.url.includes('apartmentId=7&')) {
        firstResponse = res;
        firstArrived();
      } else json(res, 8);
    });
    const c = client(t);
    const signals = [];
    const send = (path, init) => {
      signals.push(init.signal);
      return fetch(origin + path, init);
    };
    const o = watch(t, c, partnerFeedQueryOptions(req(), send));
    await arrived;
    const next = req(8, 'INTERIOR_PARTNER');
    o.setOptions(partnerFeedQueryOptions(next, send));
    assert.equal(signals[0].aborted, true);
    const result = await wait(o, (r) => r.isSuccess);
    assert.equal(result.data.apartmentId, 8);
    json(firstResponse, 7);
    await new Promise(setImmediate);
    assert.equal(o.getCurrentResult().data.apartmentId, 8);
    assert.equal(c.getQueryData(req().queryKey), undefined);
  },
);
test(
  '로그아웃·화면 이탈 시 새 요청 없이 진행 중 signal을 취소한다',
  { timeout: 5000 },
  async (t) => {
    let ready;
    const arrived = new Promise((r) => (ready = r));
    let signal;
    const origin = await server(t, () => ready());
    const c = client(t);
    const o = watch(
      t,
      c,
      partnerFeedQueryOptions(req(), (path, init) => {
        signal = init.signal;
        return fetch(origin + path, init);
      }),
    );
    await arrived;
    o.setOptions(partnerFeedQueryOptions(null, transport(origin)));
    assert.equal(signal.aborted, true);
    assert.equal(o.getCurrentResult().fetchStatus, 'idle');
  },
);
