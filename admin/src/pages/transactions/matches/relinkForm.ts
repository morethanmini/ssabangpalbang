import type { RelinkCounts } from '@/api/apartmentTransfer';
import type { MatchRuleItem } from '@/api/matchRules';
import type { RelinkPreview, RelinkRequest, RelinkStatus, RelinkTargetType } from '@/api/relinks';

import { RELINK_COPY } from './copy';
import { relinkPrefillFromRequest, type RelinkScopeChoice } from './relinkLink';

/**
 * 재연결 폼 판단 로직(순수 함수).
 * - 범위는 명시적으로 고릅니다(scope=null 이면 미리보기 불가).
 * - 목표 종류는 범위 키 (aptSeq, 동)의 살아 있는 규칙 유무로 정합니다.
 * - 규칙 작업(RULE_*) 요청에는 fromYm·toYm 키를 넣지 않습니다(D2). 재판정만 기간을 받고 비우면 전체입니다.
 * - 미리보기 키는 사유를 뺀 입력의 직렬화입니다. 사유만 바꾸면 다시 미리보기하지 않아도 됩니다.
 */
export const RELINK_REASON_MAX = 500;
export const APT_SEQ_MAX = 20;
export const APT_DONG_MAX = 30;
const YEAR_MONTH_PATTERN = /^[0-9]{4}(0[1-9]|1[0-2])$/;

export interface RelinkFormState {
  aptSeq: string;
  scope: RelinkScopeChoice | null;
  type: RelinkTargetType | null;
  apartmentId: number | null;
  ruleId: number | null;
  fromYm: string;
  toYm: string;
  reason: string;
}

export const EMPTY_RELINK_FORM: RelinkFormState = {
  aptSeq: '',
  scope: null,
  type: null,
  apartmentId: null,
  ruleId: null,
  fromYm: '',
  toYm: '',
  reason: '',
};

export function isRuleTarget(type: RelinkTargetType | null): boolean {
  return type === 'RULE_APPLY' || type === 'RULE_UPDATE' || type === 'RULE_RELEASE';
}

export function needsApartment(type: RelinkTargetType | null): boolean {
  return type === 'RULE_APPLY' || type === 'RULE_UPDATE';
}

/** 범위 → 요청 aptDong(단지 전체 '') */
export function scopeAptDong(scope: RelinkScopeChoice | null): string | null {
  if (scope === null) return null;
  return scope.kind === 'COMPLEX' ? '' : scope.aptDong.trim();
}

/** 살아 있는 규칙 = deletedAt 없음 + 키가 같음(서버도 btrim 비교) */
export function isActiveRule(rule: MatchRuleItem): boolean {
  return rule.deletedAt === null;
}

export function findScopeRule(
  rules: readonly MatchRuleItem[],
  aptSeq: string,
  aptDong: string,
): MatchRuleItem | null {
  const seq = aptSeq.trim();
  const dong = aptDong.trim();
  return (
    rules.find(
      (rule) => isActiveRule(rule) && rule.aptSeq.trim() === seq && rule.aptDong.trim() === dong,
    ) ?? null
  );
}

/** 규칙 없음 → 적용·재판정, 규칙 있음 → 변경·해제·재판정 */
export function availableTargetTypes(scopeRule: MatchRuleItem | null): RelinkTargetType[] {
  return scopeRule ? ['RULE_UPDATE', 'RULE_RELEASE', 'REMATCH'] : ['RULE_APPLY', 'REMATCH'];
}

/** 단지 전체 범위에서 먼저 적용되는 동 규칙들(같은 aptSeq, 동이 비어 있지 않은 살아 있는 규칙) */
export function dongRulesOf(rules: readonly MatchRuleItem[], aptSeq: string): MatchRuleItem[] {
  const seq = aptSeq.trim();
  return rules.filter(
    (rule) => isActiveRule(rule) && rule.aptSeq.trim() === seq && rule.aptDong.trim() !== '',
  );
}

export interface YearMonthErrors {
  fromYm: string | null;
  toYm: string | null;
}

