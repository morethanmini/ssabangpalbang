/**
 * 음성 분배 검토(FE-007) 화면의 상태 계산. React·네트워크와 분리해 node:test로 검증합니다.
 *
 * - 제안 문장 하나가 초안 하나입니다. 미분류는 항목 없이(checklistItemId=null) 시작합니다.
 * - 합치기: 다음 초안을 뒤에 붙이고 출처 범위를 함께 가집니다.
 * - 나누기: 합친 초안을 원래 문장들로 되돌립니다(고친 글은 원래 문장으로 돌아갑니다).
 * - 내용이 바뀐 초안은 새 clientRequestId를 받습니다. 바뀌지 않은 초안은 키를 유지해
 *   반영 재시도가 서버에서 중복 없이 처리됩니다.
 */

export interface VoiceSourceRange {
  seq: number;
  charStart: number;
  charEnd: number;
  /** 나누기에서 되돌릴 원래 문장. */
  text: string;
  startMs: number | null;
}

export interface VoiceDraft {
  key: string;
  clientRequestId: string;
  checklistItemId: number | null;
  text: string;
  sources: VoiceSourceRange[];
  suggestedItemIds: number[];
}

export interface SuggestionSpanInput {
  seq: number;
  charStart: number;
  charEnd: number;
  text: string;
  startMs: number | null;
  status: 'SUGGESTED' | 'UNCLASSIFIED';
  candidates: { checklistItemId: number }[];
}

export type NewId = () => string;

export function draftsFromSuggestion(spans: SuggestionSpanInput[], newId: NewId): VoiceDraft[] {
  return spans
    .filter((span) => span.text.trim().length > 0)
    .map((span) => {
      const suggestedItemIds = span.status === 'SUGGESTED'
        ? span.candidates.map((candidate) => candidate.checklistItemId)
        : [];
      return {
        key: newId(),
        clientRequestId: newId(),
        checklistItemId: suggestedItemIds[0] ?? null,
        text: span.text.trim(),
        sources: [
          {
            seq: span.seq,
            charStart: span.charStart,
            charEnd: span.charEnd,
            text: span.text.trim(),
            startMs: span.startMs,
          },
        ],
        suggestedItemIds,
      };
    });
}

export function assignItem(
  drafts: VoiceDraft[],
  key: string,
  checklistItemId: number | null,
  newId: NewId,
): VoiceDraft[] {
  return drafts.map((draft) =>
    draft.key === key && draft.checklistItemId !== checklistItemId
      ? { ...draft, checklistItemId, clientRequestId: newId() }
      : draft,
  );
}

export function editText(drafts: VoiceDraft[], key: string, text: string, newId: NewId): VoiceDraft[] {
  return drafts.map((draft) =>
    draft.key === key && draft.text !== text ? { ...draft, text, clientRequestId: newId() } : draft,
  );
}

export function canMergeWithNext(drafts: VoiceDraft[], key: string): boolean {
  const index = drafts.findIndex((draft) => draft.key === key);
  return index >= 0 && index < drafts.length - 1;
}

export function mergeWithNext(drafts: VoiceDraft[], key: string, newId: NewId): VoiceDraft[] {
  const index = drafts.findIndex((draft) => draft.key === key);
  const first = drafts[index];
  const second = drafts[index + 1];
  if (first === undefined || second === undefined) return drafts;
  const merged: VoiceDraft = {
    key: first.key,
    clientRequestId: newId(),
    checklistItemId: first.checklistItemId ?? second.checklistItemId,
    text: `${first.text} ${second.text}`.trim(),
    sources: [...first.sources, ...second.sources],
    suggestedItemIds: unique([...first.suggestedItemIds, ...second.suggestedItemIds]),
  };
  return [...drafts.slice(0, index), merged, ...drafts.slice(index + 2)];
}

export function canSplit(draft: VoiceDraft): boolean {
  return draft.sources.length > 1;
}

export function split(drafts: VoiceDraft[], key: string, newId: NewId): VoiceDraft[] {
  const index = drafts.findIndex((draft) => draft.key === key);
  const draft = drafts[index];
  if (draft === undefined || !canSplit(draft)) return drafts;
  const pieces = draft.sources.map((source, position) => ({
    key: position === 0 ? draft.key : newId(),
    clientRequestId: newId(),
    checklistItemId: draft.checklistItemId,
    text: source.text,
    sources: [source],
    suggestedItemIds: draft.suggestedItemIds,
  }));
  return [...drafts.slice(0, index), ...pieces, ...drafts.slice(index + 1)];
}

export const MAX_TEXT_LENGTH = 2000;

export interface ApplyPlan {
  entries: {
    clientRequestId: string;
    checklistItemId: number;
    textContent: string;
    sources: { seq: number; charStart: number; charEnd: number }[];
  }[];
  unassignedCount: number;
  /** 2000자를 넘거나 비어 있어 반영할 수 없는 초안. */
  invalidKeys: string[];
}

/** 항목을 고른 초안만 반영합니다. 항목 없는 문장은 미분류로 남고 기록이 되지 않습니다. */
export function buildApplyPlan(drafts: VoiceDraft[]): ApplyPlan {
  const entries: ApplyPlan['entries'] = [];
  const invalidKeys: string[] = [];
  let unassignedCount = 0;
  for (const draft of drafts) {
    if (draft.checklistItemId === null) {
      unassignedCount += 1;
      continue;
    }
    const text = draft.text.trim();
    if (text.length === 0 || text.length > MAX_TEXT_LENGTH) {
      invalidKeys.push(draft.key);
      continue;
    }
    entries.push({
      clientRequestId: draft.clientRequestId,
      checklistItemId: draft.checklistItemId,
      textContent: text,
      sources: draft.sources.map(({ seq, charStart, charEnd }) => ({ seq, charStart, charEnd })),
    });
  }
  return { entries, unassignedCount, invalidKeys };
}

export function formatOffset(ms: number | null): string | null {
  if (ms === null) return null;
  const totalSeconds = Math.floor(ms / 1000);
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = String(totalSeconds % 60).padStart(2, '0');
  return `${minutes}:${seconds}`;
}

function unique(values: number[]): number[] {
  return [...new Set(values)];
}
