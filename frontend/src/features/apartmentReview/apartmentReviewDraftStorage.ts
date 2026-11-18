import { File, Paths } from 'expo-file-system';

import {
  findApartmentReviewDraft,
  parseApartmentReviewDrafts,
  upsertApartmentReviewDraft,
  type ApartmentReviewDraft,
  type ApartmentReviewForm,
} from '@/features/apartmentReview/apartmentReview';

/**
 * 리뷰를 쓰다 닫거나 앱이 꺼져도 다시 열면 이어 쓸 수 있게 임시 입력을 기기에 둔다(FE-037).
 *
 * - 서버로 보내지 않는다. 제출하면 지운다.
 * - 회원·단지별로 하나만 둔다. 로그아웃하면 전부 지운다(다음 사용자에게 남지 않게).
 * - 앱 전용 문서 디렉터리 파일 하나를 쓴다(fieldTrackStorage 와 같은 방식).
 * - 읽기·쓰기 실패는 삼킨다. 저장이 안 돼도 리뷰 작성은 계속돼야 한다.
 */
const DRAFT_FILE_NAME = 'apartment-review-drafts.json';

function draftFile(): File | null {
  try {
    return new File(Paths.document, DRAFT_FILE_NAME);
  } catch {
    return null;
  }
}

function readDrafts(): ApartmentReviewDraft[] {
  const file = draftFile();
  if (file === null) return [];
  try {
    if (!file.exists) return [];
    return parseApartmentReviewDrafts(file.textSync(), Date.now());
  } catch {
    return [];
  }
}

function writeDrafts(drafts: ApartmentReviewDraft[]): void {
  const file = draftFile();
  if (file === null) return;
  try {
    if (drafts.length === 0) {
      if (file.exists) file.delete();
      return;
    }
    if (!file.exists) file.create({ intermediates: true, overwrite: true });
    file.write(JSON.stringify(drafts));
  } catch {
    // 임시 입력을 못 남겨도 작성 화면은 그대로 쓸 수 있다.
  }
}

export function loadApartmentReviewDraft(
  memberKey: string,
  apartmentId: number,
): ApartmentReviewForm | null {
  return findApartmentReviewDraft(readDrafts(), memberKey, apartmentId);
}

/** form 이 null 이거나 비었으면 그 초안을 지운다. */
export function saveApartmentReviewDraft(
  memberKey: string,
  apartmentId: number,
  form: ApartmentReviewForm | null,
): void {
  writeDrafts(upsertApartmentReviewDraft(readDrafts(), memberKey, apartmentId, form, Date.now()));
}

/** 로그아웃 때 모든 초안을 지운다. */
export function discardApartmentReviewDrafts(): void {
  writeDrafts([]);
}
