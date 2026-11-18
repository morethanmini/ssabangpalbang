import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
import {
  presaleSelectionFactory,
  renderSponsoredMarker,
  renderAdDisclosure,
  presaleStatusFactory,
  presalePresentFactory,
} from './testUtils/componentContracts.mjs';
const model = await loadModule('adModel');
const select = await presaleSelectionFactory();
const renderMarker = await renderSponsoredMarker();
const ad = (id) => ({
  id: `presale-${id}`,
  category: 'PRESALE',
  campaignType: 'PRESALE',
  title: `분양${id}`,
  advertiserName: '검수 광고주',
  description: '분양 정보',
  actionLabel: '분양 보기',
  status: 'APPROVED',
  businessActive: true,
  startsAt: '2026-10-28T00:00:00Z',
  endsAt: '2026-10-30T00:00:00Z',
  placements: ['map', 'list'],
  regionCodes: ['11680'],
  location: { longitude: 127.01, latitude: 37.54 },
});
const candidates = [1, 2, 3, 4, 5].map(ad),
  bounds = { ne: [127.03, 37.55], sw: [127, 37.53] };
const source = {
  ready: true,
  candidates,
  hiddenIds: [],
  shownAt: {},
  now: Date.parse('2026-10-29T00:00:00Z'),
  policy: { maxCount: 99, minRepeatMs: 0 },
  placements: {
    map: { candidates, policy: { maxCount: 3, minRepeatMs: 600000 } },
    list: { candidates, policy: { maxCount: 2, minRepeatMs: 600000 } },
  },
  listGap: 6,
};

test('실제 광고 선택 wiring은 지도3·목록2를 분리하고 선택 헤더 포함 총2개·6행 간격을 지킨다', () => {
  const choose = select(model.selectSponsoredContent, null);
  const map = choose({ placement: 'map', bounds }, source).ads,
    list = choose({ placement: 'list', bounds }, source).ads;
  assert.deepEqual(
    map.map((a) => a.id),
    ['presale-1', 'presale-2', 'presale-3'],
  );
  assert.equal(list.length, 2);
  const ordinary = Array.from({ length: 18 }, (_, i) => ({ id: i + 1 }));
  const rows = model.insertSponsoredRows(ordinary, list, 6, { headerId: 'presale-1', maxCount: 2 });
  assert.equal(rows[6].id, 'presale-2');
  assert.equal(rows.filter((r) => typeof r.id === 'string').length, 1);
  assert.deepEqual(
    rows.filter((r) => typeof r.id === 'number'),
    ordinary,
  );
  assert.deepEqual(choose({ placement: 'map', bounds }, { ...source, ready: false }).ads, []);
  assert.deepEqual(
    select(model.selectSponsoredContent, null, true)({ placement: 'map', bounds }, source).ads,
    [],
  );
  assert.equal(
    choose(
      { placement: 'map', bounds },
      {
        ...source,
        placements: {
          map: {
            candidates: [{ ...ad(1), category: 'LISTING' }],
            policy: { maxCount: 3, minRepeatMs: 600000 },
          },
        },
      },
    ).ads.length,
    0,
  );
});
test('분양·미분양 마커는 광고 배지를 통일하고 제목·선택 동작을 보존한다', () => {
  let selected = false;
  const React = { createElement: (tag, props, ...children) => ({ tag, props, children }) };
  for (const campaignType of ['PRESALE', 'UNSOLD']) {
    const tree = renderMarker(React, { ...ad(1), campaignType }, () => {
      selected = true;
    });
    const texts = (node) =>
      typeof node === 'string' ? node : (node?.children ?? []).map(texts).join(' ');
    assert.equal(tree.children[0].children[0].children[0], '광고');
    assert.match(texts(tree), /분양1/);
    tree.props.onPress();
    assert.equal(selected, true);
    assert.equal(tree.props.accessibilityState.selected, true);
  }
});

test('분양·미분양 카드 배지는 광고만 표시하고 기존 제휴 배지는 바꾸지 않는다', async () => {
  const render = await renderAdDisclosure();
  const React = { createElement: (tag, props, ...children) => ({ tag, props, children }) };
  for (const campaignType of ['PRESALE', 'UNSOLD', undefined]) {
    const tree = render(React, 'PRESALE', campaignType);
    assert.equal(tree.children[0].children[0], '광고');
  }
  assert.equal(render(React, 'SERVICE', undefined).children[0].children[0], '광고 · 제휴');
});

test('실제 조회 wiring은 새 응답 전에 시계를 갱신해 지속 광고가 자기 cooldown에 막히지 않는다', async () => {
  const feed = await loadModule('presaleFeed'),
    query = await loadModule('presaleFeedQuery'),
    sessionApi = await loadModule('presaleSession');
  let raw = null;
  const session = sessionApi.createPresaleSession(
    { getItem: async () => raw, setItem: async (k, v) => (raw = v) },
    'member.1',
  );
  await session.load();
  await session.present(['presale-1'], Date.now() - 500);
  let clock = Date.now() - 500;
  const factory = await presaleStatusFactory();
  const auth = { status: 'authenticated', sessionVersion: 9, accessToken: 'test' };
  let options;
  const hook = factory(
    (o) => {
      options = o;
      return { status: 'pending', data: undefined, isError: false, isFetching: true };
    },
    (s) => s(auth),
    async () =>
      new Response(
        JSON.stringify({
          success: true,
          code: 'CAMPAIGN_FEED_SUCCESS',
          data: {
            mode: 'LIVE',
            displayEnabled: true,
            asOf: '2026-10-29T00:00:00Z',
            items: [{ ...ad(1), campaignId: 1, revision: 1 }],
            hasMore: false,
            nextCursor: null,
            policy: { maxCount: 3, minRepeatMs: 600000, listGap: 6 },
          },
        }),
      ),
    feed.buildPresaleFeedRequest,
    feed.canRequestPresaleFeed,
    query.presaleFeedQueryOptions,
  );
  // The actual hook's query options are captured at the Query boundary, then its real queryFn runs.
  hook({ placement: 'map', bounds }, true, () => {
    clock = Date.now();
  });
  const data = await options.queryFn({ signal: new AbortController().signal });
  const live = sessionApi.currentPresaleFeed(data, true, false, clock);
  assert.notEqual(live, null, 'new response must be judged using refreshed clock');
  const visible = model.selectSponsoredContent(live.items, {
    placement: 'map',
    bounds,
    policy: live.policy,
    hiddenIds: [],
    shownAt: sessionApi.presalePresentationHistory(session.getSnapshot(), clock, live.now),
    now: live.now,
  });
  assert.deepEqual(
    visible.map((a) => a.id),
    ['presale-1'],
  );
  assert.deepEqual(session.getSnapshot().activeIds, ['presale-1']);
});
test('실제 bridge present 콜백은 재검증 중 빈 결과를 화면 이탈로 처리하지 않는다', async () => {
  const api = await loadModule('presaleSession');
  let raw = null;
  const session = api.createPresaleSession(
    { getItem: async () => raw, setItem: async (k, v) => (raw = v) },
    'member.1',
  );
  await session.load();
  await session.present(['presale-12'], 1000);
  const factory = await presalePresentFactory();
  factory(() => true, session, true)([]);
  await new Promise((r) => setTimeout(r, 5));
  assert.deepEqual(session.getSnapshot().activeIds, ['presale-12']);
  factory(() => true, session, false)([]);
  await new Promise((r) => setTimeout(r, 5));
  assert.deepEqual(session.getSnapshot().activeIds, []);
});
