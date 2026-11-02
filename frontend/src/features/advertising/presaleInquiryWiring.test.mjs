import assert from 'node:assert/strict';
import test from 'node:test';
import { mount, control, words } from './testUtils/inquiryComponent.mjs';
import { renderPresaleLiveBranch, presaleOfficialAction } from './testUtils/componentContracts.mjs';
import { loadModule } from './testUtils/loadModule.mjs';
import { detailBody } from './testUtils/presaleDetailFixtures.mjs';
const terms = {
  kind: 'PRESALE',
  resourceId: 427,
  version: 'synthetic-v1',
  notice: '가상 동의 안내',
  recipientBusinessId: 12,
  recipientName: '가상 광고주',
  purpose: '선택 업체에 상담 연결',
  fields: ['표시 이름', '휴대전화'],
  unprocessedMaxDays: 30,
  evidenceRetentionDays: 30,
};
const receipt = {
  id: '10000000-0000-4000-8000-000000000001',
  kind: 'PRESALE',
  resourceId: 427,
  businessId: 12,
  lifecycle: 'ACTIVE',
  deliveryStatus: 'NOT_DELIVERED',
  receivedAt: '2026-11-02T00:00:00Z',
};
const response = (data) =>
  new Response(JSON.stringify({ success: true, code: 'INQUIRY_SUCCESS', data }));
async function sheet(t, fail = false, extra = {}) {
  const posts = [],
    alerts = [];
  let closes = 0;
  const props = {
    campaignId: 427,
    sessionVersion: 7,
    siteName: '가상 분양 단지',
    isCurrent: () => true,
    onClose: () => closes++,
    transport: async (_path, init) => {
      if (init.method === 'GET') return response(terms);
      posts.push(JSON.parse(init.body));
      return fail && posts.length === 1 ? new Response('{}', { status: 503 }) : response(receipt);
    },
  };
  const view = await mount('PresaleInquirySheet', props, {
    Alert: { alert: (...args) => alerts.push(args) },
    ...extra,
  });
  t.after(() => view.unmount());
  await view.settle();
  return { view, posts, alerts, closes: () => closes };
}
async function fill(view) {
  control(view, '상담에 사용할 이름').props.onChangeText('가상 신청자');
  control(view, '휴대전화 번호').props.onChangeText('010-0000-0000');
  await view.settle();
  control(view, '연락처 확인').props.onPress();
  control(view, '개인정보 제3자 제공 동의').props.onPress();
  await view.settle();
}
test('기존 상세는 현재 광고에서만 상담 CTA를 제공하고 실제 callback에 연결', async (t) => {
  let opens = 0;
  const item = {
    campaignId: 427,
    status: 'APPROVED',
    businessActive: true,
    startsAt: '2026-01-01T00:00:00Z',
    endsAt: '2027-01-01T00:00:00Z',
    siteName: '가상 단지',
    advertiserName: '가상 광고주',
    photos: [],
  };
  const view = await mount('PresaleDetailScene', {
    item,
    onBack() {},
    nowMs: Date.parse('2026-11-02T00:00:00Z'),
    onRequestInquiry: () => opens++,
  });
  t.after(() => view.unmount());
  assert.ok(control(view, '분양 상담 신청'));
  control(view, '분양 상담 신청').props.onPress();
  assert.equal(opens, 1);
  const unavailable = await mount('PresaleDetailScene', {
    item: { ...item, status: 'SUSPENDED' },
    onBack() {},
    nowMs: Date.now(),
    onRequestInquiry: () => opens++,
  });
  t.after(() => unavailable.unmount());
  assert.equal(control(unavailable, '분양 상담 신청'), undefined);
});
test('실제 sheet의 두 미체크 동의·입력·신청 action이 실제 접수 세션을 구동하고 성공 후 연락처를 지움', async (t) => {
  const { view, posts } = await sheet(t);
  assert.equal(control(view, '연락처 확인').props.accessibilityState.checked, false);
  assert.equal(control(view, '개인정보 제3자 제공 동의').props.accessibilityState.checked, false);
  assert.ok(words(view).includes('가상 광고주'));
  await fill(view);
  control(view, '상담 신청 접수').props.onPress();
  await view.settle();
  assert.equal(posts.length, 1);
  assert.equal(posts[0].phone, '01000000000');
  assert.ok(words(view).includes('상담 신청을 접수했어요'));
  assert.ok(words(view).includes('아직 업체에 전달되지 않았어요'));
  assert.equal(control(view, '휴대전화 번호'), undefined);
  assert.ok(!words(view).includes('가상 신청자'));
});
test('불확실한 접수는 명시 재확인만 허용하고 닫기 전 중복 위험 안내, 동일 요청 재사용', async (t) => {
  const { view, posts, alerts, closes } = await sheet(t, true);
  await fill(view);
  control(view, '상담 신청 접수').props.onPress();
  await view.settle();
  assert.equal(control(view, '휴대전화 번호').props.editable, false);
  control(view, '상담 신청 닫기').props.onPress();
  assert.equal(closes(), 0);
  assert.equal(alerts.length, 1);
  assert.match(alerts[0][1], /중복/);
  control(view, '접수 결과 확인').props.onPress();
  await view.settle();
  assert.deepEqual(posts[0], posts[1]);
  assert.equal(posts.length, 2);
});
test('실제 LIVE route에서만 상담 열기 callback을 Scene에 전달', async () => {
  const render = await renderPresaleLiveBranch(),
    React = { createElement: (type, props) => ({ type, props }) };
  const open = () => {};
  const out = render(
    React,
    { item: { campaignId: 427 }, serverNow: 123 },
    (x) => x.item,
    () => null,
    () => {},
    () => {},
    open,
  );
  assert.equal(out.props.onRequestInquiry, open);
});

