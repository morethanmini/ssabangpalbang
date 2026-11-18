import type {
  ExclusionCreateRequest,
  ExclusionDeleteResult,
  ExclusionItem,
} from '@/api/exclusions';
import type { TransactionGapGroup } from '@/api/transactionGaps';

import { EXCLUSION_SCOPE_LABELS, scopeLabel } from './labels';
import { scopeError, scopeAptDong, type LinkScope } from './linkForm';

/**
 * 제외 요청 변환·검증, aptSeq 별 제외 거르기(순수 함수).
 * 범위별로 필요한 키만 보냅니다(거래 제외에 aptSeq·aptDong, 단지 제외에 gapId 를 넣으면 400).
 */
export const EXCLUSION_REASON_MAX = 500;

export type ExclusionInput =
  | { kind: 'TRANSACTION'; gapId: number; reason: string }
  | { kind: 'COMPLEX'; aptSeq: string; scope: LinkScope | null; reason: string };

export type ExclusionField = 'scope' | 'aptDong' | 'reason';

export type ExclusionRequestResult =
  { ok: true; request: ExclusionCreateRequest } | { ok: false; field: ExclusionField };

export function exclusionReasonError(reason: string): 'required' | 'tooLong' | null {
  const trimmed = reason.trim();
  if (!trimmed) return 'required';
  if (trimmed.length > EXCLUSION_REASON_MAX) return 'tooLong';
  return null;
}

export function toExclusionRequest(input: ExclusionInput): ExclusionRequestResult {
  if (input.kind === 'COMPLEX') {
    const error = scopeError(input.scope);
    if (error === 'scope') return { ok: false, field: 'scope' };
    if (error !== null) return { ok: false, field: 'aptDong' };
  }
  if (exclusionReasonError(input.reason) !== null) return { ok: false, field: 'reason' };
  const reason = input.reason.trim();
  if (input.kind === 'TRANSACTION')
    return { ok: true, request: { scope: 'TRANSACTION', gapId: input.gapId, reason } };
  return {
    ok: true,
    request: {
      scope: 'COMPLEX',
      aptSeq: input.aptSeq.trim(),
      aptDong: scopeAptDong(input.scope) ?? '',
      reason,
    },
  };
}

/**
 * 이 aptSeq 의 제외: 단지 범위는 aptSeq 일치, 거래 범위는 gapKey 가 `aptSeq|` 로 시작(dedup_key 형식).
 * `RAW:` 키 거래 제외는 aptSeq 를 알 수 없어 나오지 않습니다(제외 목록 화면에서만 보임).
 */
export function exclusionsForAptSeq(
  items: readonly ExclusionItem[],
  aptSeq: string,
): ExclusionItem[] {
  const seq = aptSeq.trim();
  if (!seq) return [...items];
  return items.filter((item) =>
    item.scope === 'COMPLEX'
      ? (item.aptSeq ?? '').trim() === seq
      : (item.gapKey ?? '').startsWith(`${seq}|`),
  );
}

/** 범위 표시: 거래 1건 `gapKey` / aptSeq + "단지 전체"·"101동" */
export function exclusionScopeLabel(item: ExclusionItem): string {
  if (item.scope === 'TRANSACTION')
    return `${EXCLUSION_SCOPE_LABELS.TRANSACTION} · ${item.gapKey ?? '—'}`;
  if (item.scope === 'COMPLEX') return `${item.aptSeq ?? '—'} · ${scopeLabel(item.aptDong)}`;
  return item.scope;
}

/** 단지·동 제외 확인창의 지금 미매칭 건수(서버 집계): 단지 전체 = 묶음 건수, 동 = 그 동 건수 */
export function exclusionTargetCount(
  group: Pick<TransactionGapGroup, 'pendingGapCount' | 'countsByDong'>,
  scope: LinkScope | null,
): number | null {
  if (scope === null) return null;
  if (scope.kind === 'COMPLEX') return group.pendingGapCount;
  return group.countsByDong[scope.aptDong.trim()] ?? 0;
}

/**
 * 제외 해제 결과 판정. 재처리가 중단됐거나(FAILED) 여전히 실패·오류가 남으면 성공으로 표시하지 않습니다.
 */
export function releaseOutcome(
  result: Pick<ExclusionDeleteResult, 'status' | 'reprocess'>,
): 'already' | 'success' | 'warning' {
  if (result.status === 'ALREADY_DELETED') return 'already';
  const r = result.reprocess;
  return r.status === 'FAILED' || r.stillFailed > 0 || r.failedWithError > 0
    ? 'warning'
    : 'success';
}
