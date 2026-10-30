import { afterEach, describe, it, expect, vi } from 'vitest';
import { getInquiries, actInquiry, readInquiryContact } from '@/api/bmOperations';
const row = {
  id: '00000000-0000-4000-8000-000000000001',
  businessId: 7,
  kind: 'MOVING',
  resourceId: 9,
  lifecycle: 'ACTIVE',
  contactStatus: 'REACHABLE',
  deliveryStatus: 'NOT_DELIVERED',
  receivedAt: '2026-10-30T01:00:00Z',
  deliveredAt: null,
  version: 1,
  deletionFollowUp: 'NONE',
  billingCandidate: false,
};
afterEach(() => vi.unstubAllGlobals());
describe('real admin client boundary', () => {
  it('list drops contact properties; only explicit contact GET returns them', async () => {
    const paths: string[] = [];
    vi.stubGlobal('window', { location: { origin: 'http://localhost' } });
    vi.stubGlobal('document', { cookie: 'XSRF-TOKEN=synthetic-csrf' });
    vi.stubGlobal('fetch', async (url: string, init: RequestInit) => {
      paths.push(url);
      expect(init.credentials).toBe('include');
      return new Response(
        JSON.stringify({
          success: true,
          data: url.endsWith('/contact')
            ? {
                displayName: 'synthetic',
                phone: '01000000000',
                desiredDistrict: null,
                desiredDate: null,
              }
            : [{ ...row, phone: '01000000000', contactCiphertext: 'private' }],
        }),
      );
    });
    const list = await getInquiries(0);
    expect(list).toEqual([row]);
    expect(JSON.stringify(list)).not.toContain('01000000000');
    expect(paths).toHaveLength(1);
    expect((await readInquiryContact(row.id)).phone).toBe('01000000000');
    expect(paths[1]).toBe('/api/v1/admin/bm/inquiries/' + row.id + '/contact');
  });
  it('writes use cookie CSRF and preserve action UUID/version/recipient', async () => {
    vi.stubGlobal('window', { location: { origin: 'http://localhost' } });
    vi.stubGlobal('document', { cookie: 'XSRF-TOKEN=synthetic-csrf' });
    const body = {
      requestId: '00000000-0000-4000-8000-000000000002',
      version: 1,
      action: 'DELIVER' as const,
      recipientBusinessId: 7,
      confirmed: true as const,
    };
    vi.stubGlobal('fetch', async (url: string, init: RequestInit) => {
      expect(url).toBe('/api/v1/admin/bm/inquiries/' + row.id + '/actions');
      expect(init.method).toBe('POST');
      expect(init.credentials).toBe('include');
      expect(new Headers(init.headers).get('X-XSRF-TOKEN')).toBe('synthetic-csrf');
      expect(new Headers(init.headers).has('Authorization')).toBe(false);
      expect(JSON.parse(init.body as string)).toEqual(body);
      return new Response(
        JSON.stringify({
          success: true,
          data: { ...row, version: 2, deliveryStatus: 'DELIVERED' },
        }),
      );
    });
    expect((await actInquiry(row.id, body)).deliveryStatus).toBe('DELIVERED');
  });
});
