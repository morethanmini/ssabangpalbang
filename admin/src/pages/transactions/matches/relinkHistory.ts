import {
  RELINK_STATUSES,
  type RelinkHistoryItem,
  type RelinkResult,
  type RelinkStatus,
} from '@/api/relinks';

import { HISTORY_COPY } from './copy';
import { scopeLabel } from './labels';

/**
 * 재연결 이력 화면의 URL·표시 로직(순수 함수).
 * 목록 URL: `/transactions/matches/relinks?aptSeq=&status=&page=`(화면 페이지 1부터, API 0부터).
 */
export const RELINK_HISTORY_PATH = '/transactions/matches/relinks';
export const RELINK_HISTORY_PAGE_SIZE = 20;
export const RELINK_ITEMS_PAGE_SIZE = 50;

const PAGE_PATTERN = /^[1-9][0-9]{0,5}$/;
const POSITIVE_ID = /^[1-9][0-9]{0,15}$/;

export interface HistoryFilters {
  aptSeq?: string;
  status?: RelinkStatus;
  page: number;
}

export function parseHistoryFilters(search: string): HistoryFilters {
  const params = new URLSearchParams(search);
  const filters: HistoryFilters = {
    page: PAGE_PATTERN.test(params.get('page') ?? '') ? Number(params.get('page')) : 1,
  };
  const aptSeq = params.get('aptSeq')?.trim();
  if (aptSeq && aptSeq.length <= 20) filters.aptSeq = aptSeq;
  const status = params.get('status');
  if (status && (RELINK_STATUSES as readonly string[]).includes(status))
    filters.status = status as RelinkStatus;
  return filters;
}

export function toHistoryFilterSearch(filters: HistoryFilters): string {
  const params = new URLSearchParams();
  if (filters.aptSeq) params.set('aptSeq', filters.aptSeq);
  if (filters.status) params.set('status', filters.status);
  if (filters.page > 1) params.set('page', String(filters.page));
  return params.toString();
}

/** 경로 historyId → 양의 정수. 아니면 null(API 없이 404 화면) */
export function parseHistoryId(value: string | undefined): number | null {
  if (!value || !POSITIVE_ID.test(value)) return null;
  const id = Number(value);
  return Number.isSafeInteger(id) ? id : null;
}

/** 범위 표시: "11680-9001 · 단지 전체 · 전체 기간". 전환 이력(aptSeq null)은 "부분일치 저장 거래 전체" */
export function historyScopeText(
  item: Pick<RelinkHistoryItem, 'operation' | 'aptSeq' | 'aptDong' | 'scope'>,
): string {
  if (item.operation === 'NAME_PARTIAL_CONVERSION' || item.aptSeq === null)
    return HISTORY_COPY.conversionScope;
  const fromYm = item.scope?.fromYm ?? null;
  const toYm = item.scope?.toYm ?? null;
  const period =
    fromYm || toYm ? `${fromYm ?? '처음'} ~ ${toYm ?? '마지막'}` : HISTORY_COPY.allPeriod;
  return `${item.aptSeq} · ${scopeLabel(item.aptDong)} · ${period}`;
}

/** 대상 표시: "#아파트", "규칙 #17 → #3382" 등(아파트 이름은 화면이 따로 붙임) */
export function historyTargetParts(item: Pick<RelinkHistoryItem, 'target' | 'ruleId'>): {
  apartmentId: number | null;
  ruleId: number | null;
} {
  const target = item.target ?? { type: '' };
  const apartmentId = typeof target.apartmentId === 'number' ? target.apartmentId : null;
  const ruleId = typeof target.ruleId === 'number' ? target.ruleId : item.ruleId;
  return { apartmentId, ruleId: ruleId ?? null };
}

/** 이력 상세 → 실행·재시도 결과 모양(재시도 409 NOT_RETRYABLE 뒤 최신 상태로 결과 카드를 바꿀 때) */
export function resultFromHistory(
  history: Pick<RelinkHistoryItem, 'historyId' | 'operation' | 'status' | 'counts' | 'ruleId'>,
): RelinkResult {
  return {
    historyId: history.historyId,
    operation: history.operation,
    status: history.status,
    counts: history.counts,
    ruleId: history.ruleId,
  };
}
