import assert from 'node:assert/strict';
import { Buffer } from 'node:buffer';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import * as ts from 'typescript';

const source = await readFile(new URL('./adModel.ts', import.meta.url), 'utf8').catch((error) => {
  if (error.code === 'ENOENT') return 'export {};';
  throw error;
});
const { outputText } = ts.transpileModule(source, {
  compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022 },
});
const model = await import(
  `data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`
);
const now = Date.parse('2026-10-23T01:00:00Z');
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
  placements: ['map', 'list', 'detail'],
  regionCodes: ['11680'],
  ...overrides,
});
const policy = { maxCount: 2, minRepeatMs: 60_000 };
const selection = (overrides = {}) => ({
  placement: 'list',
  regionCode: '11680',
  hiddenIds: [],
  shownAt: {},
  now,
  policy,
  ...overrides,
});

test('광고 한도 미합의·잘못된 설정이면 광고를 끼워 넣지 않는다', () => {
  assert.equal(typeof model.selectSponsoredContent, 'function');
  for (const p of [null, { maxCount: null, minRepeatMs: null }, { maxCount: -1, minRepeatMs: 0 }]) {
    assert.deepEqual(model.selectSponsoredContent([ad()], selection({ policy: p })), []);
  }
});
test('숨김·중지 사업자·미승인·만료·시작 전·다른 지역 광고는 제외한다', () => {
  assert.equal(typeof model.selectSponsoredContent, 'function');
  const rejected = [
    ad({ id: 'hidden' }),
    ad({ businessActive: false }),
    ad({ status: 'PAUSED' }),
    ad({ endsAt: '2026-10-22T00:00:00Z' }),
    ad({ startsAt: '2026-10-24T00:00:00Z' }),
    ad({ regionCodes: ['11710'] }),
    ad({ endsAt: 'broken' }),
    ad({ placements: ['detail'] }),
  ];
  assert.deepEqual(
    model.selectSponsoredContent(rejected, selection({ hiddenIds: ['hidden'] })),
    [],
  );
});
test('같은 캠페인의 중복·재노출 간격을 제한하고 최대 개수를 지킨다', () => {
  assert.equal(typeof model.selectSponsoredContent, 'function');
  const result = model.selectSponsoredContent(
    [ad({ id: 'recent' }), ad(), ad(), ad({ id: 'second' }), ad({ id: 'third' })],
    selection({ shownAt: { recent: now - 1_000 } }),
  );
  assert.deepEqual(
    result.map((item) => item.id),
    ['campaign-1', 'second'],
  );
});
test('개인화 거부·철회 시 관심 단지나 기기 위치를 요청 데이터에 포함하지 않는다', () => {
  assert.equal(typeof model.buildAdTargeting, 'function');
  const result = model.buildAdTargeting(
    { personalization: false, region: { code: '11680', name: '강남구' } },
    [1, 2],
  );
  assert.deepEqual(result, { regionCode: '11680' });
  assert.deepEqual(model.buildAdTargeting({ personalization: false, region: null }, [1]), {});
});
test('개인화 동의가 있을 때만 유효한 관심 단지를 전달한다', () => {
  assert.equal(typeof model.buildAdTargeting, 'function');
  assert.deepEqual(
    model.buildAdTargeting({ personalization: true, region: null }, [2, 2, -1, NaN]),
    {
      favoriteApartmentIds: [2],
    },
  );
});
test('저장 형식 오류·서울 외 지역·명시적 동의가 아닌 값은 안전한 기본값으로 복원한다', () => {
  assert.equal(typeof model.parseAdPreferences, 'function');
  assert.deepEqual(model.parseAdPreferences('broken'), {
    personalization: false,
    region: null,
    hiddenIds: [],
    personalizationUpdatedAt: null,
  });
  const restored = model.parseAdPreferences(
    JSON.stringify({
      personalization: 'true',
      region: { code: '41135', name: '분당구' },
      hiddenIds: ['a', 'a', 2],
    }),
  );
  assert.equal(restored.personalization, false);
  assert.equal(restored.region, null);
  assert.deepEqual(restored.hiddenIds, ['a']);
});
test('광고가 비어 있어도 일반 목록 순서·개수가 그대로 유지된다', () => {
  assert.equal(typeof model.insertSponsoredRows, 'function');
  const items = ['one', 'two', 'three'];
  assert.deepEqual(model.insertSponsoredRows(items, [ad()], null), items);
  assert.deepEqual(model.insertSponsoredRows(items, [], 2), items);
  assert.deepEqual(model.insertSponsoredRows(items, [ad()], 2), ['one', 'two', ad(), 'three']);
});
test('늦게 끝난 복원이 사용자의 새 설정을 덮어쓰지 않고 연속 저장을 보존한다', async () => {
  assert.equal(typeof model.createAdPreferencesSession, 'function');
  const disk = new Map();
  const session = model.createAdPreferencesSession(
    {
      getItem: async (key) => disk.get(key) ?? null,
      setItem: async (key, value) => {
        disk.set(key, value);
      },
    },
    'member-1',
  );
  await session.load();
  await Promise.all([
    session.update((value) => ({ ...value, region: { code: '11680', name: '강남구' } })),
    session.update((value) => ({ ...value, hiddenIds: [...value.hiddenIds, 'campaign-1'] })),
  ]);
  const restored = model.createAdPreferencesSession(
    {
      getItem: async (key) => disk.get(key) ?? null,
      setItem: async () => {},
    },
    'member-1',
  );
  await restored.load();
  assert.equal(restored.getSnapshot().preferences.region.code, '11680');
  assert.deepEqual(restored.getSnapshot().preferences.hiddenIds, ['campaign-1']);
});
test('설정 저장 실패를 성공으로 표시하지 않고 기존 선택을 유지한다', async () => {
  assert.equal(typeof model.createAdPreferencesSession, 'function');
  const session = model.createAdPreferencesSession(
    {
      getItem: async () => null,
      setItem: async () => {
        throw new Error('disk full');
      },
    },
    'member-1',
  );
  await session.load();
  await assert.rejects(session.update((p) => ({ ...p, personalization: true })));
  assert.equal(session.getSnapshot().preferences.personalization, false);
});
test('다른 계정의 광고 선택·숨김 이력을 읽지 않는다', async () => {
  assert.equal(typeof model.createAdPreferencesSession, 'function');
  const disk = new Map();
  const storage = {
    getItem: async (key) => disk.get(key) ?? null,
    setItem: async (key, value) => {
      disk.set(key, value);
    },
  };
  const first = model.createAdPreferencesSession(storage, 'member-1');
  const second = model.createAdPreferencesSession(storage, 'member-2');
  await first.load();
  await first.update((p) => ({ ...p, personalization: true, hiddenIds: ['a'] }));
  await second.load();
  assert.equal(second.getSnapshot().preferences.personalization, false);
  assert.deepEqual(second.getSnapshot().preferences.hiddenIds, []);
});

