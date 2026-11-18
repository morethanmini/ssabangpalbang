import assert from 'node:assert/strict';
import test from 'node:test';
import { loadModule } from './testUtils/loadModule.mjs';
const { createListingInquirySession } = await loadModule('presaleInquiry');
const ID = '00000000-0000-4000-8000-000000000001';
const terms = () => ({
  kind: 'BROKER_LISTING',
  resourceId: 411,
  version: 'synthetic-v1',
  notice: '테스트 동의 안내',
  recipientBusinessId: 12,
  recipientName: '가상 옥수중개사무소',
  purpose: '선택 매물 상담 연결',
  fields: ['표시 이름', '휴대전화'],
  unprocessedMaxDays: 30,
  evidenceRetentionDays: 30,
});
const receipt = () => ({
  id: '10000000-0000-4000-8000-000000000001',
  kind: 'BROKER_LISTING',
  resourceId: 411,
  businessId: 12,
  lifecycle: 'ACTIVE',
  deliveryStatus: 'NOT_DELIVERED',
  receivedAt: '2026-11-05T00:00:00Z',
});
const reply = (data, status = 200) =>
  new Response(JSON.stringify({ success: status === 200, code: 'INQUIRY_SUCCESS', data }), {
    status,
  });
function fixture(t, handler) {
  assert.equal(typeof createListingInquirySession, 'function', '매물 문의 세션이 제공되어야 함');
  const calls = [];
  let current = true,
    ids = 0;
  const session = createListingInquirySession({
    listingId: 411,
    sessionVersion: 7,
    isCurrent: () => current,
    id: () => {
      ids++;
      return ID;
    },
    transport: async (path, init, auth) => {
      const call = { path, ...init, payload: init.body ? JSON.parse(init.body) : null, auth };
      calls.push(call);
      return handler ? handler(call, calls) : reply(init.method === 'GET' ? terms() : receipt());
    },
  });
  t.after(() => session.dispose());
  return {
    session,
    calls,
    ids: () => ids,
    leave: () => {
      current = false;
    },
  };
}
const fill = (s) =>
  s.update({
    displayName: '가상 신청자',
    phone: '010-0000-0000',
    agreed: true,
    contactConfirmed: true,
  });
test('매물 ID로 서버 수신자를 확인하고 BROKER_LISTING 문의를 접수', async (t) => {
  const f = fixture(t);
  await f.session.load();
  assert.equal(f.calls[0].path, '/api/v1/advertising/inquiries/listing/411/terms');
  assert.deepEqual(f.calls[0].auth, { expectedSessionVersion: 7 });
  assert.equal(f.calls[0].credentials, 'omit');
  assert.equal(f.calls[0].cache, 'no-store');
  assert.equal(f.session.getSnapshot().agreed, false);
  fill(f.session);
  await f.session.submit();
  assert.deepEqual(f.calls[2].payload, {
    requestId: ID,
    kind: 'BROKER_LISTING',
    resourceId: 411,
    recipientBusinessId: 12,
    consentVersion: 'synthetic-v1',
    agreed: true,
    contactConfirmed: true,
    displayName: '가상 신청자',
    phone: '01000000000',
  });
  assert.equal(f.session.getSnapshot().phase, 'RECEIVED');
  assert.equal(f.session.getSnapshot().phone, '');
  assert.equal(f.session.getSnapshot().terms, null);
});
test('미동의에는 POST가 없고 더블탭은 하나의 문의만 전송', async (t) => {
  const f = fixture(t);
  await f.session.load();
  await f.session.submit();
  assert.equal(f.calls.length, 1);
  fill(f.session);
  await Promise.all([f.session.submit(), f.session.submit()]);
  assert.equal(f.calls.filter((c) => c.method === 'POST').length, 1);
  assert.equal(f.ids(), 1);
});
test('변경된 수신자는 연락처를 지우고 반드시 재동의', async (t) => {
  const f = fixture(t, (c, calls) =>
    reply(
      calls.length === 1
        ? terms()
        : { ...terms(), recipientBusinessId: 99, recipientName: '변경된 가상 중개사' },
    ),
  );
  await f.session.load();
  fill(f.session);
  await f.session.submit();
  const s = f.session.getSnapshot();
  assert.equal(s.phase, 'EDITING');
  assert.equal(s.terms.recipientBusinessId, 99);
  assert.equal(s.agreed, false);
  assert.equal(s.phone, '');
  assert.equal(s.displayName, '');
  assert.equal(f.calls.filter((c) => c.method === 'POST').length, 0);
});
for (const patch of [{ kind: 'PRESALE' }, { resourceId: 412 }]) {
  test(`다른 종류·매물의 동의 안내를 사용하지 않음 ${JSON.stringify(patch)}`, async (t) => {
    const f = fixture(t, () => reply({ ...terms(), ...patch }));
    await f.session.load();
    assert.equal(f.session.getSnapshot().phase, 'ERROR');
    assert.equal(f.session.getSnapshot().terms, null);
  });
}
test('중지·거래완료 등 서버가 안내를 거부하면 연락처와 동의를 폐기', async (t) => {
  const f = fixture(t, (c, calls) => (calls.length === 1 ? reply(terms()) : reply(null, 404)));
  await f.session.load();
  fill(f.session);
  await f.session.submit();
  assert.equal(f.session.getSnapshot().phase, 'UNAVAILABLE');
  assert.equal(f.session.getSnapshot().phone, '');
  assert.equal(f.calls.filter((c) => c.method === 'POST').length, 0);
});
test('불확실한 응답은 같은 requestId·payload로 재확인하고 다른 중개사 영수증은 성공 아님', async (t) => {
  let posts = 0;
  const f = fixture(t, (c) =>
    c.method === 'GET'
      ? reply(terms())
      : reply(++posts === 1 ? { ...receipt(), businessId: 99 } : receipt()),
  );
  await f.session.load();
  fill(f.session);
  await f.session.submit();
  assert.equal(f.session.getSnapshot().phase, 'UNCERTAIN');
  f.session.update({ phone: '01011111111' });
  await f.session.load();
  await f.session.retry();
  const sent = f.calls.filter((c) => c.method === 'POST');
  assert.deepEqual(sent[0].payload, sent[1].payload);
  assert.equal(f.ids(), 1);
  assert.equal(f.session.getSnapshot().phase, 'RECEIVED');
});
test('계정·화면 종료 후 응답으로 개인정보나 성공을 복원하지 않음', async (t) => {
  let release;
  const f = fixture(t, (c) =>
    c.method === 'GET'
      ? reply(terms())
      : new Promise((resolve) => {
          release = resolve;
        }),
  );
  await f.session.load();
  fill(f.session);
  const sending = f.session.submit();
  while (!release) await new Promise(setImmediate);
  f.leave();
  release(reply(receipt()));
  await sending;
  assert.equal(f.session.getSnapshot().phase, 'CLOSED');
  assert.equal(f.session.getSnapshot().phone, '');
});
