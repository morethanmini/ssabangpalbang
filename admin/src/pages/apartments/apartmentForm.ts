import type {
  AdminApartmentDetail,
  CreateApartmentBody,
  DuplicateCheckRequest,
  DuplicateCheckResult,
  ManualApartmentBody,
} from '@/api/apartments';
import { getErrorData, getValidationError, toFormFieldErrors } from '@/api/apiErrors';

/**
 * 수동 단지 등록·수정 폼 ↔ 요청 변환과 등록 가능 판정(순수 함수, 단위 테스트 대상).
 * 클라이언트 검증 값은 서버 규칙(AdminApartmentCreateRequest·AdminApartmentService)과 같습니다.
 */
export interface ApartmentFormValues {
  name: string;
  address: string;
  legalDongCode: string;
  districtName: string;
  dongName: string;
  latitude: number | null;
  longitude: number | null;
  householdCount: number | null;
  completionYearMonth: string;
  parkingSpaceCount: number | null;
  sourceNote: string;
}

export const APARTMENT_FORM_FIELDS = [
  'name',
  'address',
  'legalDongCode',
  'districtName',
  'dongName',
  'latitude',
  'longitude',
  'householdCount',
  'completionYearMonth',
  'parkingSpaceCount',
  'sourceNote',
] as const satisfies readonly (keyof ApartmentFormValues)[];

export type ApartmentFormField = (typeof APARTMENT_FORM_FIELDS)[number];

/** 선택 항목(모르면 비움 → null). 등록 화면 지도 검색 배치에서는 접어 둡니다. */
export const OPTIONAL_FIELDS = [
  'householdCount',
  'completionYearMonth',
  'parkingSpaceCount',
] as const satisfies readonly ApartmentFormField[];

/** 오류 칸 이름 중 선택 항목이 있는지(접힌 선택 항목을 펼칠지 판단) */
export function hasOptionalFieldError(names: readonly (string | null | undefined)[]): boolean {
  return names.some(
    (name) => typeof name === 'string' && (OPTIONAL_FIELDS as readonly string[]).includes(name),
  );
}

export const LIMITS = {
  name: 200,
  address: 300,
  regionName: 50,
  sourceNote: 500,
  latitude: { min: 33.0, max: 38.7 },
  longitude: { min: 124.5, max: 131.9 },
  confirmedCandidates: 50,
} as const;

/** 서버 AdminApartmentService.CONFIRMATION_PREFIX 와 같은 문자열(중복 의심 확인 등록 때 sourceNote 끝에 덧붙음) */
export const CONFIRMATION_PREFIX = '\n[중복 확인] 별개 단지로 확인한 후보 apartmentId=';

/** 전환 대상 K-apt 단지코드(서버 KaptCodes.PATTERN 과 같음). 전환·별개 메모는 500자 이하 */
export const KAPT_CODE_PATTERN = /^(?!MANUAL-)[A-Za-z0-9-]{1,50}$/;
export const NOTE_MAX = 500;

export function validateKaptCode(value: string | null | undefined): string | null {
  const trimmed = (value ?? '').trim();
  if (!trimmed) return 'K-apt 단지코드를 입력해 주세요.';
  if (!KAPT_CODE_PATTERN.test(trimmed))
    return 'K-apt 단지코드는 영문·숫자·하이픈 50자 이하이고 MANUAL-로 시작할 수 없어요.';
  return null;
}

export const LEGAL_DONG_CODE_PATTERN = /^[0-9]{10}$/;
export const COMPLETION_YEAR_MONTH_PATTERN = /^[0-9]{4}-(0[1-9]|1[0-2])$/;

export const EMPTY_FORM_VALUES: ApartmentFormValues = {
  name: '',
  address: '',
  legalDongCode: '',
  districtName: '',
  dongName: '',
  latitude: null,
  longitude: null,
  householdCount: null,
  completionYearMonth: '',
  parkingSpaceCount: null,
  sourceNote: '',
};

/** 주소의 :id → 양의 정수. 아니면 null(API 호출 없이 404 화면) */
export function parseApartmentId(value: string | undefined): number | null {
  if (!value || !/^[1-9][0-9]{0,15}$/.test(value)) return null;
  const id = Number(value);
  return Number.isSafeInteger(id) ? id : null;
}

