/**
 * 아파트 리뷰(FE-037). 서버 계약은 docs/API.md "아파트 리뷰 (BE-072)"·"아파트 리뷰 작성 대기 조회".
 * 정책: docs/requirements/PM-025.md #4 1인 1리뷰, #5 재방문은 수정, #6 본문 500자.
 *
 * 1단계는 별점·경험 유형·본문과 작성 대기 연결까지다. 임장 인증·거주 인증 배지와
 * "인증 리뷰만 보기"는 서버 BE-073 2단계·거주 인증이 나온 뒤에 붙인다.
 * RN 모듈을 쓰지 않아 node --test 로 바로 검사할 수 있다.
 */

/** 리뷰를 쓴 사람의 경험. 본인이 고르는 값이고 인증이 아니다. */
export type ApartmentReviewExperienceType = 'VISITED' | 'RESIDENT';

export type ApartmentReviewStatus = 'PUBLISHED' | 'HIDDEN';

export interface MyApartmentReview {
  reviewId: number;
  apartmentId: number;
  rating: number;
  content: string | null;
  experienceType: ApartmentReviewExperienceType;
  /** HIDDEN 은 관리자가 숨긴 리뷰로 본인에게만 보인다. */
  status: ApartmentReviewStatus;
  edited: boolean;
  createdAt: string;
}

export interface ApartmentReviewAuthor {
  /** 탈퇴한 작성자는 null 이고 nickname 이 "탈퇴한 회원"이다. */
  memberId: number | null;
  nickname: string;
  profileImageUrl: string | null;
  selectedCharacterId: string | null;
}

export interface ApartmentReview {
  reviewId: number;
  rating: number;
  content: string | null;
  experienceType: ApartmentReviewExperienceType;
  edited: boolean;
  createdAt: string;
  author: ApartmentReviewAuthor;
  mine: boolean;
}

export interface ApartmentReviewPage {
  content: ApartmentReview[];
  nextCursor: number | null;
  hasNext: boolean;
}

export interface ApartmentReviewSummary {
  reviewCount: number;
  /** 소수 첫째 자리 반올림. 리뷰가 없으면 null. */
  averageRating: number | null;
  /** "1"~"5". 0.5점은 내림해 센다(4.5점은 "4"). */
  ratingCounts: Record<string, number>;
}

export interface ApartmentReviewPending {
  pendingId: number;
  apartmentId: number;
  /** 단지가 사라졌으면 null. */
  apartmentName: string | null;
  studyId: number;
  fieldSessionId: number;
  endedAt: string;
}

export interface ApartmentReviewUpsertRequest {
  rating: number;
  /** 비었으면 null 로 보낸다(서버도 공백뿐이면 없는 것으로 저장). */
  content: string | null;
  experienceType: ApartmentReviewExperienceType;
}

/** 본문 최대 글자 수(PM-025 #6). 서버 제한과 같다. */
export const APARTMENT_REVIEW_CONTENT_MAX_LENGTH = 500;

export const APARTMENT_REVIEW_MIN_RATING = 1;
export const APARTMENT_REVIEW_MAX_RATING = 5;
export const APARTMENT_REVIEW_RATING_STEP = 0.5;

export const APARTMENT_REVIEW_EXPERIENCE_OPTIONS: {
  value: ApartmentReviewExperienceType;
  label: string;
  description: string;
}[] = [
  { value: 'VISITED', label: '방문했어요', description: '임장·방문으로 둘러봤어요' },
  { value: 'RESIDENT', label: '살아 봤어요', description: '이 단지에 살았거나 살고 있어요' },
];

export function experienceTypeLabel(type: ApartmentReviewExperienceType): string {
  return type === 'RESIDENT' ? '거주 경험' : '방문 경험';
}

