import { describe, expect, it } from 'vitest';

import type { CampaignDetails, CampaignStatus } from '@/api/campaigns';

import {
  NEXT_STATUSES,
  instantToSeoulInput,
  isAllowedLandingUrl,
  missingForSubmission,
  seoulInputToInstant,
  toCampaignDetails,
  toCampaignFormValues,
} from './campaignModel';

const NOW = new Date('2026-10-30T03:00:00Z'); // 서울 2026-10-30 12:00

function complete(patch: Partial<CampaignDetails> = {}): CampaignDetails {
  return {
    type: 'PRESALE',
    siteName: '예시 현장',
    address: '서울특별시 강남구 예시로 1',
    latitude: 37.5,
    longitude: 127,
    regionCode: '11680',
    placements: ['MAP', 'LIST'],
    title: '분양 안내',
    description: '공식 공고를 확인해 주세요.',
    landingUrl: 'https://example.com/presale',
    publicContact: '02-1234-5678',
    supply: { totalUnits: 100, availableUnits: 10, asOf: '2026-10-20', source: 'doc-1' },
    price: {
      minWon: 500000000,
      maxWon: 700000000,
      basis: '84㎡',
      asOf: '2026-10-20',
      source: 'doc-2',
    },
    material: { reference: 'creative-1', rightsEvidence: 'rights-1' },
    contract: {
      reference: 'contract-1',
      version: 'v1',
      startsAt: '2026-10-01T00:00:00.000Z',
      endsAt: '2026-12-01T00:00:00.000Z',
    },
    startsAt: '2026-11-01T01:00:00.000Z',
    endsAt: '2026-11-10T01:00:00.000Z',
    budgetWon: null,
    ...patch,
  };
}

describe('서울 시각 변환', () => {
  it('Instant ↔ 서울 datetime-local 입력값', () => {
    expect(instantToSeoulInput('2026-11-01T01:00:00Z')).toBe('2026-11-01T10:00');
    expect(seoulInputToInstant('2026-11-01T10:00')).toBe('2026-11-01T01:00:00.000Z');
    expect(seoulInputToInstant(undefined)).toBeNull();
  });
});

describe('폼 ↔ details', () => {
  it('전체 값이 그대로 왕복한다', () => {
    const details = complete();
    expect(toCampaignDetails(toCampaignFormValues(1, details))).toEqual(details);
  });

  it('빈 초안은 묶음을 null 로 보낸다', () => {
    expect(toCampaignDetails({ placements: [] })).toMatchObject({
      type: null,
      supply: null,
      price: null,
      material: null,
      contract: null,
      startsAt: null,
    });
  });
});

describe('missingForSubmission', () => {
  it('자료가 다 차면 빈 목록', () => {
    expect(missingForSubmission(complete(), NOW)).toEqual([]);
  });

  it('빠진 자료와 규칙 위반을 알려 준다', () => {
    const missing = missingForSubmission(
      complete({
        title: null,
        type: 'UNSOLD',
        supply: { totalUnits: 100, availableUnits: 0, asOf: '2026-10-31', source: 'doc' },
        endsAt: '2026-12-02T00:00:00.000Z',
      }),
      NOW,
    );
    expect(missing).toEqual([
      '광고 제목',
      '미분양은 잔여 세대 1 이상',
      '공급 기준일이 오늘 이후',
      '광고 기간이 계약 기간 밖',
    ]);
  });

  it('최저 가격 0원은 빠진 것이 아니다', () => {
    const d = complete({ price: { ...complete().price!, minWon: 0 } });
    expect(missingForSubmission(d, NOW)).toEqual([]);
  });
});

describe('isAllowedLandingUrl', () => {
  it('서버와 같이 HTTPS 도메인만 허용', () => {
    expect(isAllowedLandingUrl('https://example.com/a')).toBe(true);
    expect(isAllowedLandingUrl('http://example.com')).toBe(false);
    expect(isAllowedLandingUrl('https://127.0.0.1')).toBe(false);
    expect(isAllowedLandingUrl('https://user:pw@example.com')).toBe(false);
    expect(isAllowedLandingUrl('https://example.com:8443')).toBe(false);
    expect(isAllowedLandingUrl('https://dev.local')).toBe(false);
  });
});

describe('NEXT_STATUSES', () => {
  it('상태 변경으로는 승인할 수 없다(검수로만)', () => {
    const all = Object.values(NEXT_STATUSES).flat() as CampaignStatus[];
    expect(all).not.toContain('APPROVED');
    expect(NEXT_STATUSES.APPROVED.sort()).toEqual(['EXPIRED', 'SUSPENDED']);
  });
});
