import { describe, expect, it } from 'vitest';
import {
  addReadyPhoto,
  buildReplaceRequest,
  createPhotoDraft,
  hasDraftChanges,
  movePhoto,
  removePhoto,
  selectRepresentative,
  setPhotoEvidence,
} from './photoDraft';
import type { AssetResponse, PhotoSet } from './types';
const a = '11111111-1111-4111-8111-111111111111',
  b = '22222222-2222-4222-8222-222222222222';
const empty: PhotoSet = {
  targetVersion: 3,
  detailsRevision: 2,
  photoRevision: 0,
  representativeAssetId: null,
  items: [],
};
const ready = (id: string): AssetResponse => ({
  assetId: id,
  state: 'READY',
  previewPath: '/ignored',
  contentType: 'image/png',
  sizeBytes: 100,
  width: 32,
  height: 16,
});
describe('BM photo draft', () => {
  it('selects the first representative and never mutates the original snapshot', () => {
    const draft = createPhotoDraft(empty),
      one = addReadyPhoto(draft, ready(a)),
      two = addReadyPhoto(one, ready(b));
    expect(draft.items).toEqual([]);
    expect(two.representativeAssetId).toBe(a);
    expect(two.items.map((x) => x.assetId)).toEqual([a, b]);
    expect(hasDraftChanges(two)).toBe(true);
  });
  it('preserves the selected representative while reordering and chooses a neighbour on removal', () => {
    const draft = addReadyPhoto(addReadyPhoto(createPhotoDraft(empty), ready(a)), ready(b));
    const selected = selectRepresentative(draft, b),
      moved = movePhoto(selected, b, -1);
    expect(moved.items.map((x) => x.assetId)).toEqual([b, a]);
    expect(moved.representativeAssetId).toBe(b);
    const removed = removePhoto(moved, b);
    expect(removed.representativeAssetId).toBe(a);
    expect(removePhoto(removed, a).representativeAssetId).toBeNull();
    expect(draft.items.map((x) => x.assetId)).toEqual([a, b]);
  });
  it('rejects a 21st photo and a non-READY result rather than silently applying them', () => {
    let draft = createPhotoDraft(empty);
    for (let i = 0; i < 20; i++)
      draft = addReadyPhoto(draft, ready(`00000000-0000-4000-8000-${String(i).padStart(12, '0')}`));
    expect(() => addReadyPhoto(draft, ready(b))).toThrow();
    expect(() =>
      addReadyPhoto(createPhotoDraft(empty), { ...ready(a), state: 'VERIFYING' }),
    ).toThrow();
    expect(() => addReadyPhoto(draft, ready(draft.items[0].assetId))).toThrow();
  });
  it('sends the saved versions, exact order, cover and edited rights evidence', () => {
    const draft = setPhotoEvidence(
      addReadyPhoto(createPhotoDraft(empty), ready(a)),
      a,
      '계약 첨부 3',
    );
    expect(buildReplaceRequest(draft, b, '사진 추가')).toEqual({
      clientRequestId: b,
      expectedTargetVersion: 3,
      expectedPhotoRevision: 0,
      orderedItems: [{ assetId: a, rightsEvidence: '계약 첨부 3' }],
      representativeAssetId: a,
      reason: '사진 추가',
    });
    expect(() => setPhotoEvidence(draft, a, 'x'.repeat(501))).toThrow();
    expect(() => selectRepresentative(draft, b)).toThrow();
    expect(() => buildReplaceRequest(draft, b, ' ')).toThrow();
  });
  it('treats a round-trip of missing evidence as unchanged and uses the new server versions after apply', () => {
    const saved: PhotoSet = {
      ...empty,
      targetVersion: 4,
      photoRevision: 1,
      representativeAssetId: a,
      items: [{ ...ready(a), rightsEvidence: null }],
    };
    const draft = createPhotoDraft(saved);
    expect(hasDraftChanges(draft)).toBe(false);
    expect(buildReplaceRequest(draft, b, '확인').expectedTargetVersion).toBe(4);
    expect(buildReplaceRequest(draft, b, '확인').orderedItems[0].rightsEvidence).toBeNull();
  });
});
