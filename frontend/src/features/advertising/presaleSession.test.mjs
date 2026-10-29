import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
const api = await loadModule('presaleSession').catch(() => ({}));
const memory = () => {
  const map = new Map();
  return {
    getItem: async (k) => map.get(k) ?? null,
    setItem: async (k, v) => {
      map.set(k, v);
    },
  };
};
const create = (s = memory(), key = 'presale.member.1') => {
  assert.equal(
    typeof api.createPresaleSession,
    'function',
    'persistent presentation session is implemented',
  );
  return api.createPresaleSession(s, key);
};

test('숨김은 저장 성공 후 복원되고 다른 계정과 섞이지 않는다', async () => {
  const s = memory(),
    a = create(s);
  await a.load();
  assert.equal(a.getSnapshot().ready, true);
  await a.hide('presale-12');
  assert.deepEqual(a.getSnapshot().hiddenIds, ['presale-12']);
  const restored = create(s);
  await restored.load();
  assert.deepEqual(restored.getSnapshot().hiddenIds, ['presale-12']);
  const b = create(s, 'presale.member.2');
  await b.load();
  assert.deepEqual(b.getSnapshot().hiddenIds, []);
});
test('계속 보이는 광고는 자기 노출 기록에 가려지지 않고 이탈·재진입과 재시작에는10분이 적용된다', async () => {
  const s = memory(),
    a = create(s);
  await a.load();
  await a.present(['presale-12'], 1000);
  assert.deepEqual(api.presalePresentationHistory(a.getSnapshot(), 1000, 5000), {});
  await a.present(['presale-12'], 2000);
  a.pause();
  assert.equal(api.presalePresentationHistory(a.getSnapshot(), 2000, 6000)['presale-12'], 5000);
  const b = create(s);
  await b.load();
  assert.equal(b.getSnapshot().shownAt['presale-12'], 1000);
});
test('숨김·읽기·저장 실패는 광고만 fail closed하고 거짓 숨김 성공을 만들지 않는다', async () => {
  const a = create({
    getItem: async () => null,
    setItem: async () => {
      throw Error('disk');
    },
  });
  await a.load();
  await assert.rejects(a.hide('presale-12'));
  assert.deepEqual(a.getSnapshot().hiddenIds, []);
  assert.equal(a.getSnapshot().ready, false);
  const b = create({
    getItem: async () => {
      throw Error('disk');
    },
    setItem: async () => {},
  });
  await b.load();
  assert.equal(b.getSnapshot().ready, false);
});
test('쓰기 직렬화와 대기 중 화면 이탈은 오래된 active 집합을 복구하지 않는다', async () => {
  let release;
  const writes = [];
  let raw = null;
  const s = {
    getItem: async () => raw,
    setItem: async (k, v) => {
      writes.push(JSON.parse(v));
      if (writes.length === 1) await new Promise((r) => (release = r));
      raw = v;
    },
  };
  const a = create(s);
  await a.load();
  const pending = a.present(['presale-12'], 1000);
  while (!release) await new Promise((r) => setTimeout(r, 1));
  a.pause();
  const hidden = a.hide('presale-13');
  release();
  await pending;
  await hidden;
  assert.deepEqual(a.getSnapshot().activeIds, []);
  assert.equal(a.getSnapshot().shownAt['presale-12'], 1000);
  assert.deepEqual(a.getSnapshot().hiddenIds, ['presale-13']);
  assert.equal(writes.length, 2);
});
test('손상된 저장소·광고 ID는 거부하며 활성 집합에서 빠진 광고는 최근 노출로 남는다', async () => {
  const a = create({ getItem: async () => '{bad', setItem: async () => {} });
  await a.load();
  assert.equal(a.getSnapshot().ready, false);
  const b = create();
  await b.load();
  await assert.rejects(b.hide('private-token'));
  await b.present(['presale-12'], 1000);
  await b.present([], 2000);
  assert.deepEqual(b.getSnapshot().activeIds, []);
  assert.equal(b.getSnapshot().shownAt['presale-12'], 1000);
});
test('오래된·실패·비활성 응답은 후보를 남기지 않고 서버 시간으로 기간을 판정한다', () => {
  assert.equal(typeof api.currentPresaleFeed, 'function');
  const data = {
    mode: 'LIVE',
    requestStartedAt: 1000,
    asOf: '2026-10-29T01:00:00Z',
    items: [],
    policy: { maxCount: 3, minRepeatMs: 600000, listGap: 6 },
  };
  assert.equal(api.currentPresaleFeed(data, true, false, 2000).now, Date.parse(data.asOf) + 1000);
  for (const [active, error, now] of [
    [false, false, 2000],
    [true, true, 2000],
    [true, false, 31001],
    [true, false, 999],
  ])
    assert.equal(api.currentPresaleFeed(data, active, error, now), null);
  assert.equal(api.currentPresaleFeed({ mode: 'DISABLED' }, true, false, 2000), null);
});

test('선택한 캠페인은 숫자 ID로 기존 상세 경로에 연결되고 오염 ID는 열지 않는다', async () => {
  const { presaleRouteDescriptor } = await loadModule('presaleDetail');
  assert.equal(typeof api.presaleCampaignRoute, 'function');
  const route = api.presaleCampaignRoute({ id: 'presale-12' });
  assert.deepEqual(route, { pathname: '/presale/[id]', params: { id: '12' } });
  assert.equal(
    presaleRouteDescriptor({
      rawId: route.params.id,
      core: false,
      authenticated: true,
      enabled: true,
      sessionVersion: 9,
    }).kind,
    'REQUEST',
  );
  assert.equal(api.presaleCampaignRoute({ id: 'presale-invalid' }), null);
});

test('같은 계정 새 세션의 숨김을 이전 세션의 지연 저장이 덮어쓰지 않는다', async () => {
  let raw = null,
    release,
    started;
  const arrived = new Promise((r) => (started = r));
  let first = true;
  const s = {
    getItem: async () => raw,
    setItem: async (k, v) => {
      if (first) {
        first = false;
        started();
        await new Promise((r) => (release = r));
      }
      raw = v;
    },
  };
  const a = create(s);
  await a.load();
  const old = a.present(['presale-12'], 1000);
  await arrived;
  a.pause();
  const b = create(s);
  const next = (async () => {
    await b.load();
    await b.hide('presale-13');
  })();
  await new Promise((r) => setTimeout(r, 5));
  release();
  await old;
  await next;
  const restored = create(s);
  await restored.load();
  assert.deepEqual(restored.getSnapshot().hiddenIds, ['presale-13']);
});
test('같은 키의 오래된 snapshot도 최신 저장소의 숨김을 보존하며 read-modify-write한다', async () => {
  const s = memory(),
    a = create(s),
    b = create(s);
  await a.load();
  await b.load();
  await b.hide('presale-13');
  await a.present(['presale-12'], 1000);
  const restored = create(s);
  await restored.load();
  assert.deepEqual(restored.getSnapshot().hiddenIds, ['presale-13']);
});
