import { ApiError, request } from '@/api/client';

import type {
  Attempt,
  RecordState,
  RunDetail,
  RunEvent,
  RunFilter,
  RunItem,
  RunPage,
  Summary,
} from './types';

const BASE = '/ai-ops/executions';
const RECORD_STATES: readonly RecordState[] = ['COMPLETE', 'IN_PROGRESS', 'INCOMPLETE'];

const invalid = () =>
  new ApiError(502, null, 'AI 실행 기록 응답을 확인할 수 없어요. 다시 불러와 주세요.');

function object(value: unknown): Record<string, unknown> {
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw invalid();
  return value as Record<string, unknown>;
}
function list(value: unknown): unknown[] {
  if (!Array.isArray(value)) throw invalid();
  return value;
}
function count(value: unknown): number {
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value < 0) throw invalid();
  return value;
}
function id(value: unknown): number {
  if (typeof value !== 'number' || !Number.isSafeInteger(value) || value < 1) throw invalid();
  return value;
}
function text(value: unknown): string {
  if (typeof value !== 'string') throw invalid();
  return value;
}
function nullableText(value: unknown): string | null {
  return value == null ? null : text(value);
}
function nullableBool(value: unknown): boolean | null {
  if (value == null) return null;
  if (typeof value !== 'boolean') throw invalid();
  return value;
}
/** 미측정은 null로 둔다. 0으로 채우지 않는다. */
function nullableNumber(value: unknown): number | null {
  if (value == null) return null;
  if (typeof value !== 'number' || !Number.isFinite(value) || value < 0) throw invalid();
  return value;
}
/** 소요 시간은 서버가 종료-시작으로 계산한다. 시각이 뒤집힌 행 하나로 목록 전체를 실패시키지 않고 미측정으로 둔다. */
function duration(value: unknown): number | null {
  if (typeof value === 'number' && Number.isFinite(value) && value < 0) return null;
  return nullableNumber(value);
}
function nullableId(value: unknown): number | null {
  return value == null ? null : id(value);
}
function countMap(value: unknown): Record<string, number> {
  const o = object(value);
  return Object.fromEntries(Object.entries(o).map(([key, v]) => [key, count(v)]));
}

export function parseRun(value: unknown): RunItem {
  const o = object(value);
  if (!RECORD_STATES.includes(o.recordState as RecordState)) throw invalid();
  return {
    runId: id(o.runId),
    featureType: text(o.featureType),
    triggerType: nullableText(o.triggerType),
    status: text(o.status),
    recordState: o.recordState as RecordState,
    aiCalled: nullableBool(o.aiCalled),
    resultAdopted: nullableBool(o.resultAdopted),
    reuseType: nullableText(o.reuseType),
    fallbackTier: nullableText(o.fallbackTier),
    firstReasonCode: nullableText(o.firstReasonCode),
    finalReasonCode: nullableText(o.finalReasonCode),
    attemptCount: count(o.attemptCount),
    studyId: id(o.studyId),
    fieldSessionId: id(o.fieldSessionId),
    reportId: nullableId(o.reportId),
    requestedAt: nullableText(o.requestedAt),
    startedAt: nullableText(o.startedAt),
    finishedAt: nullableText(o.finishedAt),
    durationMs: duration(o.durationMs),
  };
}

export function parseRunPage(raw: unknown): RunPage {
  const o = object(raw);
  if (typeof o.hasNext !== 'boolean') throw invalid();
  return {
    content: list(o.content).map(parseRun),
    nextCursor: nullableId(o.nextCursor),
    hasNext: o.hasNext,
  };
}

function parseAttempt(value: unknown): Attempt {
  const o = object(value);
  return {
    attemptNo: count(o.attemptNo),
    attemptKind: nullableText(o.attemptKind),
    status: nullableText(o.status),
    startedAt: nullableText(o.startedAt),
    finishedAt: nullableText(o.finishedAt),
    failedStage: nullableText(o.failedStage),
    errorCode: nullableText(o.errorCode),
    retryable: nullableBool(o.retryable),
    modelName: nullableText(o.modelName),
    promptVersion: nullableText(o.promptVersion),
    deployVersion: nullableText(o.deployVersion),
    inputTokens: nullableNumber(o.inputTokens),
    outputTokens: nullableNumber(o.outputTokens),
    costAmount: nullableNumber(o.costAmount),
    priceVersion: nullableText(o.priceVersion),
  };
}

function parseEvent(value: unknown): RunEvent {
  const o = object(value);
  return {
    attemptNo: o.attemptNo == null ? null : count(o.attemptNo),
    eventType: text(o.eventType),
    stage: nullableText(o.stage),
    reasonCode: nullableText(o.reasonCode),
    fallbackTier: nullableText(o.fallbackTier),
    aiCalled: nullableBool(o.aiCalled),
    detailJson: nullableText(o.detailJson),
    occurredAt: nullableText(o.occurredAt),
  };
}

export function parseDetail(raw: unknown): RunDetail {
  const o = object(raw);
  return {
    run: parseRun(o.run),
    attempts: list(o.attempts).map(parseAttempt),
    events: list(o.events).map(parseEvent),
  };
}

export function parseSummary(raw: unknown): Summary {
  const o = object(raw);
  const latency = object(o.latency);
  const usage = object(o.usage);
  return {
    from: nullableText(o.from),
    to: nullableText(o.to),
    totalRuns: count(o.totalRuns),
    byFeature: countMap(o.byFeature),
    byStatus: countMap(o.byStatus),
    byRecordState: countMap(o.byRecordState),
    byFallbackTier: countMap(o.byFallbackTier),
    aiCalledRuns: count(o.aiCalledRuns),
    resultAdoptedRuns: count(o.resultAdoptedRuns),
    retriedRuns: count(o.retriedRuns),
    latency: {
      measuredRuns: count(latency.measuredRuns),
      avgMs: nullableNumber(latency.avgMs),
      p95Ms: nullableNumber(latency.p95Ms),
    },
    topReasonCodes: list(o.topReasonCodes).map((value) => {
      const r = object(value);
      return { reasonCode: text(r.reasonCode), count: count(r.count) };
    }),
    attemptsByModel: list(o.attemptsByModel).map((value) => {
      const m = object(value);
      return { modelName: text(m.modelName), attempts: count(m.attempts) };
    }),
    usage: {
      tokenMeasuredAttempts: count(usage.tokenMeasuredAttempts),
      inputTokens: nullableNumber(usage.inputTokens),
      outputTokens: nullableNumber(usage.outputTokens),
      costMeasuredAttempts: count(usage.costMeasuredAttempts),
      costAmount: nullableNumber(usage.costAmount),
    },
  };
}

function filterQuery(filter: RunFilter) {
  return {
    featureType: filter.featureType,
    status: filter.status,
    recordState: filter.recordState,
    fallbackTier: filter.fallbackTier,
    from: filter.from,
    to: filter.to,
  };
}

export async function loadRuns(filter: RunFilter, cursor: number | null, signal?: AbortSignal) {
  const data = await request<unknown>(BASE, {
    query: { ...filterQuery(filter), cursor: cursor ?? undefined, size: 20 },
    signal,
  });
  return parseRunPage(data);
}

export async function loadSummary(filter: RunFilter, signal?: AbortSignal) {
  return parseSummary(
    await request<unknown>(`${BASE}/summary`, { query: filterQuery(filter), signal }),
  );
}

export async function loadRunDetail(runId: number, signal?: AbortSignal) {
  return parseDetail(await request<unknown>(`${BASE}/${runId}`, { signal }));
}
