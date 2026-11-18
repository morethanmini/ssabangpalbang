import { describe, it, expect } from 'vitest';
import {
  availableActions,
  createActionRunner,
  createContactSession,
  performanceTotals,
  validatePeriod,
  publishIfCurrent,
} from './operationModel';
import type { InquiryRow, PerformanceReport } from '@/api/bmOperations';
const row: InquiryRow = {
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
describe('manual inquiry operations', () => {
  it('a conflict refresh cannot reopen a closed or newly selected drawer', async () => {
    let resolve!: (v: InquiryRow) => void;
    let current = true;
    const shown: InquiryRow[] = [];
    const load = publishIfCurrent(
      () =>
        new Promise<InquiryRow>((r) => {
          resolve = r;
        }),
      () => current,
      (v) => shown.push(v),
    );
    current = false;
    resolve({ ...row, version: 2 });
    await load;
    expect(shown).toEqual([]);
  });
  it('reinitializes after a StrictMode effect cleanup without reviving old requests', async () => {
    const seen: unknown[] = [];
    const contacts = createContactSession({
      read: async () => ({
        displayName: 'synthetic',
        phone: '01000000000',
        desiredDistrict: null,
        desiredDate: null,
      }),
      publish: (c) => seen.push(c),
      isCurrent: () => true,
    });
    contacts.dispose();
    contacts.activate();
    await contacts.show(row.id);
    expect(seen.at(-1)).toEqual({
      displayName: 'synthetic',
      phone: '01000000000',
      desiredDistrict: null,
      desiredDate: null,
    });
  });
  it('does not allow delivery after withdrawal or without reachability', () => {
    expect(availableActions({ ...row, lifecycle: 'WITHDRAWN' })).not.toContain('DELIVER');
    expect(availableActions({ ...row, contactStatus: 'UNVERIFIED' })).not.toContain('DELIVER');
    expect(availableActions(row)).toContain('DELIVER');
    expect(
      availableActions({ ...row, lifecycle: 'WITHDRAWN', deletionFollowUp: 'REQUIRED' }),
    ).toEqual(['DELETION_REQUESTED']);
  });
  it('double click shares one request; failed retry retains UUID and recipient/version', async () => {
    const bodies: unknown[] = [];
    let release!: () => void;
    const runner = createActionRunner(
      async (_id, body) => {
        bodies.push(body);
        await new Promise<void>((r) => {
          release = r;
        });
        return { ...row, version: 2, deliveryStatus: 'DELIVERED' };
      },
      () => '00000000-0000-4000-8000-000000000002',
    );
    const first = runner.run(row, 'DELIVER'),
      second = runner.run(row, 'DELIVER');
    release();
    expect((await first).deliveryStatus).toBe('DELIVERED');
    expect((await second).version).toBe(2);
    expect(bodies).toHaveLength(1);
    const requests: unknown[] = [];
    let attempt = 0;
    const retry = createActionRunner(
      async (_id, body) => {
        requests.push(body);
        if (attempt++ === 0) throw new Error('network');
        return { ...row, version: 2 };
      },
      () => '00000000-0000-4000-8000-000000000003',
    );
    await expect(retry.run(row, 'DELIVER')).rejects.toThrow('network');
    await retry.run(row, 'DELIVER');
    expect(requests).toEqual([
      {
        requestId: '00000000-0000-4000-8000-000000000003',
        version: 1,
        action: 'DELIVER',
        recipientBusinessId: 7,
        confirmed: true,
      },
      {
        requestId: '00000000-0000-4000-8000-000000000003',
        version: 1,
        action: 'DELIVER',
        recipientBusinessId: 7,
        confirmed: true,
      },
    ]);
  });
  it('late contact cannot reappear after close or a changed session', async () => {
    let resolve!: (v: {
      displayName: string;
      phone: string;
      desiredDistrict: null;
      desiredDate: null;
    }) => void;
    const shown: unknown[] = [];
    let current = true;
    const contacts = createContactSession({
      read: () =>
        new Promise((r) => {
          resolve = r;
        }),
      publish: (c) => shown.push(c),
      isCurrent: () => current,
    });
    const pending = contacts.show(row.id);
    contacts.clear();
    resolve({
      displayName: 'synthetic',
      phone: '01000000000',
      desiredDistrict: null,
      desiredDate: null,
    });
    await pending;
    expect(shown.every((value) => value === null)).toBe(true);
    const again = contacts.show(row.id);
    current = false;
    resolve({
      displayName: 'synthetic',
      phone: '01000000000',
      desiredDistrict: null,
      desiredDate: null,
    });
    await again;
    expect(shown.every((value) => value === null)).toBe(true);
    contacts.dispose();
  });
});
describe('performance definition', () => {
  it('weights CTR by impressions and keeps no denominator uncalculated', () => {
    const report = {
      ads: [
        { qualifiedImpressions: 2, attributedClicks: 1, qualifiedDetailViews: 3 },
        { qualifiedImpressions: 8, attributedClicks: 5, qualifiedDetailViews: 2 },
      ],
      inquiries: [],
    } as unknown as PerformanceReport;
    expect(performanceTotals(report)).toEqual({ impressions: 10, clicks: 6, details: 5, ctr: 60 });
    expect(performanceTotals({ ...report, ads: [] }).ctr).toBeNull();
  });
  it('requires a real date and an exclusive end up to 93 days', () => {
    expect(validatePeriod('2026-10-30', '2026-10-31')).toBe(true);
    expect(validatePeriod('2026-10-30', '2026-10-30')).toBe(false);
    expect(validatePeriod('2026-02-30', '2026-03-01')).toBe(false);
    expect(validatePeriod('2026-01-01', '2026-12-31')).toBe(false);
  });
});
