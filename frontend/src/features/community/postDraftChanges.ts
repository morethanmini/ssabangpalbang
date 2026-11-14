export type PostDraftValues = {
  category: string | null;
  title: string;
  body: string;
  apartmentId?: number;
  photoIds: readonly (number | null)[];
};

export const EMPTY_POST_DRAFT: PostDraftValues = { category: null, title: '', body: '', photoIds: [] };

export function hasPostDraftChanges(initial: PostDraftValues, current: PostDraftValues): boolean {
  return initial.category !== current.category || initial.title !== current.title ||
    initial.body !== current.body || initial.apartmentId !== current.apartmentId ||
    initial.photoIds.length !== current.photoIds.length ||
    current.photoIds.some((id, i) => id !== initial.photoIds[i]);
}
