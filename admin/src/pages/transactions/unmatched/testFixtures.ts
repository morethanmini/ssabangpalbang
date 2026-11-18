import type { MatchKeySet, MatchKeyValue } from '@/api/apartments';
import type {
  GapRecommendation,
  GapRecommendationCandidate,
  MatchKeyCompare,
  TransactionGapGroup,
} from '@/api/transactionGaps';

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

/** 거리 추천 후보(I/O 매트릭스 2행 #2058 기준). patch 로 바꿔 씁니다 */
export function makeGeoCandidate(
  patch: Partial<GapRecommendationCandidate> = {},
): GapRecommendationCandidate {
  return {
    rank: 1,
    apartmentId: 2058,
    name: '등촌주공2단지',
    address: '서울특별시 강서구 등촌동 687',
    source: 'KAPT',
    legalDongCode: '1150010300',
    dongName: '등촌동',
    completionYearMonth: '1994-11',
    latitude: 37.5531,
    longitude: 126.8611,
    distanceMeters: 55,
    distanceTied: true,
    buildYearDiff: 0,
    complexNumber: 2,
    dongSeriesMatchCount: 117,
    linkedTransactionCount: 0,
    matcherCandidate: true,
    removedRule: false,
    ...patch,
  };
}

/**
 * I/O 매트릭스 2행: aptSeq 11500-54(AMBIGUOUS, 동 201~206 117건 + 빈 동 22건). #2058·#4746 좌표 같음(55m 동률),
 * 동 번호 앞자리 2 ↔ 2단지 일치로 #2058 이 1번.
 */
export function makeRecommendation(patch: Partial<GapRecommendation> = {}): GapRecommendation {
  return {
    aptSeq: '11500-54',
    status: 'GEOCODED',
    stale: false,
    geocodeCalled: false,
    representative: {
      addressKind: 'JIBUN',
      jibunAddress: '서울특별시 강서구 등촌동 687',
      jibunCount: 131,
      roadAddress: '서울특별시 강서구 강서로56길 17',
      roadCount: 70,
      addressTotal: 139,
      legalDongCode: '1150010300',
      legalDongName: '등촌동',
      buildYear: '1994',
      numericDongCount: 117,
    },
    geocode: {
      latitude: 37.5535,
      longitude: 126.8615,
      kakaoAddress: '서울 강서구 등촌동 687',
      buildingName: '등촌주공1,2단지아파트',
      geocodedAt: '2026-11-05T10:00:00+09:00',
    },
    candidates: [
      makeGeoCandidate(),
      makeGeoCandidate({
        rank: 2,
        apartmentId: 4746,
        name: '등촌주공1단지',
        complexNumber: 1,
        dongSeriesMatchCount: 0,
      }),
    ],
    emptyReason: null,
    nearestDistanceMeters: null,
    hiddenTiedCount: 0,
    maxDistanceMeters: 1000,
    failure: null,
    ...patch,
  };
}

/** 11500-54 묶음(매처 후보 #2058·#4746·#9000, AMBIGUOUS) */
export function makeDeungchonGroup(patch: Partial<TransactionGapGroup> = {}): TransactionGapGroup {
  return makeGroup({
    aptSeq: '11500-54',
    aptNames: ['등촌1,2단지주공아파트'],
    sigunguCodes: ['11500'],
    legalDongs: [{ code: '1150010300', name: '등촌동' }],
    roadAddresses: [],
    jibuns: ['687'],
    buildYears: ['1994'],
    countsByDong: { '201': 20, '202': 20, '203': 20, '204': 20, '205': 20, '206': 17, '': 22 },
    countsByReason: { AMBIGUOUS_MATCH: 139 },
    pendingGapCount: 139,
    candidateApartmentIds: [2058, 4746, 9000],
    candidateWarnings: [
      {
        apartmentId: 2058,
        exists: true,
        apartmentName: '등촌주공2단지',
        address: '서울특별시 강서구 등촌동 687',
        completionYearMonth: '1994-11',
        warnings: ['MULTIPLE_ROAD_CANDIDATES'],
      },
      {
        apartmentId: 4746,
        exists: true,
        apartmentName: '등촌주공1단지',
        address: '서울특별시 강서구 등촌동 687',
        completionYearMonth: '1994-11',
        warnings: ['BUILD_YEAR_GAP', 'MULTIPLE_ROAD_CANDIDATES'],
      },
      {
        apartmentId: 9000,
        exists: true,
        apartmentName: '등촌다른단지',
        address: '서울특별시 강서구 등촌동 1',
        completionYearMonth: null,
        warnings: [],
      },
    ],
    linkedApartments: [{ apartmentId: 9001, name: '등촌저장단지', transactionCount: 3 }],
    storedTransactionCount: 3,
    ...patch,
  });
}
