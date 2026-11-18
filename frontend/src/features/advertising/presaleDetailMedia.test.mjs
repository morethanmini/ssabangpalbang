import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
import { detailBody, DETAIL_NOW, PHOTO_ID } from './testUtils/presaleDetailFixtures.mjs';
import { presaleGalleryResetKey } from './testUtils/componentContracts.mjs';
const model = await loadModule('presaleDetail');
const media = await loadModule('presaleDetailMedia');
const read = (body = detailBody()) =>
  model.fetchPresaleDetail(
    12,
    async () => new Response(JSON.stringify(body)),
    7,
    undefined,
    () => DETAIL_NOW,
  );

test('사진 검수 revision 변경만 실제 갤러리의 실패·선택·전체화면 상태를 폐기한다', async () => {
  const live = await read(),
    key = await presaleGalleryResetKey();
  const initial = media.presaleDetailWithPhotos(live, 'https://api.example.test');
  const normalPoll = media.presaleDetailWithPhotos(
    { ...live, asOf: '2026-10-29T07:00:20Z', requestStartedAt: DETAIL_NOW + 20_000 },
    'https://api.example.test',
  );
  assert.equal(key(initial), key(normalPoll));
  const revised = media.presaleDetailWithPhotos(
    { ...live, photoRevision: 4 },
    'https://api.example.test',
  );
  assert.deepEqual(initial.photos, revised.photos);
  assert.notEqual(key(initial), key(revised));
});
test('현재 캠페인 content 경로에만 메모리 인증을 전달하고 상세 모델에는 토큰을 남기지 않는다', async () => {
  const live = await read(),
    item = media.presaleDetailWithPhotos(live, 'https://api.example.test');
  const url = `https://api.example.test/api/v1/advertising/presale-campaigns/12/photos/${PHOTO_ID}/content`;
  assert.deepEqual(item.photos, [{ id: PHOTO_ID, url }]);
  assert.deepEqual(
    media.presalePhotoSource(url, live, 'https://api.example.test', 'session-token', true),
    { uri: url, headers: { Authorization: 'Bearer session-token' }, cache: 'reload' },
  );
  assert.equal(JSON.stringify(live).includes('session-token'), false);
  assert.equal(JSON.stringify(item).includes('session-token'), false);
  for (const target of [
    'https://evil.example.test/x',
    url + '?token=x',
    url.replace('/12/', '/13/'),
    url.replace('/photos/', '/admin/'),
  ])
    assert.equal(
      media.presalePhotoSource(target, live, 'https://api.example.test', 'session-token', true),
      null,
    );
  assert.equal(media.presalePhotoSource(url, live, 'https://api.example.test', null, true), null);
  assert.equal(
    media.presalePhotoSource(url, live, 'https://api.example.test', 'session-token', false),
    null,
  );
  assert.deepEqual(media.presaleDetailWithPhotos(live, 'https://u:p@api.example.test').photos, []);
});
test('공식 안내 확인은 서버 재검증 후 같은 현재 URL일 때만 연다', async () => {
  const live = await read(),
    ticket = model.officialLinkTicket(live.item, DETAIL_NOW),
    opened = [];
  assert.equal(
    await media.confirmPresaleOfficial(
      ticket,
      () => read(),
      () => true,
      async (u) => opened.push(u),
      () => DETAIL_NOW,
    ),
    'OPENED',
  );
  assert.deepEqual(opened, ['https://presale.example.test/notice']);
  for (const change of [
    (b) => (b.data.presale.officialUrl = 'https://new.example.test'),
    (b) => (b.data.presale.officialLinkReviewed = false),
  ]) {
    const b = detailBody();
    change(b);
    assert.equal(
      await media.confirmPresaleOfficial(
        ticket,
        () => read(b),
        () => true,
        async (u) => opened.push(u),
        () => DETAIL_NOW,
      ),
      'UNAVAILABLE',
    );
  }
  assert.equal(opened.length, 1);
});
test('중지·지연·로그아웃·이탈·검증 실패 중에는 외부 opener를 실행하지 않는다', async () => {
  const live = await read(),
    ticket = model.officialLinkTicket(live.item, DETAIL_NOW);
  let calls = 0;
  const open = async () => calls++;
  assert.equal(
    await media.confirmPresaleOfficial(
      ticket,
      async () => ({ mode: 'UNAVAILABLE' }),
      () => true,
      open,
      () => DETAIL_NOW,
    ),
    'UNAVAILABLE',
  );
  assert.equal(
    await media.confirmPresaleOfficial(
      ticket,
      () => read(),
      () => true,
      open,
      () => DETAIL_NOW + 30_000,
    ),
    'UNAVAILABLE',
  );
  let current = true;
  assert.equal(
    await media.confirmPresaleOfficial(
      ticket,
      async () => {
        current = false;
        return read();
      },
      () => current,
      open,
      () => DETAIL_NOW,
    ),
    'UNAVAILABLE',
  );
  assert.equal(
    await media.confirmPresaleOfficial(
      ticket,
      async () => {
        throw Error('HTTP');
      },
      () => true,
      open,
      () => DETAIL_NOW,
    ),
    'FAILED',
  );
  assert.equal(
    await media.confirmPresaleOfficial(
      ticket,
      () => read(),
      () => false,
      open,
      () => DETAIL_NOW,
    ),
    'UNAVAILABLE',
  );
  assert.equal(calls, 0);
});
