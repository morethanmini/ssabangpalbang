import assert from 'node:assert/strict';
import { Buffer } from 'node:buffer';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import * as ts from 'typescript';
const source = await readFile(new URL('./adModel.ts', import.meta.url), 'utf8');
const { outputText } = ts.transpileModule(source, {
  compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022 },
});
const model = await import(
  `data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`
);
const now = Date.parse('2026-10-23T01:00:00Z');
const bounds = { ne: [127.03, 37.55], sw: [127.0, 37.53] };
const ad = (overrides = {}) => ({
  id: 'campaign-1',
  advertiserName: '예시 분양사',
  category: 'PRESALE',
  title: '서울의 새집',
  description: '분양 안내',
  actionLabel: '분양 정보 보기',
  status: 'APPROVED',
  businessActive: true,
  startsAt: '2026-10-01T00:00:00Z',
  endsAt: '2026-11-01T00:00:00Z',
  placements: ['map', 'list'],
  regionCodes: ['11200'],
  location: { longitude: 127.015, latitude: 37.54 },
  ...overrides,
});
const selection = (overrides = {}) => ({
  placement: 'list',
  bounds,
  hiddenIds: [],
  shownAt: {},
  now,
  policy: { maxCount: 2, minRepeatMs: 60_000 },
  ...overrides,
});

test('단지 상세 매물을 선택해도 구조화된 호가 정보와 공통 대표 사진을 함께 보존한다', () => {
  const item = ad({
    id: 'listing-411', category: 'LISTING', placements: ['detail'], apartmentIds: [101],
    listing: { listingId: 411, apartmentId: 101, priceType: 'ASKING', price: { saleWon: '9007199254740993' } },
    photos: [{ id: 'cover-411', url: 'https://images.example.com/411.jpg', position: 0 }],
    representativePhotoId: 'cover-411',
  });
  const selected = model.selectSponsoredContent([item], selection({
    placement: 'detail', apartmentId: 101, districtCode: '11200',
  }));
  assert.equal(selected.length, 1);
  assert.equal(selected[0].listing.listingId, 411);
  assert.equal(selected[0].listing.price.saleWon, '9007199254740993');
  assert.equal(selected[0].photos[0].url, 'https://images.example.com/411.jpg');
  assert.equal(selected[0].representativePhotoId, 'cover-411');
});
test('노출 개수·빈도 미정이면 광고를 삽입하지 않는다', () => {
  for (const policy of [
    null,
    { maxCount: null, minRepeatMs: null },
    { maxCount: -1, minRepeatMs: 0 },
  ])
    assert.deepEqual(model.selectSponsoredContent([ad()], selection({ policy })), []);
});

test('map/list never accept brokerage or partner ads even when a bad source claims those placements', () => {
  for (const placement of ['map', 'list'])
    assert.deepEqual(
      model.selectSponsoredContent(
        [
          ad({ category: 'LISTING', placements: ['map', 'list'] }),
          ad({ id: 'partner', category: 'SERVICE', placements: ['map', 'list'] }),
        ],
        selection({ placement }),
      ),
      [],
    );
  assert.deepEqual(model.selectSponsoredContent([ad()], selection({ placement: 'favorites' })), []);
});
test('지도 문맥에 찜·기기 위치·개인화 정보를 포함하지 않는다', () => {
  assert.equal(typeof model.buildAdContext, 'function');
  assert.deepEqual(
    model.buildAdContext({
      placement: 'map',
      bounds,
      favoriteApartmentIds: [1],
      personalization: true,
      deviceLocation: { latitude: 37.54, longitude: 127.01 },
    }),
    { placement: 'map', bounds },
  );
});
test('단지 문맥은 유효한 서울 단지와 구 코드만 전달한다', () => {
  assert.equal(typeof model.buildAdContext, 'function');
  assert.deepEqual(
    model.buildAdContext({
      placement: 'detail',
      apartmentId: 7,
      districtCode: '11200',
      favoriteApartmentIds: [3],
    }),
    { placement: 'detail', apartmentId: 7, districtCode: '11200' },
  );
  for (const input of [
    { placement: 'detail', apartmentId: 0, districtCode: '11200' },
    { placement: 'detail', apartmentId: 7, districtCode: '41135' },
    { placement: 'map', bounds: { ne: [NaN, 37.55], sw: [127, 37.53] } },
    { placement: 'map', bounds: { ne: [127, 37.53], sw: [127.03, 37.55] } },
  ])
    assert.equal(model.buildAdContext(input), null);
});
test('서울 지도 안의 광고만 보여주고 영역 밖·위치 없음·서울 외 광고는 제외한다', () => {
  const result = model.selectSponsoredContent(
    [
      ad(),
      ad({ id: 'outside', location: { longitude: 127.1, latitude: 37.54 } }),
      ad({ id: 'missing', location: undefined }),
      ad({ id: 'other-city', regionCodes: ['41135'] }),
    ],
    selection(),
  );
  assert.deepEqual(
    result.map((item) => item.id),
    ['campaign-1'],
  );
});
test('지도와 지도 하단 목록은 분양 광고만 선택하고 숨긴 분양을 매물로 대체하지 않는다', () => {
  const candidates = [
    ad({ id: 'listing', category: 'LISTING', apartmentIds: [7] }),
    ad({ id: 'partner', category: 'SERVICE' }),
    ad({ id: 'presale' }),
  ];
  for (const placement of ['map', 'list']) {
    assert.deepEqual(
      model.selectSponsoredContent(candidates, selection({ placement })).map((item) => item.id),
      ['presale'],
    );
    assert.deepEqual(
      model.selectSponsoredContent(candidates, selection({ placement, hiddenIds: ['presale'] })),
      [],
    );
  }
});

