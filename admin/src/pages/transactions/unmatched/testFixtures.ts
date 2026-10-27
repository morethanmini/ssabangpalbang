import type { MatchKeySet, MatchKeyValue } from '@/api/apartments';
import type { MatchKeyCompare, TransactionGapGroup } from '@/api/transactionGaps';

type KeyTriple = [key: string | null, display: string | null, raw: string | null];

function keyValue([key, display, raw]: KeyTriple): MatchKeyValue {
  return { key, display, raw };
}

/** 테스트용 MatchKeySet. 각 칸 [key, display, raw] */
export function makeKeySet(road: KeyTriple, legalDong: KeyTriple, name: KeyTriple): MatchKeySet {
  return { roadAddress: keyValue(road), legalDong: keyValue(legalDong), name: keyValue(name) };
}

/** I/O 매트릭스 227: aptSeq 11680-380 원문(한양3·압구정로 321) */
export const HANYANG_SOURCE_KEYS = makeKeySet(
  ['11680|압구정로|321|0', '강남구 압구정로 321', '압구정로 00321-00000'],
  ['1168011000', '압구정동', '압구정동 (1168011000)'],
  ['한양3', '한양3', '한양3'],
);

/** I/O 매트릭스 227: #159 압구정한양3단지 · 서울특별시 강남구 압구정로 401 */
export const HANYANG_APARTMENT_KEYS = makeKeySet(
  ['11680|압구정로|401|0', '강남구 압구정로 401', '서울특별시 강남구 압구정로 401'],
  ['1168011000', '압구정동', '압구정동 (1168011000)'],
  ['한양3', '한양3', '압구정한양3단지'],
);

/** I/O 매트릭스 225: 상지리츠빌(언주로 320, 역삼동) 원문 */
export const SANGJI_SOURCE_KEYS = makeKeySet(
  ['11680|언주로|320|0', '강남구 언주로 320', '언주로 00320-00000'],
  ['1168010100', '역삼동', '역삼동 (1168010100)'],
  ['상지리츠빌', '상지리츠빌', '상지리츠빌'],
);

/** 225 묶음 matchKeyCompare. 기본은 같은 값 아파트 없음 + APARTMENT_NOT_FOUND */
export function makeMatchKeyCompare(patch: Partial<MatchKeyCompare> = {}): MatchKeyCompare {
  return {
    source: SANGJI_SOURCE_KEYS,
    sourceVariantCount: 1,
    sameRoadApartmentIds: [],
    sameNameApartmentIds: [],
    verdict: {
      matched: false,
      matchMethod: null,
      apartmentId: null,
      reasonCode: 'APARTMENT_NOT_FOUND',
      candidateApartmentIds: [],
    },
    ...patch,
  };
}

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
