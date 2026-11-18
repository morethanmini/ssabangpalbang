import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
import { detailBody, DETAIL_NOW, PHOTO_ID } from './testUtils/presaleDetailFixtures.mjs';
const m = await loadModule('presaleDetail');
const response = (body = detailBody(), status = 200) =>
  new Response(JSON.stringify(body), { status });
const read = (body = detailBody(), status = 200) =>
  m.fetchPresaleDetail(
    12,
    async () => response(body, status),
    7,
    undefined,
    () => DETAIL_NOW,
  );

test('공개 성공 상세를 조회하여 원본 관리 필드 없이 동일 캠페인과 정밀 가격을 반환', async () => {
  assert.equal(typeof m.fetchPresaleDetail, 'function');
  const r = await read();
  assert.equal(r.mode, 'LIVE');
  assert.equal(r.item.campaignId, 12);
  assert.equal(r.item.price.minWon, '9007199254740993');
  assert.equal(r.photos[0].id, PHOTO_ID);
  assert.equal(r.photoRevision, 3);
  assert.equal(JSON.stringify(r).includes('private'), false);
  assert.deepEqual(r.item.photos, []);
});
test('다른 ID·비서울·미승인·업체 중지·기간·오염 유형은 성공 상세로 쓰지 않는다', async () => {
  for (const change of [
    (b) => (b.data.advertisement.campaignId = 13),
    (b) => (b.data.presale.campaignId = 13),
    (b) => (b.data.advertisement.id = 'presale-13'),
    (b) => (b.data.advertisement.regionCodes = ['11999']),
    (b) => (b.data.advertisement.status = 'SUSPENDED'),
    (b) => (b.data.advertisement.businessActive = false),
    (b) => (b.data.advertisement.endsAt = b.data.asOf),
    (b) => (b.data.advertisement.startsAt = '2027-01-01T00:00:00Z'),
    (b) => (b.data.advertisement.campaignType = 'LISTING'),
    (b) => (b.data.advertisement.revision = 0),
    (b) => (b.code = 'CAMPAIGN_PREVIEW_SUCCESS'),
  ]) {
    const b = detailBody();
    change(b);
    await assert.rejects(read(b));
  }
});
test('정확한 차단 404만 unavailable이며 인증·서버·오염 오류를 빈 성공으로 바꾸지 않는다', async () => {
  assert.deepEqual(await read({ success: false, code: 'CAMPAIGN_NOT_FOUND', data: null }, 404), {
    mode: 'UNAVAILABLE',
  });
  for (const [status, b] of [
    [401, {}],
    [403, {}],
    [503, {}],
    [404, { success: false, code: 'OTHER', data: null }],
    [404, { success: false, code: 'CAMPAIGN_NOT_FOUND', data: { secret: true } }],
  ])
    await assert.rejects(read(b, status));
});
test('사진은 같은 캠페인 content 경로·UUID·형식·양수 크기·대표/중복만 허용', async () => {
  for (const change of [
    (b) => (b.data.photos[0].contentPath = 'https://other.example.test/image'),
    (b) => (b.data.photos[0].contentPath = b.data.photos[0].contentPath + '?token=x'),
    (b) => (b.data.photos[0].contentPath = b.data.photos[0].contentPath.replace('/12/', '/13/')),
    (b) => (b.data.photos[0].contentType = 'image/svg+xml'),
    (b) => (b.data.photos[0].width = 0),
    (b) => b.data.photos.push({ ...b.data.photos[0] }),
    (b) => (b.data.representativePhotoId = 'not-in-manifest'),
    (b) => (b.data.photoRevision = -1),
  ]) {
    const b = detailBody();
    change(b);
    await assert.rejects(read(b));
  }
  const b = detailBody();
  b.data.photos = [];
  b.data.representativePhotoId = null;
  assert.deepEqual((await read(b)).photos, []);
});
test('요청 세션·비캐시·취소 신호를 유지하고 응답 이후 취소도 거부', async () => {
  const abort = new AbortController();
  let sent = 0;
  await assert.rejects(
    m.fetchPresaleDetail(
      12,
      async (path, init, options) => {
        sent++;
        assert.equal(path, '/api/v1/advertising/presale-campaigns/12');
        assert.equal(init.cache, 'no-store');
        assert.equal(init.credentials, 'omit');
        assert.equal(init.signal, abort.signal);
        assert.deepEqual(options, { expectedSessionVersion: 7 });
        abort.abort();
        return response();
      },
      7,
      abort.signal,
      () => DETAIL_NOW,
    ),
    { name: 'AbortError' },
  );
  for (const id of [0, -1, NaN, 1.2, Number.MAX_SAFE_INTEGER + 1])
    await assert.rejects(
      m.fetchPresaleDetail(
        id,
        async () => {
          sent++;
          return response();
        },
        7,
      ),
    );
  assert.equal(sent, 1);
});
test('신선도는 요청 시작부터 30초이며 비활성·오류·만료 상세를 표시하지 않는다', async () => {
  const r = await read();
  assert.equal(m.currentPresaleDetail(r, true, false, DETAIL_NOW + 29_999)?.item.campaignId, 12);
  for (const [active, error, now] of [
    [false, false, DETAIL_NOW],
    [true, true, DETAIL_NOW],
    [true, false, DETAIL_NOW - 1],
    [true, false, DETAIL_NOW + 30_000],
  ])
    assert.equal(m.currentPresaleDetail(r, active, error, now), null);
  const b = detailBody();
  b.data.advertisement.endsAt = '2026-10-29T07:00:01Z';
  const expiring = await read(b);
  assert.equal(m.currentPresaleDetail(expiring, true, false, DETAIL_NOW + 1000), null);
});