test('중개 매물은 현재 단지에 연결된 광고만 보여준다', () => {
  const result = model.selectSponsoredContent(
    [
      ad({ category: 'LISTING', placements: ['detail'], apartmentIds: [7] }),
      ad({ id: 'wrong', category: 'LISTING', placements: ['detail'], apartmentIds: [8] }),
      ad({ id: 'unlinked', category: 'LISTING', placements: ['detail'] }),
      ad({ id: 'service', category: 'SERVICE', placements: ['detail'], regionCodes: ['11'] }),
      ad({
        id: 'other-district',
        category: 'SERVICE',
        placements: ['detail'],
        regionCodes: ['11680'],
      }),
    ],
    selection({ placement: 'detail', apartmentId: 7, districtCode: '11200', bounds: undefined }),
  );
  assert.deepEqual(
    result.map((item) => item.id),
    ['campaign-1', 'service'],
  );
});
test('숨김·중지·미승인·만료·기간 전·다른 배치 광고는 제외한다', () => {
  const result = model.selectSponsoredContent(
    [
      ad({ id: 'hidden' }),
      ad({ businessActive: false }),
      ad({ status: 'PAUSED' }),
      ad({ endsAt: '2026-10-22' }),
      ad({ startsAt: '2026-10-24' }),
      ad({ endsAt: 'broken' }),
      ad({ placements: ['detail'] }),
    ],
    selection({ hiddenIds: ['hidden'] }),
  );
  assert.deepEqual(result, []);
});
test('중복과 재노출 간격을 적용하고 한도를 넘지 않는다', () => {
  const result = model.selectSponsoredContent(
    [ad({ id: 'recent' }), ad(), ad(), ad({ id: 'second' }), ad({ id: 'third' })],
    selection({ shownAt: { recent: now - 1_000 } }),
  );
  assert.deepEqual(
    result.map((item) => item.id),
    ['campaign-1', 'second'],
  );
});
test('일반 목록 순서를 유지하고 합의된 간격에만 광고를 삽입한다', () => {
  const items = ['one', 'two', 'three'];
  assert.deepEqual(model.insertSponsoredRows(items, [ad()], null), items);
  assert.deepEqual(model.insertSponsoredRows(items, [], 2), items);
  assert.deepEqual(model.insertSponsoredRows(items, [ad()], 2), ['one', 'two', ad(), 'three']);
});
test('선택 광고를 헤더에 표시하면 같은 광고를 목록에서 제외하고 전체 개수도 제한한다', () => {
  const items = ['one', 'two', 'three', 'four'];
  assert.deepEqual(
    model.insertSponsoredRows(items, [ad(), ad({ id: 'second' }), ad({ id: 'third' })], 2, {
      headerId: 'campaign-1',
      maxCount: 2,
    }),
    ['one', 'two', ad({ id: 'second' }), 'three', 'four'],
  );
});
test('예전 개인화·지역 정보는 버리고 숨김 ID만 복원한다', () => {
  assert.equal(typeof model.parseAdVisibility, 'function');
  assert.deepEqual(
    model.parseAdVisibility(
      JSON.stringify({
        personalization: true,
        region: { code: '11680', name: '강남구' },
        hiddenIds: ['a', 'a', 2, ''],
      }),
    ),
    { hiddenIds: ['a'] },
  );
  assert.deepEqual(model.parseAdVisibility('broken'), { hiddenIds: [] });
});
const storage = (disk) => ({
  getItem: async (key) => disk.get(key) ?? null,
  setItem: async (key, value) => {
    disk.set(key, value);
  },
});
test('광고 소스가 없으면 지도 이동 상태를 갱신하지 않고 준비 후 마지막 영역만 반영한다', async () => {
  assert.equal(typeof model.createAdViewportScheduler, 'function');
  const updates = [];
  const scheduler = model.createAdViewportScheduler((value) => updates.push(value), 10);
  scheduler.update(bounds, false);
  await new Promise((resolve) => setTimeout(resolve, 25));
  assert.deepEqual(updates, []);
  scheduler.update({ ne: [127.02, 37.54], sw: [127, 37.53] }, true);
  scheduler.update(bounds, true);
  await new Promise((resolve) => setTimeout(resolve, 25));
  assert.deepEqual(updates, [bounds]);
  scheduler.update(bounds, true);
  scheduler.cancel();
  await new Promise((resolve) => setTimeout(resolve, 25));
  assert.deepEqual(updates, [bounds]);
});
test('계정별 숨김 저장을 분리하고 연속 변경은 모두 보존한다', async () => {
  assert.equal(typeof model.createAdVisibilitySession, 'function');
  const disk = new Map();
  const first = model.createAdVisibilitySession(storage(disk), 'member-1');
  const second = model.createAdVisibilitySession(storage(disk), 'member-2');
  await Promise.all([first.load(), second.load()]);
  await Promise.all([first.hide('a'), first.hide('b'), first.hide('a')]);
  assert.deepEqual(first.getSnapshot().hiddenIds, ['a', 'b']);
  assert.deepEqual(second.getSnapshot().hiddenIds, []);
  assert.deepEqual(JSON.parse(disk.get('member-1')), { hiddenIds: ['a', 'b'] });
});
test('저장 실패 시 숨김 처리된 것처럼 표시하지 않는다', async () => {
  assert.equal(typeof model.createAdVisibilitySession, 'function');
  const session = model.createAdVisibilitySession(
    {
      getItem: async () => null,
      setItem: async () => {
        throw new Error('disk full');
      },
    },
    'member-1',
  );
  await session.load();
  await assert.rejects(session.hide('a'));
  assert.deepEqual(session.getSnapshot().hiddenIds, []);
  assert.equal(session.getSnapshot().saving, false);
});
test('늦게 끝나는 복원과 숨김 요청을 순서대로 적용한다', async () => {
  assert.equal(typeof model.createAdVisibilitySession, 'function');
  let finishRead;
  const session = model.createAdVisibilitySession(
    {
      getItem: () =>
        new Promise((resolve) => {
          finishRead = resolve;
        }),
      setItem: async () => {},
    },
    'member-1',
  );
  const loading = session.load();
  await Promise.resolve();
  const saving = session.hide('new');
  finishRead(JSON.stringify({ hiddenIds: ['old'] }));
  await Promise.all([loading, saving]);
  assert.deepEqual(session.getSnapshot().hiddenIds, ['old', 'new']);
});
test('저장소 읽기 실패 시 광고를 준비 완료로 표시하지 않고 재시도한다', async () => {
  assert.equal(typeof model.createAdVisibilitySession, 'function');
  let unavailable = true;
  const session = model.createAdVisibilitySession(
    {
      getItem: async () => {
        if (unavailable) throw new Error('unavailable');
        return JSON.stringify({ hiddenIds: ['a'] });
      },
      setItem: async () => {},
    },
    'member-1',
  );
  await session.load();
  assert.equal(session.getSnapshot().ready, false);
  unavailable = false;
  await session.load();
  assert.equal(session.getSnapshot().ready, true);
  assert.deepEqual(session.getSnapshot().hiddenIds, ['a']);
});
