import type { TransactionGapGroup } from '@/api/transactionGaps';

/** 테스트용 묶음(API.md 207 예시와 같은 값). 테스트 파일에서만 import 합니다. */
export function makeGroup(patch: Partial<TransactionGapGroup> = {}): TransactionGapGroup {
  return {
    aptSeq: '11680-9999',
    pendingGapCount: 12,
    lastSeenAt: '2026-10-23T03:10:00+09:00',
    aptNames: ['역삼미등록빌', '역삼 미등록빌'],
    sigunguCodes: ['11680'],
    legalDongs: [{ code: '1168010100', name: '역삼동' }],
    roadAddresses: ['역삼로 314'],
    jibuns: ['123-4'],
    buildYears: ['2004'],
    countsByDong: { '101': 7, '102': 5 },
    countsByMonth: { '202608': 6, '202609': 6 },
    countsByReason: { AMBIGUOUS_MATCH: 1, APARTMENT_NOT_FOUND: 11 },
    candidateApartmentIds: [3382, 3383],
    candidateWarnings: [
      {
        apartmentId: 3382,
        exists: true,
        apartmentName: '역삼미등록빌',
        address: '서울특별시 강남구 역삼로 314',
        completionYearMonth: '2004-03',
        warnings: ['MULTIPLE_ROAD_CANDIDATES'],
      },
      {
        apartmentId: 3383,
        exists: true,
        apartmentName: '역삼미등록빌2차',
        address: '서울특별시 강남구 역삼로 314',
        completionYearMonth: '2009-11',
        warnings: ['BUILD_YEAR_GAP', 'MULTIPLE_ROAD_CANDIDATES'],
      },
    ],
    activeRules: [],
    storedTransactionCount: 0,
    linkedApartments: [],
    ...patch,
  };
}
