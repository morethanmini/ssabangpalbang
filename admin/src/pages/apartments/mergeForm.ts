import type { MergeCandidate, MergeHistoryItem, MergeRequest } from '@/api/apartmentMerge';
import { describeApiError, getErrorData, hasErrorCode } from '@/api/apiErrors';

/**
 * 분할 단지 병합 화면의 판단 로직(순수 함수).
 * 실행은 미리보기한 입력 그대로만 보내고, 미리보기 뒤 입력이 바뀌면 다시 미리보기해야 합니다.
 */
export const MAX_ABSORBED = 5;

export function validateMergeSelection(
  representativeId: number | null | undefined,
  absorbedIds: readonly (number | null | undefined)[],
): string | null {
  if (!representativeId) return '대표 아파트를 골라 주세요.';
  const ids = absorbedIds.filter((id): id is number => typeof id === 'number');
  if (ids.length === 0) return '흡수할 아파트를 1개 이상 골라 주세요.';
  if (ids.length > MAX_ABSORBED) return `흡수할 아파트는 ${MAX_ABSORBED}개까지 고를 수 있어요.`;
  if (new Set(ids).size !== ids.length) return '같은 아파트를 두 번 고를 수 없어요.';
  if (ids.includes(representativeId)) return '대표 아파트는 흡수 대상에 넣을 수 없어요.';
  return null;
}

export function toMergeRequest(
  representativeId: number,
  absorbedIds: readonly (number | null | undefined)[],
): MergeRequest {
  return {
    representativeId,
    absorbedIds: absorbedIds.filter((id): id is number => typeof id === 'number'),
  };
}

/** 미리보기 입력 키. 대표·흡수 목록(순서 포함)이 바뀌면 달라집니다. */
export function mergePreviewKey(request: MergeRequest | null): string | null {
  if (!request) return null;
  return `${request.representativeId}|${request.absorbedIds.join(',')}`;
}

export function canExecuteMerge(input: {
  previewedKey: string | null;
  currentKey: string | null;
}): boolean {
  return input.previewedKey !== null && input.previewedKey === input.currentKey;
}

/** 후보 묶음 → 대표(거래 수 최다, 같으면 id 작은 것)·흡수(나머지 최대 5개) 기본 선택 */
export function suggestFromCandidate(candidate: MergeCandidate): {
  representativeId: number;
  absorbedIds: number[];
} {
  const sorted = [...candidate.apartments].sort(
    (a, b) => b.transactionCount - a.transactionCount || a.id - b.id,
  );
  return {
    representativeId: sorted[0].id,
    absorbedIds: sorted.slice(1, 1 + MAX_ABSORBED).map((apartment) => apartment.id),
  };
}

/** 상세 404 일 때: 이 id 를 흡수한 병합 이력의 대표 id */
export function findAbsorbingRepresentative(
  items: readonly MergeHistoryItem[] | undefined,
  id: number,
): number | null {
  const hit = (items ?? []).find((item) => item.absorbedIds.includes(id));
  return hit ? hit.representativeId : null;
}

export const MERGE_INGEST_RUNNING_MESSAGE =
  '적재가 실행 중이라 병합하지 않았어요. 아무것도 바뀌지 않았어요. 잠시 뒤 미리보기부터 다시 해 주세요.';

/**
 * 실행 오류 뒤 미리보기를 지워야 하는지. 적재 실행 중 409 는 적재가 끝나면 옮길 건수가 달라질 수 있어
 * 미리보기를 지워 실행 버튼을 끄고 "미리보기부터 다시" 안내와 맞춥니다(대표·흡수 선택은 유지).
 */
export function shouldClearPreviewAfterExecuteError(error: unknown): boolean {
  return hasErrorCode(error, 'APARTMENT_MERGE_INGEST_RUNNING');
}

function ids(value: unknown): number[] {
  return Array.isArray(value) ? value.filter((id): id is number => typeof id === 'number') : [];
}

function idList(value: unknown): string {
  return ids(value)
    .map((id) => `#${id}`)
    .join(', ');
}

/**
 * 병합 오류 → 문구. 수동 단지 흡수면 이관 화면으로 안내할 id 도 돌려줍니다.
 * null 이면 세션 만료(안내는 client 가 함).
 */
export function describeMergeError(
  error: unknown,
): { message: string; manualApartmentIds: number[] } | null {
  const none = { manualApartmentIds: [] as number[] };
  const invalid = getErrorData<{ reason?: unknown }>(error, 'APARTMENT_MERGE_INVALID_TARGET');
  if (hasErrorCode(error, 'APARTMENT_MERGE_INVALID_TARGET')) {
    const reason = typeof invalid?.reason === 'string' ? ` (${invalid.reason})` : '';
    return {
      message: `병합 대상이 올바르지 않아요${reason}. 대표와 다른 아파트를 1~5개, 중복 없이 골라 주세요.`,
      ...none,
    };
  }
  const district = getErrorData<{ mismatchedApartmentIds?: unknown }>(
    error,
    'APARTMENT_MERGE_DISTRICT_MISMATCH',
  );
  if (hasErrorCode(error, 'APARTMENT_MERGE_DISTRICT_MISMATCH')) {
    return {
      message: `같은 시군구 아파트끼리만 병합할 수 있어요. 시군구가 다른 아파트: ${idList(district?.mismatchedApartmentIds) || '확인 필요'}`,
      ...none,
    };
  }
  const manual = getErrorData<{ manualApartmentIds?: unknown }>(
    error,
    'APARTMENT_MERGE_MANUAL_NOT_ALLOWED',
  );
  if (hasErrorCode(error, 'APARTMENT_MERGE_MANUAL_NOT_ALLOWED')) {
    return {
      message: `수동 등록 단지(${idList(manual?.manualApartmentIds)})는 병합으로 흡수할 수 없어요. 수동 단지는 삭제·이관 화면에서 정리해 주세요.`,
      manualApartmentIds: ids(manual?.manualApartmentIds),
    };
  }
  const kapt = getErrorData<{ kaptApartmentIds?: unknown }>(
    error,
    'APARTMENT_MERGE_KAPT_INTO_MANUAL',
  );
  if (hasErrorCode(error, 'APARTMENT_MERGE_KAPT_INTO_MANUAL')) {
    return {
      message: `K-apt 단지(${idList(kapt?.kaptApartmentIds)})를 수동 단지에 흡수할 수 없어요. 대표를 K-apt 단지로 골라 주세요.`,
      ...none,
    };
  }
  const rental = getErrorData<{ apartmentIds?: unknown }>(
    error,
    'APARTMENT_MERGE_RENTAL_NOT_ALLOWED',
  );
  if (hasErrorCode(error, 'APARTMENT_MERGE_RENTAL_NOT_ALLOWED')) {
    return { message: `임대 단지(${idList(rental?.apartmentIds)})는 병합할 수 없어요.`, ...none };
  }
  const missing = getErrorData<{ missingApartmentIds?: unknown }>(error, 'APARTMENT_NOT_FOUND');
  if (hasErrorCode(error, 'APARTMENT_NOT_FOUND')) {
    return {
      message: `없는 아파트가 있어요: ${idList(missing?.missingApartmentIds) || '확인 필요'}. 이미 병합·이관됐을 수 있어요.`,
      ...none,
    };
  }
  const text = describeApiError(error, {
    APARTMENT_MERGE_INGEST_RUNNING: MERGE_INGEST_RUNNING_MESSAGE,
  });
  return text === null ? null : { message: text, ...none };
}
