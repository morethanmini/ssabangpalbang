import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
import {
  listingDetailSelectionFactory,
  presaleGalleryProps,
  presaleSwipeEnabled,
} from './testUtils/componentContracts.mjs';
const model = await loadModule('presaleDetail');
test('분양 상세는 공통 갤러리의 슬라이드 모드로 연결한다', async () => {
  assert.equal(await presaleSwipeEnabled(), true);
});
const NOW = Date.parse('2026-10-28T03:00:00Z');
const ad = (patch = {}) => ({
  id: 'presale-12',
  category: 'PRESALE',
  advertiserName: '예시 분양사',
  title: '분양 안내',
  description: '공식 공고 확인',
  status: 'APPROVED',
  businessActive: true,
  startsAt: '2026-10-01T00:00:00Z',
  endsAt: '2026-11-01T00:00:00Z',
  regionCodes: ['11200'],
  photos: [{ id: 'front', url: 'https://cdn.example.test/front.png', privateKey: 'secret' }],
  presale: {
    campaignId: 12,
    siteName: '옥수 예시 단지',
    address: '서울 성동구 예시로',
    supply: { totalUnits: 240, availableUnits: 12, asOf: '2026-10-27', source: '공식 모집 공고' },
    price: {
      minWon: '1450000000',
      maxWon: '1600000000',
      basis: '전용 84㎡',
      asOf: '2026-10-27',
      source: '공식 모집 공고',
    },
    officialUrl: 'https://presale.example.test/notice',
    officialLinkReviewed: true,
    contract: 'secret',
  },
  ...patch,
});
test('같은 캠페인·서울 광고만 명시적 표시 필드로 전달하고 관리 메타데이터는 제거', () => {
  const result = model.buildPresaleDetail(ad(), NOW);
  assert.equal(result.campaignId, 12);
  assert.equal(result.siteName, '옥수 예시 단지');
  assert.deepEqual(result.photos, [{ id: 'front', url: 'https://cdn.example.test/front.png' }]);
  assert.equal(JSON.stringify(result).includes('secret'), false);
  for (const patch of [
    { id: 'presale-13' },
    { category: 'LISTING' },
    { regionCodes: ['11999'] },
    { regionCodes: ['26110'] },
    { presale: undefined },
  ])
    assert.equal(model.buildPresaleDetail(ad(patch), NOW), null);
});
test('가격 정밀도·기준일·출처를 보존하며 누락/불완전 값은 추정하지 않는다', () => {
  const result = model.buildPresaleDetail(ad(), NOW);
  assert.equal(model.presalePriceLabel(result.price), '14억 5,000만원 ~ 16억원');
  assert.equal(
    model.presalePriceLabel({ minWon: '9007199254740993', maxWon: null }),
    '90,071,992억 5,474만 993원부터',
  );
  const raw = ad();
  raw.presale.supply = { totalUnits: 10, availableUnits: 11, asOf: '2026-02-30', source: 'x' };
  raw.presale.price = { minWon: 1, maxWon: '2', basis: 'x', asOf: 'bad', source: 'x' };
  const bad = model.buildPresaleDetail(raw, NOW);
  assert.equal(bad.supply, null);
  assert.equal(bad.price, null);
  assert.equal(model.presalePriceLabel(bad.price), '가격 안내 미제공');
});
test('승인·업체·기간을 현재 시각으로 검증하고 경계 이후 공식 안내를 차단', () => {
  const row = model.buildPresaleDetail(ad(), NOW);
  assert.equal(model.presaleAvailable(row, NOW), true);
  assert.equal(model.presaleAvailable(row, Date.parse(row.endsAt)), false);
  for (const patch of [{ status: 'PAUSED' }, { businessActive: false }, { startsAt: 'bad' }])
    assert.equal(model.presaleAvailable(model.buildPresaleDetail(ad(patch), NOW), NOW), false);
});
test('검수 안 된 링크와 비 HTTPS·자격증명·로컬·IP·관리자 경로는 열기 전 거부', () => {
  const raw = ad();
  for (const url of [
    'http://example.com',
    'javascript:alert(1)',
    'https://u:p@example.com',
    'https://localhost/x',
    'https://127.0.0.1',
    'https://[::1]',
    'https://example.local',
    'https://example.com:8443',
    'https://example.com/api/v1/admin/bm',
    'https://example.com/%61pi/v1/admin/bm',
    'https://example.com#login',
  ]) {
    const row = model.buildPresaleDetail(
      { ...raw, presale: { ...raw.presale, officialUrl: url } },
      NOW,
    );
    assert.equal(model.officialLinkTicket(row, NOW), null, url);
  }
  assert.equal(
    model.officialLinkTicket(
      model.buildPresaleDetail(
        { ...raw, presale: { ...raw.presale, officialLinkReviewed: false } },
        NOW,
      ),
      NOW,
    ),
    null,
  );
});
test('확인창 티켓은 도메인만 안내하고 확인 시 변경/만료/해제/언마운트 상태를 재검증', async () => {
  const row = model.buildPresaleDetail(ad(), NOW),
    ticket = model.officialLinkTicket(row, NOW),
    opened = [];
  assert.deepEqual(ticket, {
    campaignId: 12,
    url: 'https://presale.example.test/notice',
    host: 'presale.example.test',
  });
  const open = async (u) => opened.push(u);
  for (const current of [
    null,
    { ...row, officialLinkReviewed: false },
    { ...row, officialUrl: 'https://other.example.test' },
    { ...row, campaignId: 13 },
    { ...row, status: 'PAUSED' },
  ])
    assert.equal(await model.followOfficialLink(ticket, current, NOW, open), 'UNAVAILABLE');
  assert.equal(
    await model.followOfficialLink(ticket, row, Date.parse(row.endsAt), open),
    'UNAVAILABLE',
  );
  assert.deepEqual(opened, []);
  assert.equal(await model.followOfficialLink(ticket, row, NOW, open), 'OPENED');
  assert.deepEqual(opened, ['https://presale.example.test/notice']);
  assert.equal(
    await model.followOfficialLink(ticket, row, NOW, async () => {
      throw Error('device');
    }),
    'FAILED',
  );
});
test('앱 상세 요청은 정확한 경로·세션·취소·비캐시 경계를 유지하고 차단 404만 소비', async () => {
  let calls = 0;
  const controller = new AbortController();
  const transport = async (path, init, options) => {
    calls++;
    assert.equal(path, '/api/v1/advertising/presale-campaigns/12');
    assert.equal(init.credentials, 'omit');
    assert.equal(init.cache, 'no-store');
    assert.equal(init.signal, controller.signal);
    assert.deepEqual(options, { expectedSessionVersion: 7 });
    return new Response(
      JSON.stringify({ success: false, code: 'CAMPAIGN_NOT_FOUND', data: null }),
      { status: 404 },
    );
  };
  assert.equal(
    await model.fetchPresaleDetailStatus(12, transport, 7, controller.signal),
    'UNAVAILABLE',
  );
  for (const id of [0, -1, NaN, 1.2, Number.MAX_SAFE_INTEGER + 1])
    await assert.rejects(model.fetchPresaleDetailStatus(id, transport, 7));
  controller.abort();
  await assert.rejects(model.fetchPresaleDetailStatus(12, transport, 7, controller.signal), {
    name: 'AbortError',
  });
  assert.equal(calls, 1);
  for (const [status, body] of [
    [200, { success: true, data: { secret: true } }],
    [404, { success: false, code: 'OTHER', data: null }],
    [404, { success: false, code: 'CAMPAIGN_NOT_FOUND', data: { secret: true } }],
  ])
    await assert.rejects(
      model.fetchPresaleDetailStatus(
        12,
        async () => new Response(JSON.stringify(body), { status }),
        7,
      ),
    );
});
test('비동기 응답 이후 취소도 무시하지 않고 core/인증/ID/화면 활성 상태를 gate', async () => {
  const abort = new AbortController();
  await assert.rejects(
    model.fetchPresaleDetailStatus(
      12,
      async () => {
        abort.abort();
        return new Response('{}', { status: 404 });
      },
      1,
      abort.signal,
    ),
    { name: 'AbortError' },
  );
  const base = { rawId: '12', core: false, authenticated: true, enabled: true, sessionVersion: 7 };
  assert.deepEqual(model.presaleRouteDescriptor(base), {
    kind: 'REQUEST',
    campaignId: 12,
    queryKey: ['advertising', 'presale-detail', 7, 12],
  });
  for (const [patch, kind] of [
    [{ core: true }, 'CORE_BLOCKED'],
    [{ authenticated: false }, 'AUTH_REQUIRED'],
    [{ rawId: ['12'] }, 'INVALID'],
    [{ rawId: '012' }, 'INVALID'],
    [{ sessionVersion: -1 }, 'INVALID'],
    [{ enabled: false }, 'INACTIVE'],
  ])
    assert.equal(model.presaleRouteDescriptor({ ...base, ...patch }).kind, kind);
});
test('실제 광고 open 핸들러가 선택한 동일 분양 캠페인의 상세로 연결', async () => {
  let selected = null;
  const open = (await listingDetailSelectionFactory())(
    () => {},
    () => {},
    () => null,
    () => null,
    (value) => {
      selected = value;
    },
    model.buildPresaleDetail,
    NOW,
  );
  open(ad());
  assert.equal(selected?.campaignId, 12);
  open(ad({ id: 'presale-13' }));
  assert.equal(selected?.campaignId, 12);
});
test('분양 상세 공통 갤러리에 공개 사진과 대표 ID를 전달', async () => {
  const row = model.buildPresaleDetail(ad({ representativePhotoId: 'front' }), NOW);
  assert.deepEqual((await presaleGalleryProps())(row), {
    photos: [{ id: 'front', url: 'https://cdn.example.test/front.png' }],
    representativeId: 'front',
  });
});
