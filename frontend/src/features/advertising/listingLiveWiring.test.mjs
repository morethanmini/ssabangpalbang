import assert from 'node:assert/strict';
import test from 'node:test';
import {
  listingModelsWiring,
  listingOpenWiring,
  listingGalleryWiring,
  listingLiveRender,
} from './testUtils/listingWiring.mjs';
import { loadModule } from './testUtils/loadModule.mjs';
import { listing } from './testUtils/listingFixtures.mjs';
import { detailBody } from './testUtils/listingLiveFixtures.mjs';
const model = await loadModule('listingModel'),
  liveModel = await loadModule('listingLive');
test('실제 단지 광고 컴포넌트는 LIVE 카드로 연결하고 DISABLED에서는 예시 후보로 대체하지 않는다', async () => {
  const read = await listingModelsWiring(),
    row = listing();
  assert.deepEqual(read([], { items: [row] }, model.listingModelsFromSponsored), [row]);
  const preview = { id: 'listing-411', category: 'LISTING', apartmentIds: [101], listing: row };
  assert.deepEqual(read([preview], { items: [] }, model.listingModelsFromSponsored), []);
  assert.deepEqual(read([preview], undefined, model.listingModelsFromSponsored), [row]);
});
test('실제 LIVE 카드 선택 callback은 source 후보 없이도 정확한 매물 ID로 이동한다', async () => {
  const create = await listingOpenWiring(),
    pushes = [],
    closes = [];
  const row = listing();
  create(
    [],
    null,
    { items: [row] },
    { push: (route) => pushes.push(route) },
    (v) => closes.push(v),
    model.listingNavigationTargets,
  )(row);
  assert.deepEqual(pushes, [{ pathname: '/(app)/listing/[id]', params: { id: '411' } }]);
  assert.deepEqual(closes, [false]);
});
test('실제 매물 상세 갤러리는 swipe·인증 source를 전달하고 사진 revision 변경 때만 상태를 폐기한다', async () => {
  const props = await listingGalleryWiring(),
    row = listing(),
    media = { photos: [{ id: 'a', url: 'https://api.example.test/a' }] },
    source = () => ({ uri: 'https://api.example.test/a' });
  const first = props(row, media, 2, source),
    poll = props(row, { ...media }, 2, source),
    revised = props(row, media, 3, source);
  assert.equal(first.imageSource, source);
  assert.equal(first.swipe, true);
  assert.equal(first.key, poll.key);
  assert.notEqual(first.key, revised.key);
});
test('실제 매물 route의 LIVE branch는 공개 카드·검수 media·현재 사진 인증만 기존 Scene에 전달한다', async () => {
  const render = await listingLiveRender(),
    React = { createElement: (type, props) => ({ type, props }) };
  const value = { ...detailBody().data, mode: 'LIVE', requestStartedAt: Date.now() },
    source = () => null,
    back = () => {};
  const output = render(
    React,
    value,
    liveModel.listingCardForDisplay,
    liveModel.listingDetailMedia,
    source,
    back,
  );
  assert.equal(output.type, 'scene');
  assert.equal(output.props.item.listingId, 411);
  assert.equal(model.normalizeListingCard(output.props.item).listingId, 411);
  assert.equal(output.props.photoRevision, 2);
  assert.equal(output.props.imageSource, source);
  assert.equal(output.props.onBack, back);
  assert.equal(
    render(
      React,
      null,
      liveModel.listingCardForDisplay,
      liveModel.listingDetailMedia,
      source,
      back,
    ),
    null,
  );
});
