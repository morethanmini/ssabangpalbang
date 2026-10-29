import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
import { presaleSelectionFactory, renderSponsoredMarker } from './testUtils/componentContracts.mjs';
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
test('실제 마커는 미분양 유형과 광고 배지를 함께 표시하고 선택 동작을 보존한다', () => {
  let selected = false;
  const React = { createElement: (tag, props, ...children) => ({ tag, props, children }) };
  const tree = renderMarker(React, { ...ad(1), campaignType: 'UNSOLD' }, () => {
    selected = true;
  });
  const texts = (node) =>
    typeof node === 'string' ? node : (node?.children ?? []).map(texts).join(' ');
  assert.match(texts(tree), /광고 · 미분양/);
  assert.match(texts(tree), /분양1/);
  tree.props.onPress();
  assert.equal(selected, true);
  assert.equal(tree.props.accessibilityState.selected, true);
});