export function normalizeAddress(address: string | null | undefined): string {
  return (address ?? '').trim().replace(/\s+/g, ' ');
}

function emptyToNull(value: number | null | undefined): number | null {
  return value === undefined || value === null || Number.isNaN(value) ? null : value;
}

/** 확인 기록 줄 길이(접두 + 후보 id 를 , 로 이은 길이) */
export function confirmationLength(candidateIds: readonly number[]): number {
  if (candidateIds.length === 0) return 0;
  return CONFIRMATION_PREFIX.length + candidateIds.join(',').length;
}

/** 등록 근거로 쓸 수 있는 최대 글자 수(확인 기록을 덧붙일 자리 제외) */
export function maxSourceNoteLength(candidateIds: readonly number[]): number {
  return LIMITS.sourceNote - confirmationLength(candidateIds);
}

// ---------------------------------------------------------------------------
// 검증(오류 문구 또는 null). Ant Form rules 와 단위 테스트가 같은 함수를 씁니다.
// ---------------------------------------------------------------------------

export const validators = {
  name(value: string | null | undefined): string | null {
    const trimmed = (value ?? '').trim();
    if (!trimmed) return '단지명을 입력해 주세요.';
    if (trimmed.length > LIMITS.name) return `단지명은 ${LIMITS.name}자 이하로 입력해 주세요.`;
    return null;
  },
  address(value: string | null | undefined): string | null {
    const normalized = normalizeAddress(value);
    if (!normalized) return '도로명 또는 지번 주소를 입력해 주세요.';
    if (normalized.length > LIMITS.address)
      return `주소는 ${LIMITS.address}자 이하로 입력해 주세요.`;
    return null;
  },
  legalDongCode(value: string | null | undefined): string | null {
    const trimmed = (value ?? '').trim();
    if (!trimmed) return '법정동코드를 입력해 주세요.';
    if (!LEGAL_DONG_CODE_PATTERN.test(trimmed)) return '법정동코드는 숫자 10자리여야 해요.';
    return null;
  },
  regionName(label: string) {
    return (value: string | null | undefined): string | null => {
      const trimmed = (value ?? '').trim();
      if (!trimmed) return `${label}을 입력해 주세요.`;
      if (trimmed.length > LIMITS.regionName)
        return `${label}은 ${LIMITS.regionName}자 이하로 입력해 주세요.`;
      return null;
    };
  },
  latitude(value: number | null | undefined): string | null {
    if (value === null || value === undefined || Number.isNaN(value))
      return '위도를 입력하거나 지도에서 지정해 주세요.';
    if (value < LIMITS.latitude.min || value > LIMITS.latitude.max)
      return `위도는 ${LIMITS.latitude.min.toFixed(1)}~${LIMITS.latitude.max} 사이여야 해요.`;
    return null;
  },
  longitude(value: number | null | undefined): string | null {
    if (value === null || value === undefined || Number.isNaN(value))
      return '경도를 입력하거나 지도에서 지정해 주세요.';
    if (value < LIMITS.longitude.min || value > LIMITS.longitude.max)
      return `경도는 ${LIMITS.longitude.min}~${LIMITS.longitude.max} 사이여야 해요.`;
    return null;
  },
  householdCount(value: number | null | undefined): string | null {
    if (value === null || value === undefined) return null;
    if (!Number.isInteger(value) || value < 1)
      return '세대수는 1 이상의 정수예요. 모르면 비워 두세요.';
    return null;
  },
  completionYearMonth(value: string | null | undefined): string | null {
    const trimmed = (value ?? '').trim();
    if (!trimmed) return null;
    if (!COMPLETION_YEAR_MONTH_PATTERN.test(trimmed))
      return '준공 연월은 2004-03 처럼 입력해 주세요. 모르면 비워 두세요.';
    return null;
  },
  parkingSpaceCount(value: number | null | undefined): string | null {
    if (value === null || value === undefined) return null;
    if (!Number.isInteger(value) || value < 0)
      return '주차 대수는 0 이상의 정수예요. 모르면 비워 두세요.';
    return null;
  },
  sourceNote(value: string | null | undefined, reservedLength = 0): string | null {
    const note = (value ?? '').trim();
    if (!note) return '등록 근거를 입력해 주세요.';
    const max = LIMITS.sourceNote - reservedLength;
    if (note.length > max) {
      return reservedLength > 0
        ? `중복 확인 기록(${reservedLength}자)을 덧붙이면 500자를 넘어요. 등록 근거를 ${max}자 이하로 줄여 주세요.`
        : `등록 근거는 ${LIMITS.sourceNote}자 이하로 입력해 주세요.`;
    }
    return null;
  },
};

