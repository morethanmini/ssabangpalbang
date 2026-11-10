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
  if (photos.photos.length > 0) review();
  else continueVisit();
}
