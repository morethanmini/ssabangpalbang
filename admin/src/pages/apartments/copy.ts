import type {
  DuplicateMatchedBy,
  DuplicateVerdict,
  KaptLoadFailureReason,
  MatchingImpactWarning,
} from '@/api/apartments';

import type { RegisterReturnScreen } from './registerLink';

/**
 * 아파트 기준정보 화면 문구. 이름 검색 실패·후보 없음을 "미등재"로 확정하는 표현을 쓰지 않습니다
 * (copy.test.ts 가 모든 문구에서 금지어를 검사). 표본 통계를 전수 결과처럼 넣지 않습니다.
 */
export const VERDICT_COPY: Record<
  DuplicateVerdict,
  { title: string; description: string; tone: 'info' | 'warning' | 'error' }
> = {
  NO_CANDIDATE: {
    tone: 'info',
    title: '자동으로 찾은 기존 단지 후보가 없어요',
    description:
      '같은 시군구에서 자동으로 찾은 기존 단지 후보가 없어요. 도로명·단지명 기준이라 표기가 다르면 못 찾을 수 있어요. K-apt 등록 여부는 확정할 수 없어요.',
  },
  DUPLICATE_SUSPECTED: {
    tone: 'warning',
    title: '같은 단지로 보이는 기존 단지가 있어요',
    description:
      '아래 후보와 입력값을 비교해 주세요. 같은 단지면 "이 단지 사용"을 누르고, 다른 단지면 후보마다 "별개 단지임을 확인"을 체크해야 등록할 수 있어요.',
  },
  KAPT_LOAD_FAILED: {
    tone: 'error',
    title: 'K-apt 적재에 실패한 단지와 같아요',
    description:
      'K-apt 단지목록에는 있는데 기본정보·좌표 수집에 실패한 단지와 같아요. 수동 등록 대신 아파트 동기화를 다시 실행해야 해요.',
  },
};

export const KAPT_LOAD_FAILED_GUIDE =
  '이 화면에서는 동기화를 다시 실행할 수 없어요. 아래 단지코드·결손 id를 적재 담당자에게 전달해 아파트 동기화 재실행을 요청해 주세요.';

export const KAPT_LOAD_FAILURE_REASON_LABELS: Record<KaptLoadFailureReason, string> = {
  BASIC_INFO_NOT_FOUND: 'K-apt 기본정보 수집 실패',
  GEOCODING_FAILED: 'K-apt 좌표 변환 실패',
};

export const MATCHED_BY_LABELS: Record<DuplicateMatchedBy, string> = {
  ROAD_ADDRESS: '도로명 주소 같음',
  NAME: '단지명 같음',
  NAME_PARTIAL: '단지명 일부 같음',
};

export const DUPLICATE_CHECK_COPY = {
  notChecked:
    '이름·주소·법정동코드를 채운 뒤 "중복 확인"을 눌러 주세요. 확인해야 등록할 수 있어요.',
  stale: '입력이 바뀌어 다시 확인이 필요해요',
  candidatesChanged: '후보가 바뀌었어요. 새 후보를 비교하고 다시 확인해 주세요.',
  confirmAll: '모든 후보에 "별개 단지임을 확인"을 체크해야 등록할 수 있어요.',
  notCheckedPlace:
    '지도 검색 결과를 고르면 중복 확인을 자동으로 해요. 직접 입력했다면 이름·주소·법정동코드를 채운 뒤 "중복 확인"을 눌러 주세요.',
} as const;

/** 등록 버튼이 꺼진 이유(registrationGate 결과별) */
export const GATE_COPY = {
  NOT_CHECKED: '중복 확인을 먼저 해 주세요.',
  STALE: DUPLICATE_CHECK_COPY.stale,
  KAPT_LOAD_FAILED:
    'K-apt 적재 실패 단지와 같아 수동 등록할 수 없어요. 아파트 동기화 재실행을 요청해 주세요.',
  NEEDS_CONFIRMATION: DUPLICATE_CHECK_COPY.confirmAll,
  INVALID_COORDINATE: '좌표를 범위 안으로 지정해 주세요.',
  READY: '',
} as const;

