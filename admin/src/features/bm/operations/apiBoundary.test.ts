import { afterEach, describe, it, expect, vi } from 'vitest';
import { QueryClient, QueryObserver } from '@tanstack/react-query';
import { getInquiries, actInquiry, readInquiryContact, getPerformance } from '@/api/bmOperations';
import { applyPerformancePeriod, unavailableStageLabel } from './operationModel';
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
  it('same-condition performance lookup sends a second HTTP request and translates actual API stages', async () => {
    const paths: string[] = [];
    vi.stubGlobal('window', { location: { origin: 'http://localhost' } });
    const actualStages = {
      recipientAcceptance: 'POLICY_PENDING',
      validInquiry: 'POLICY_PENDING',
      contractInvoicePayment: 'NO_IMPLEMENTED_SOURCE',
    };
    vi.stubGlobal('fetch', async (url: string) => {
      paths.push(url);
      return new Response(
        JSON.stringify({
          success: true,
          data: {
            asOf: '2026-10-30T03:00:00Z',
            measurement: 'APP_REPORTED_VALIDATED',
            retentionLimited: true,
            ads: [],
            inquiries: [],
            unavailableStages: actualStages,
          },
        }),
      );
    });
    const params = { from: '2026-10-30', to: '2026-10-31', businessId: undefined };
    const client = new QueryClient({ defaultOptions: { queries: { retry: false, gcTime: 0 } } });
    const observer = new QueryObserver(client, {
      queryKey: ['bm-performance', 7, params],
      enabled: false,
      queryFn: () => getPerformance(params.from, params.to, params.businessId),
    });
    const applied: unknown[] = [];
    try {
      await observer.refetch();
      await applyPerformancePeriod(
        params,
        { ...params },
        (p) => applied.push(p),
        () => observer.refetch(),
      );
      expect(paths).toHaveLength(2);
      expect(paths[1]).toBe(paths[0]);
      expect(applied).toEqual([]);
      const next = { ...params, from: '2026-10-29' };
      await applyPerformancePeriod(
        params,
        next,
        (p) => applied.push(p),
        () => observer.refetch(),
      );
      expect(applied).toEqual([next]);
      expect(paths).toHaveLength(2);
    } finally {
      observer.destroy();
      client.clear();
    }
  });
  it('uses the real backend unavailable-stage keys, not invented event names', () => {
    expect(
      ['recipientAcceptance', 'validInquiry', 'contractInvoicePayment'].map(unavailableStageLabel),
    ).toEqual(['업체 수락', '유효 상담', '계약·청구·입금']);
  });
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
