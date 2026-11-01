/**
 * 관리자 AI 실행 조회(ADMIN-002, GET /api/v1/admin/ai-ops/executions[/summary|/{runId}]) 응답 타입.
 * 백엔드 AiExecutionAdminResponses와 1:1이며 회원 식별자는 계약에 없다(docs/API.md).
 * 측정·기록되지 않은 값은 null이며 화면에서 0으로 바꾸지 않는다.
 */
export type FeatureType = 'REPORT' | 'CHECKLIST';
export type RunStatus = 'PENDING' | 'IN_PROGRESS' | 'SUCCEEDED' | 'FAILED';
export type RecordState = 'COMPLETE' | 'IN_PROGRESS' | 'INCOMPLETE';
export type FallbackTier = 'NONE' | 'CATALOG' | 'HARDCODED' | 'DETERMINISTIC';

export interface RunItem {
  runId: number;
  featureType: string;
  triggerType: string | null;
  status: string;
  recordState: RecordState;
  aiCalled: boolean | null;
  resultAdopted: boolean | null;
  reuseType: string | null;
  fallbackTier: string | null;
  firstReasonCode: string | null;
  finalReasonCode: string | null;
  attemptCount: number;
  studyId: number;
  fieldSessionId: number;
  reportId: number | null;
  requestedAt: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  durationMs: number | null;
}

export interface RunPage {
  content: RunItem[];
  nextCursor: number | null;
  hasNext: boolean;
}

export interface Attempt {
  attemptNo: number;
  attemptKind: string | null;
  status: string | null;
  startedAt: string | null;
  finishedAt: string | null;
  failedStage: string | null;
  errorCode: string | null;
  retryable: boolean | null;
  modelName: string | null;
  promptVersion: string | null;
  deployVersion: string | null;
  inputTokens: number | null;
  outputTokens: number | null;
  costAmount: number | null;
  priceVersion: string | null;
}

export interface RunEvent {
  attemptNo: number | null;
  eventType: string;
  stage: string | null;
  reasonCode: string | null;
  fallbackTier: string | null;
  aiCalled: boolean | null;
  detailJson: string | null;
  occurredAt: string | null;
}

export interface RunDetail {
  run: RunItem;
  attempts: Attempt[];
  events: RunEvent[];
}

export interface Summary {
  from: string | null;
  to: string | null;
  totalRuns: number;
  byFeature: Record<string, number>;
  byStatus: Record<string, number>;
  byRecordState: Record<string, number>;
  byFallbackTier: Record<string, number>;
  aiCalledRuns: number;
  resultAdoptedRuns: number;
  retriedRuns: number;
  latency: { measuredRuns: number; avgMs: number | null; p95Ms: number | null };
  topReasonCodes: { reasonCode: string; count: number }[];
  attemptsByModel: { modelName: string; attempts: number }[];
  usage: {
    tokenMeasuredAttempts: number;
    inputTokens: number | null;
    outputTokens: number | null;
    costMeasuredAttempts: number;
    costAmount: number | null;
  };
}

export interface RunFilter {
  featureType?: FeatureType;
  status?: RunStatus;
  recordState?: RecordState;
  fallbackTier?: FallbackTier;
  /** ISO-8601 오프셋 일시(요청 시각 기준, 양끝 포함) */
  from?: string;
  to?: string;
}
