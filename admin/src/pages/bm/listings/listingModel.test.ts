import { describe, expect, it } from 'vitest';

import type {
  ListingDetails,
  ListingLifecycle,
  ListingLifecycleState,
  ListingStatus,
} from '@/api/listings';

import {
  availableLifecycleActions,
  EVIDENCE_REFERENCE_PATTERN,
  formatWonKorean,
  missingForSubmission,
  nextListingStatuses,
  priceText,
  toListingDetails,
  toListingFormValues,
} from './listingModel';

function details(patch: Partial<ListingDetails['content']> = {}): ListingDetails {
  return {
    apartmentId: 7,
    content: {
      title: '역세권 84㎡',
      tradeType: 'MONTHLY_RENT',
      exclusiveArea: 84.97,
      floorDescription: '중층',
      price: { saleWon: null, depositWon: 0, monthlyRentWon: 1_200_000 },
      moveInDescription: '즉시',
      confirmedOn: '2026-10-29',
      publicContact: '02-111-2222',
      photos: [{ materialReference: 'p-1', rightsEvidence: 'r-1' }],
      sourceEvidence: 's-1',
      advertisingInformation: '싸방 공인중개사무소 / 등록번호 1',
      ...patch,
    },
  };
}

describe('폼 ↔ details', () => {
  it('전체 값이 그대로 왕복한다(보증금 0원 포함)', () => {
    const d = details();
    expect(toListingDetails(toListingFormValues(1, 'SRC-1', d))).toEqual(d);
  });

  it('거래 유형을 바꾸면 그 유형의 가격 칸만 보낸다', () => {
    const values = {
      ...toListingFormValues(1, 'SRC-1', details()),
      tradeType: 'SALE' as const,
      saleWon: 900_000_000,
    };
    expect(toListingDetails(values).content.price).toEqual({
      saleWon: 900_000_000,
      depositWon: null,
      monthlyRentWon: null,
    });
  });

  it('가격 칸이 비면 price 는 null(초안 허용)', () => {
    expect(
      toListingDetails({ apartmentId: 1, title: 't', tradeType: 'JEONSE' }).content.price,
    ).toBeNull();
  });
});

describe('missingForSubmission', () => {
  it('다 차면 빈 목록, 빠지면 알려 준다', () => {
    expect(missingForSubmission(details().content)).toEqual([]);
    expect(missingForSubmission(details({ photos: [], price: null }).content)).toEqual([
      '가격',
      '사진 근거(1개 이상)',
    ]);
  });
});

describe('호가 표시', () => {
  it('억·만 단위', () => {
    expect(formatWonKorean(1_250_000_000)).toBe('12억 5,000만원');
    expect(formatWonKorean(1_200_000)).toBe('120만원');
    expect(formatWonKorean(0)).toBe('0원');
    expect(priceText(details().content)).toBe('월세 0원 / 120만원');
  });
});

describe('nextListingStatuses', () => {
  it('서버 전이표와 같다(승인은 검수로만, 만료는 아직 없음)', () => {
    expect(nextListingStatuses('DRAFT')).toEqual(['PENDING_REVIEW']);
    expect(nextListingStatuses('PENDING_REVIEW')).toEqual(['SUSPENDED']);
    expect(nextListingStatuses('ACTIVE')).toEqual(['PENDING_REVIEW', 'SUSPENDED']);
  });
});

describe('availableLifecycleActions (BE-052 서버 규칙)', () => {
  const lifecycle = (
    state: ListingLifecycleState,
    confirmationPending = false,
  ): ListingLifecycle => ({
    state,
    confirmationDueAt: null,
    expiresAt: null,
    lastConfirmedAt: null,
    evidenceReference: null,
    lastAction: null,
    confirmationPending,
  });
  const actions = (
    status: ListingStatus,
    state: ListingLifecycleState,
    deletedAt: string | null = null,
  ) => availableLifecycleActions({ status, lifecycle: lifecycle(state), deletedAt });

  it('거래 가능·승인이면 기한 설정부터 만료까지, 복구는 없다', () => {
    expect(actions('ACTIVE', 'AVAILABLE')).toEqual([
      'SET_DEADLINES',
      'REQUEST_CONFIRMATION',
      'RECONFIRM',
      'COMPLETE',
      'EXPIRE',
    ]);
  });

  it('중지면 기한 설정은 막히고 복구가 생긴다', () => {
    expect(actions('SUSPENDED', 'AVAILABLE')).toEqual([
      'REQUEST_CONFIRMATION',
      'RECONFIRM',
      'COMPLETE',
      'EXPIRE',
      'RESTORE',
    ]);
  });

  it('재확인 요청 중이면 다시 요청하거나 기한을 바꿀 수 없다', () => {
    expect(actions('DRAFT', 'NEEDS_CONFIRMATION')).toEqual(['RECONFIRM', 'COMPLETE', 'EXPIRE']);
  });

  it('거래 완료·만료·삭제는 복구만 된다', () => {
    expect(actions('SUSPENDED', 'COMPLETED')).toEqual(['RESTORE']);
    expect(actions('SUSPENDED', 'EXPIRED')).toEqual(['RESTORE']);
    expect(actions('DRAFT', 'AVAILABLE', '2026-11-04T00:00:00Z')).toEqual(['RESTORE']);
  });

  it('증빙 참조 형식은 서버와 같다', () => {
    expect(EVIDENCE_REFERENCE_PATTERN.test('operator-source-20261104')).toBe(true);
    expect(EVIDENCE_REFERENCE_PATTERN.test('https://x.y/z')).toBe(false);
    expect(EVIDENCE_REFERENCE_PATTERN.test('-start')).toBe(false);
  });
});