/** 비우면 전체(오류 아님). 형식 YYYYMM, From ≤ To */
export function validateYearMonthRange(from: string, to: string): YearMonthErrors {
  const fromValue = from.trim();
  const toValue = to.trim();
  const errors: YearMonthErrors = { fromYm: null, toYm: null };
  if (fromValue && !YEAR_MONTH_PATTERN.test(fromValue))
    errors.fromYm = 'YYYYMM 형식(예: 202401)으로 입력해 주세요.';
  if (toValue && !YEAR_MONTH_PATTERN.test(toValue))
    errors.toYm = 'YYYYMM 형식(예: 202412)으로 입력해 주세요.';
  if (!errors.fromYm && !errors.toYm && fromValue && toValue && fromValue > toValue)
    errors.toYm = '끝 연월이 시작 연월보다 앞이에요.';
  return errors;
}

export type RelinkFormField =
  'aptSeq' | 'aptDong' | 'targetType' | 'apartmentId' | 'fromYm' | 'toYm' | 'reason';

/**
 * 폼 입력을 막는 첫 이유(없으면 null). scopeRule 은 지금 범위의 살아 있는 규칙(목표 종류·ruleId 결정용).
 * rulesReady=false 면(규칙 목록을 아직 못 받음) 목표를 고를 수 없습니다.
 */
export function relinkFormBlock(
  form: RelinkFormState,
  options: { scopeRule: MatchRuleItem | null; rulesReady: boolean },
): { field: RelinkFormField | null; message: string } | null {
  const aptSeq = form.aptSeq.trim();
  if (!aptSeq) return { field: 'aptSeq', message: RELINK_COPY.enterAptSeq };
  if (aptSeq.length > APT_SEQ_MAX)
    return { field: 'aptSeq', message: `aptSeq는 ${APT_SEQ_MAX}자 이하여야 해요.` };
  if (form.scope === null) return { field: null, message: RELINK_COPY.chooseScope };
  if (form.scope.kind === 'DONG') {
    const dong = form.scope.aptDong.trim();
    if (!dong) return { field: 'aptDong', message: RELINK_COPY.enterDong };
    if (dong.length > APT_DONG_MAX)
      return { field: 'aptDong', message: `동은 ${APT_DONG_MAX}자 이하여야 해요.` };
  }
  if (!options.rulesReady) return { field: 'targetType', message: RELINK_COPY.rulesLoading };
  if (form.type === null || !availableTargetTypes(options.scopeRule).includes(form.type))
    return { field: 'targetType', message: RELINK_COPY.chooseTarget };
  if (needsApartment(form.type) && form.apartmentId === null)
    return { field: 'apartmentId', message: RELINK_COPY.chooseApartment };
  if (
    form.type === 'RULE_UPDATE' &&
    options.scopeRule &&
    form.apartmentId === options.scopeRule.apartmentId
  )
    return { field: 'apartmentId', message: RELINK_COPY.sameTargetAsRule };
  if (form.type === 'REMATCH') {
    const errors = validateYearMonthRange(form.fromYm, form.toYm);
    if (errors.fromYm) return { field: 'fromYm', message: errors.fromYm };
    if (errors.toYm) return { field: 'toYm', message: errors.toYm };
  }
  const reason = form.reason.trim();
  if (!reason) return { field: 'reason', message: RELINK_COPY.enterReason };
  if (reason.length > RELINK_REASON_MAX)
    return { field: 'reason', message: `사유는 ${RELINK_REASON_MAX}자 이하로 입력해 주세요.` };
  return null;
}

/**
 * 폼 → 요청 본문. 입력이 덜 됐거나 형식이 틀리면 null.
 * RULE_UPDATE·RULE_RELEASE 의 ruleId 는 범위의 살아 있는 규칙 id 로 고정합니다(scopeRule 이 없으면 form.ruleId).
 * 규칙 작업이면 fromYm·toYm 키 자체가 없고, 재판정에서 기간을 비우면 역시 키가 없습니다.
 */
