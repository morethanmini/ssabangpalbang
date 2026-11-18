import type { ApartmentSource } from './apartments';
import { request } from './client';

/**
 * 분할 단지 병합 API(S15P31F104-238). 미리보기와 실행은 같은 입력만 보내고 서버가 다시 계산합니다
 * (미리보기 결과 값을 실행 요청에 싣지 않음).
 */
/** moves: 13개 키(고정 순서는 referenceTables.ts), deletions: apartment_favorite·apartment_image(+이관은 apartment_match_rule) */
export type ReferenceCounts = Record<string, number>;

export interface ServerWarning {
  code: string;
  message: string;
}

export interface MergeRequest {
  representativeId: number;
  /** 1~5개, 중복 없음, 대표 제외 */
  absorbedIds: number[];
}

export interface MergePreview {
  moves: ReferenceCounts;
  deletions: ReferenceCounts;
  mergedHouseholdCount: number | null;
  mergedParkingSpaceCount: number | null;
  warnings: ServerWarning[];
}

export interface MergeResult {
  mergeHistoryId: number;
  representativeId: number;
  moves: ReferenceCounts;
  deletions: ReferenceCounts;
}

export interface AbsorbedApartmentSnapshot {
  id: number;
  complexCode: string;
  source: ApartmentSource;
  name: string;
  address: string | null;
  latitude: number;
  longitude: number;
  householdCount: number | null;
  parkingSpaceCount: number | null;
}

export interface MergeHistoryItem {
  id: number;
  representativeId: number;
  absorbedIds: number[];
  absorbedSnapshot: AbsorbedApartmentSnapshot[];
  moves: ReferenceCounts;
  deletions: ReferenceCounts;
  mergedBy: number | null;
  mergedAt: string;
}

export interface MergeCandidate {
  aptSeq: string;
  apartments: { id: number; name: string; transactionCount: number }[];
}

const BASE = '/apartment/apartments';

export const previewMerge = (body: MergeRequest) =>
  request<MergePreview>(`${BASE}/merge/preview`, { method: 'POST', body });

export const executeMerge = (body: MergeRequest) =>
  request<MergeResult>(`${BASE}/merge`, { method: 'POST', body });

/** 흡수돼 없어진 id 도 200(빈 배열 가능) */
export const getMergeHistory = (id: number) =>
  request<MergeHistoryItem[]>(`${BASE}/${id}/merge-history`);

export const getMergeCandidates = (districtCode?: string | null) =>
  request<MergeCandidate[]>(`${BASE}/merge-candidates`, {
    query: { districtCode: districtCode ?? undefined },
  });
