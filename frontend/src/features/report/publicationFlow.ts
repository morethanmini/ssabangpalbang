/**
 * 리포트 공개 전 흐름(FE-004): 공개 전 점검·내 기록 공개 동의·내 사진 승인·공개하기/내리기.
 * docs/API.md "리포트 공개본 (BE-011·BE-012)". 공개 조건 판정은 서버가 하고, 여기서는 표시 문구만 정한다.
 * RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

export type PublicationBlocker = 'REPORT_NOT_READY' | 'CONSENT_MISSING' | 'TEXT_RISK';

/** 서버 FileDerivativeStatus. 사본이 아직 없으면 null. */
export type DerivativeStatus = 'PENDING' | 'READY' | 'REVIEW_REQUIRED' | 'FAILED';

export interface PublicationMyPhoto {
  fieldRecordId: number;
  category: string;
  derivativeId: number | null;
  derivativeStatus: DerivativeStatus | string | null;
  approved: boolean;
  /** READY 사본일 때만 있다. */
  previewUrl: string | null;
  previewExpiresAt: string | null;
  /** 작성자 본인 원본. 사본이 아직 없을 때 목록 빈칸 대신 보여 준다(공개되지 않음). */
  originalUrl?: string | null;
  originalExpiresAt?: string | null;
  /** 다시 보이게 할 수 있는 자동 가림이 있고 아직 조정하지 않은 사진(리포트 생성 전 목록에서만 계산). */
  adjustable?: boolean;
}

export interface PublicationPreview {
  reportId: number;
  /** 살아 있는 공개본. 없거나 철회됐으면 null. */
  publicationId: number | null;
  publishable: boolean;
  blockers: (PublicationBlocker | string)[];
  consent: {
    requiredCount: number;
    consentedCount: number;
    /** 내가 기록을 남겨 동의가 필요한 작성자인지. */
    requiredOfMe: boolean;
    consentedByMe: boolean;
  };
  textRiskCount: number;
  /** BE-010 위험 문장 위치·사유(원문 없음). 구버전 서버에는 없다. publicationText.ts 참고. */
  textRisks?: { fieldKey: string; reasons: string[] }[];
  /** BE-010 지금 적용 중인 스터디장 가림 필드 키. 구버전 서버에는 없다. */
  hiddenTextFieldKeys?: string[];
  includedPhotoCount: number;
  excludedPhotos: { reason: string; count: number }[];
  myPhotos: PublicationMyPhoto[];
}

/**
 * 리포트 생성 전(임장 진행 중) 내 사진 공개 미리 정하기.
 * GET /api/v1/studies/{studyId}/field-visit/publication-photos. photos 는 공개 전 점검의 myPhotos 와 같다.
 */
export interface PhotoPreapproval {
  sessionId: number;
  photos: PublicationMyPhoto[];
}

/**
 * 사진 공개 승인 화면 두 곳(리포트 생성 전 미리 정하기, 공개 전 점검)에 항상 보이는 안내(FE-048).
 * BE-010 결정대로 얼굴·번호판 외 글자는 자동으로 가리지 않으므로 알리기만 하고 승인은 막지 않는다.
 */
export const PHOTO_PRIVACY_NOTICE =
  '동·호수 표지, 택배 송장, 전화번호처럼 개인정보가 보이는 사진은 공개하지 마세요. 얼굴·번호판 외의 글자는 자동으로 가려지지 않아요.';

/** 임장을 끝내기 전에 사진 공개를 물어볼지. 내가 찍은 사진이 하나라도 있을 때만 묻는다. */
export function shouldAskPhotoPreapproval(preapproval: PhotoPreapproval | null): boolean {
  return preapproval !== null && preapproval.photos.length > 0;
}

/** 미리 정하기 화면 아래 한 줄 요약. */
export function preapprovalSummary(photos: readonly PublicationMyPhoto[]): string {
  const approved = photos.filter((photo) => photo.approved).length;
  if (approved === 0) return '승인한 사진이 없으면 리포트를 공개해도 사진은 보이지 않아요.';
  return `사진 ${photos.length}장 중 ${approved}장을 공개해도 된다고 했어요.`;
}