export const LIST_COPY = {
  description:
    'K-apt 동기화 단지와 수동 등록 단지를 찾아요. 동기화로 들어오지 않은 단지는 기존 단지 찾기와 중복 확인을 거쳐 수동 등록해요.',
  emptyFiltered: "검색 결과가 없어요. 표기(띄어쓰기·'아파트'·'N단지')가 다를 수 있어요.",
  emptyFilteredHint:
    '검색어는 단지명·주소·단지코드에서 찾아요. 주소 일부로 다시 찾거나, 수동 등록 화면에서 주소 검색과 중복 확인을 거쳐 기존 단지가 있는지 확인해 주세요.',
  emptyAll: '아직 아파트가 없어요',
  retryByAddress: '주소로 다시 찾기',
  checkBeforeRegister: '수동 등록 전 확인',
  dongSearchNote:
    '법정동 이름으로는 찾지 않아요. 시군구를 고르고 단지명·주소로 찾은 뒤 법정동 열을 확인해 주세요.',
} as const;

export const FIND_EXISTING_COPY = {
  empty: "검색 결과가 없어요. 표기(띄어쓰기·'아파트'·'N단지')가 다를 수 있어요.",
  hint: '찾는 단지가 목록에 없으면 다른 표기·주소로도 찾아본 뒤, 아래에서 주소 검색과 중복 확인을 거쳐 등록해 주세요.',
} as const;

/** 등록 화면 카카오 지도 장소 검색 문구(키·SDK URL 은 넣지 않고 env 이름과 현재 주소만) */
export const PLACE_SEARCH_COPY = {
  title: '지도에서 단지 찾기',
  placeholder: '아파트 이름으로 찾기 (예: 역삼 래미안)',
  idle: '단지 이름을 검색하고 결과를 누르면 아래 칸이 채워져요. 다시 누르면 고친 값도 그 장소 값으로 바뀌어요(선택 항목은 그대로).',
  empty:
    '검색 결과가 없어요. 동 이름을 붙이거나 다른 표기로 찾아 보세요. 지도에 없는 신축이면 아래 칸을 직접 채우고 지도를 눌러 위치를 정해 주세요.',
  searchFailed: (origin: string) =>
    `장소 검색에 실패했어요. 잠시 뒤 다시 시도하거나 카카오 콘솔 사이트 도메인 등록(지금 주소: ${origin})을 확인해 주세요.`,
  noKey: '카카오 지도 키(VITE_KAKAO_MAP_APP_KEY)가 없어 지도 검색 없이 등록해요.',
  loadFailed: (origin: string) =>
    `카카오 지도를 불러오지 못했어요. 네트워크, JavaScript 키, 카카오 콘솔 사이트 도메인 등록(지금 주소: ${origin})을 확인해 주세요.`,
  outsideSeoul: '서울 밖',
  registered: '이미 등록됨',
  sameAddress: '같은 주소 단지 있음',
  source: '카카오맵 검색 결과',
  openKakao: '카카오맵',
  jibun: (address: string) => `지번: ${address} (참고, 저장하지 않아요)`,
  noRoadAddress: '도로명 주소가 없어 중복 확인이 단지명으로만 기존 단지를 찾아요.',
  legalDongNotFound: "법정동을 찾지 못했어요. 직접 입력하거나 '주소 검색'을 눌러 주세요.",
  pinHint: '핀을 끌어 위치를 고칠 수 있어요. 핀이 없으면 지도를 눌러 놓아 주세요.',
  optionalTitle: '선택 항목 (세대수·준공 연월·주차 대수) — 모르면 비워 두세요',
} as const;

export const GEOCODE_COPY = {
  empty: '검색 결과가 없어요. 신축이면 지도에서 좌표를 직접 지정하고 법정동코드를 입력해 주세요.',
  unavailable:
    '주소 검색 서비스에 연결할 수 없어요. 입력은 그대로 있으니 잠시 뒤 다시 시도해 주세요.',
  unavailableRegister: '등록·주소 변경 저장도 같은 이유로 실패할 수 있어요.',
} as const;

export const DETAIL_COPY = {
  notFoundTitle: '찾을 수 없는 단지예요',
  notFoundDescription: '병합·이관으로 삭제됐을 수 있어요.',
  kaptReadOnly: 'K-apt 동기화 단지라 값은 동기화가 갱신하며 여기서 수정할 수 없어요.',
  editKaptBlocked: 'K-apt 단지는 수정할 수 없어요',
  sourceReadOnlyConflict: 'K-apt 단지로 바뀌어 수정할 수 없어요. 최신 상세를 다시 불러왔어요.',
} as const;

