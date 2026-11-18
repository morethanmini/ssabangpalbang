import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
import { server, json, client, observe, waitFor, tick } from './testUtils/listingHttp.mjs';
import { detailBody } from './testUtils/presaleDetailFixtures.mjs';
const m = await loadModule('presaleDetail');
const { presaleDetailQueryOptions: options } = await loadModule('presaleDetailQuery');
const request = (id = 12, sessionVersion = 7) => ({
  campaignId: id,
  sessionVersion,
  queryKey: ['advertising', 'presale-detail', sessionVersion, id],
});
test('실제 HTTP 성공을 공개 DTO로 캐시하고 재검증 404는 본문을 제거', async (t) => {
  let status = 200,
    sent = 0;
  const origin = await server(t, (_req, res) => {
    sent++;
    json(
      res,
      status === 200 ? detailBody() : { success: false, code: 'CAMPAIGN_NOT_FOUND', data: null },
      status,
    );
  });
  const c = client(t),
    o = observe(
      t,
      c,
      options(request(), (p, i) => fetch(origin + p, i)),
    );
  let r = await waitFor(o, (r) => r.isSuccess);
  assert.equal(r.data.item.campaignId, 12);
  assert.equal(JSON.stringify(r.data).includes('private'), false);
  status = 404;
  await o.refetch();
  r = o.getCurrentResult();
  assert.deepEqual(r.data, { mode: 'UNAVAILABLE' });
  assert.equal(sent, 2);
});
test('오류 재검증은 UI에 예전 성공을 되살리지 않고 자동 재시도하지 않는다', async (t) => {
  let status = 200,
    sent = 0;
  const origin = await server(t, (_req, res) => {
    sent++;
    json(res, status === 200 ? detailBody() : {}, status);
  });
  const o = observe(
    t,
    client(t),
    options(request(), (p, i) => fetch(origin + p, i)),
  );
  await waitFor(o, (r) => r.isSuccess);
  status = 503;
  await o.refetch();
  const r = o.getCurrentResult();
  assert.equal(r.isError, true);
  assert.equal(m.currentPresaleDetail(r.data, true, r.isError, Date.now()), null);
  assert.equal(sent, 2);
});
test('ID/세션 변경은 이전 HTTP signal을 취소하고 늦은 완료를 새 상세로 표시하지 않는다', async (t) => {
  let started, release;
  const begun = new Promise((r) => (started = r)),
    gate = new Promise((r) => (release = r));
  t.after(() => release());
  const origin = await server(t, async (req, res) => {
    if (req.url.endsWith('/12')) {
      started();
      await gate;
      json(res, detailBody());
    } else json(res, { success: false, code: 'CAMPAIGN_NOT_FOUND', data: null }, 404);
  });
  let aborted = false;
  const transport = (p, i) => {
    if (p.endsWith('/12')) i.signal.addEventListener('abort', () => (aborted = true));
    return fetch(origin + p, i);
  };
  const c = client(t),
    o = observe(t, c, options(request(), transport));
  await begun;
  o.setOptions(options(request(13, 8), transport));
  const r = await waitFor(o, (r) => r.isSuccess);
  assert.equal(aborted, true);
  assert.deepEqual(r.data, { mode: 'UNAVAILABLE' });
  release();
  await tick();
  assert.deepEqual(o.getCurrentResult().data, { mode: 'UNAVAILABLE' });
});
test('비활성은 전송하지 않으며 새 응답 공개 전에 표시 시계를 갱신한다', async (t) => {
  let sent = 0,
    clockUpdated = false;
  const origin = await server(t, (_req, res) => {
    sent++;
    json(res, detailBody());
  });
  const c = client(t);
  const transport = (p, i) => fetch(origin + p, i),
    o = observe(t, c, options(null, transport));
  await tick();
  assert.equal(sent, 0);
  o.setOptions(
    options(request(), transport, () => {
      clockUpdated = true;
    }),
  );
  const result = await waitFor(o, (r) => r.isSuccess);
  assert.equal(clockUpdated, true);
  assert.equal(result.data.mode, 'LIVE');
  assert.equal(sent, 1);
});
