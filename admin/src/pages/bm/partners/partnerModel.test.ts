import { describe, expect, it } from 'vitest';

import type { PartnerDetails } from '@/api/partners';

import {
  missingForSubmission,
  nextStatuses,
  toPartnerDetails,
  toPartnerFormValues,
} from './partnerModel';

const NOW = new Date('2026-10-30T03:00:00Z');

function details(patch: Partial<PartnerDetails['content']> = {}): PartnerDetails {
  return {
    serviceType: 'MOVING_PARTNER',
    serviceRegionCodes: ['11680', '11710'],
    content: {
      displayName: '싸방 이사',
      introduction: '포장 이사 전문',
      publicContact: '02-123-4567',
      workCases: [
        {
          title: '원룸 이사',
          description: '강남 원룸',
          materialReference: 'm-1',
          rightsEvidence: 'r-1',
        },
      ],
      priceGuidance: {
        mode: 'RANGE',
        minWon: 300000,
        maxWon: 900000,
        basis: '원룸 기준',
        asOf: '2026-10-20',
        source: 's-1',
      },
      contract: {
        reference: 'c-1',
        version: 'v1',
        startsAt: '2026-10-01T00:00:00.000Z',
        endsAt: '2026-12-01T00:00:00.000Z',
      },
      ...patch,
    },
  };
}

describe('폼 ↔ details', () => {
  it('전체 값이 그대로 왕복한다', () => {
    const d = details();
    expect(toPartnerDetails(toPartnerFormValues(1, d))).toEqual(d);
  });

  it('"안내 안 함"이면 남아 있던 가격 값을 모두 비운다(서버가 거절하므로)', () => {
    const values = { ...toPartnerFormValues(1, details()), priceMode: 'UNKNOWN' as const };
    expect(toPartnerDetails(values).content.priceGuidance).toEqual({
      mode: 'UNKNOWN',
      minWon: null,
      maxWon: null,
      basis: null,
      asOf: null,
      source: null,
    });
  });

  it('"~부터"는 최고 가격을 보내지 않는다', () => {
    const values = { ...toPartnerFormValues(1, details()), priceMode: 'FROM' as const };
    expect(toPartnerDetails(values).content.priceGuidance.maxWon).toBeNull();
  });

  it('계약 칸이 모두 비면 contract 는 null', () => {
    expect(toPartnerDetails({ serviceType: 'INTERIOR_PARTNER' }).content.contract).toBeNull();
  });
});

describe('missingForSubmission', () => {
  it('계약 자료가 다 있으면 빈 목록', () => {
    expect(missingForSubmission(details(), NOW)).toEqual([]);
  });

  it('없거나 끝난 계약을 알려 준다', () => {
    expect(missingForSubmission(details({ contract: null }), NOW)).toEqual([
      '계약 참조',
      '계약 버전',
      '계약 기간',
    ]);
    const ended = details({
      contract: {
        reference: 'c',
        version: 'v',
        startsAt: '2026-01-01T00:00:00Z',
        endsAt: '2026-10-01T00:00:00Z',
      },
    });
    expect(missingForSubmission(ended, NOW)).toEqual(['계약 종료가 지났음']);
  });
});

describe('nextStatuses', () => {
  it('서버 전이표와 같다', () => {
    expect(nextStatuses('DRAFT')).toEqual(['PENDING_REVIEW']);
    expect(nextStatuses('PENDING_REVIEW')).toEqual(['SUSPENDED', 'EXPIRED']);
    expect(nextStatuses('ACTIVE')).toEqual(['PENDING_REVIEW', 'SUSPENDED', 'EXPIRED']);
    expect(nextStatuses('REJECTED')).toEqual(['PENDING_REVIEW']);
  });
});
