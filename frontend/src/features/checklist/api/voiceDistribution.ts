import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

/**
 * 음성 기록 체크리스트 분배 제안(AI-008)과 확인 후 일괄 반영(FE-007) API.
 *
 * 제안은 저장되지 않습니다. 사용자가 확인한 문장만 반영 API로 항목별 글 메모가 되고,
 * 원래 음성 메모는 그대로 남습니다.
 */

export interface VoiceDistributionCandidate {
  checklistItemId: number;
  title: string;
  score: number;
}

export interface VoiceDistributionSpan {
  seq: number;
  /** 그 구간 문장 안 위치(코드 포인트 기준). */
  charStart: number;
  charEnd: number;
  text: string;
  startMs: number | null;
  endMs: number | null;
  timeEstimated: boolean;
  segmentStartMs: number | null;
  segmentEndMs: number | null;
  status: 'SUGGESTED' | 'UNCLASSIFIED';
  candidates: VoiceDistributionCandidate[];
}

export interface VoiceDistributionSuggestion {
  recordId: number;
  checklistItemId: number;
  segmentsAvailable: boolean;
  spans: VoiceDistributionSpan[];
  model: string;
  sourceVersion: string;
}

export interface VoiceDistributionApplyEntry {
  clientRequestId: string;
  checklistItemId: number;
  textContent: string;
  sources: { seq: number; charStart: number; charEnd: number }[];
}

export interface VoiceDistributionApplyResult {
  sourceRecordId: number;
  createdCount: number;
  alreadyAppliedCount: number;
  records: {
    clientRequestId: string;
    recordId: number;
    checklistItemId: number;
    created: boolean;
  }[];
}

interface ApiEnvelope<T> {
  success: boolean;
  code: string;
  message: string;
  data: T | null;
}

export class VoiceDistributionApiError extends Error {
  code: string;

  constructor(code: string, message: string) {
    super(message);
    this.name = 'VoiceDistributionApiError';
    this.code = code;
  }
}

async function request<T>(path: string, init: RequestInit, fallbackMessage: string): Promise<T> {
  let response: Response;
  try {
    response = await authenticatedFetch(path, {
      ...init,
      headers: { Accept: 'application/json', ...(init.headers ?? {}) },
    });
  } catch (error) {
    rethrowSessionFailure(error);
    throw new VoiceDistributionApiError('NETWORK_ERROR', '네트워크 연결을 확인해 주세요.');
  }

  const body = (await response.json().catch(() => null)) as ApiEnvelope<T> | null;
  if (!response.ok || !body?.success || body.data === null) {
    throw new VoiceDistributionApiError(body?.code ?? 'UNKNOWN', body?.message ?? fallbackMessage);
  }
  return body.data;
}

export function getVoiceDistribution(
  studyId: number,
  recordId: number,
  signal?: AbortSignal,
): Promise<VoiceDistributionSuggestion> {
  return request<VoiceDistributionSuggestion>(
    `/api/v1/studies/${studyId}/field-visit/records/${recordId}/distribution`,
    { method: 'GET', signal },
    '항목별 나누기 제안을 불러오지 못했습니다.',
  );
}

export function applyVoiceDistribution(
  studyId: number,
  recordId: number,
  sourceVersion: string,
  entries: VoiceDistributionApplyEntry[],
): Promise<VoiceDistributionApplyResult> {
  return request<VoiceDistributionApplyResult>(
    `/api/v1/studies/${studyId}/field-visit/records/${recordId}/distribution/apply`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ sourceVersion, entries }),
    },
    '항목별 메모로 반영하지 못했습니다.',
  );
}