/** 공개를 막는 이유 안내. 모르는 값은 일반 문구로 바꾼다. */
export function blockerMessage(blocker: string, preview: PublicationPreview): string {
  switch (blocker) {
    case 'REPORT_NOT_READY':
      return '리포트가 아직 완성되지 않았어요.';
    case 'CONSENT_MISSING':
      return `기록을 남긴 참여자 ${preview.consent.requiredCount}명 중 ${preview.consent.consentedCount}명이 동의했어요. 모두 동의해야 공개할 수 있어요.`;
    case 'TEXT_RISK':
      return `개인정보로 보이는 문구 ${preview.textRiskCount}곳이 있어 공개할 수 없어요.`;
    default:
      return '지금은 공개할 수 없어요.';
  }
}

/** 공개 상태 한 줄 요약. */
export function publicationStatusLine(preview: PublicationPreview): string {
  if (preview.publicationId !== null) return '다른 회원에게 공개 중이에요.';
  if (preview.publishable) return '공개할 준비가 됐어요. 스터디장이 공개할 수 있어요.';
  return '아직 공개할 수 없어요.';
}

/** Signed URL refreshes do not change the reviewed copy; a new derivative always does. */
export function photoPreviewKey(photo: PublicationMyPhoto): string {
  return `${photo.fieldRecordId}:${photo.derivativeId}:${photo.previewUrl?.split('?')[0] ?? ''}`;
}

/** 가린 사본이 아직 준비되지 않아 지금은 승인할 수 없는 내 사진 수(가리는 중·확인 필요·실패). */
export function photosNotReadyCount(photos: readonly PublicationMyPhoto[]): number {
  return photos.filter((photo) => !photo.approved && photo.derivativeStatus !== 'READY').length;
}

/** 동의할 때 내 사진도 함께 승인할지 묻는 문구. */
export function consentWithPhotosMessage(approvable: number, notReady: number): string {
  const base = `얼굴·차량 번호판을 가린 사본만 공개돼요. 사진은 아래 '내 사진 공개 승인'에서 확인하고 언제든 뺄 수 있어요.`;
  if (notReady === 0) return base;
  return `${base} 아직 가리는 중인 사진 ${notReady}장은 준비되면 따로 승인해 주세요.`;
}

/** 공개본에서 빠질 사진 수(승인 전·가리는 중·실패 등 모든 사유). */
export function excludedPhotoTotal(preview: PublicationPreview): number {
  return preview.excludedPhotos.reduce((sum, item) => sum + Math.max(0, item.count), 0);
}

/** 스터디장이 공개하기 전에 빠질 사진을 알리는 문구. 빠질 사진이 없으면 null. */
export function publishPhotoWarning(preview: PublicationPreview): string | null {
  const excluded = excludedPhotoTotal(preview);
  if (excluded === 0) return null;
  return `사진 ${excluded}장은 작성자 승인 전이거나 아직 가리는 중이라 빠진 채 공개돼요. 승인되면 다시 공개해야 들어가요.`;
}

/** Only approve a current READY copy after the image has actually loaded. */
export function canApprovePhoto(photo: PublicationMyPhoto, previewLoaded: boolean): boolean {
  return (
    photo.derivativeStatus === 'READY' &&
    photo.derivativeId !== null &&
    Boolean(photo.previewUrl) &&
    previewLoaded
  );
}

/** 한 번에 승인할 사진: 아직 승인 안 했고, 지금 승인할 수 있는(사본을 불러온) 사진. */
export function bulkApprovablePhotos(
  photos: readonly PublicationMyPhoto[],
  isLoaded: (photo: PublicationMyPhoto) => boolean,
): PublicationMyPhoto[] {
  return photos.filter((photo) => !photo.approved && canApprovePhoto(photo, isLoaded(photo)));
}