/** 서버가 받는 별점인지: 1.0~5.0, 0.5 단위. */
export function isValidReviewRating(rating: number | null): rating is number {
  if (rating === null || !Number.isFinite(rating)) return false;
  if (rating < APARTMENT_REVIEW_MIN_RATING || rating > APARTMENT_REVIEW_MAX_RATING) return false;
  return Number.isInteger(rating / APARTMENT_REVIEW_RATING_STEP);
}

/**
 * 별 하나를 눌렀을 때의 별점. 별의 왼쪽 반을 누르면 0.5 점, 오른쪽 반이면 1 점이 더해진다.
 * 첫 번째 별의 왼쪽 반(0.5점)은 서버 최소값보다 작아 1점으로 올린다.
 */
export function ratingFromStarPress(starIndex: number, leftHalf: boolean): number {
  const rating = starIndex + (leftHalf ? APARTMENT_REVIEW_RATING_STEP : 1);
  return Math.min(APARTMENT_REVIEW_MAX_RATING, Math.max(APARTMENT_REVIEW_MIN_RATING, rating));
}

export type StarFill = 'full' | 'half' | 'empty';

/** 별 5개의 채움 상태. 별점이 없으면 모두 빈 별. */
export function starFills(rating: number | null): StarFill[] {
  return Array.from({ length: APARTMENT_REVIEW_MAX_RATING }, (_, index) => {
    if (rating === null) return 'empty';
    if (rating >= index + 1) return 'full';
    if (rating >= index + APARTMENT_REVIEW_RATING_STEP) return 'half';
    return 'empty';
  });
}

/** 4 → "4.0", 4.5 → "4.5". */
export function formatReviewRating(rating: number): string {
  return rating.toFixed(1);
}

export interface ApartmentReviewForm {
  rating: number | null;
  experienceType: ApartmentReviewExperienceType | null;
  content: string;
}

export const EMPTY_APARTMENT_REVIEW_FORM: ApartmentReviewForm = {
  rating: null,
  experienceType: null,
  content: '',
};

/** 제출할 수 있는지: 별점과 경험 유형은 필수, 본문은 선택(500자 이하). */
export function canSubmitApartmentReview(form: ApartmentReviewForm): boolean {
  return (
    isValidReviewRating(form.rating) &&
    form.experienceType !== null &&
    form.content.length <= APARTMENT_REVIEW_CONTENT_MAX_LENGTH
  );
}

/** 제출 본문. 앞뒤 공백을 지우고 비었으면 null. 제출 전 canSubmitApartmentReview 로 확인한다. */
export function buildApartmentReviewRequest(
  form: ApartmentReviewForm,
): ApartmentReviewUpsertRequest {
  if (!isValidReviewRating(form.rating) || form.experienceType === null) {
    throw new RangeError('A review needs a valid rating and an experience type.');
  }
  const content = form.content.trim().slice(0, APARTMENT_REVIEW_CONTENT_MAX_LENGTH);
  return {
    rating: form.rating,
    content: content.length > 0 ? content : null,
    experienceType: form.experienceType,
  };
}

/** 내 리뷰로 폼을 채운다(재방문은 수정, PM-025 #5). */
export function formFromMyReview(review: MyApartmentReview): ApartmentReviewForm {
  return {
    rating: review.rating,
    experienceType: review.experienceType,
    content: review.content ?? '',
  };
}

export function isApartmentReviewFormEmpty(form: ApartmentReviewForm): boolean {
  return form.rating === null && form.experienceType === null && form.content.trim() === '';
}

/** 기기에 남기는 임시 입력. 회원·단지별로 하나. 개인정보는 본문 외에 넣지 않는다. */
export interface ApartmentReviewDraft extends ApartmentReviewForm {
  memberKey: string;
  apartmentId: number;
  savedAt: number;
}

/** 임시 입력은 이 기간이 지나면 버린다. 리뷰 작성 대기 화면을 다시 열 정도의 시간이면 충분하다. */
export const APARTMENT_REVIEW_DRAFT_MAX_AGE_MS = 14 * 24 * 60 * 60 * 1_000;

