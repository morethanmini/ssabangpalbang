import { authenticatedFetch, rethrowSessionFailure } from '@/lib/authenticatedFetch';

import type { BoxRef, ImageBox, PhotoReview, RedactionResult } from '../photoRedaction';
import {
  publicationFlowErrorMessage,
  type PhotoPreapproval,
  type PublicationPreview,
} from '../publicationFlow';

interface ApiEnvelope<T> {
  success: boolean;
  code: string;
  message: string;
  data: T | null;
}

export class ReportPublicationFlowError extends Error {
  code: string;

  constructor(code: string) {
    super(publicationFlowErrorMessage(code));
    this.name = 'ReportPublicationFlowError';
    this.code = code;
  }
}

export const publicationPreviewQueryKey = (reportId: number) =>
  ['report', reportId, 'publication-preview'] as const;

async function request<T>(path: string, init: RequestInit, expectData: boolean): Promise<T> {
  let response: Response;
  try {
    response = await authenticatedFetch(path, {
      ...init,
      headers: {
        Accept: 'application/json',
        ...(init.body ? { 'Content-Type': 'application/json' } : {}),
      },
    });
  } catch (error) {
    rethrowSessionFailure(error);
    throw new ReportPublicationFlowError('COMMON_NETWORK_ERROR');
  }
  const body = (await response.json().catch(() => null)) as ApiEnvelope<T> | null;

  if (!response.ok || !body?.success || (expectData && body.data === null)) {
    throw new ReportPublicationFlowError(body?.code ?? 'UNKNOWN');
  }
  return body.data as T;
}

const base = (reportId: number) => `/api/v1/reports/${reportId}/publication`;

/** 공개 전 점검(저장 안 함). 임장 참여자·스터디장만. */
export function getPublicationPreview(reportId: number): Promise<PublicationPreview> {
  return request<PublicationPreview>(`${base(reportId)}/preview`, { method: 'GET' }, true);
}

/** 내 기록 공개 동의(기록 작성자 본인). 다시 보내도 같다. */
export function consentToPublication(reportId: number): Promise<void> {
  return request<void>(`${base(reportId)}/consent`, { method: 'PUT' }, false);
}

/** 내 기록 공개 동의 철회. 기록 작성자의 동의였으면 살아 있는 공개본도 내려간다. */
export function revokePublicationConsent(reportId: number): Promise<void> {
  return request<void>(`${base(reportId)}/consent`, { method: 'DELETE' }, false);
}

/** 내 사진의 최신 비식별 사본 승인(사진 작성자 본인). */
/** S15P31F104-289 스터디장이 사진 공개 여부를 정한다. 공개 중에 끄면 사진이 든 공개본이 내려간다. */
export function setPublicationPhotosPublic(reportId: number, photosPublic: boolean): Promise<void> {
  return request<void>(
    `${base(reportId)}/photo-visibility`,
    { method: 'PUT', body: JSON.stringify({ photosPublic }) },
    false,
  );
}

export const photoReviewQueryKey = (reportId: number, fieldRecordId: number) =>
  ['report', reportId, 'publication-photo', fieldRecordId] as const;

/** 내 사진의 원본과 최신 공개 사본 비교(사진 작성자 본인). 원본 URL은 작성자 확인용이다. */
export function getPhotoReview(reportId: number, fieldRecordId: number): Promise<PhotoReview> {
  return request<PhotoReview>(
    `${base(reportId)}/photos/${fieldRecordId}/review`,
    { method: 'GET' },
    true,
  );
}

/**
 * 최신 사본(baseDerivativeId)에 고른 영역을 더 가린 새 사본을 만든다. boxes 를 비우면
 * 확인 필요 사본을 "가릴 곳 없음"으로 확인한다. 새 사본은 다시 승인해야 공개된다.
 */
export function redactPhoto(
  reportId: number,
  fieldRecordId: number,
  baseDerivativeId: number,
  boxes: readonly ImageBox[],
): Promise<RedactionResult> {
  return request<RedactionResult>(
    `${base(reportId)}/photos/${fieldRecordId}/redactions`,
    { method: 'POST', body: JSON.stringify({ baseDerivativeId, boxes }) },
    true,
  );
}

