import { useState } from 'react';

import { photoPreviewKey, type PublicationMyPhoto } from './publicationFlow';

/** Readiness from the API is separate from successfully displaying the image. */
export function useLoadedPhotoPreviews() {
  const [loaded, setLoaded] = useState<ReadonlySet<string>>(new Set());
  return {
    isLoaded: (photo: PublicationMyPhoto) => loaded.has(photoPreviewKey(photo)),
    onLoad: (photo: PublicationMyPhoto) =>
      setLoaded((current) => {
        const key = photoPreviewKey(photo);
        return current.has(key) ? current : new Set([...current, key]);
      }),
    onError: (photo: PublicationMyPhoto) =>
      setLoaded((current) => {
        const next = new Set(current);
        next.delete(photoPreviewKey(photo));
        return next;
      }),
  };
}
