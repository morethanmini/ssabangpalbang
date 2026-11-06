import assert from 'node:assert/strict';
import test from 'node:test';
import { mount, control, words } from './testUtils/inquiryComponent.mjs';
import { loadModule } from './testUtils/loadModule.mjs';
const { normalizeListingCard } = await loadModule('listingModel');
const item = {
  listingId: 411,
  apartmentId: 82,
  apartmentName: '가상 옥수아파트',
  title: '남향 매물',
  officeName: '가상 옥수중개사무소',
  priceType: 'ASKING',
  tradeType: 'SALE',
  price: { saleWon: '1200000000' },
  exclusiveArea: '84',
  floorDescription: '중층',
  moveInDescription: '협의',
  confirmedOn: '2026-11-05',
};
const terms = {
  kind: 'BROKER_LISTING',
  resourceId: 411,
  version: 'synthetic-v1',
  notice: '가상 동의 안내',
  recipientBusinessId: 12,
  recipientName: '가상 옥수중개사무소',
  purpose: '선택 매물 상담 연결',
  fields: ['표시 이름', '휴대전화'],
  unprocessedMaxDays: 30,
  evidenceRetentionDays: 30,
};
const response = (data) =>
  new Response(JSON.stringify({ success: true, code: 'INQUIRY_SUCCESS', data }));
function elements(tree, type, path = 'root') {
  if (!tree || typeof tree !== 'object') return [];
  if (Array.isArray(tree)) return tree.flatMap((n, i) => elements(n, type, `${path}.${i}`));
  return [
    ...(tree.type === type ? [{ node: tree, path }] : []),
    ...elements(tree.children, type, `${path}.children`),
  ];
}
test('매물 상세 CTA는 실제 callback이 있을 때만 표시하고 사진·기존 정보 유지', async (t) => {
  let opens = 0;
  const view = await mount(
    'ListingDetailScene',
    { item, onBack() {}, onRequestInquiry: () => opens++ },
    { normalizeListingCard, formatListingPrice: () => '매매 12억원' },
  );
  t.after(() => view.unmount());
  assert.ok(control(view, '중개사에게 문의'));
  control(view, '중개사에게 문의').props.onPress();
  assert.equal(opens, 1);
  assert.ok(words(view).includes('가상 옥수중개사무소'));
  const preview = await mount(
    'ListingDetailScene',
    { item, onBack() {} },
    { normalizeListingCard, formatListingPrice: () => '매매 12억원' },
  );
  t.after(() => preview.unmount());
  assert.equal(control(preview, '중개사에게 문의'), undefined);
});
test('기존 sheet 스타일로 매물 수신자·기본 미동의·접수 결과를 표시', async (t) => {
  const posts = [];
  const view = await mount('PresaleInquirySheet', {
    campaignId: 411,
    kind: 'BROKER_LISTING',
    sessionVersion: 7,
    siteName: item.apartmentName,
    isCurrent: () => true,
    onClose() {},
    transport: async (path, init) => {
      if (init.method === 'GET') {
        assert.equal(path, '/api/v1/advertising/inquiries/listing/411/terms');
        return response(terms);
      }
      posts.push(JSON.parse(init.body));
      return response({
        id: '10000000-0000-4000-8000-000000000001',
        kind: 'BROKER_LISTING',
        resourceId: 411,
        businessId: 12,
        lifecycle: 'ACTIVE',
        deliveryStatus: 'NOT_DELIVERED',
        receivedAt: '2026-11-05T00:00:00Z',
      });
    },
  });
  t.after(() => view.unmount());
  await view.settle();
  assert.ok(words(view).includes('매물 상담 신청'));
  assert.ok(words(view).includes('가상 옥수중개사무소'));
  assert.ok(!words(view).includes('공식 분양 안내'));
  assert.equal(control(view, '개인정보 제3자 제공 동의').props.accessibilityState.checked, false);
  control(view, '상담에 사용할 이름').props.onChangeText('가상 신청자');
  control(view, '휴대전화 번호').props.onChangeText('01000000000');
  await view.settle();
  control(view, '연락처 확인').props.onPress();
  control(view, '개인정보 제3자 제공 동의').props.onPress();
  await view.settle();
  control(view, '상담 신청 접수').props.onPress();
  await view.settle();
  assert.equal(posts.length, 1);
  assert.equal(posts[0].kind, 'BROKER_LISTING');
  assert.ok(words(view).includes('상담 신청을 접수했어요'));
  assert.equal(control(view, '휴대전화 번호'), undefined);
});
test('실제 LIVE route가 매물 문의를 열고 일시적 조회 오류에 입력 세션을 유지하며 매물 종료에 폐기', async (t) => {
  const model = await loadModule('listingLive');
  const { detailBody } = await import('./testUtils/listingLiveFixtures.mjs');
  const body = detailBody({ asOf: new Date().toISOString() });
  const data = await model.fetchListingDetail(
    411,
    async () => new Response(JSON.stringify(body)),
    7,
  );
  const query = {
    data,
    isError: false,
    isPending: false,
    isFetching: false,
    refetch: async () => ({ data }),
  };
  const auth = { status: 'authenticated', accessToken: 'synthetic', sessionVersion: 7 };
  const store = (selector) => selector(auth);
  store.getState = () => auth;
  const route = await mount(
    'ActiveListingDetail',
    { listingId: 411, sessionVersion: 7, back() {} },
    {
      ...model,
      useQuery: () => query,
      listingDetailQueryOptions: () => ({}),
      authenticatedFetch: async () => response(terms),
      useAuthStore: store,
      useDetailMetric() {},
      ListingDetailScene: 'scene',
      PresaleInquirySheet: 'inquiry',
      env: { apiBaseUrl: 'https://api.example.test' },
    },
    '../../../../app/(app)/listing/[id].tsx',
  );
  t.after(() => route.unmount());
  const scene = elements(route.tree, 'scene')[0];
  assert.equal(typeof scene.node.props.onRequestInquiry, 'function');
  scene.node.props.onRequestInquiry();
  await route.settle();
  const first = elements(route.tree, 'inquiry')[0];
  assert.ok(first);
  assert.equal(first.node.props.kind, 'BROKER_LISTING');
  assert.equal(first.node.props.campaignId, 411);
  for (const mode of ['error', 'stale', 'recovery']) {
    query.isError = mode === 'error';
    query.data = mode === 'stale' ? { ...data, requestStartedAt: Date.now() - 31_000 } : data;
    route.render();
    const next = elements(route.tree, 'inquiry')[0];
    assert.ok(next);
    assert.equal(next.path, first.path);
    assert.equal(next.node.props.isCurrent, first.node.props.isCurrent);
    assert.equal(next.node.props.onClose, first.node.props.onClose);
    assert.equal(next.node.props.campaignUnavailable, false);
  }
  query.data = { mode: 'UNAVAILABLE' };
  route.render();
  assert.equal(elements(route.tree, 'inquiry')[0].node.props.campaignUnavailable, true);
  auth.sessionVersion = 8;
  route.render();
  assert.equal(elements(route.tree, 'inquiry').length, 0);
});