test('실제 sheet는 background 이벤트에서 메모리 입력을 즉시 비우고 닫는다', async (t) => {
  let change;
  const { view, closes } = await sheet(t, false, {
    AppState: {
      addEventListener: (_event, fn) => {
        change = fn;
        return { remove() {} };
      },
    },
  });
  await fill(view);
  change('background');
  await view.settle();
  assert.equal(closes(), 1);
  assert.equal(control(view, '휴대전화 번호'), undefined);
  assert.ok(!words(view).includes('가상 신청자'));
});

test('실제 공식 링크 action은 최신 검증 후 연결 시도만 AD_CLICK, 실패·이탈은 문의 전환 아님', async () => {
  const model = await loadModule('presaleDetail'),
    media = await loadModule('presaleDetailMedia');
  const data = detailBody();
  data.data.asOf = new Date().toISOString();
  data.data.advertisement.endsAt = '2027-01-01T00:00:00Z';
  const live = await model.fetchPresaleDetail(
    12,
    async () => new Response(JSON.stringify(data)),
    7,
  );
  const events = [],
    links = [];
  let active = true;
  const factory = await presaleOfficialAction();
  const follow = factory(
    media.confirmPresaleOfficial,
    { refetch: async () => ({ data: live }) },
    () => active,
    { current: () => ({ ad: (...args) => events.push(args) }) },
    { openURL: async (url) => links.push(url) },
    12,
  );
  const ticket = model.officialLinkTicket(live.item, Date.parse(live.asOf));
  assert.equal(await follow(ticket), 'OPENED');
  assert.deepEqual(events, [[{ kind: 'PRESALE', resourceId: 12 }, 'AD_CLICK', 'DETAIL']]);
  assert.equal(links.length, 1);
  active = false;
  assert.equal(await follow(ticket), 'UNAVAILABLE');
  assert.equal(events.length, 1);
});