test('잘못된 형식의 지역 코드는 요청에 전달되지 않도록 복원 시 제거한다', () => {
  assert.equal(
    model.parseAdPreferences(JSON.stringify({ region: { code: 11680, name: '강남구' } })).region,
    null,
  );
});

test('복원 도중 요청한 설정 변경은 복원 후 적용되어 기존 숨김과 새 숨김을 모두 보존한다', async () => {
  let finishRead;
  const session = model.createAdPreferencesSession(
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
  const saving = session.update((p) => ({ ...p, hiddenIds: [...p.hiddenIds, 'new-ad'] }));
  finishRead(JSON.stringify({ hiddenIds: ['old-ad'] }));
  await Promise.all([loading, saving]);
  assert.deepEqual(session.getSnapshot().preferences.hiddenIds, ['old-ad', 'new-ad']);
  assert.equal(session.getSnapshot().saving, false);
});

test('기기 저장소 읽기 실패 시 동의를 복원한 것처럼 처리하지 않고 재시도할 수 있다', async () => {
  let unavailable = true;
  const session = model.createAdPreferencesSession(
    {
      getItem: async () => {
        if (unavailable) throw new Error('unavailable');
        return JSON.stringify({ personalization: true });
      },
      setItem: async () => {},
    },
    'member-1',
  );
  await session.load();
  assert.equal(session.getSnapshot().ready, false);
  assert.equal(session.getSnapshot().preferences.personalization, false);
  unavailable = false;
  await session.load();
  assert.equal(session.getSnapshot().ready, true);
  assert.equal(session.getSnapshot().preferences.personalization, true);
});
