import { useEffect, useState } from 'react';
import { normalizeAdPhotos } from './adPhotos';

/** Keep expiring image grants out of the rendered DTO, even without another screen interaction. */
export function useAdPhotos(input: unknown) {
  const [now, setNow] = useState(() => Date.now());
  const photos = normalizeAdPhotos(input, now);
  const expiry = photos.reduce(
    (min, photo) => (photo.expiresAt ? Math.min(min, Date.parse(photo.expiresAt)) : min),
    Infinity,
  );
  useEffect(() => {
    if (!Number.isFinite(expiry)) return;
    const delay = Math.max(1, Math.min(2147483647, expiry - Date.now()));
    const timer = setTimeout(() => setNow(Date.now()), delay);
    return () => clearTimeout(timer);
  }, [expiry]);
  return photos;
}
