import type { AssetResponse, Photo, PhotoSet, ReplaceRequest } from './types';
export const MAX_PHOTOS = 20,
  MAX_BYTES = 10 * 1024 * 1024;
export const isUuid = (value: unknown): value is string =>
  typeof value === 'string' &&
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);
export interface PhotoDraft {
  base: PhotoSet;
  items: readonly (Omit<Photo, 'rightsEvidence'> & { rightsEvidence: string })[];
  representativeAssetId: string | null;
}
export function createPhotoDraft(base: PhotoSet): PhotoDraft {
  return {
    base: { ...base, items: base.items.map((x) => ({ ...x })) },
    items: base.items.map((x) => ({ ...x, rightsEvidence: x.rightsEvidence ?? '' })),
    representativeAssetId: base.representativeAssetId,
  };
}
export function addReadyPhoto(draft: PhotoDraft, photo: AssetResponse): PhotoDraft {
  if (
    photo.state !== 'READY' ||
    !isUuid(photo.assetId) ||
    draft.items.length >= MAX_PHOTOS ||
    draft.items.some((x) => x.assetId === photo.assetId)
  )
    throw new Error('완료된 사진을 최대 20장까지 등록할 수 있어요.');
  const { state: _, ...item } = photo;
  return {
    ...draft,
    items: [...draft.items, { ...item, rightsEvidence: '' }],
    representativeAssetId: draft.representativeAssetId ?? photo.assetId,
  };
}
export function selectRepresentative(draft: PhotoDraft, id: string): PhotoDraft {
  if (!draft.items.some((x) => x.assetId === id)) throw new Error('사진을 먼저 추가해 주세요.');
  return { ...draft, representativeAssetId: id };
}
export function movePhoto(draft: PhotoDraft, id: string, direction: -1 | 1): PhotoDraft {
  const index = draft.items.findIndex((x) => x.assetId === id),
    next = index + direction;
  if (index < 0 || next < 0 || next >= draft.items.length) return draft;
  const items = [...draft.items];
  [items[index], items[next]] = [items[next], items[index]];
  return { ...draft, items };
}
export function removePhoto(draft: PhotoDraft, id: string): PhotoDraft {
  const index = draft.items.findIndex((x) => x.assetId === id);
  if (index < 0) return draft;
  const items = draft.items.filter((x) => x.assetId !== id);
  return {
    ...draft,
    items,
    representativeAssetId:
      draft.representativeAssetId === id
        ? (items[Math.min(index, items.length - 1)]?.assetId ?? null)
        : draft.representativeAssetId,
  };
}
export function setPhotoEvidence(draft: PhotoDraft, id: string, text: string): PhotoDraft {
  if (text.length > 500 || /[\x00-\x1f\x7f]/.test(text))
    throw new Error('사용권 근거를 500자 이내 한 줄로 입력해 주세요.');
  return {
    ...draft,
    items: draft.items.map((x) => (x.assetId === id ? { ...x, rightsEvidence: text } : x)),
  };
}
function sameItems(
  a: readonly { assetId: string; rightsEvidence: string | null }[],
  b: readonly { assetId: string; rightsEvidence: string | null }[],
) {
  return (
    JSON.stringify(a.map((x) => [x.assetId, x.rightsEvidence || null])) ===
    JSON.stringify(b.map((x) => [x.assetId, x.rightsEvidence || null]))
  );
}
export function hasDraftChanges(draft: PhotoDraft): boolean {
  return (
    draft.representativeAssetId !== draft.base.representativeAssetId ||
    !sameItems(draft.items, draft.base.items)
  );
}
export function buildReplaceRequest(draft: PhotoDraft, id: string, reason: string): ReplaceRequest {
  if (!isUuid(id) || !reason.trim() || reason.length > 500 || /[\x00-\x1f\x7f]/.test(reason))
    throw new Error('변경 사유를 500자 이내 한 줄로 입력해 주세요.');
  if (
    draft.items.length > MAX_PHOTOS ||
    (draft.items.length > 0
      ? !draft.items.some((x) => x.assetId === draft.representativeAssetId)
      : draft.representativeAssetId !== null)
  )
    throw new Error('대표사진을 확인해 주세요.');
  return {
    clientRequestId: id,
    expectedTargetVersion: draft.base.targetVersion,
    expectedPhotoRevision: draft.base.photoRevision,
    orderedItems: draft.items.map((x) => ({
      assetId: x.assetId,
      rightsEvidence: x.rightsEvidence || null,
    })),
    representativeAssetId: draft.representativeAssetId,
    reason,
  };
}
