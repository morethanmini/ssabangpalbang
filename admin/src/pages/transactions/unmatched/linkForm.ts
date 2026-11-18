import type {
  MatchRuleApplyResult,
  MatchRuleDeleteResult,
  MatchRuleItem,
  MatchRulePreview,
  MatchRuleRequest,
} from '@/api/matchRules';
import type { TransactionGapGroup } from '@/api/transactionGaps';
import type { RelinkPrefill } from '@/pages/transactions/matches/relinkLink';

import type { LinkScope } from './unmatchedFilters';

/**
 * 연결 규칙 패널 판단 로직(순수 함수).
 * - 범위는 명시적으로 고릅니다: 미선택이면 요청을 만들지 않고, "특정 동"인데 동이 비면 칸 오류(단지 전체로 바꾸지 않음).
 * - 적용 본문은 미리보기와 같은 입력이고 미리보기 결과 값을 싣지 않습니다. 입력이 바뀌면 다시 미리보기.
 * - 저장 거래를 바꿔야 하는 경우는 227 재연결 화면으로 넘깁니다(RelinkPrefill).
 */
export { findScopeRule } from '@/pages/transactions/matches/relinkForm';
export type { LinkScope };

export const APT_DONG_MAX = 30;

export type LinkFormField = 'scope' | 'aptDong' | 'apartmentId';

export type MatchRuleRequestResult =
  { ok: true; request: MatchRuleRequest } | { ok: false; field: LinkFormField };

/** 범위 → aptDong. 미선택 null, 단지 전체 '', 특정 동은 trim 값 */
export function scopeAptDong(scope: LinkScope | null): string | null {
  if (scope === null) return null;
  return scope.kind === 'COMPLEX' ? '' : scope.aptDong.trim();
}

/** 범위 검사 결과(대상 없이). 미리보기 버튼·칸 오류 표시에 씁니다 */
export function scopeError(scope: LinkScope | null): LinkFormField | 'aptDongTooLong' | null {
  if (scope === null) return 'scope';
  if (scope.kind === 'DONG') {
    const dong = scope.aptDong.trim();
    if (!dong) return 'aptDong';
    if (dong.length > APT_DONG_MAX) return 'aptDongTooLong';
  }
  return null;
}

export function toMatchRuleRequest(
  aptSeq: string,
  scope: LinkScope | null,
  apartmentId: number | null,
): MatchRuleRequestResult {
  const error = scopeError(scope);
  if (error === 'scope') return { ok: false, field: 'scope' };
  if (error === 'aptDong' || error === 'aptDongTooLong') return { ok: false, field: 'aptDong' };
  if (apartmentId === null || !Number.isSafeInteger(apartmentId) || apartmentId <= 0)
    return { ok: false, field: 'apartmentId' };
  return {
    ok: true,
    request: { aptSeq: aptSeq.trim(), aptDong: scopeAptDong(scope) ?? '', apartmentId },
  };
}

export function matchRulePreviewKey(request: MatchRuleRequest | null): string | null {
  if (!request) return null;
  return JSON.stringify([request.aptSeq, request.aptDong, request.apartmentId]);
}

export function scopeOfDong(aptDong: string): LinkScope {
  const dong = aptDong.trim();
  return dong ? { kind: 'DONG', aptDong: dong } : { kind: 'COMPLEX' };
}

export type ApplyBlock =
  | null
  | { kind: 'INGEST_RUNNING' }
  | { kind: 'NOTHING_TO_COVER' }
  | { kind: 'RELINK'; reason: 'OTHER_RULE' | 'EXISTING_TRANSACTIONS'; prefill: RelinkPrefill };

/**
 * 미리보기 결과로 적용을 막는 이유.
 * - 같은 범위 규칙이 다른 아파트 → 적용은 409 MATCH_RULE_CONFLICT 이므로 막고 RULE_UPDATE 로 넘김
 * - 같은 범위·같은 아파트 규칙 → 서버가 차단 검사 없이 재처리만 하므로(created=false) 저장 거래·덮을 결손 차단을 보지 않음
 * - EXISTING_TRANSACTIONS_AFFECTED → RULE_APPLY 로 넘김, NOTHING_TO_COVER → 막음
 * - ingestRunning → 막음(실행 중 안내)
 */
export function applyBlock(preview: MatchRulePreview, request: MatchRuleRequest): ApplyBlock {
  const scope = scopeOfDong(request.aptDong);
  const rule = preview.activeRule;
  if (rule && rule.apartmentId !== request.apartmentId)
    return {
      kind: 'RELINK',
      reason: 'OTHER_RULE',
      prefill: {
        aptSeq: request.aptSeq,
        scope,
        type: 'RULE_UPDATE',
        ruleId: rule.ruleId,
        apartmentId: request.apartmentId,
      },
    };
  const sameRule = rule !== null && rule.apartmentId === request.apartmentId;
  if (!sameRule && preview.blockReason === 'EXISTING_TRANSACTIONS_AFFECTED')
    return {
      kind: 'RELINK',
      reason: 'EXISTING_TRANSACTIONS',
      prefill: {
        aptSeq: request.aptSeq,
        scope,
        type: 'RULE_APPLY',
        apartmentId: request.apartmentId,
      },
    };
  if (!sameRule && preview.blockReason === 'NOTHING_TO_COVER') return { kind: 'NOTHING_TO_COVER' };
  if (preview.ingestRunning) return { kind: 'INGEST_RUNNING' };
  return null;
}

