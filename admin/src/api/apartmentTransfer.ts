import type { ReferenceCounts, ServerWarning } from './apartmentMerge';
import { request } from './client';

/**
 * 수동 단지 삭제·이관 API(2026-10-26 결정 D1). 미리보기와 실행은 같은 입력만 보냅니다.
 * 실행이 200 이어도 status 가 SUCCEEDED 가 아니면 미완료(서버 code ADMIN_APARTMENT_TRANSFER_INCOMPLETE —
 * client 는 성공 code 를 버리므로 status 로 판정)이고, 이때 수동 단지는 지워지지 않습니다.
 */
export interface TransferRequest {
  targetApartmentId: number;
  /** 1~500자 */
  reason: string;
}

export interface RelinkChange {
  fromApartmentId: number;
  toApartmentId: number;
  count: number;
}

export type RelinkOperation = 'RULE_APPLY' | 'RULE_UPDATE';

export interface TransferRelinkStep {
  aptSeq: string;
  /** '' = 단지 전체 */
  aptDong: string;
  operation: RelinkOperation;
  ruleId: number | null;
  targetTransactions: number;
  changes: RelinkChange[];
  unchangedCount: number;
  detachCount: number;
  pendingRecoverable: number;
  skippedNoSource: number;
}

export interface TransferPreview {
  manualApartmentId: number;
  targetApartmentId: number;
  transactionCount: number;
  transactionsByAptSeq: { aptSeq: string; count: number }[];
  transactionsWithoutAptSeq: number;
  relinks: TransferRelinkStep[];
  moves: ReferenceCounts;
  deletions: ReferenceCounts;
  warnings: ServerWarning[];
  ingestRunning: boolean;
}

export interface RelinkCounts {
  scanned: number;
  relinked: number;
  unchanged: number;
  detached: number;
  skippedNoSource: number;
  ruleDetached: number;
  recovery: {
    targeted: number;
    resolved: number;
    stillFailed: number;
    excluded: number;
    skipped: number;
    failedWithError: number;
  } | null;
  recoveredTo: { apartmentId: number; count: number }[] | null;
}

export interface TransferRelinkResult {
  aptSeq: string;
  aptDong: string;
  operation: RelinkOperation;
  ruleId: number | null;
  relinkHistoryId: number;
  status: string;
  counts: RelinkCounts;
}

export type TransferStatus = 'SUCCEEDED' | 'PARTIAL' | 'FAILED';

export interface TransferResult {
  transferHistoryId: number | null;
  status: TransferStatus;
  manualApartmentId: number;
  targetApartmentId: number;
  relinks: TransferRelinkResult[];
  /** 미완료면 {} */
  moves: ReferenceCounts;
  deletions: ReferenceCounts;
}

const BASE = '/apartment/apartments';

export const previewTransfer = (manualId: number, body: TransferRequest) =>
  request<TransferPreview>(`${BASE}/${manualId}/transfer/preview`, { method: 'POST', body });

export const executeTransfer = (manualId: number, body: TransferRequest) =>
  request<TransferResult>(`${BASE}/${manualId}/transfer`, { method: 'POST', body });