export const KAPT_DUPLICATE_COPY = {
  empty: '보류된 K-apt 단지가 없어요',
  description:
    '아파트 동기화가 기존 수동 단지와 같은 단지로 보여 새로 저장하지 않고 보류한 K-apt 단지예요. 수동 단지로 전환하거나 별개 단지로 확정해 주세요.',
  convertResult:
    '아파트 id는 그대로라 찜·스터디·리포트·실거래·매칭 규칙 참조가 유지돼요. 다음 동기화가 K-apt 값으로 갱신하고 이후 여기서 수정할 수 없어요.',
  distinctResult:
    '다음 아파트 동기화가 이 단지코드를 새 아파트로 저장해요. 수동 단지는 그대로예요.',
} as const;

export const KAPT_DECISION_ERROR_COPY: Record<string, string> = {
  APARTMENT_KAPT_DUPLICATE_NOT_FOUND:
    '이미 처리됐거나 없는 보류 항목이에요. 목록을 새로 불러왔어요.',
  APARTMENT_KAPT_CODE_CONFLICT:
    '이 단지코드의 아파트(또는 병합 별칭)가 이미 있어요. 병합·이관으로 정리해야 해요.',
  APARTMENT_SOURCE_READ_ONLY: '이미 K-apt 단지예요.',
  APARTMENT_NOT_FOUND: '전환할 수동 단지를 찾을 수 없어요. 병합·이관으로 삭제됐을 수 있어요.',
};

export const REGISTER_ERROR_COPY: Record<string, string> = {
  APARTMENT_GEOCODING_UNAVAILABLE: `주소 검색 서비스에 연결할 수 없어 저장하지 않았어요. 입력은 그대로 있으니 잠시 뒤 다시 시도해 주세요.`,
  APARTMENT_DUPLICATE_SUSPECTED: DUPLICATE_CHECK_COPY.candidatesChanged,
  APARTMENT_KAPT_LOAD_FAILED: VERDICT_COPY.KAPT_LOAD_FAILED.description,
};

/** "다음 수집에서 매칭이 바뀔 수 있는 저장 거래 N건(이 단지 a·다른 단지 b, 원문 없음 c)" */
export function matchingWarningSummary(warning: MatchingImpactWarning): string {
  return `다음 수집에서 매칭이 바뀔 수 있는 저장 거래 ${warning.affectedTransactions}건(이 단지 ${warning.fromThisApartment}·다른 단지 ${warning.fromOtherApartments}, 원문 없음 ${warning.withoutSource})`;
}

/** 등록 화면이 돌아갈 화면 이름(모두 "화면"으로 끝나 조사는 "으로") */
export const RETURN_SCREEN_NAMES: Record<RegisterReturnScreen, string> = {
  UNMATCHED: '미매칭 화면',
  LINK_REVIEW: '검수·재연결 화면',
  OTHER: '이전 화면',
};

/**
 * 등록 화면 진입 문맥 안내. returnScreen 이 null(returnTo 없음·허용 밖이라 무시)이면 "돌아가요"를 말하지 않습니다.
 * aptSeq·returnScreen 이 모두 없으면 null(안내 없음).
 */
export function registerContextCopy(
  aptSeq: string | undefined,
  returnScreen: RegisterReturnScreen | null,
): string | null {
  if (returnScreen === null) {
    return aptSeq ? `실거래 aptSeq ${aptSeq}의 원문 값으로 채웠어요.` : null;
  }
  const name = RETURN_SCREEN_NAMES[returnScreen];
  const from = aptSeq ? `${name}에서 왔어요(실거래 aptSeq ${aptSeq}).` : `${name}에서 왔어요.`;
  return `${from} 등록하거나 기존 단지를 고르면 ${name}으로 돌아가요.`;
}

/** returnTo 가 있을 때 등록 성공 창 문구 */
export function registerReturnCopy(returnScreen: RegisterReturnScreen): {
  back: string;
  created: (complexCode: string) => string;
  ok: string;
} {
  const name = RETURN_SCREEN_NAMES[returnScreen];
  return {
    back: `${name}으로`,
    created: (complexCode) =>
      `단지코드 ${complexCode}. ${name}으로 돌아가 이 단지로 이어서 작업할 수 있어요.`,
    ok: `${name}으로 돌아가기`,
  };
}

/** 문구 금지어 검사용 — copy.test.ts 가 모든 문구에 적용 */
export const FORBIDDEN_PHRASES = ['미등재', '등재되지 않', 'K-apt에 없'] as const;
