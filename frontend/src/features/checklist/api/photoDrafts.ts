import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

/**
 * 사진 한 장 여러 항목 기록(FE-006 / BE-076) API.
 *
 * 사진을 항목을 고르기 전 초안으로 받고, 사용자가 고른 항목마다 사진 연결·관찰문·완료를 한 번에 적용합니다.
 * 적용 전에는 기록·체크 상태가 바뀌지 않습니다.
 */

export type PhotoDraftAnalysisState = 'NOT_RUN' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'FALLBACK';

export interface PhotoDraftSuggestion {
  observationId: string;
  /** false면 내 체크리스트에 없는 전체 목록 항목 추천이라 checklistItemId 대신 itemCode가 옵니다. */
  inChecklist?: boolean;
  checklistItemId: number | null;
  itemCode?: string | null;
  itemCategory?: string | null;
  itemTitle?: string | null;
  observationText: string;
  reason: string | null;
  uncertainty: 'LOW' | 'MEDIUM' | 'HIGH';
}

export interface PhotoDraftAppliedItem {
  checklistItemId: number;
  photoRecordId: number | null;
  textRecordId: number | null;
  completed: boolean;
}

export interface PhotoDraft {
  draftId: number;
  status: 'ANALYZING' | 'READY' | 'APPLIED' | 'CANCELED';
  photoFileId: number;
  analysis: { state: PhotoDraftAnalysisState; failCode: string | null };
  suggestionVersion: string | null;
  suggestions: PhotoDraftSuggestion[];
  appliedRecords: PhotoDraftAppliedItem[];
  createdAt: string;
  appliedAt: string | null;
}

export interface PhotoDraftApplyEntry {
  checklistItemId: number;
  observationText: string;
  observationId: string | null;
  complete: boolean;
}

export interface PhotoDraftApplyResult {
  draftId: number;
  status: string;
  records: PhotoDraftAppliedItem[];
}

interface ApiEnvelope<T> {
  success: boolean;
  code: string;
  message: string;
  data: T | null;
}

export class PhotoDraftApiError extends Error {
  code: string;

  constructor(code: string, message: string) {
    super(message);
    this.name = 'PhotoDraftApiError';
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
    throw new PhotoDraftApiError('NETWORK_ERROR', '네트워크 연결을 확인해 주세요.');
  }

  const body = (await response.json().catch(() => null)) as ApiEnvelope<T> | null;
  if (!response.ok || !body?.success || body.data === null) {
    throw new PhotoDraftApiError(body?.code ?? 'UNKNOWN', body?.message ?? fallbackMessage);
  }
  return body.data;
}

const base = (studyId: number) => `/api/v1/studies/${studyId}/field-visit/photo-drafts`;

/** 같은 clientRequestId·같은 사진이면 기존 초안을 돌려받습니다. */
export function createPhotoDraft(
  studyId: number,
  photoFileId: number,
  clientRequestId: string,
): Promise<PhotoDraft> {
  return request<PhotoDraft>(
    base(studyId),
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ clientRequestId, photoFileId }),
    },
    '사진을 준비하지 못했습니다.',
  );
}

export function getPhotoDraft(studyId: number, draftId: number, signal?: AbortSignal): Promise<PhotoDraft> {
  return request<PhotoDraft>(`${base(studyId)}/${draftId}`, { method: 'GET', signal }, '사진 초안을 불러오지 못했습니다.');
}

/** 같은 applyRequestId·같은 내용으로 다시 보내면 처음 결과를 돌려받습니다(중복 기록 없음). */
export function applyPhotoDraft(
  studyId: number,
  draftId: number,
  applyRequestId: string,
  suggestionVersion: string | null,
  entries: PhotoDraftApplyEntry[],
): Promise<PhotoDraftApplyResult> {
  return request<PhotoDraftApplyResult>(
    `${base(studyId)}/${draftId}/apply`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ applyRequestId, suggestionVersion, entries }),
    },
    '고른 항목에 기록하지 못했습니다.',
  );
}

export interface ChecklistItemAdded {
  checklistItemId: number;
  title: string;
  /** 이번에 새로 추가됐으면 true, 이미 있던 항목이면 false. */
  added: boolean;
}

/**
 * 전체 목록 항목을 진행 중 임장의 내 체크리스트에 추가합니다. 같은 제목이 이미 있으면 그 항목을 돌려받아
 * 다시 불러도 두 번 생기지 않습니다.
 */
export function addChecklistItemFromCatalog(studyId: number, itemCode: string): Promise<ChecklistItemAdded> {
  return request<ChecklistItemAdded>(
    `/api/v1/studies/${studyId}/field-visit/checklist/items`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ itemCode }),
    },
    '체크리스트에 항목을 추가하지 못했습니다.',
  );
}

export function cancelPhotoDraft(studyId: number, draftId: number): Promise<PhotoDraft> {
  return request<PhotoDraft>(`${base(studyId)}/${draftId}`, { method: 'DELETE' }, '사진 초안을 취소하지 못했습니다.');
}
