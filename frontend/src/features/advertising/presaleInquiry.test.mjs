import assert from 'node:assert/strict';
import test from 'node:test';
import { createServer } from 'node:http';
import { once } from 'node:events';
import { loadModule } from './testUtils/loadModule.mjs';
const { createPresaleInquirySession } = await loadModule('presaleInquiry');
const ID = '00000000-0000-4000-8000-000000000001',
  RESULT = '10000000-0000-4000-8000-000000000001';
const terms = () => ({
  kind: 'PRESALE',
  resourceId: 427,
  version: 'synthetic-v1',
  notice: '테스트용 승인 동의 내용',
  recipientBusinessId: 12,
  recipientName: '가상 광고주',
  purpose: '선택 업체에 상담 연결',
  fields: ['표시 이름', '휴대전화', '상담 종류', '선택 광고'],
  unprocessedMaxDays: 30,
  evidenceRetentionDays: 30,
});
const receipt = () => ({
  id: RESULT,
  businessId: 12,
  kind: 'PRESALE',
  resourceId: 427,
  lifecycle: 'ACTIVE',
  contactStatus: 'UNVERIFIED',
  deliveryStatus: 'NOT_DELIVERED',
  receivedAt: '2026-11-02T00:00:00Z',
  deliveredAt: null,
  version: 0,
  deletionFollowUp: 'NONE',
  billingCandidate: false,
  acceptanceStatus: 'PENDING',
  acceptedAt: null,
  rejectedAt: null,
  validityStatus: 'PENDING',
  validityReason: null,
  qualificationPolicyVersion: null,
  reviewedAt: null,
  qualifiedAt: null,
});
const body = (data) => ({ success: true, code: 'INQUIRY_SUCCESS', data });
const json = (res, data, status = 200) => {
  res.writeHead(status, { 'Content-Type': 'application/json' });
  res.end(JSON.stringify(data));
};
async function fixture(t, handler) {
  const calls = [];
  let current = true,
    ids = 0;
  const server = createServer(async (req, res) => {
    let raw = '';
    for await (const c of req) raw += c;
    const request = { url: req.url, method: req.method, payload: raw ? JSON.parse(raw) : null };
    calls.push(request);
    try {
      if (handler) await handler(request, res, calls);
      else json(res, body(req.method === 'GET' ? terms() : receipt()));
    } catch {
      json(res, { success: false, code: 'TEST_SERVER_ERROR', data: null }, 500);
    }
  });
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  t.after(() => {
    server.closeAllConnections();
    server.close();
  });
  const options = [];
  const session = createPresaleInquirySession({
    campaignId: 427,
    sessionVersion: 7,
    id: () => {
      ids++;
      return ID;
    },
    isCurrent: () => current,
    transport: (path, init, auth) => {
      options.push({ path, credentials: init.credentials, cache: init.cache, auth });
      return fetch('http://127.0.0.1:' + server.address().port + path, init);
    },
  });
  t.after(() => session.dispose());
  return {
    session,
    calls,
    options,
    ids: () => ids,
    setCurrent: (v) => {
      current = v;
    },
  };
}
function fill(s) {
  s.update({
    displayName: '가상 사용자',
    phone: '010-0000-0000',
    agreed: true,
    contactConfirmed: true,
  });
}
test('server-resolved recipient terms use app session, no cookies and no cache', async (t) => {
  const f = await fixture(t);
  await f.session.load();
  assert.equal(f.session.getSnapshot().phase, 'EDITING');
  assert.equal(f.session.getSnapshot().terms.recipientBusinessId, 12);
  assert.equal(f.options[0].path, '/api/v1/advertising/inquiries/presale/427/terms');
  assert.equal(f.options[0].credentials, 'omit');
  assert.equal(f.options[0].cache, 'no-store');
  assert.deepEqual(f.options[0].auth, { expectedSessionVersion: 7 });
  assert.equal(f.session.getSnapshot().agreed, false);
  assert.equal(f.session.getSnapshot().contactConfirmed, false);
});
test('missing consent, unconfirmed contact and invalid input never submit', async (t) => {
  const f = await fixture(t);
  await f.session.load();
  for (const patch of [
    { displayName: '가상 사용자', phone: '01000000000', agreed: false, contactConfirmed: true },
    { agreed: true, contactConfirmed: false },
    { contactConfirmed: true, phone: '02123' },
    { phone: '01000000000', displayName: '\u0001' },
  ]) {
    f.session.update(patch);
    await f.session.submit();
    assert.equal(f.calls.filter((x) => x.method === 'POST').length, 0);
  }
});
test('double taps coalesce and success clears contacts without claiming delivery', async (t) => {
  let release;
  const gate = new Promise((r) => (release = r));
  t.after(() => release());
  const f = await fixture(t, async (req, res) => {
    if (req.method === 'POST') await gate;
    json(res, body(req.method === 'GET' ? terms() : receipt()));
  });
  await f.session.load();
  fill(f.session);
  const a = f.session.submit(),
    b = f.session.submit();
  release();
  await Promise.all([a, b]);
  assert.equal(f.calls.filter((x) => x.method === 'POST').length, 1);
  assert.equal(f.ids(), 1);
  const sent = f.calls.find((x) => x.method === 'POST').payload;
  assert.deepEqual(sent, {
    requestId: ID,
    kind: 'PRESALE',
    resourceId: 427,
    recipientBusinessId: 12,
    consentVersion: 'synthetic-v1',
    agreed: true,
    contactConfirmed: true,
    displayName: '가상 사용자',
    phone: '01000000000',
  });
  assert.equal(f.session.getSnapshot().phase, 'RECEIVED');
  assert.equal(f.session.getSnapshot().result.deliveryStatus, 'NOT_DELIVERED');
  assert.equal(f.session.getSnapshot().displayName, '');
  assert.equal(f.session.getSnapshot().phone, '');
});
test('recipient or consent content changing before send requires fresh confirmation', async (t) => {
  let reads = 0;
  const f = await fixture(t, (req, res) => {
    const v = terms();
    if (++reads > 1) {
      v.recipientBusinessId = 13;
      v.recipientName = '다른 광고주';
      v.notice = '변경된 동의 내용';
    }
    json(res, body(v));
  });
  await f.session.load();
  fill(f.session);
  await f.session.submit();
  assert.equal(f.calls.filter((x) => x.method === 'POST').length, 0);
  assert.equal(f.session.getSnapshot().terms.recipientBusinessId, 13);
  assert.equal(f.session.getSnapshot().agreed, false);
  assert.equal(f.session.getSnapshot().phone, '');
});
test('ambiguous commit retries exact frozen payload and UUID only on explicit action', async (t) => {
  let writes = 0;
  const f = await fixture(t, (req, res) => {
    if (req.method === 'GET') json(res, body(terms()));
    else if (++writes === 1) json(res, { success: false, code: 'UNAVAILABLE', data: null }, 503);
    else json(res, body(receipt()));
  });
  await f.session.load();
  fill(f.session);
  await f.session.submit();
  assert.equal(f.session.getSnapshot().phase, 'UNCERTAIN');
  f.session.update({ phone: '01011111111' });
  await f.session.submit();
  await f.session.load();
  assert.equal(writes, 1);
  await f.session.retry();
  assert.equal(writes, 2);
  assert.equal(f.ids(), 1);
  assert.deepEqual(
    f.calls.filter((x) => x.method === 'POST').map((x) => x.payload.requestId),
    [ID, ID],
  );
  assert.deepEqual(
    f.calls.filter((x) => x.method === 'POST')[0].payload,
    f.calls.filter((x) => x.method === 'POST')[1].payload,
  );
});
test('lost connection does not silently resubmit or report success', async (t) => {
  const f = await fixture(t, (req, res) => {
    if (req.method === 'GET') json(res, body(terms()));
    else res.destroy();
  });
  await f.session.load();
  fill(f.session);
  await f.session.submit();
  assert.equal(f.session.getSnapshot().phase, 'UNCERTAIN');
  assert.equal(f.session.getSnapshot().result, null);
  assert.equal(f.calls.filter((x) => x.method === 'POST').length, 1);
});
test('a response for a different campaign or recipient is never shown as received', async (t) => {
  const f = await fixture(t, (req, res) =>
    json(res, body(req.method === 'GET' ? terms() : { ...receipt(), businessId: 999 })),
  );
  await f.session.load();
  fill(f.session);
  await f.session.submit();
  assert.equal(f.session.getSnapshot().phase, 'UNCERTAIN');
  assert.equal(f.session.getSnapshot().result, null);
});
test('disabled or expired targets cannot open an editable form', async (t) => {
  const f = await fixture(t, (_req, res) =>
    json(res, { success: false, code: 'INQUIRY_DISABLED', data: null }, 503),
  );
  await f.session.load();
  assert.equal(f.session.getSnapshot().phase, 'UNAVAILABLE');
  fill(f.session);
  await f.session.submit();
  assert.equal(f.calls.length, 1);
});
test('terms bound to a different campaign fail closed', async (t) => {
  const f = await fixture(t, (_req, res) => json(res, body({ ...terms(), resourceId: 428 })));
  await f.session.load();
  assert.equal(f.session.getSnapshot().terms, null);
  fill(f.session);
  await f.session.submit();
  assert.equal(f.calls.length, 1);
});
test('closing or losing the session aborts pending work and drops private state', async (t) => {
  let release, started;
  const gate = new Promise((r) => (release = r)),
    sent = new Promise((r) => (started = r));
  t.after(() => release());
  const f = await fixture(t, async (req, res) => {
    if (req.method === 'POST') {
      started();
      await gate;
    }
    json(res, body(req.method === 'GET' ? terms() : receipt()));
  });
  await f.session.load();
  fill(f.session);
  const pending = f.session.submit();
  await sent;
  f.setCurrent(false);
  f.session.dispose();
  release();
  await pending;
  assert.equal(f.session.getSnapshot().phase, 'CLOSED');
  assert.equal(f.session.getSnapshot().phone, '');
  assert.equal(f.session.getSnapshot().terms, null);
  assert.equal(f.session.getSnapshot().result, null);
  await f.session.retry();
  assert.equal(f.calls.filter((x) => x.method === 'POST').length, 1);
});