function elements(tree, type, path = 'root') {
  if (!tree || typeof tree !== 'object') return [];
  if (Array.isArray(tree)) return tree.flatMap((n, i) => elements(n, type, `${path}.${i}`));
  return [
    ...(tree.type === type ? [{ node: tree, path }] : []),
    ...elements(tree.children, type, `${path}.children`),
    ...elements(tree.props?.inquiry, type, `${path}.inquiry`),
  ];
}
for (const phase of ['UNCERTAIN', 'SUBMITTING'])
  test(`${phase} 중 상세 error/stale/recovery가 실제 route 신청 sheet의 위치·세션을 바꾸지 않음`, async (t) => {
    const model = await loadModule('presaleDetail'),
      media = await loadModule('presaleDetailMedia');
    const body = detailBody();
    body.data.asOf = new Date().toISOString();
    body.data.advertisement.endsAt = '2027-01-01T00:00:00Z';
    const data = await model.fetchPresaleDetail(
      12,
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
    const auth = { status: 'authenticated', sessionVersion: 7, accessToken: 'synthetic' };
    const posts = [];
    let finish;
    const transport = async (_path, init) => {
      if (init.method === 'GET') return response({ ...terms, resourceId: 12 });
      posts.push(JSON.parse(init.body));
      if (phase === 'SUBMITTING')
        return new Promise((resolve) => {
          finish = () => resolve(response({ ...receipt, resourceId: 12 }));
        });
      return new Response('{}', { status: 503 });
    };
    const store = (selector) => selector(auth);
    store.getState = () => auth;
    const route = await mount(
      'ActivePresaleDetail',
      { campaignId: 12, sessionVersion: 7, back() {} },
      {
        useQuery: () => query,
        presaleDetailQueryOptions: () => ({}),
        authenticatedFetch: transport,
        useAuthStore: store,
        useDetailMetric() {},
        PresaleDetailScene: 'scene',
        PresaleInquirySheet: 'inquiry',
        env: { apiBaseUrl: 'https://api.example.test' },
        ...media,
      },
      '../../../../app/(app)/presale/[id].tsx',
    );
    t.after(() => route.unmount());
    elements(route.tree, 'scene')[0].node.props.onRequestInquiry();
    await route.settle();
    const initial = elements(route.tree, 'inquiry');
    assert.equal(initial.length, 1);
    const opened = await mount('PresaleInquirySheet', initial[0].node.props);
    t.after(() => {
      opened.unmount();
      finish?.();
    });
    await opened.settle();
    await fill(opened);
    control(opened, '상담 신청 접수').props.onPress();
    await opened.settle();
    assert.equal(posts.length, 1);
    if (phase === 'SUBMITTING')
      assert.equal(control(opened, '상담 신청 접수').props.accessibilityState.busy, true);
    else assert.ok(control(opened, '접수 결과 확인'));
    for (const mode of ['error', 'stale', 'recovery']) {
      query.isError = mode === 'error';
      query.data = mode === 'stale' ? { ...data, requestStartedAt: Date.now() - 31_000 } : data;
      route.render();
      const next = elements(route.tree, 'inquiry');
      assert.equal(next.length, 1, `${phase}/${mode} must keep existing inquiry`);
      assert.equal(next[0].path, initial[0].path, `${phase}/${mode} must not remount`);
      assert.equal(next[0].node.props.isCurrent, initial[0].node.props.isCurrent);
      assert.equal(next[0].node.props.onClose, initial[0].node.props.onClose);
      assert.equal(next[0].node.props.campaignUnavailable, false);
      // React keeps this exact element position and effect dependencies, so no cleanup/recreation occurs.
      Object.assign(opened.props, next[0].node.props);
      opened.render();
      await opened.settle();
      assert.equal(control(opened, '휴대전화 번호').props.value, '010-0000-0000');
      assert.equal(posts.length, 1);
    }
    query.data = { mode: 'UNAVAILABLE' };
    route.render();
    assert.equal(elements(route.tree, 'inquiry')[0].node.props.campaignUnavailable, true);
    Object.assign(opened.props, elements(route.tree, 'inquiry')[0].node.props);
    opened.render();
    await opened.settle();
    assert.equal(control(opened, '휴대전화 번호'), undefined);
    assert.match(words(opened), /이미 접수/);
    finish?.();
    await opened.settle();
    assert.ok(!words(opened).includes('상담 신청을 접수했어요'));
  });

test('실제 광고 종료는 연락처를 지우고 불확실 접수 경고만 남기며 회복 후 자동 새 신청을 막음', async (t) => {
  const { view } = await sheet(t, true);
  await fill(view);
  control(view, '상담 신청 접수').props.onPress();
  await view.settle();
  view.props.campaignUnavailable = true;
  view.render();
  await view.settle();
  assert.equal(control(view, '휴대전화 번호'), undefined);
  assert.match(words(view), /이미 접수/);
  view.props.campaignUnavailable = false;
  view.render();
  await view.settle();
  assert.equal(control(view, '상담 신청 접수'), undefined);
});