export function photoPreapprovalNeedsRefresh(photos: readonly PublicationMyPhoto[]): boolean {
  return photos.some(
    (photo) =>
      photo.derivativeStatus === null ||
      photo.derivativeStatus === 'PENDING' ||
      (photo.derivativeStatus === 'READY' && !photo.previewUrl),
  );
}

/** Limit automatic URL issuance; users can still refresh manually. */
export function photoRefreshInterval(
  photos: readonly PublicationMyPhoto[],
  updates: number,
  failed = false,
): number | false {
  return !failed && updates < 12 && photoPreapprovalNeedsRefresh(photos) ? 10000 : false;
}

/** 원본·사본 비교와 추가 가림 화면으로 들어갈 수 있는지(READY·REVIEW_REQUIRED 사본). */
export function canReviewPhoto(photo: PublicationMyPhoto): boolean {
  return (
    photo.derivativeId !== null &&
    (photo.derivativeStatus === 'READY' || photo.derivativeStatus === 'REVIEW_REQUIRED')
  );
}

/** 승인할 수 없는 사진의 안내. */
export function photoStatusLabel(photo: PublicationMyPhoto): string {
  if (photo.approved) return '공개 승인함';
  switch (photo.derivativeStatus) {
    case 'READY':
      return '승인 전';
    case 'REVIEW_REQUIRED':
      return '가린 결과 확인 필요';
    case 'FAILED':
      return '가리기 실패';
    default:
      return '얼굴·번호판 가리는 중';
  }
}

/** 공개 관련 API 오류 문구. 서버 문구를 그대로 보여 주지 않는다. */
export function publicationFlowErrorMessage(code: string | undefined): string {
  switch (code) {
    case 'REPORT_PUBLICATION_FORBIDDEN':
      return '이 작업을 할 수 있는 권한이 없어요.';
    case 'REPORT_PUBLICATION_CONSENT_MISSING':
      return '기록을 남긴 참여자 모두가 동의해야 공개할 수 있어요.';
    case 'REPORT_PUBLICATION_TEXT_RISK':
      return '개인정보로 보이는 문구가 있어 공개할 수 없어요.';
    case 'REPORT_PUBLICATION_UNAVAILABLE':
      return '지금은 공개할 수 없는 리포트예요. 화면을 새로 고쳐 주세요.';
    case 'REPORT_NOT_FOUND':
      return '리포트를 찾을 수 없어요.';
    case 'MEDIA_DERIVATIVE_STATE_CONFLICT':
      return '그사이 사진 사본이 바뀌었어요. 새 사본을 다시 확인해 주세요.';
    case 'REPORT_PHOTO_RELEASE_PUBLISHED':
      return '공개 중인 사진은 가리기를 취소할 수 없어요. 공개를 내린 뒤 다시 시도해 주세요.';
    case 'MEDIA_DERIVATIVE_SOURCE_INVALID':
      return '이 사본은 앱에서 더 가릴 수 없어요. 공개하지 않으려면 승인하지 않으면 돼요.';
    case 'MEDIA_GATEWAY_UNAVAILABLE':
      return '사진 저장소에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.';
    case 'COMMON_INVALID_REQUEST':
      return '가릴 영역을 다시 골라 주세요.';
    case 'COMMON_NETWORK_ERROR':
      return '네트워크 연결을 확인해 주세요.';
    // 리포트 생성 전 미리 정하기는 임장·내 참여가 진행 중이고 리포트가 없을 때만 된다.
    case 'FIELD_VISIT_REPORT_LOCKED':
    case 'FIELD_VISIT_ALREADY_ENDED':
    case 'FIELD_PARTICIPANT_ALREADY_ENDED':
      return '임장이 이미 끝났어요. 리포트가 만들어진 뒤 공개 화면에서 사진 공개를 정해 주세요.';
    default:
      return '처리하지 못했어요. 잠시 후 다시 시도해 주세요.';
  }
}
