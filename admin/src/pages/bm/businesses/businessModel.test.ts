import { describe, expect, it } from 'vitest';

import type { BusinessStatus } from '@/api/businesses';

import {
  NEXT_STATUSES,
  PHONE_PATTERN,
  nextCreateAttempt,
  toBusinessDetails,
  toFormValues,
  transitionLabel,
} from './businessModel';

describe('toBusinessDetails', () => {
  it('앞뒤 공백을 지우고 빈 선택값은 null, 사업자번호는 숫자만', () => {
    expect(
      toBusinessDetails({
        businessType: 'MOVING_PARTNER',
        businessName: ' 싸방 이사 ',
        businessRegistrationNumber: '123-45-67890',
        contactName: ' 담당자 ',
        contactPhone: ' 010-1234-5678 ',
        contactEmail: '  ',
      }),
    ).toEqual({
      businessType: 'MOVING_PARTNER',
      businessName: '싸방 이사',
      businessRegistrationNumber: '1234567890',
      contactName: '담당자',
      contactPhone: '010-1234-5678',
      contactEmail: null,
    });
  });

  it('상세 → 폼 → 상세가 그대로 돌아온다', () => {
    const details = {
      businessType: 'INTERIOR_PARTNER' as const,
      businessName: '싸방 인테리어',
      businessRegistrationNumber: null,
      contactName: '새 담당자',
      contactPhone: '02-123-4567',
      contactEmail: 'a@example.com',
    };
    expect(toBusinessDetails(toFormValues(details))).toEqual(details);
  });
});

describe('NEXT_STATUSES', () => {
  it('서버 전이표와 같다: 중지·만료에서 활성으로 바로 가지 않는다', () => {
    const allowed = (from: BusinessStatus) => [...NEXT_STATUSES[from]].sort();
    expect(allowed('DRAFT')).toEqual(['PENDING_REVIEW']);
    expect(allowed('PENDING_REVIEW')).toEqual(['ACTIVE', 'DRAFT']);
    expect(allowed('ACTIVE')).toEqual(['EXPIRED', 'SUSPENDED']);
    expect(allowed('SUSPENDED')).toEqual(['PENDING_REVIEW']);
    expect(allowed('EXPIRED')).toEqual(['PENDING_REVIEW']);
  });

  it('검토 요청은 처음과 재검토를 구분해 부른다', () => {
    expect(transitionLabel('DRAFT', 'PENDING_REVIEW')).toBe('검토 요청');
    expect(transitionLabel('SUSPENDED', 'PENDING_REVIEW')).toBe('재검토 요청');
  });
});

describe('nextCreateAttempt', () => {
  const details = toBusinessDetails({
    businessType: 'REAL_ESTATE_BROKER',
    businessName: '싸방 부동산',
    contactName: '홍길동',
    contactPhone: '010-0000-0000',
  });
  let seq = 0;
  const newId = () => `id-${++seq}`;

  it('같은 내용 재시도는 같은 키, 내용을 고치면 새 키', () => {
    const first = nextCreateAttempt(null, details, newId);
    expect(nextCreateAttempt(first, { ...details }, newId).requestId).toBe(first.requestId);
    const edited = nextCreateAttempt(first, { ...details, contactName: '김철수' }, newId);
    expect(edited.requestId).not.toBe(first.requestId);
  });
});

describe('PHONE_PATTERN', () => {
  it('서버와 같은 형식을 받는다', () => {
    expect(PHONE_PATTERN.test('010-1234-5678')).toBe(true);
    expect(PHONE_PATTERN.test('+82 (2) 123-4567')).toBe(true);
    expect(PHONE_PATTERN.test('전화')).toBe(false);
    expect(PHONE_PATTERN.test('010-')).toBe(false);
  });
});
