import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
import { listing } from './testUtils/listingFixtures.mjs';
import {
  listingDetailSelectionFactory,
  listingDetailGalleryProps,
} from './testUtils/componentContracts.mjs';
const model = await loadModule('listingModel');
const photo = (id, more = {}) => ({ id, url: `https://cdn.example.test/${id}.png`, ...more });
const ad = (more = {}) => ({
  id: 'listing-411',
  category: 'LISTING',
  apartmentIds: [101],
  listing: listing(),
  photos: [photo('front'), photo('room')],
  representativePhotoId: 'room',
  ...more,
});

test('상세 표시 모델은 선택한 매물의 정확한 호가와 공개 사진 필드만 전달한다', () => {
  const result = model.buildListingDetailPresentation(
    ad({
      photos: [photo('front', { storageKey: 'private', rightsEvidence: 'private', adminId: 9 })],
      storageKey: 'private',
      listing: listing({ price: { saleWon: '9007199254740993' } }),
    }),
  );
  assert.equal(result.item.price.saleWon, '9007199254740993');
  assert.deepEqual(result.media, { photos: [photo('front')], representativePhotoId: 'room' });
});
test('다른 매물 ID·단지·유형 또는 잘못된 행에는 미디어를 연결하지 않는다', () => {
  for (const input of [
    ad({ id: 'listing-412' }),
    ad({ apartmentIds: [102] }),
    ad({ category: 'SERVICE' }),
    ad({ listing: listing({ sourceEvidence: 'private' }) }),
  ])
    assert.equal(model.buildListingDetailPresentation(input), null);
});
test('만료·비공개·잘못된 등록 사진을 legacy fallback으로 다시 노출하지 않는다', () => {
  for (const photos of [
    [photo('old', { expiresAt: '2000-01-01T00:00:00Z' })],
    [photo('private', { url: 'https://cdn.example.test/api/v1/admin/photos/1' })],
    'invalid',
  ]) {
    const result = model.buildListingDetailPresentation(
      ad({ photos, imageUri: 'https://cdn.example.test/old.png', imageSource: 17 }),
    );
    assert.deepEqual(result.media.photos, []);
    assert.equal(result.media.imageUri, undefined);
    assert.equal(result.media.imageSource, undefined);
  }
});
test('등록 사진이 없는 legacy 단일 이미지와 무사진을 구분한다', () => {
  const result = model.buildListingDetailPresentation(
    ad({ photos: [], representativePhotoId: undefined, imageSource: 17 }),
  );
  assert.equal(result.media.imageSource, 17);
  assert.deepEqual(result.media.photos, []);
  const absent = model.buildListingDetailPresentation(
    ad({ photos: undefined, representativePhotoId: undefined }),
  );
  assert.deepEqual(absent.media.photos, []);
  assert.equal(absent.media.imageSource, undefined);
  assert.equal(absent.media.imageUri, undefined);
});
test('legacy 이미지의 private URL·요청 헤더·비공개 메타데이터는 상세로 보내지 않는다', () => {
  for (const source of [
    { uri: 'https://localhost/private.png' },
    { uri: 'https://cdn.example.test/x.png', headers: { Authorization: 'private' } },
  ]) {
    const result = model.buildListingDetailPresentation(ad({ photos: [], imageSource: source }));
    assert.equal(result.media.imageSource, undefined);
  }
});
test('실제 open 콜백은 선택 매물의 미디어를 상태에 저장하고 잘못된 선택은 거부한다', async () => {
  const create = await listingDetailSelectionFactory();
  let selected = null;
  const open = create(
    (value) => {
      selected = value;
    },
    () => {},
    model.normalizeListingCard,
    model.buildListingDetailPresentation,
  );
  open(ad());
  assert.deepEqual(selected.media?.photos, [photo('front'), photo('room')]);
  assert.equal(selected.item?.listingId, 411);
  open(ad({ id: 'listing-412' }));
  assert.equal(selected.item?.listingId, 411);
});
test('실제 상세의 공통 갤러리는 photos와 대표 ID를 그대로 받는다', async () => {
  const propsFor = await listingDetailGalleryProps();
  const result = propsFor({ photos: [photo('front')], representativePhotoId: 'front' }, listing());
  assert.deepEqual(result.photos, [photo('front')]);
  assert.equal(result.representativeId, 'front');
});
