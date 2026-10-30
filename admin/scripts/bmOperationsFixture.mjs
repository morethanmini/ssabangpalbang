// Local verification server only. Never imported by the administrator application.
import { createServer } from 'node:http';
const id = '00000000-0000-4000-8000-000000000001';
const row = {
  id,
  businessId: 7,
  kind: 'MOVING',
  resourceId: 9,
  lifecycle: 'ACTIVE',
  contactStatus: 'UNVERIFIED',
  deliveryStatus: 'NOT_DELIVERED',
  receivedAt: '2026-10-30T01:00:00Z',
  deliveredAt: null,
  version: 0,
  deletionFollowUp: 'NONE',
  billingCandidate: false,
};
const history = new Map();
const json = (res, data, status = 200) => {
  res.writeHead(status, {
    'Content-Type': 'application/json',
    'Cache-Control': 'no-store',
    'Set-Cookie': 'XSRF-TOKEN=synthetic-csrf; Path=/; SameSite=Lax',
  });
  res.end(
    JSON.stringify({
      success: status < 400,
      code: status < 400 ? 'SYNTHETIC_TEST_SUCCESS' : 'INQUIRY_VERSION_CONFLICT',
      message: '합성 검증 데이터',
      data,
    }),
  );
};
createServer(async (req, res) => {
  const path = new URL(req.url, 'http://localhost').pathname;
  if (path === '/api/v1/admin/auth/me')
    return json(res, { adminId: 1, name: '합성 검증 관리자', permissions: ['BM'] });
  if (path === '/api/v1/admin/bm/inquiries') return json(res, [row]);
  if (path === `/api/v1/admin/bm/inquiries/${id}`) return json(res, row);
  if (path.endsWith('/contact'))
    return json(res, {
      displayName: '테스트 사용자',
      phone: '01000000000',
      desiredDistrict: '11680',
      desiredDate: null,
    });
  if (path.endsWith('/actions')) {
    let raw = '';
    for await (const chunk of req) raw += chunk;
    const body = JSON.parse(raw);
    if (history.has(body.requestId)) return json(res, row);
    if (body.version !== row.version || body.recipientBusinessId !== 7 || !body.confirmed)
      return json(res, null, 409);
    if (body.action === 'CONTACT_REACHABLE') row.contactStatus = 'REACHABLE';
    else if (body.action === 'CONTACT_UNREACHABLE') row.contactStatus = 'UNREACHABLE';
    else if (body.action === 'DELIVER' && row.contactStatus === 'REACHABLE') {
      row.deliveryStatus = 'DELIVERED';
      row.deliveredAt = '2026-10-30T02:00:00Z';
    } else if (body.action === 'PURPOSE_COMPLETED') {
      row.lifecycle = 'COMPLETED';
      row.deletionFollowUp = row.deliveryStatus === 'DELIVERED' ? 'REQUIRED' : 'NONE';
    } else if (body.action === 'DELETION_REQUESTED') row.deletionFollowUp = 'REQUESTED';
    else if (body.action === 'DELETION_CONFIRMED') row.deletionFollowUp = 'CONFIRMED';
    else return json(res, null, 409);
    row.version++;
    history.set(body.requestId, true);
    return json(res, row);
  }
  if (path === '/api/v1/admin/bm/performance')
    return json(res, {
      asOf: '2026-10-30T03:00:00Z',
      measurement: 'APP_REPORTED_VALIDATED',
      retentionLimited: true,
      ads: [
        {
          date: '2026-10-30',
          businessId: 7,
          kind: 'PRESALE',
          resourceId: 41,
          placement: 'MAP',
          observedImpressions: 12,
          qualifiedImpressions: 10,
          observedClicks: 7,
          qualifiedClicksInPeriod: 6,
          attributedClicks: 6,
          qualifiedDetailViews: 5,
          excludedEvents: 3,
          ctrPercent: 60,
        },
      ],
      inquiries: [
        { date: '2026-10-30', businessId: 7, kind: 'MOVING', stage: 'INQUIRY_RECEIVED', count: 1 },
      ],
      unavailableStages: {
        INQUIRY_ACCEPTED: 'POLICY_PENDING',
        INQUIRY_VALID: 'POLICY_PENDING',
        CONTRACT_SIGNED: 'NO_IMPLEMENTED_SOURCE',
        INVOICE_ISSUED: 'NO_IMPLEMENTED_SOURCE',
        PAYMENT_RECEIVED: 'NO_IMPLEMENTED_SOURCE',
      },
    });
  json(res, null, 404);
}).listen(9436, '127.0.0.1', () => console.log('Synthetic BM verification API on 127.0.0.1:9436'));
