import type {
  RelinkOperation,
  TransferPreview,
  TransferRequest,
  TransferResult,
} from '@/api/apartmentTransfer';
import { describeApiError, getErrorData, hasErrorCode } from '@/api/apiErrors';

/**
 * 수동 단지 삭제·이관 화면의 판단 로직(순수 함수).
 * 실행 결과가 200 이어도 status 가 SUCCEEDED 가 아니면 미완료이고 수동 단지는 지워지지 않습니다.
 */
export const OTHER_MOVED_WARNING = 'OTHER_APARTMENT_TRANSACTIONS_MOVED';
export const TRANSFER_REASON_MAX = 500;

export function validateTransferInput(
  manualId: number,
  targetApartmentId: number | null | undefined,
  reason: string | null | undefined,
): string | null {
  if (!targetApartmentId) return '이관 대상 아파트를 골라 주세요.';
  if (targetApartmentId === manualId) return '자기 자신으로는 이관할 수 없어요.';
  const trimmed = (reason ?? '').trim();
  if (!trimmed) return '이관 사유를 입력해 주세요.';
  if (trimmed.length > TRANSFER_REASON_MAX)
    return `이관 사유는 ${TRANSFER_REASON_MAX}자 이하로 입력해 주세요.`;
  return null;
}

export function toTransferRequest(targetApartmentId: number, reason: string): TransferRequest {
  return { targetApartmentId, reason: reason.trim() };
}

export function transferPreviewKey(request: TransferRequest | null): string | null {
  return request ? JSON.stringify([request.targetApartmentId, request.reason]) : null;
}

/** 다른 아파트에 붙어 있던 거래도 옮겨지는 경고가 있으면 별도 확인 체크가 필요 */
export function requiresOtherMovedAck(preview: Pick<TransferPreview, 'warnings'> | null): boolean {
  return Boolean(preview?.warnings.some((warning) => warning.code === OTHER_MOVED_WARNING));
}

export type TransferExecuteBlock =
  'NO_PREVIEW' | 'INPUT_CHANGED' | 'INGEST_RUNNING' | 'NEEDS_OTHER_MOVED_ACK' | null;

/** 실행 가능 여부(확인 체크 "되돌릴 수 없음"은 ImpactPreviewPanel 이 따로 받음). null 이면 실행 가능 */
export function transferExecuteBlock(input: {
  preview: Pick<TransferPreview, 'warnings' | 'ingestRunning'> | null;
  previewedKey: string | null;
  currentKey: string | null;
  otherMovedAcknowledged: boolean;
}): TransferExecuteBlock {
  if (!input.preview || input.previewedKey === null) return 'NO_PREVIEW';
  if (input.previewedKey !== input.currentKey) return 'INPUT_CHANGED';
  if (input.preview.ingestRunning) return 'INGEST_RUNNING';
  if (requiresOtherMovedAck(input.preview) && !input.otherMovedAcknowledged)
    return 'NEEDS_OTHER_MOVED_ACK';
  return null;
}

export const TRANSFER_BLOCK_COPY: Record<Exclude<TransferExecuteBlock, null>, string> = {
  NO_PREVIEW: '미리보기를 먼저 해 주세요.',
  INPUT_CHANGED: '입력이 바뀌었어요. 다시 미리보기해 주세요.',
  INGEST_RUNNING:
    '적재 또는 다른 관리자 작업이 실행 중이라 지금은 실행할 수 없어요. 끝난 뒤 다시 미리보기해 주세요.',
  NEEDS_OTHER_MOVED_ACK: '다른 아파트 거래도 옮겨진다는 경고를 확인해 주세요.',
};

export function classifyTransferResult(
  result: Pick<TransferResult, 'status'>,
): 'SUCCEEDED' | 'INCOMPLETE' {
  return result.status === 'SUCCEEDED' ? 'SUCCEEDED' : 'INCOMPLETE';
}

export function relinkScopeLabel(aptDong: string | null | undefined): string {
  return aptDong ? `${aptDong}동` : '단지 전체';
}

export const RELINK_OPERATION_LABELS: Record<RelinkOperation, string> = {
  RULE_APPLY: '규칙 새로 적용',
  RULE_UPDATE: '기존 규칙 수정',
};

export const TRANSFER_INCOMPLETE_COPY = {
  title: '거래 재연결이 끝나지 않아 수동 단지를 지우지 않았어요',
  description:
    '아래 단계별 상태와 재연결 이력 id를 확인해 주세요. 이관을 다시 미리보기하면 남은 거래만 다시 계획해요. 재연결 재시도는 매칭 검수·재연결 화면에서 해요.',
} as const;

export const TRANSFER_INGEST_RUNNING_MESSAGE =
  '적재 또는 다른 관리자 작업이 실행 중이라 이관하지 않았어요. 아무것도 바뀌지 않았어요. 끝난 뒤 다시 시도해 주세요.';

function idList(value: unknown): string {
  return Array.isArray(value)
    ? value
        .filter((id): id is number => typeof id === 'number')
        .map((id) => `#${id}`)
        .join(', ')
    : '';
}

/** 이관 오류 → 문구(null 이면 세션 만료) */
export function describeTransferError(error: unknown): string | null {
  if (hasErrorCode(error, 'APARTMENT_TRANSFER_INVALID_TARGET'))
    return '이관 대상이 올바르지 않아요. 수동 단지 자신이 아닌 다른 아파트를 골라 주세요.';
  const district = getErrorData<{ manualDistrictCode?: unknown; targetDistrictCode?: unknown }>(
    error,
    'APARTMENT_TRANSFER_DISTRICT_MISMATCH',
  );
  if (hasErrorCode(error, 'APARTMENT_TRANSFER_DISTRICT_MISMATCH'))
    return `같은 시군구 아파트로만 이관할 수 있어요(수동 단지 ${String(district?.manualDistrictCode ?? '?')}, 대상 ${String(district?.targetDistrictCode ?? '?')}).`;
  const missing = getErrorData<{ missingApartmentIds?: unknown }>(error, 'APARTMENT_NOT_FOUND');
  if (hasErrorCode(error, 'APARTMENT_NOT_FOUND'))
    return `없는 아파트가 있어요${idList(missing?.missingApartmentIds) ? `: ${idList(missing?.missingApartmentIds)}` : ''}. 이미 병합·이관됐을 수 있어요.`;
  const notManual = getErrorData<{ apartmentId?: unknown; source?: unknown }>(
    error,
    'APARTMENT_TRANSFER_NOT_MANUAL',
  );
  if (hasErrorCode(error, 'APARTMENT_TRANSFER_NOT_MANUAL'))
    return `#${String(notManual?.apartmentId ?? '?')}은(는) 수동 등록 단지가 아니라 이관할 수 없어요(출처 ${String(notManual?.source ?? '?')}).`;
  const conflict = getErrorData<{ ruleId?: unknown; apartmentId?: unknown }>(
    error,
    'MATCH_RULE_CONFLICT',
  );
  if (hasErrorCode(error, 'MATCH_RULE_CONFLICT'))
    return `매칭 규칙 #${String(conflict?.ruleId ?? '?')}이(가) 다른 아파트 #${String(conflict?.apartmentId ?? '?')}를 가리켜 이관할 수 없어요. 매칭 검수·재연결 화면에서 규칙을 먼저 정리해 주세요.`;
  return describeApiError(error, {
    ADMIN_APARTMENT_INGEST_RUNNING: TRANSFER_INGEST_RUNNING_MESSAGE,
  });
}
