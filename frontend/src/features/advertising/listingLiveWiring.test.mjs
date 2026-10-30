import assert from 'node:assert/strict';
import test from 'node:test';
import {
  listingModelsWiring,
  listingOpenWiring,
  listingGalleryWiring,
  listingLiveRender,
  listingComponent,
  hookState,
  hostReact,
  treeNodes,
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

// Break caught: ERROR/empty must not be rendered as DISABLED, and retry must remain reachable.
test('실제 단지 광고는 최초 오류에 재시도를 제공하고 재시도 중에는 목록을 닫지 않는다', async () => {
  const create = await listingComponent('../AdPlacements.tsx', 'ContextualDetailAds', [
    'React',
    'useRouter',
    'useSponsoredAds',
    'useState',
    'useSafeAreaInsets',
    'useWindowDimensions',
    'filterPartnerCards',
    'listingModelsFromSponsored',
    'listingNavigationTargets',
    'isCoreTrack',
    'Pressable',
    'Text',
    'View',
    'Modal',
    'ScrollView',
    'GlassSurface',
    'Ionicons',
    'AdDisclosure',
    'ListingSection',
    'SponsoredCard',
    'PartnerServiceSection',
    'styles',
    'DARK_GREEN_COLOR',
  ]);
  const hooks = hookState(),
    retry = () => {},
    render = create({
      React: hostReact,
      useRouter: () => ({}),
      useSponsoredAds: () => ({ ads: [], source: null }),
      ...hooks,
      useSafeAreaInsets: () => ({ top: 0, bottom: 0 }),
      useWindowDimensions: () => ({ height: 844, fontScale: 1 }),
      filterPartnerCards: () => [],
      ...model,
      isCoreTrack: false,
      Pressable: 'button',
      Text: 'text',
      View: 'view',
      Modal: 'modal',
      ScrollView: 'scroll',
      GlassSurface: 'glass',
      Ionicons: 'icon',
      AdDisclosure: 'disclosure',
      ListingSection: 'list',
      SponsoredCard: 'card',
      PartnerServiceSection: 'partners',
      styles: {},
      DARK_GREEN_COLOR: '#000',
    });
  const props = {
    apartmentId: 101,
    districtCode: null,
    liveListings: {
      items: [],
      mode: 'ERROR',
      hasMore: false,
      hiddenIds: [],
      retry,
      retrying: false,
    },
  };
  const draw = () => {
    hooks.begin();
    return render(props);
  };
  const first = draw();
  assert.notEqual(first, null, 'a first-page failure must expose an entry');
  treeNodes(first)
    .find((n) => n.props?.accessibilityLabel === '이 단지의 중개 매물·제휴 광고 보기')
    .props.onPress();
  const open = draw(),
    button = treeNodes(open).find((n) => n.props?.accessibilityLabel === '중개 매물 다시 확인');
  assert.equal(button?.props.onPress, retry);
  assert.equal(treeNodes(open).find((n) => n.type === 'list').props.mode, 'ERROR');
  props.liveListings = { ...props.liveListings, mode: 'LOADING', retrying: true };
  assert.equal(treeNodes(draw()).find((n) => n.type === 'modal').props.visible, true);
  props.liveListings = { ...props.liveListings, mode: 'DISABLED', retrying: false };
  assert.equal(draw(), null, 'server gate=false must still remove the entry');
});

// Break caught: a native image failure must not suppress approved photos forever after token refresh.
test('실제 swipe 갤러리는 같은 revision의 사진 오류를 현재 인증으로 재시도한다', async () => {
  const photoModel = await loadModule('adPhotos');
  const create = await listingComponent('../AdPhotoGallery.tsx', 'SwipeGallery', [
    'React',
    'useState',
    'useRef',
    'galleryView',
    'galleryStep',
    'galleryIndexForOffset',
    'View',
    'Text',
    'Pressable',
    'Ionicons',
    'PhotoPager',
    'FullscreenGallery',
    'styles',
    'LABEL_COLOR',
  ]);
  const hooks = hookState(),
    render = create({
      React: hostReact,
      ...hooks,
      ...photoModel,
      View: 'view',
      Text: 'text',
      Pressable: 'button',
      Ionicons: 'icon',
      PhotoPager: 'pager',
      FullscreenGallery: 'fullscreen',
      styles: {},
      LABEL_COLOR: '#000',
    });
  let token = 'old';
  const photos = [
      { id: 'a', url: 'https://api.example.test/a' },
      { id: 'b', url: 'https://api.example.test/b' },
    ],
    props = {
      photos,
      accessibilityLabel: '매물 사진',
      imageSource: (photo) => ({ uri: photo.url, headers: { Authorization: token } }),
    };
  const draw = () => {
    hooks.begin();
    return render(props);
  };
  treeNodes(draw())
    .find((n) => n.props?.onLayout)
    .props.onLayout({ nativeEvent: { layout: { width: 390 } } });
  let pager = treeNodes(draw()).find((n) => n.type === 'pager');
  pager.props.onError(photos[0].url);
  pager.props.onError(photos[1].url);
  token = 'new';
  const failed = draw();
  assert.equal(
    treeNodes(failed).some((n) => n.type === 'pager'),
    false,
  );
  const retry = treeNodes(failed).find(
    (n) => n.props?.accessibilityLabel === '광고 사진 다시 불러오기',
  );
  assert.ok(retry, 'all failed photos must have an explicit retry');
  retry.props.onPress();
  pager = treeNodes(draw()).find((n) => n.type === 'pager');
  assert.deepEqual(pager.props.photos, photos);
  assert.equal(pager.props.imageSource(photos[0]).headers.Authorization, 'new');
  pager.props.onError(photos[0].url);
  const partial = draw();
  assert.ok(
    treeNodes(partial).find((n) => n.props?.accessibilityLabel === '광고 사진 다시 불러오기'),
    'partial failures also stay recoverable',
  );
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