export function toRelinkRequest(
  form: RelinkFormState,
  options: { scopeRule: MatchRuleItem | null; rulesReady: boolean } = {
    scopeRule: null,
    rulesReady: true,
  },
): RelinkRequest | null {
  if (relinkFormBlock(form, options) !== null) return null;
  const aptDong = scopeAptDong(form.scope) ?? '';
  const ruleId = options.scopeRule?.id ?? form.ruleId;
  const base = { aptSeq: form.aptSeq.trim(), aptDong };
  const reason = form.reason.trim();
  switch (form.type) {
    case 'RULE_APPLY':
      return { ...base, target: { type: 'RULE_APPLY', apartmentId: form.apartmentId! }, reason };
    case 'RULE_UPDATE':
      if (ruleId === null) return null;
      return {
        ...base,
        target: { type: 'RULE_UPDATE', ruleId, apartmentId: form.apartmentId! },
        reason,
      };
    case 'RULE_RELEASE':
      if (ruleId === null) return null;
      return { ...base, target: { type: 'RULE_RELEASE', ruleId }, reason };
    case 'REMATCH': {
      const request: RelinkRequest = { ...base, target: { type: 'REMATCH' }, reason };
      const fromYm = form.fromYm.trim();
      const toYm = form.toYm.trim();
      if (fromYm) request.fromYm = fromYm;
      if (toYm) request.toYm = toYm;
      return request;
    }
    default:
      return null;
  }
}

/** 사유를 뺀 입력의 직렬화(범위·목표·대상·기간). 같으면 같은 미리보기 */
export function relinkPreviewKey(request: RelinkRequest | null): string | null {
  if (!request) return null;
  const target = request.target;
  return JSON.stringify([
    request.aptSeq,
    request.aptDong,
    request.fromYm ?? null,
    request.toYm ?? null,
    target.type,
    'ruleId' in target ? target.ruleId : null,
    'apartmentId' in target ? target.apartmentId : null,
  ]);
}

/** 규칙 적용·재판정인데 범위 안 저장 거래도 복구할 결손도 없으면 바뀔 것이 없음 */
export function isNoopPreview(
  preview: Pick<RelinkPreview, 'operation' | 'targetTransactions' | 'pendingRecoverable'>,
): boolean {
  return (
    (preview.operation === 'RULE_APPLY' || preview.operation === 'REMATCH') &&
    preview.targetTransactions === 0 &&
    preview.pendingRecoverable === 0
  );
}

export type RelinkExecuteBlock =
  'NO_PREVIEW' | 'EXECUTED' | 'INPUT_CHANGED' | 'INGEST_RUNNING' | 'NOOP' | null;

/**
 * 실행을 막는 이유(null 이면 실행 가능. 확인 체크는 ImpactPreviewPanel 이 따로 받음).
 * executed: 이 미리보기로 실행 응답을 받았거나 결과가 불명 → 새 미리보기 전까지 다시 실행 불가(이어서 맞추기는 재시도로만).
 */
export function executeBlock(input: {
  preview: Pick<
    RelinkPreview,
    'operation' | 'targetTransactions' | 'pendingRecoverable' | 'ingestRunning'
  > | null;
  previewKey: string | null;
  currentKey: string | null;
  executed: boolean;
}): RelinkExecuteBlock {
  if (!input.preview || input.previewKey === null) return 'NO_PREVIEW';
  if (input.executed) return 'EXECUTED';
  if (input.currentKey === null || input.previewKey !== input.currentKey) return 'INPUT_CHANGED';
  if (input.preview.ingestRunning) return 'INGEST_RUNNING';
  if (isNoopPreview(input.preview)) return 'NOOP';
  return null;
}

export function canExecute(input: Parameters<typeof executeBlock>[0]): boolean {
  return executeBlock(input) === null;
}

export const EXECUTE_BLOCK_COPY: Record<Exclude<RelinkExecuteBlock, null>, string> = {
  NO_PREVIEW: RELINK_COPY.noPreview,
  EXECUTED: RELINK_COPY.executedAlready,
  INPUT_CHANGED: RELINK_COPY.needRepreview,
  INGEST_RUNNING: RELINK_COPY.previewIngestRunning,
  NOOP: RELINK_COPY.noop,
};

/**
 * 해제 결과 요약: 남은 결손 = 규칙 해제로 떼어낸 수 − 다른 후보로 다시 붙은 수(0 미만이면 0).
 * 결손 복구 단계가 끝나야(SUCCEEDED·recoveryDone) 남은 결손이 정해집니다. 그 전이면(recoveredTo=null 이거나
 * 복구가 오류로 멈춰 재시도가 복구를 다시 함) settled=false, remainingDetached=null 입니다.
 * status·recoveryDone 을 주지 않으면 recoveredTo 유무로만 판단합니다.
 */
