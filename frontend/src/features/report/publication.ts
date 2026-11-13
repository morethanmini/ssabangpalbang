/**
 * 리포트 공개본(BE-011·BE-012, FE-005). docs/API.md "리포트 공개본 (BE-011·BE-012)".
 *
 * 공개본은 공개 시점에 검사를 통과한 텍스트와 작성자가 승인한 비식별 사진 사본만 담은 스냅샷이다.
 * 작성자는 "참여자 N"으로만 보이고 원본 메모·STT·사진은 없다. 원본 리포트(reportId)와 별개다.
 * RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

export type PublicationOpinionType = 'POSITIVE' | 'CAUTION';

export interface PublicationFeature {
  rank: number;
  label: string;
  summary: string;
  mentionCount: number;
}

export interface PublicationCommonOpinion {
  category: string;
  label: string;
  opinionType: PublicationOpinionType;
  summary: string;
  participantCount: number;
}

export interface PublicationConflictingOpinion {
  category: string;
  label: string;
  summary: string;
  positiveParticipantCount: number;
  cautionParticipantCount: number;
}

export interface PublicationCategory {
  category: string;
  summary: string;
  positiveOpinionCount: number;
  cautionOpinionCount: number;
  dataSufficient: boolean;
  participantOpinions: {
    participantLabel: string;
    opinionType: PublicationOpinionType;
    summary: string;
  }[];
}

export interface PublicationPhoto {
  photoId: number;
  category: string;
  /** 비식별 사본 URL. 발급이 일시적으로 실패하면 null. */
  url: string | null;
  expiresAt: string | null;
}

export type ExcludedPhotoReason =
  | 'MASKING_PENDING'
  | 'MASKING_REVIEW_REQUIRED'
  | 'MASKING_FAILED'
  | 'NOT_APPROVED'
  | 'UNAVAILABLE';

export interface ExcludedPhotoCount {
  reason: ExcludedPhotoReason | string;
  count: number;
}

export interface ReportPublication {
  publicationId: number;
  reportId: number;
  version: number;
  apartmentId: number;
  apartmentName: string;
  /** 'YYYY-MM-DD' */
  visitedOn: string | null;
  publishedAt: string;
  content: {
    title: string | null;
    summary: string | null;
    metrics: {
      totalChecklistItemCount: number;
      completedChecklistItemCount: number;
      averageCompletionRate: number;
      fieldRecordCount: number;
    } | null;
    topPositiveFeatures: PublicationFeature[];
    topCautionFeatures: PublicationFeature[];
    commonOpinions: PublicationCommonOpinion[];
    conflictingOpinions: PublicationConflictingOpinion[];
    categories: PublicationCategory[];
  };
  photos: PublicationPhoto[];
  excludedPhotos: ExcludedPhotoCount[];
  /** 원본 리포트 요약을 쓴 주체(AI-014). STATIC이면 요약 원문 대신 안내 문구. 옛 서버는 없음. */
  summarySource?: 'AI' | 'STATIC' | 'UNKNOWN' | null;
}

/** 리포트 상세(GET /api/v1/reports/{id})에 붙는 살아 있는 공개본. 비참여자에게도 같은 값이 온다. */
export interface ReportDetailPublication {
  publicationId: number;
  photos: PublicationPhoto[];
}

/**
 * 리포트 상세에서 보여 줄 공개 사진. 공개본이 없거나 철회됐거나(null), 승인된 사진이 0장이면 null.
 * 서버가 publication 필드를 아직 안 주는 옛 응답(undefined)도 null 로 본다.
 */
export function detailPublicPhotos(
  publication: ReportDetailPublication | null | undefined,
): ReportDetailPublication | null {
  if (!publication || !hasPublication(publication.publicationId)) return null;
  const photos = Array.isArray(publication.photos) ? publication.photos : [];
  return photos.length > 0 ? { publicationId: publication.publicationId, photos } : null;
}

/** 목록 항목의 publicationId 가 열 수 있는 공개본인지. null·0·음수·소수는 공개본 없음. */
export function hasPublication(publicationId: number | null | undefined): publicationId is number {
  return typeof publicationId === 'number' && Number.isSafeInteger(publicationId) && publicationId > 0;
}

const EXCLUDED_REASON_LABELS: Record<ExcludedPhotoReason, string> = {
  MASKING_PENDING: '얼굴·번호판 가리기 처리 중',
  MASKING_REVIEW_REQUIRED: '가린 결과 확인 필요',
  MASKING_FAILED: '가리기 실패',
  NOT_APPROVED: '찍은 사람이 공개를 승인하지 않음',
  UNAVAILABLE: '지금은 볼 수 없음',
};

/** 공개본에서 빠진 사진 안내 한 줄씩. 0건은 빼고, 모르는 사유는 '그 밖의 이유'로 묶는다. */
export function excludedPhotoLines(excluded: ExcludedPhotoCount[]): string[] {
  const counts = new Map<string, number>();
  for (const { reason, count } of excluded) {
    if (!Number.isFinite(count) || count <= 0) continue;
    const label = EXCLUDED_REASON_LABELS[reason as ExcludedPhotoReason] ?? '그 밖의 이유';
    counts.set(label, (counts.get(label) ?? 0) + count);
  }
  return [...counts.entries()].map(([label, count]) => `${label} ${count}장`);
}

/** 공개본 조회 오류 문구. 철회·원본 스터디 삭제·취소는 서버가 404 REPORT_NOT_FOUND 로 준다. */
export function publicationErrorMessage(code: string | undefined): string {
  switch (code) {
    case 'REPORT_NOT_FOUND':
      return '공개가 내려갔거나 볼 수 없는 리포트예요.';
    case 'COMMON_NETWORK_ERROR':
      return '네트워크 연결을 확인해 주세요.';
    default:
      return '공개 리포트를 불러오지 못했어요.';
  }
}

/** 공개본을 다시 불러와도 결과가 바뀌지 않는 오류(철회·없음). 다시 시도 버튼을 숨기는 데 쓴다. */
export function isPublicationGone(code: string | undefined): boolean {
  return code === 'REPORT_NOT_FOUND';
}
