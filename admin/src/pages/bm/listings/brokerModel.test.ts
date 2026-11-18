import { describe, expect, it } from 'vitest';

import {
  brokerReviewProblems,
  nextBrokerStatuses,
  toBrokerDetails,
  toBrokerFormValues,
} from './brokerModel';

const NOW = new Date('2026-10-30T03:00:00Z'); // 서울 12:00

describe('toBrokerDetails', () => {
  it('공백을 지우고 지역을 정렬하며, 상세 → 폼 → 상세가 그대로 돌아온다', () => {
    const details = toBrokerDetails({
      officeName: ' 싸방 공인중개 ',
      address: '서울 강남구 1',
      registrationNumber: '11680-2026-00001',
      representativeName: '홍길동',
      contactName: '김담당',
      contactPhone: '02-111-2222',
      serviceRegionCodes: ['11710', '11680'],
    });
    expect(details.officeName).toBe('싸방 공인중개');
    expect(details.serviceRegionCodes).toEqual(['11680', '11710']);
    expect(toBrokerDetails(toBrokerFormValues(1, details))).toEqual(details);
  });
});

describe('brokerReviewProblems', () => {
  it('확인 시각은 지금 이전, 유효 기한은 지금과 확인 시각 이후', () => {
    expect(brokerReviewProblems({ checkedAt: '2026-10-30T11:00' }, NOW)).toEqual([]);
    expect(brokerReviewProblems({}, NOW)).toEqual(['확인한 시각을 넣어 주세요.']);
    expect(brokerReviewProblems({ checkedAt: '2026-10-30T13:00' }, NOW)).toEqual([
      '확인한 시각은 지금보다 뒤일 수 없어요.',
    ]);
    expect(
      brokerReviewProblems({ checkedAt: '2026-10-30T11:00', validUntil: '2026-10-30T11:30' }, NOW),
    ).toEqual(['유효 기한은 지금보다 뒤여야 해요.']);
    expect(
      brokerReviewProblems({ checkedAt: '2026-10-30T11:00', validUntil: '2027-10-30T00:00' }, NOW),
    ).toEqual([]);
  });
});

describe('nextBrokerStatuses', () => {
  it('서버 전이표와 같다(확인은 심사로만)', () => {
    expect(nextBrokerStatuses('DRAFT')).toEqual(['PENDING_REVIEW']);
    expect(nextBrokerStatuses('PENDING_REVIEW')).toEqual(['SUSPENDED', 'EXPIRED']);
    expect(nextBrokerStatuses('VERIFIED')).toEqual(['PENDING_REVIEW', 'SUSPENDED', 'EXPIRED']);
    expect(nextBrokerStatuses('EXPIRED')).toEqual(['PENDING_REVIEW']);
  });
});