/**
 * 자동으로 가린 상자 중 잘못 가린 것(releasable)을 골라 가리기를 풀어 달라고 한다(S15P31F104-289).
 * 서버가 원본에서 다시 가리는 작업을 만들며, 결과는 getPhotoReview 의 release 로 확인한다.
 */
export function releasePhotoBoxes(
  reportId: number,
  fieldRecordId: number,
  baseDerivativeId: number,
  boxes: readonly BoxRef[],
): Promise<RedactionResult> {
  return request<RedactionResult>(
    `${base(reportId)}/photos/${fieldRecordId}/releases`,
    { method: 'POST', body: JSON.stringify({ baseDerivativeId, boxes }) },
    true,
  );
}

/** 공개본 만들기(스터디장). 이미 공개 중이면 그 공개본을 돌려준다. */
export function publishReport(reportId: number): Promise<{ publicationId: number }> {
  return request<{ publicationId: number }>(base(reportId), { method: 'POST' }, true);
}

export const photoPreapprovalQueryKey = (studyId: number) =>
  ['field-visit', studyId, 'publication-photos'] as const;

const preapprovalBase = (studyId: number) =>
  `/api/v1/studies/${studyId}/field-visit/publication-photos`;

/** 리포트 생성 전(임장 진행 중) 사진 목록과 사진 공개 여부. 사진 목록은 스터디장에게만 온다. */
export function getPhotoPreapproval(studyId: number): Promise<PhotoPreapproval> {
  return request<PhotoPreapproval>(preapprovalBase(studyId), { method: 'GET' }, true);
}

/** S15P31F104-289 리포트 생성 전 스터디장이 사진 공개 여부를 정한다. */
export function setPreapprovalPhotosPublic(studyId: number, photosPublic: boolean): Promise<void> {
  return request<void>(
    `/api/v1/studies/${studyId}/field-visit/photo-publication`,
    { method: 'PUT', body: JSON.stringify({ photosPublic }) },
    false,
  );
}

/** S15P31F104-289 리포트 생성 전 내 기록 공개 미리 동의(스터디원 포함). */
export function setPreapprovalPublicationConsent(
  studyId: number,
  consented: boolean,
): Promise<void> {
  return request<void>(
    `/api/v1/studies/${studyId}/field-visit/publication-consent`,
    { method: 'PUT', body: JSON.stringify({ consented }) },
    false,
  );
}

export const preapprovalPhotoReviewQueryKey = (studyId: number, fieldRecordId: number) =>
  ['field-visit', studyId, 'publication-photo', fieldRecordId] as const;

/** 리포트 생성 전 내 사진의 가린 사본과 자동으로 가린 상자(S15P31F104-289). */
export function getPreapprovalPhotoReview(
  studyId: number,
  fieldRecordId: number,
): Promise<PhotoReview> {
  return request<PhotoReview>(
    `${preapprovalBase(studyId)}/${fieldRecordId}/review`,
    { method: 'GET' },
    true,
  );
}

/** 리포트 생성 전 잘못 가린 상자의 가리기 취소. 결과는 getPreapprovalPhotoReview 의 release 로 본다. */
export function releasePreapprovalPhoto(
  studyId: number,
  fieldRecordId: number,
  baseDerivativeId: number,
  boxes: readonly BoxRef[],
): Promise<RedactionResult> {
  return request<RedactionResult>(
    `${preapprovalBase(studyId)}/${fieldRecordId}/releases`,
    { method: 'POST', body: JSON.stringify({ baseDerivativeId, boxes }) },
    true,
  );
}

/** 리포트 생성 전 스터디장이 가린 사본을 잘 가려졌다고 확인한다. 확인 필요 사본은 READY가 되어 공개에 들어간다. */
export function confirmPreapprovalPhoto(
  studyId: number,
  fieldRecordId: number,
  derivativeId: number,
): Promise<RedactionResult> {
  return request<RedactionResult>(
    `${preapprovalBase(studyId)}/${fieldRecordId}/confirm`,
    { method: 'POST', body: JSON.stringify({ derivativeId }) },
    true,
  );
}

/** 공개본 내리기(스터디장). 없어도 성공. */
export function withdrawReportPublication(reportId: number): Promise<void> {
  return request<void>(base(reportId), { method: 'DELETE' }, false);
}
