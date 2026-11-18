/** Public display DTO only. Private storage references, rights evidence and admin IDs never belong here. */
export interface AdPhoto {
  id: string;
  url: string;
  expiresAt?: string;
}
export function normalizeAdPhotos(input: unknown, nowMs: number): readonly AdPhoto[] {
  if (!Array.isArray(input) || !Number.isFinite(nowMs)) return [];
  const ids = new Set<string>(),
    urls = new Set<string>(),
    result: AdPhoto[] = [];
  for (const item of input) {
    if (
      !item ||
      typeof item !== 'object' ||
      typeof item.id !== 'string' ||
      !item.id.trim() ||
      item.id.length > 128 ||
      typeof item.url !== 'string' ||
      item.url.length > 8192
    )
      continue;
    try {
      const url = new URL(item.url);
      if (
        url.protocol !== 'https:' ||
        url.username ||
        url.password ||
        url.hash ||
        (url.port && url.port !== '443') ||
        url.hostname === 'localhost' ||
        url.hostname.endsWith('.local') ||
        url.hostname.endsWith('.localhost') ||
        /^[\d.]+$/.test(url.hostname) ||
        url.hostname.includes(':') ||
        url.pathname.toLowerCase().includes('/api/v1/admin')
      )
        continue;
      if (
        item.expiresAt !== undefined &&
        (typeof item.expiresAt !== 'string' ||
          !Number.isFinite(Date.parse(item.expiresAt)) ||
          Date.parse(item.expiresAt) <= nowMs)
      )
        continue;
      if (ids.has(item.id) || urls.has(url.href)) continue;
      ids.add(item.id);
      urls.add(url.href);
      result.push({
        id: item.id,
        url: url.href,
        ...(item.expiresAt === undefined ? {} : { expiresAt: item.expiresAt }),
      });
      if (result.length === 20) break;
    } catch {
      continue;
    }
  }
  return result;
}
export function representativePhoto(
  input: unknown,
  representativeId: string | null | undefined,
  nowMs: number,
): AdPhoto | null {
  const photos = normalizeAdPhotos(input, nowMs);
  return photos.find((x) => x.id === representativeId) ?? photos[0] ?? null;
}
export function galleryView(
  photos: readonly AdPhoto[],
  representativeId: string | null | undefined,
  activeId: string | null,
  failedUrls: readonly string[],
) {
  const available = photos.filter((photo) => !failedUrls.includes(photo.url));
  let index = available.findIndex((photo) => photo.id === activeId);
  if (index < 0) index = available.findIndex((photo) => photo.id === representativeId);
  if (index < 0) index = 0;
  return { photo: available[index] ?? null, index, count: available.length };
}
export function galleryStep(index: number, direction: -1 | 1, count: number): number {
  return Math.max(0, Math.min(Math.max(0, count - 1), index + direction));
}

export function galleryIndexForOffset(offset: number, width: number, count: number): number | null {
  if (
    !Number.isFinite(offset) ||
    !Number.isFinite(width) ||
    width <= 0 ||
    !Number.isSafeInteger(count) ||
    count <= 0
  )
    return null;
  return Math.max(0, Math.min(count - 1, Math.round(offset / width)));
}
