/**
 * 사진 한 장 여러 항목 기록(FE-006) 검토 화면의 상태 계산.
 *
 * - 처음에는 아무 항목도 고르지 않은 상태입니다. 적용 전에는 기록·체크가 바뀌지 않습니다.
 * - 추천 카드는 관찰문을 미리 채웁니다. 추가 확인이 필요한 추천(불확실성 HIGH)은 완료를 기본으로 켜지 않습니다.
 * - 직접 고른 항목도 카드로 더할 수 있습니다. 새 항목을 만들지는 않습니다.
 * - 같은 내용으로 다시 적용하면 같은 키를 써서 서버가 중복 없이 처음 결과를 돌려줍니다.
 */

export const OBSERVATION_MAX_LENGTH = 2000;

export interface PhotoDraftSuggestionInput {
  observationId: string;
  checklistItemId: number;
  observationText: string;
  reason: string | null;
  uncertainty: 'LOW' | 'MEDIUM' | 'HIGH';
}

export interface PhotoDraftCard {
  checklistItemId: number;
  /** 추천에서 왔으면 그 관찰 ID. 직접 더한 카드는 null. */
  observationId: string | null;
  reason: string | null;
  uncertainty: 'LOW' | 'MEDIUM' | 'HIGH' | null;
  text: string;
  selected: boolean;
  complete: boolean;
}

export interface PhotoDraftApplyPlan {
  entries: { checklistItemId: number; observationText: string; observationId: string | null; complete: boolean }[];
  /** 고른 카드 중 관찰문이 비었거나 너무 긴 항목. */
  invalidItemIds: number[];
}

export function cardsFromSuggestions(suggestions: PhotoDraftSuggestionInput[]): PhotoDraftCard[] {
  const seen = new Set<number>();
  const cards: PhotoDraftCard[] = [];
  for (const suggestion of suggestions) {
    if (seen.has(suggestion.checklistItemId)) continue;
    seen.add(suggestion.checklistItemId);
    cards.push({
      checklistItemId: suggestion.checklistItemId,
      observationId: suggestion.observationId,
      reason: suggestion.reason,
      uncertainty: suggestion.uncertainty,
      text: suggestion.observationText,
      selected: false,
      complete: suggestion.uncertainty !== 'HIGH',
    });
  }
  return cards;
}

/**
 * 초안을 다시 불러올 때(추천이 바뀐 경우) 사용자가 고친 것을 지키며 합칩니다.
 * 직접 더한 카드는 그대로 두고, 같은 관찰 ID의 추천은 고친 문장·선택·완료를 이어받습니다.
 * 사라진 추천은 뺍니다.
 */
export function mergeCards(previous: PhotoDraftCard[], fresh: PhotoDraftCard[]): PhotoDraftCard[] {
  const previousByObservation = new Map(
    previous.filter((card) => card.observationId !== null).map((card) => [card.observationId, card]),
  );
  const merged = fresh.map((card) => {
    const old = previousByObservation.get(card.observationId);
    return old ? { ...card, text: old.text, selected: old.selected, complete: old.complete } : card;
  });
  const freshItemIds = new Set(merged.map((card) => card.checklistItemId));
  const manual = previous.filter(
    (card) => card.observationId === null && !freshItemIds.has(card.checklistItemId),
  );
  return [...merged, ...manual];
}

/** 직접 고른 항목을 카드로 더합니다. 이미 카드가 있으면 그 카드를 고른 상태로만 바꿉니다. */
export function addManualCard(cards: PhotoDraftCard[], checklistItemId: number): PhotoDraftCard[] {
  if (cards.some((card) => card.checklistItemId === checklistItemId)) {
    return updateCard(cards, checklistItemId, { selected: true });
  }
  return [
    ...cards,
    {
      checklistItemId,
      observationId: null,
      reason: null,
      uncertainty: null,
      text: '',
      selected: true,
      complete: true,
    },
  ];
}

/** 직접 더한 카드는 지우고, 추천 카드는 고르지 않은 상태로 둡니다. */
export function removeCard(cards: PhotoDraftCard[], checklistItemId: number): PhotoDraftCard[] {
  return cards
    .filter((card) => !(card.checklistItemId === checklistItemId && card.observationId === null))
    .map((card) => (card.checklistItemId === checklistItemId ? { ...card, selected: false } : card));
}

export function updateCard(
  cards: PhotoDraftCard[],
  checklistItemId: number,
  patch: Partial<Pick<PhotoDraftCard, 'text' | 'selected' | 'complete'>>,
): PhotoDraftCard[] {
  return cards.map((card) => (card.checklistItemId === checklistItemId ? { ...card, ...patch } : card));
}

export function buildPhotoDraftApply(cards: PhotoDraftCard[]): PhotoDraftApplyPlan {
  const entries: PhotoDraftApplyPlan['entries'] = [];
  const invalidItemIds: number[] = [];
  for (const card of cards) {
    if (!card.selected) continue;
    const text = card.text.trim();
    if (text.length === 0 || text.length > OBSERVATION_MAX_LENGTH) {
      invalidItemIds.push(card.checklistItemId);
      continue;
    }
    entries.push({
      checklistItemId: card.checklistItemId,
      observationText: text,
      observationId: card.observationId,
      complete: card.complete,
    });
  }
  return { entries, invalidItemIds };
}

/**
 * 같은 내용이면 지난 적용 키를 다시 씁니다(응답을 못 받고 다시 누른 경우 중복 없이 처음 결과를 받음).
 * 내용이 바뀌었으면 새 키를 씁니다(같은 키에 다른 내용은 서버가 거절함).
 */
export function applyKeyFor(
  entries: PhotoDraftApplyPlan['entries'],
  previous: { key: string; fingerprint: string } | null,
  newKey: () => string,
): { key: string; fingerprint: string } {
  const fingerprint = JSON.stringify(
    [...entries]
      .sort((a, b) => a.checklistItemId - b.checklistItemId)
      .map((entry) => [entry.checklistItemId, entry.observationId, entry.complete, entry.observationText]),
  );
  if (previous !== null && previous.fingerprint === fingerprint) return previous;
  return { key: newKey(), fingerprint };
}

/** 분석 상태 안내. 실패·폴백을 성공처럼 보이지 않게 그대로 알립니다. */
export function analysisNotice(state: string, suggestionCount: number): string {
  switch (state) {
    case 'NOT_RUN':
      return '사진 속 항목 추천은 아직 준비 중이에요. 기록할 항목을 직접 골라 주세요.';
    case 'RUNNING':
      return '사진을 살펴보고 있어요. 기다리지 않고 직접 항목을 골라도 돼요.';
    case 'FAILED':
      return '사진 분석에 실패했어요. 기록할 항목을 직접 골라 주세요.';
    case 'FALLBACK':
      return '사진 분석이 충분하지 않아 추천이 정확하지 않을 수 있어요. 확인한 뒤 골라 주세요.';
    default:
      return suggestionCount > 0
        ? '추천은 참고용이에요. 맞는 항목만 고르고 관찰문을 고쳐 주세요.'
        : '이 사진에 맞는 추천 항목이 없어요. 직접 고르거나 적용하지 않고 닫아 주세요.';
  }
}

/** 분석 중(ANALYZING)인 초안을 다시 조회하는 간격과 최대 횟수(약 2분). 그 뒤에도 직접 고를 수 있습니다. */
export const ANALYSIS_POLL_INTERVAL_MS = 2000;
export const ANALYSIS_POLL_MAX = 60;

export function shouldPollDraft(status: string, pollCount: number): boolean {
  return status === 'ANALYZING' && pollCount < ANALYSIS_POLL_MAX;
}
