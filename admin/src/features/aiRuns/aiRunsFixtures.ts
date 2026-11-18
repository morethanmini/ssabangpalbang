import type { RunDetail, RunItem, Summary } from './types';

/** 테스트용 응답(docs/API.md 예시 형태). 실제 운영 데이터가 아니다. */
export const RUN: RunItem = {
  runId: 41,
  featureType: 'REPORT',
  triggerType: 'FIELD_SESSION_END',
  status: 'SUCCEEDED',
  recordState: 'COMPLETE',
  aiCalled: true,
  resultAdopted: true,
  reuseType: null,
  fallbackTier: 'NONE',
  firstReasonCode: null,
  finalReasonCode: null,
  attemptCount: 1,
  studyId: 7,
  fieldSessionId: 12,
  reportId: 48,
  requestedAt: '2026-10-30T01:00:00Z',
  startedAt: '2026-10-30T01:00:01Z',
  finishedAt: '2026-10-30T01:00:09Z',
  durationMs: 8000,
};

export const DETAIL: RunDetail = {
  run: RUN,
  attempts: [
    {
      attemptNo: 1,
      attemptKind: 'AI',
      status: 'SUCCEEDED',
      startedAt: '2026-10-30T01:00:01Z',
      finishedAt: '2026-10-30T01:00:09Z',
      failedStage: null,
      errorCode: null,
      retryable: null,
      modelName: 'gpt-4.1-mini',
      promptVersion: 'report-v3',
      deployVersion: '9cb2dbe',
      inputTokens: null,
      outputTokens: null,
      costAmount: null,
      priceVersion: null,
    },
  ],
  events: [
    {
      attemptNo: 1,
      eventType: 'STAGE_SUCCEEDED',
      stage: 'GENERATE',
      reasonCode: null,
      fallbackTier: 'NONE',
      aiCalled: true,
      detailJson: '{"items":5}',
      occurredAt: '2026-10-30T01:00:09Z',
    },
  ],
};

export const SUMMARY: Summary = {
  from: '2026-10-25T00:00:00Z',
  to: '2026-11-01T00:00:00Z',
  totalRuns: 10,
  byFeature: { REPORT: 6, CHECKLIST: 4 },
  byStatus: { SUCCEEDED: 8, FAILED: 2 },
  byRecordState: { COMPLETE: 9, INCOMPLETE: 1 },
  byFallbackTier: { NONE: 6, CATALOG: 2, HARDCODED: 1, UNKNOWN: 1 },
  aiCalledRuns: 9,
  resultAdoptedRuns: 7,
  retriedRuns: 1,
  latency: { measuredRuns: 9, avgMs: 6400, p95Ms: 12000 },
  topReasonCodes: [{ reasonCode: 'AI_TIMEOUT', count: 2 }],
  attemptsByModel: [{ modelName: 'gpt-4.1-mini', attempts: 11 }],
  usage: {
    tokenMeasuredAttempts: 0,
    inputTokens: null,
    outputTokens: null,
    costMeasuredAttempts: 0,
    costAmount: null,
  },
};
