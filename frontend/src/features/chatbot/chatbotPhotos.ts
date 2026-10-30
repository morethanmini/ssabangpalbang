import type { ChatbotPhoto } from './api/types';

export interface DisplayChatbotPhoto {
  photoId: number;
  url: string;
  caption: string;
}

/**
 * 답변에 붙은 사진 중 지금 화면에 그릴 수 있는 것만 고른다.
 * 주소가 없거나 만료 시각이 지난 사진은 빼고(대체 이미지를 그리지 않는다),
 * 같은 사진이 두 번 오면 한 번만 보여 준다. 만료 시각이 없으면 만료로 보지 않는다.
 */
export function selectDisplayPhotos(
  photos: ChatbotPhoto[] | null | undefined,
  now: number,
): DisplayChatbotPhoto[] {
  if (!Array.isArray(photos)) {
    return [];
  }
  const seen = new Set<number>();
  const result: DisplayChatbotPhoto[] = [];
  for (const photo of photos) {
    if (!photo || typeof photo.url !== 'string' || photo.url.length === 0) {
      continue;
    }
    if (seen.has(photo.photoId)) {
      continue;
    }
    if (photo.urlExpiresAt) {
      const expiresAt = Date.parse(photo.urlExpiresAt);
      if (Number.isFinite(expiresAt) && expiresAt <= now) {
        continue;
      }
    }
    seen.add(photo.photoId);
    result.push({
      photoId: photo.photoId,
      url: photo.url,
      caption: photo.caption ?? '',
    });
  }
  return result;
}