export function isCoordinateValid(
  latitude: number | null | undefined,
  longitude: number | null | undefined,
) {
  return validators.latitude(latitude) === null && validators.longitude(longitude) === null;
}

// ---------------------------------------------------------------------------
// 변환
// ---------------------------------------------------------------------------

/** 수정(PATCH 전체 교체)·등록 공통 본문. 선택값을 비우면 null(0·빈 문자열 아님) */
export function toManualApartmentBody(values: ApartmentFormValues): ManualApartmentBody {
  if (values.latitude === null || values.longitude === null)
    throw new Error('좌표가 비어 있어요. 검증을 먼저 통과해야 해요.');
  return {
    name: values.name.trim(),
    address: normalizeAddress(values.address),
    legalDongCode: values.legalDongCode.trim(),
    districtName: values.districtName.trim(),
    dongName: values.dongName.trim(),
    latitude: values.latitude,
    longitude: values.longitude,
    householdCount: emptyToNull(values.householdCount),
    completionYearMonth: values.completionYearMonth?.trim() || null,
    parkingSpaceCount: emptyToNull(values.parkingSpaceCount),
    sourceNote: values.sourceNote.trim(),
  };
}

/**
 * 등록 본문. 판정이 DUPLICATE_SUSPECTED 일 때만 confirmDistinct=true·현재 후보 id 전부를 싣고,
 * 그 밖에는 두 키를 보내지 않습니다.
 */
export function toCreateApartmentBody(
  values: ApartmentFormValues,
  check: DuplicateCheckResult,
): CreateApartmentBody {
  const body: CreateApartmentBody = toManualApartmentBody(values);
  if (check.verdict === 'DUPLICATE_SUSPECTED') {
    body.confirmDistinct = true;
    body.confirmedCandidateIds = check.candidates.map((candidate) => candidate.apartmentId);
  }
  return body;
}

/** 상세 → 수정 폼 초기값(sourceNote 의 [중복 확인] 줄 포함 전체를 그대로) */
export function toFormValues(detail: AdminApartmentDetail): ApartmentFormValues {
  return {
    name: detail.name,
    address: detail.address ?? '',
    legalDongCode: detail.legalDongCode ?? '',
    districtName: detail.districtName ?? '',
    dongName: detail.dongName ?? '',
    latitude: detail.latitude,
    longitude: detail.longitude,
    householdCount: detail.householdCount,
    completionYearMonth: detail.completionYearMonth ?? '',
    parkingSpaceCount: detail.parkingSpaceCount,
    sourceNote: detail.sourceNote ?? '',
  };
}

export function toDuplicateCheckRequest(
  values: Pick<ApartmentFormValues, 'name' | 'address' | 'legalDongCode'>,
): DuplicateCheckRequest {
  return {
    name: (values.name ?? '').trim(),
    address: normalizeAddress(values.address),
    legalDongCode: (values.legalDongCode ?? '').trim(),
  };
}

/** 중복 확인 결과가 어떤 입력에 대한 것인지 나타내는 키(trim·연속 공백 정리 후 비교) */
export function duplicateCheckKey(
  values: Partial<Pick<ApartmentFormValues, 'name' | 'address' | 'legalDongCode'>>,
): string {
  const request = toDuplicateCheckRequest({
    name: values.name ?? '',
    address: values.address ?? '',
    legalDongCode: values.legalDongCode ?? '',
  });
  return JSON.stringify([request.name, request.address, request.legalDongCode]);
}

// ---------------------------------------------------------------------------
// 등록 게이트
// ---------------------------------------------------------------------------

export interface DuplicateCheckState {
  key: string;
  result: DuplicateCheckResult;
}

export type RegistrationGate =
  | 'NOT_CHECKED'
  | 'STALE'
  | 'KAPT_LOAD_FAILED'
  | 'NEEDS_CONFIRMATION'
  | 'INVALID_COORDINATE'
  | 'READY';

