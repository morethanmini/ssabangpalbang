import assert from 'node:assert/strict';
import test from 'node:test';
import { mount, control, words, nodes } from './testUtils/inquiryComponent.mjs';
import { loadModule } from './testUtils/loadModule.mjs';

const pure = await loadModule('partnerRequests');
const ID = '00000000-0000-4000-8000-000000000001';
const row = (patch = {}) => ({
  id: ID,
  businessId: 7,
  resourceId: 41,
  kind: 'MOVING',
  lifecycle: 'ACTIVE',
  deliveryStatus: 'NOT_DELIVERED',
  acceptanceStatus: 'PENDING',
  version: 2,
  receivedAt: '2026-11-06T00:00:00Z',
  recipientName: '가상 이사 업체',
  deletionFollowUp: 'NONE',
  ...patch,
});
const response = (data, status = 200) =>
  new Response(
    JSON.stringify({
      success: status === 200,
      code: status === 200 ? 'INQUIRY_SUCCESS' : 'INQUIRY_CONFLICT',
      data,
    }),
    { status },
  );
function detail(handler, inquiryId = ID) {
  const calls = [];
  const session = pure.createPartnerRequestDetailSession({
    inquiryId,
    sessionVersion: 9,
    isCurrent: () => true,
    id: () => ID,
    transport: async (path, init, auth) => {
      calls.push({ path, init, auth });
      return handler(path, init);
    },
  });
  return { session, calls };
}

test('detail loads exactly one owner UUID and never retains contact or free text', async () => {
  const { session, calls } = detail(() =>
    response(row({ phone: 'synthetic', requestNote: 'private' })),
  );
  await session.load();
  assert.equal(calls[0].path, `/api/v1/advertising/inquiries/${ID}`);
  assert.equal(calls[0].init.cache, 'no-store');
  assert.deepEqual(calls[0].auth, { expectedSessionVersion: 9 });
  assert.equal(session.getSnapshot().phase, 'READY');
  assert.deepEqual(session.getSnapshot().items, [row()]);
  assert.equal(session.getSnapshot().hasMore, false);
  await session.more();
  assert.equal(calls.length, 1);
});
test('detail rejects invalid UUID locally and mismatched ID/kind/array responses', async () => {
  const badId = detail(() => response(row()), '../other');
  await badId.session.load();
  assert.equal(badId.calls.length, 0);
  assert.equal(badId.session.getSnapshot().phase, 'ERROR');
  for (const payload of [
    row({ id: '00000002-0000-4000-8000-000000000001' }),
    row({ kind: 'PRESALE' }),
    [row()],
  ]) {
    const { session } = detail(() => response(payload));
    await session.load();
    assert.equal(session.getSnapshot().phase, 'ERROR');
    assert.deepEqual(session.getSnapshot().items, []);
  }
});
test('detail reuses explicit withdrawal/version/idempotency and does not optimistically revoke on lost response', async () => {
  let posts = 0;
  const { session, calls } = detail((_p, init) => {
    if (init.method === 'GET') return response(row({ deliveryStatus: 'DELIVERED' }));
    if (++posts === 1) throw Error('lost');
    return response(
      row({
        lifecycle: 'WITHDRAWN',
        version: 3,
        deliveryStatus: 'DELIVERED',
        deletionFollowUp: 'REQUIRED',
      }),
    );
  });
  await session.load();
  await session.withdraw(ID, false);
  assert.equal(posts, 0);
  await session.withdraw(ID, true);
  assert.equal(session.getSnapshot().phase, 'UNCERTAIN');
  assert.equal(session.getSnapshot().items[0].lifecycle, 'ACTIVE');
  await session.retry();
  const sent = calls.filter((c) => c.init.method === 'POST');
  assert.equal(sent.length, 2);
  assert.equal(sent[0].init.body, sent[1].init.body);
  assert.deepEqual(JSON.parse(sent[0].init.body), {
    requestId: ID,
    version: 2,
    action: 'WITHDRAW',
    recipientBusinessId: 7,
    confirmed: true,
  });
  assert.equal(session.getSnapshot().items[0].lifecycle, 'WITHDRAWN');
});
test('detail disposal drops late data and prevents subsequent confirmation writes', async () => {
  let resolve;
  const { session, calls } = detail(
    () =>
      new Promise((r) => {
        resolve = r;
      }),
  );
  const pending = session.load();
  await new Promise(setImmediate);
  session.dispose();
  resolve(response(row()));
  await pending;
  await session.withdraw(ID, true);
  assert.equal(session.getSnapshot().phase, 'CLOSED');
  assert.deepEqual(session.getSnapshot().items, []);
  assert.equal(calls.length, 1);
});