/** 단지 전체인데 지금 다시 처리될 결손이 0건(규칙은 이후 수집에 적용) */
export function isZeroComplexPreview(
  preview: MatchRulePreview,
  request: MatchRuleRequest,
): boolean {
  return request.aptDong === '' && preview.pendingGapsCovered === 0;
}

export type ApplyGate = 'NO_PREVIEW' | 'STALE' | 'BLOCKED' | 'NEEDS_ACK' | 'READY';

/** 적용 가능 판정: 미리보기 있음 + 입력 키 같음 + 차단 없음 + 확인 체크 */
export function applyGate(input: {
  preview: MatchRulePreview | null;
  request: MatchRuleRequest | null;
  previewKey: string | null;
  currentKey: string | null;
  acknowledged: boolean;
}): ApplyGate {
  if (!input.preview || !input.request || input.previewKey === null) return 'NO_PREVIEW';
  if (input.currentKey === null || input.previewKey !== input.currentKey) return 'STALE';
  if (applyBlock(input.preview, input.request) !== null) return 'BLOCKED';
  if (!input.acknowledged) return 'NEEDS_ACK';
  return 'READY';
}

export function canApply(input: Parameters<typeof applyGate>[0]): boolean {
  return applyGate(input) === 'READY';
}

export type ReprocessOutcome = 'success' | 'partial' | 'failed' | 'skipped';

/**
 * 적용 결과 판정. 성공은 COMPLETED·여전히 실패 0·건너뜀 0·오류 0·대상 >0 일 때만.
 * FAILED → failed(규칙은 저장됨), 대상 0 → skipped, 그 밖 남은 결손이 있으면 partial.
 */
export function reprocessOutcome(
  result: Pick<MatchRuleApplyResult, 'created' | 'reprocess'>,
): ReprocessOutcome {
  const r = result.reprocess;
  if (r.status === 'FAILED') return 'failed';
  if (r.targeted === 0) return 'skipped';
  if (r.status !== 'COMPLETED' || r.stillFailed > 0 || r.skipped > 0 || r.failedWithError > 0)
    return 'partial';
  return 'success';
}

/** 대상이 아닌 아파트에 이 aptSeq 로 저장된 거래(이 화면은 바꾸지 않음) */
export function untouchedStoredLinks(
  linkedApartments: TransactionGapGroup['linkedApartments'],
  apartmentId: number,
) {
  return linkedApartments.filter(
    (link) => link.apartmentId !== apartmentId && link.transactionCount > 0,
  );
}

/**
 * 적용 직전 저장 거래 스냅샷: 지금 묶음 값, 묶음이 없으면(전부 해결 뒤 "다시 처리") 이전 결과에 보관한 값.
 * 결과 화면은 다시 불러온 묶음이 아니라 이 값으로 "바뀌지 않은 저장 거래"를 안내합니다.
 */
export function linkedSnapshot(
  current: TransactionGapGroup['linkedApartments'] | null,
  previous: { linkedApartments: TransactionGapGroup['linkedApartments'] } | null,
): TransactionGapGroup['linkedApartments'] {
  return current ?? previous?.linkedApartments ?? [];
}

/**
 * 규칙 삭제 응답 안내. 미리보기가 0건이었어도 그 사이 붙은 거래가 떼어졌으면(detachedTransactions >0) 경고로 알립니다.
 */
export function deleteDetachedNotice(
  result: Pick<MatchRuleDeleteResult, 'status' | 'detachedTransactions'>,
): 'already' | 'deleted' | { detached: number } {
  if (result.status === 'ALREADY_DELETED') return 'already';
  return result.detachedTransactions > 0 ? { detached: result.detachedTransactions } : 'deleted';
}

/** 규칙 → 227 재연결 prefill(RULE_RELEASE·RULE_UPDATE) */
export function ruleRelinkPrefill(
  rule: Pick<MatchRuleItem, 'id' | 'aptSeq' | 'aptDong'>,
  type: 'RULE_RELEASE' | 'RULE_UPDATE',
  apartmentId?: number,
): RelinkPrefill {
  const prefill: RelinkPrefill = {
    aptSeq: rule.aptSeq,
    scope: scopeOfDong(rule.aptDong),
    type,
    ruleId: rule.id,
  };
  if (type === 'RULE_UPDATE' && apartmentId !== undefined) prefill.apartmentId = apartmentId;
  return prefill;
}

/** 결과 불명 뒤: 같은 범위·같은 대상 규칙이 보이는지 */
export function hasSameRule(
  rules: readonly MatchRuleItem[] | undefined,
  request: MatchRuleRequest,
): boolean {
  return (rules ?? []).some(
    (rule) =>
      rule.deletedAt === null &&
      rule.aptSeq.trim() === request.aptSeq.trim() &&
      rule.aptDong.trim() === request.aptDong.trim() &&
      rule.apartmentId === request.apartmentId,
  );
}