/**
 * 등록 버튼을 켤 수 있는지. 같은 입력으로 확인한 결과가 있어야 하고,
 * KAPT_LOAD_FAILED 면 후보가 있어도 막고, DUPLICATE_SUSPECTED 면 모든 후보를 별개로 확인해야 합니다.
 * (서버가 등록 때 다시 확인하므로 이 게이트는 관리자가 후보·적재 실패를 반드시 보게 하는 UX 입니다.)
 */
export function registrationGate(input: {
  check: DuplicateCheckState | null;
  currentKey: string;
  confirmedIds: ReadonlySet<number> | readonly number[];
  coordinateValid: boolean;
}): RegistrationGate {
  const { check, currentKey, coordinateValid } = input;
  if (!check) return 'NOT_CHECKED';
  if (check.key !== currentKey) return 'STALE';
  if (check.result.verdict === 'KAPT_LOAD_FAILED' || check.result.kaptLoadFailures.length > 0)
    return 'KAPT_LOAD_FAILED';
  if (check.result.verdict === 'DUPLICATE_SUSPECTED') {
    const confirmed = new Set(input.confirmedIds);
    if (!check.result.candidates.every((candidate) => confirmed.has(candidate.apartmentId)))
      return 'NEEDS_CONFIRMATION';
  }
  if (!coordinateValid) return 'INVALID_COORDINATE';
  return 'READY';
}

export function canSubmitRegistration(input: Parameters<typeof registrationGate>[0]): boolean {
  return registrationGate(input) === 'READY';
}

/** 후보가 바뀐 뒤에도 남은 후보의 체크는 유지하고, 사라진 후보 체크는 버립니다(새 후보는 미체크). */
export function keepConfirmedIds(
  confirmed: ReadonlySet<number>,
  result: DuplicateCheckResult,
): Set<number> {
  const ids = new Set(result.candidates.map((candidate) => candidate.apartmentId));
  return new Set([...confirmed].filter((id) => ids.has(id)));
}

/** 등록 409(APARTMENT_DUPLICATE_SUSPECTED·APARTMENT_KAPT_LOAD_FAILED) data → 판정 결과(경고 키 없음) */
export function duplicateResultFromConflict(error: unknown): DuplicateCheckResult | null {
  const data =
    getErrorData<DuplicateCheckResult>(error, 'APARTMENT_DUPLICATE_SUSPECTED') ??
    getErrorData<DuplicateCheckResult>(error, 'APARTMENT_KAPT_LOAD_FAILED');
  if (!data || typeof data.verdict !== 'string') return null;
  return {
    verdict: data.verdict,
    candidates: Array.isArray(data.candidates) ? data.candidates : [],
    kaptLoadFailures: Array.isArray(data.kaptLoadFailures) ? data.kaptLoadFailures : [],
    matchingWarning: null,
  };
}

/**
 * 저장 오류 → 폼 칸 오류. 법정동 불일치는 주소 검색 결과 법정동코드 목록을 함께 보여 줍니다.
 * 칸에 매핑되지 않으면 fields 가 비고, 화면이 상단 경고로 보여 줍니다.
 */
export function toApartmentFieldErrors(
  error: unknown,
): { name: ApartmentFormField; errors: string[] }[] {
  const fields = toFormFieldErrors(error, APARTMENT_FORM_FIELDS) as {
    name: ApartmentFormField;
    errors: string[];
  }[];
  const mismatch = getErrorData<{ geocodedLegalDongCodes?: unknown }>(
    error,
    'APARTMENT_LEGAL_DONG_MISMATCH',
  );
  if (mismatch) {
    const codes = Array.isArray(mismatch.geocodedLegalDongCodes)
      ? mismatch.geocodedLegalDongCodes.filter((code): code is string => typeof code === 'string')
      : [];
    const reason = getValidationError(error)?.reason ?? '주소 검색 결과의 법정동코드와 달라요.';
    const hint =
      codes.length > 0
        ? `주소 검색 결과 법정동코드: ${codes.join(', ')}`
        : '주소 검색 결과에 법정동코드가 없어요.';
    return [
      ...fields.filter((field) => field.name !== 'legalDongCode'),
      { name: 'legalDongCode', errors: [reason, hint] },
    ];
  }
  return fields;
}