export function summarizeRelease(
  counts: Pick<RelinkCounts, 'ruleDetached' | 'recoveredTo'>,
  progress: { status?: RelinkStatus | string; recoveryDone?: boolean } = {},
): {
  ruleDetached: number;
  recovered: number;
  remainingDetached: number | null;
  settled: boolean;
} {
  const recovered = (counts.recoveredTo ?? []).reduce((sum, item) => sum + item.count, 0);
  const settled =
    counts.recoveredTo !== null &&
    progress.recoveryDone !== false &&
    (progress.status === undefined || progress.status === 'SUCCEEDED');
  return {
    ruleDetached: counts.ruleDetached,
    recovered,
    remainingDetached: settled ? Math.max(0, counts.ruleDetached - recovered) : null,
    settled,
  };
}

/**
 * 실행·재시도 뒤 규칙 목록이 다시 조회되면 실행으로 규칙 상태가 바뀌어 고른 목표가 맞지 않게 됩니다.
 * 이미 실행했으면(새 미리보기 전) "목표가 규칙 상태와 맞지 않아요" 경고를 띄우지 않습니다.
 */
export function showTypeMismatch(input: {
  rulesReady: boolean;
  type: RelinkTargetType | null;
  available: readonly RelinkTargetType[];
  executed: boolean;
}): boolean {
  return (
    !input.executed &&
    input.rulesReady &&
    input.type !== null &&
    !input.available.includes(input.type)
  );
}

/** 두 범위 선택이 같은지(동은 trim 비교). 둘 다 없으면 같지 않음으로 봅니다. */
export function isSameScope(
  a: RelinkScopeChoice | null | undefined,
  b: RelinkScopeChoice | null | undefined,
): boolean {
  if (!a || !b || a.kind !== b.kind) return false;
  if (a.kind === 'COMPLEX') return true;
  return b.kind === 'DONG' && a.aptDong.trim() === b.aptDong.trim();
}

/** "미매칭 화면에서 넘어온 범위" 태그: 진입 aptSeq·범위와 지금 aptSeq·범위가 모두 같을 때만 */
export function isPrefilledScope(
  entry: { aptSeq?: string; scope?: RelinkScopeChoice },
  current: { aptSeq: string; scope: RelinkScopeChoice | null },
): boolean {
  if (entry.aptSeq === undefined || entry.aptSeq.trim() !== current.aptSeq.trim()) return false;
  return isSameScope(entry.scope, current.scope);
}

export type FetchedTableState = 'loading' | 'error' | 'ready';

/** 현재 상태 표: 받은 값이 없고 조회가 실패했으면 빈 결과가 아니라 실패로 보여 줍니다. */
export function fetchedTableState(query: {
  isLoading: boolean;
  isError: boolean;
  hasData: boolean;
}): FetchedTableState {
  if (query.hasData) return 'ready';
  if (query.isError) return 'error';
  if (query.isLoading) return 'loading';
  return 'ready';
}

/**
 * 미리보기 409 MATCH_RULE_CONFLICT 의 data.relinkRequest 를 폼에 적용(보통 RULE_UPDATE 로 바뀜).
 * 사유는 유지하고, 규칙 작업이면 기간을 버립니다. 모양이 다르면 null.
 */
export function applyConflictSuggestion(
  form: RelinkFormState,
  relinkRequest: unknown,
): RelinkFormState | null {
  const prefill = relinkPrefillFromRequest(relinkRequest);
  if (!prefill || !prefill.type) return null;
  const rule = isRuleTarget(prefill.type);
  return {
    ...form,
    aptSeq: prefill.aptSeq ?? form.aptSeq,
    scope: prefill.scope ?? form.scope,
    type: prefill.type,
    apartmentId: prefill.apartmentId ?? (needsApartment(prefill.type) ? form.apartmentId : null),
    ruleId: prefill.ruleId ?? null,
    fromYm: rule ? '' : form.fromYm,
    toYm: rule ? '' : form.toYm,
  };
}