/** 임시 입력 파일 내용(초안 목록)을 읽는다. 형식이 틀리거나 오래된 항목은 버린다. */
export function parseApartmentReviewDrafts(raw: string, now: number): ApartmentReviewDraft[] {
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return [];
  }
  if (!Array.isArray(parsed)) return [];

  return parsed.filter((item): item is ApartmentReviewDraft => {
    if (typeof item !== 'object' || item === null) return false;
    const draft = item as Record<string, unknown>;
    return (
      typeof draft.memberKey === 'string' &&
      typeof draft.apartmentId === 'number' &&
      typeof draft.savedAt === 'number' &&
      now - draft.savedAt <= APARTMENT_REVIEW_DRAFT_MAX_AGE_MS &&
      (draft.rating === null || isValidReviewRating(draft.rating as number)) &&
      (draft.experienceType === null ||
        draft.experienceType === 'VISITED' ||
        draft.experienceType === 'RESIDENT') &&
      typeof draft.content === 'string' &&
      draft.content.length <= APARTMENT_REVIEW_CONTENT_MAX_LENGTH
    );
  });
}

/** 같은 회원·단지의 초안을 바꾸거나 지운다. form 이 비었으면 지운다. */
export function upsertApartmentReviewDraft(
  drafts: ApartmentReviewDraft[],
  memberKey: string,
  apartmentId: number,
  form: ApartmentReviewForm | null,
  now: number,
): ApartmentReviewDraft[] {
  const others = drafts.filter(
    (draft) => !(draft.memberKey === memberKey && draft.apartmentId === apartmentId),
  );
  if (form === null || isApartmentReviewFormEmpty(form)) return others;
  return [
    ...others,
    {
      memberKey,
      apartmentId,
      savedAt: now,
      rating: form.rating,
      experienceType: form.experienceType,
      content: form.content.slice(0, APARTMENT_REVIEW_CONTENT_MAX_LENGTH),
    },
  ];
}

export function findApartmentReviewDraft(
  drafts: ApartmentReviewDraft[],
  memberKey: string,
  apartmentId: number,
): ApartmentReviewForm | null {
  const draft = drafts.find(
    (item) => item.memberKey === memberKey && item.apartmentId === apartmentId,
  );
  if (draft === undefined) return null;
  return { rating: draft.rating, experienceType: draft.experienceType, content: draft.content };
}

/** 이번 임장(세션)에서 생긴 리뷰 작성 대기. 없으면 null. */
export function pendingForFieldSession(
  pendings: ApartmentReviewPending[],
  fieldSessionId: number,
): ApartmentReviewPending | null {
  return pendings.find((pending) => pending.fieldSessionId === fieldSessionId) ?? null;
}

const SAVE_FAILED_MESSAGE = '리뷰를 저장하지 못했어요. 잠시 후 다시 시도해 주세요.';

/** 서버 오류 코드를 앱 문구로 바꾼다. */
export function apartmentReviewErrorMessage(code: string | undefined): string {
  switch (code) {
    case 'CONTENT_MODERATION_BLOCKED':
      return '올릴 수 없는 표현이 있어요. 연락처·초대 링크·욕설 등을 빼고 다시 써 주세요.';
    case 'APARTMENT_REVIEW_HIDDEN':
      return '운영 정책에 따라 숨겨진 리뷰라 수정할 수 없어요.';
    case 'APARTMENT_NOT_FOUND':
      return '사라졌거나 찾을 수 없는 단지예요.';
    case 'NETWORK_ERROR':
      return '네트워크 연결을 확인해 주세요. 쓴 내용은 기기에 남아 있어요.';
    default:
      return SAVE_FAILED_MESSAGE;
  }
}

/** 리뷰 분포 막대용: 5점부터 1점까지 개수. */
export function ratingDistribution(
  summary: ApartmentReviewSummary,
): { score: number; count: number }[] {
  return [5, 4, 3, 2, 1].map((score) => ({
    score,
    count: summary.ratingCounts[String(score)] ?? 0,
  }));
}
