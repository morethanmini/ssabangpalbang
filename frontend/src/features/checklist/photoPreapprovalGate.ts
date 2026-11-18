import type { PhotoPreapproval } from '../report/publicationFlow';

/** A failed lookup must open the retry screen, never act like an empty photo list. */
export async function checkPhotosBeforeContinue({
  load,
  review,
  continueVisit,
}: {
  load: () => Promise<PhotoPreapproval>;
  review: () => void;
  continueVisit: () => void;
}): Promise<void> {
  let photos: PhotoPreapproval;
  try {
    photos = await load();
    if (!photos || !Array.isArray(photos.photos))
      throw new Error('Invalid photo preapproval response');
  } catch {
    review();
    return;
  }
  // S15P31F104-289 정할 사진이 있거나(스터디장) 아직 내 기록 공개에 동의하지 않았으면 화면을 연다.
  if (photos.photos.length > 0 || photos.publicationConsented !== true) review();
  else continueVisit();
}