test('detail requires confirmation to select non-consent; cancellation preserves consent, success disables re-consent', async (t) => {
  let alert,
    posts = 0;
  const newRequests = [];
  const view = await mount(
    'PartnerRequestDetailScene',
    {
      inquiryId: ID,
      sessionVersion: 9,
      isCurrent: () => true,
      onBack() {},
      onNewRequest: (item) => newRequests.push(item),
      transport: async (_p, init) => {
        if (init.method === 'POST') posts++;
        return response(
          init.method === 'GET'
            ? row({ deliveryStatus: 'DELIVERED' })
            : row({
                lifecycle: 'WITHDRAWN',
                deliveryStatus: 'DELIVERED',
                deletionFollowUp: 'REQUIRED',
                version: 3,
              }),
        );
      },
    },
    {
      ...pure,
      Alert: {
        alert: (...args) => {
          alert = args;
        },
      },
    },
  );
  t.after(() => view.unmount());
  await view.settle();
  assert.match(words(view), /가상 이사 업체/);
  assert.match(words(view), /업체 전달/);
  assert.equal(control(view, '정보 제공 동의 선택').props.accessibilityState.checked, true);
  control(view, '정보 제공 비동의 선택').props.onPress();
  assert.equal(posts, 0);
  assert.match(alert[1], /이미.*전달/);
  assert.match(alert[1], /새 상담/);
  alert[2].find((b) => b.style === 'cancel').onPress?.();
  await view.settle();
  assert.equal(control(view, '정보 제공 동의 선택').props.accessibilityState.checked, true);
  control(view, '정보 제공 비동의 선택').props.onPress();
  alert[2].find((b) => b.text === '비동의로 변경').onPress();
  await view.settle();
  assert.equal(posts, 1);
  assert.equal(control(view, '정보 제공 비동의 선택').props.accessibilityState.checked, true);
  assert.equal(control(view, '정보 제공 동의 선택').props.disabled, true);
  assert.match(words(view), /삭제 확인 중/);
  control(view, '새 상담 신청').props.onPress();
  assert.equal(newRequests[0].resourceId, 41);
});
test('expired/cancelled detail has no consent mutation; late alert after unmount cannot post', async (t) => {
  for (const lifecycle of ['CANCELLED', 'EXPIRED', 'COMPLETED']) {
    const view = await mount(
      'PartnerRequestDetailScene',
      {
        inquiryId: ID,
        sessionVersion: 9,
        isCurrent: () => true,
        onBack() {},
        onNewRequest() {},
        transport: async () => response(row({ lifecycle })),
      },
      pure,
    );
    await view.settle();
    assert.equal(control(view, '정보 제공 비동의 선택'), undefined);
    assert.match(words(view), /변경할 수 없어요/);
    view.unmount();
  }
  let alert,
    posts = 0;
  const view = await mount(
    'PartnerRequestDetailScene',
    {
      inquiryId: ID,
      sessionVersion: 9,
      isCurrent: () => true,
      onBack() {},
      onNewRequest() {},
      transport: async (_p, init) => {
        if (init.method === 'POST') posts++;
        return response(row());
      },
    },
    {
      ...pure,
      Alert: {
        alert: (...args) => {
          alert = args;
        },
      },
    },
  );
  t.after(() => view.unmount());
  await view.settle();
  control(view, '정보 제공 비동의 선택').props.onPress();
  view.unmount();
  alert[2].find((b) => b.text === '비동의로 변경').onPress();
  await view.settle();
  assert.equal(posts, 0);
});

function routeBindings(params = { id: ID }, patch = {}) {
  const navigation = [];
  const auth = { status: 'authenticated', accessToken: 'synthetic', sessionVersion: 9 };
  const store = (selector) => selector(auth);
  store.getState = () => auth;
  return {
    navigation,
    bindings: {
      useAuthStore: store,
      useListingScreenActivity: () => true,
      useLocalSearchParams: () => params,
      useRouter: () => ({
        push: (value) => navigation.push(value),
        replace: (value) => navigation.push(value),
        canGoBack: () => true,
        back() {},
      }),
      APP_HOME_ROUTE: '/map',
      isCoreTrack: false,
      authenticatedFetch: async () => response(row()),
      Stack: { Screen: 'StackScreen' },
      Redirect: 'Redirect',
      PartnerRequestsScene: 'ListScene',
      PartnerRequestDetailScene: 'DetailScene',
      ...patch,
    },
  };
}
test('app routes pass UUID only to detail and reuse original profile/kind for a new request', async (t) => {
  const { navigation, bindings } = routeBindings();
  const list = await mount('PartnerRequestsScreen', {}, bindings, '../PartnerInquiryRoutes.tsx');
  t.after(() => list.unmount());
  const listScene = nodes(list.tree).find((n) => n?.type === 'ListScene');
  listScene.props.onOpenRequest(ID);
  assert.deepEqual(navigation[0], {
    pathname: '/(app)/partner-inquiries/[id]',
    params: { id: ID },
  });
  const detailRoute = await mount(
    'PartnerRequestDetailScreen',
    {},
    bindings,
    '../PartnerInquiryRoutes.tsx',
  );
  t.after(() => detailRoute.unmount());
  const detailScene = nodes(detailRoute.tree).find((n) => n?.type === 'DetailScene');
  assert.equal(detailScene.props.inquiryId, ID);
  detailScene.props.onNewRequest(row());
  assert.deepEqual(navigation[1], {
    pathname: '/(app)/partner-inquiry/[id]',
    params: { id: '41', kind: 'MOVING' },
  });
});
test('detail route preserves core/login guards and rejects malformed UUID before mounting', async () => {
  for (const [params, patch, destination] of [
    [{ id: '../other' }, {}, '/map'],
    [{ id: ID }, { isCoreTrack: true }, '/map'],
    [
      { id: ID },
      {
        useAuthStore: (selector) =>
          selector({ status: 'anonymous', accessToken: null, sessionVersion: 9 }),
      },
      '/(auth)/login',
    ],
  ]) {
    const { bindings } = routeBindings(params, patch);
    const view = await mount(
      'PartnerRequestDetailScreen',
      {},
      bindings,
      '../PartnerInquiryRoutes.tsx',
    );
    assert.equal(view.tree.type, 'Redirect');
    assert.equal(view.tree.props.href, destination);
    view.unmount();
  }
});
