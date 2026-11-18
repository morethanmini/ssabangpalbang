import assert from 'node:assert/strict';
import { Buffer } from 'node:buffer';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import * as ts from 'typescript';

const source = await readFile(new URL('./photoDraftModel.ts', import.meta.url), 'utf8');
const { outputText } = ts.transpileModule(source, {
  compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022 },
});
const {
  addManualCard,
  analysisNotice,
  applyKeyFor,
  buildPhotoDraftApply,
  cardsFromSuggestions,
  mergeCards,
  removeCard,
  resolveCatalogEntries,
  shouldPollDraft,
  ANALYSIS_POLL_MAX,
  updateCard,
} = await import(`data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`);

const suggestion = (id, itemId, uncertainty = 'LOW') => ({
  observationId: id,
  checklistItemId: itemId,
  observationText: `관찰 ${id}`,
  reason: '이유',
  uncertainty,
});

test('추천 카드는 처음에 모두 고르지 않은 상태이고 추가 확인이 필요한 추천은 완료를 켜지 않는다', () => {
  const cards = cardsFromSuggestions([suggestion('o1', 1), suggestion('o2', 2, 'HIGH'), suggestion('o3', 1)]);

  assert.equal(cards.length, 2);
  assert.ok(cards.every((card) => !card.selected));
  assert.equal(cards[0].complete, true);
  assert.equal(cards[1].complete, false);
  assert.deepEqual(buildPhotoDraftApply(cards).entries, []);
});

test('3개 추천 중 2개를 고치고 고르면 그 2개만 적용 요청에 들어간다', () => {
  let cards = cardsFromSuggestions([suggestion('o1', 1), suggestion('o2', 2), suggestion('o3', 3)]);
  cards = updateCard(cards, 1, { selected: true, text: '  고친 관찰  ' });
  cards = updateCard(cards, 3, { selected: true, complete: false });

  assert.deepEqual(buildPhotoDraftApply(cards).entries, [
    { checklistItemId: 1, observationText: '고친 관찰', observationId: 'o1', complete: true },
    { checklistItemId: 3, observationText: '관찰 o3', observationId: 'o3', complete: false },
  ]);
});

test('직접 고른 항목은 관찰 ID 없이 들어가고 빈 관찰문은 적용하지 않는다', () => {
  let cards = addManualCard([], 7);
  assert.deepEqual(buildPhotoDraftApply(cards), { entries: [], catalogEntries: [], invalidItemIds: [7] });

  cards = updateCard(cards, 7, { text: '직접 쓴 관찰' });
  assert.deepEqual(buildPhotoDraftApply(cards).entries, [
    { checklistItemId: 7, observationText: '직접 쓴 관찰', observationId: null, complete: true },
  ]);

  assert.equal(removeCard(cards, 7).length, 0);
});

test('추천 카드를 다시 더하면 새 카드 없이 고른 상태로 바뀌고 빼면 추천은 남는다', () => {
  let cards = cardsFromSuggestions([suggestion('o1', 1)]);
  cards = addManualCard(cards, 1);
  assert.equal(cards.length, 1);
  assert.equal(cards[0].selected, true);

  cards = removeCard(cards, 1);
  assert.equal(cards.length, 1);
  assert.equal(cards[0].selected, false);
});

test('2000자를 넘는 관찰문은 적용하지 않는다', () => {
  const cards = updateCard(addManualCard([], 1), 1, { text: '가'.repeat(2001) });
  assert.deepEqual(buildPhotoDraftApply(cards).invalidItemIds, [1]);
});

test('같은 내용은 같은 적용 키를 쓰고 내용이 바뀌면 새 키를 쓴다', () => {
  let n = 0;
  const newKey = () => `k${++n}`;
  const entries = [{ checklistItemId: 2, observationText: 'a', observationId: null, complete: true }];

  const first = applyKeyFor(entries, null, newKey);
  const retry = applyKeyFor([...entries], first, newKey);
  const changed = applyKeyFor([{ ...entries[0], complete: false }], first, newKey);

  assert.equal(first.key, 'k1');
  assert.equal(retry.key, 'k1');
  assert.equal(changed.key, 'k2');
});

test('분석 실패와 추천 없음은 성공처럼 말하지 않는다', () => {
  assert.match(analysisNotice('FAILED', 0), /실패/);
  assert.match(analysisNotice('NOT_RUN', 0), /직접 골라/);
  assert.match(analysisNotice('SUCCEEDED', 0), /추천 항목이 없어요/);
  assert.match(analysisNotice('SUCCEEDED', 2), /참고용/);
});

test('다시 불러와도 직접 더한 카드와 고친 추천 문장은 남고 사라진 추천은 빠진다', () => {
  let previous = cardsFromSuggestions([suggestion('o1', 1), suggestion('o2', 2)]);
  previous = updateCard(previous, 1, { selected: true, text: '고친 문장', complete: false });
  previous = updateCard(addManualCard(previous, 9), 9, { text: '직접' });

  const merged = mergeCards(previous, cardsFromSuggestions([suggestion('o1', 1), suggestion('o3', 3)]));

  assert.deepEqual(merged.map((card) => card.checklistItemId), [1, 3, 9]);
  assert.equal(merged[0].text, '고친 문장');
  assert.equal(merged[0].selected, true);
  assert.equal(merged[0].complete, false);
  assert.equal(merged[1].selected, false);
  assert.equal(merged[2].text, '직접');
});

test('적용 키는 항목 순서가 달라도 같고 추천을 빼도 카드는 남는다', () => {
  const a = { checklistItemId: 1, observationText: 'a', observationId: null, complete: true };
  const b = { checklistItemId: 2, observationText: 'b', observationId: 'o2', complete: false };
  const first = applyKeyFor([a, b], null, () => 'k1');
  assert.equal(applyKeyFor([b, a], first, () => 'k2').key, 'k1');

  const cards = removeCard(cardsFromSuggestions([suggestion('o1', 1)]), 1);
  assert.equal(cards.length, 1);
  assert.equal(cards[0].selected, false);
});

test('관찰문은 앞뒤 공백을 빼고 2000자까지 받는다', () => {
  const cards = updateCard(addManualCard([], 1), 1, { text: ` ${'가'.repeat(2000)} ` });
  const plan = buildPhotoDraftApply(cards);
  assert.equal(plan.invalidItemIds.length, 0);
  assert.equal(plan.entries[0].observationText.length, 2000);
});

test('분석 중과 폴백도 사실대로 안내한다', () => {
  assert.match(analysisNotice('RUNNING', 0), /살펴보고/);
  assert.match(analysisNotice('FALLBACK', 1), /정확하지 않을 수/);
});

test('분석 중일 때만, 정해진 횟수까지 다시 조회한다', () => {
  assert.equal(shouldPollDraft('ANALYZING', 0), true);
  assert.equal(shouldPollDraft('ANALYZING', ANALYSIS_POLL_MAX), false);
  assert.equal(shouldPollDraft('READY', 0), false);
  assert.equal(shouldPollDraft('APPLIED', 0), false);
});

const catalogSuggestion = (id, itemCode, title = `목록 ${itemCode}`) => ({
  observationId: id,
  inChecklist: false,
  checklistItemId: null,
  itemCode,
  itemCategory: '교통 접근',
  itemTitle: title,
  observationText: `관찰 ${id}`,
  reason: '이유',
  uncertainty: 'MEDIUM',
});

test('전체 목록 추천은 코드로 카드를 만들고 고르면 추가할 항목으로 따로 모은다', () => {
  let cards = cardsFromSuggestions([suggestion('o1', 1), catalogSuggestion('o2', 'TRN_002'), catalogSuggestion('o3', 'TRN_002')]);
  assert.equal(cards.length, 2);
  assert.equal(cards[1].checklistItemId, null);
  assert.equal(cards[1].itemTitle, '목록 TRN_002');
  assert.equal(cards[1].selected, false);

  cards = updateCard(cards, 'code:TRN_002', { selected: true, text: '  고친 문장 ' });
  const plan = buildPhotoDraftApply(cards);
  assert.deepEqual(plan.entries, []);
  assert.deepEqual(plan.catalogEntries, [
    { itemCode: 'TRN_002', observationText: '고친 문장', observationId: 'o2', complete: true },
  ]);
});

test('추가해 받은 ID로 적용 항목을 완성하고 이미 고른 내 항목과 겹치면 하나만 남긴다', () => {
  const plan = {
    entries: [{ checklistItemId: 5, observationText: 'a', observationId: 'o1', complete: true }],
    catalogEntries: [
      { itemCode: 'TRN_002', observationText: 'b', observationId: 'o2', complete: false },
      { itemCode: 'TRN_003', observationText: 'c', observationId: 'o3', complete: true },
    ],
  };
  const entries = resolveCatalogEntries(plan, new Map([['TRN_002', 40], ['TRN_003', 5]]));
  assert.deepEqual(entries, [
    { checklistItemId: 5, observationText: 'a', observationId: 'o1', complete: true },
    { checklistItemId: 40, observationText: 'b', observationId: 'o2', complete: false },
  ]);
  assert.throws(() => resolveCatalogEntries(plan, new Map()), /추가하지 못한/);
});

test('목록 추천 카드는 빈 관찰문이면 코드 키로 알리고 빼도 추천은 남는다', () => {
  let cards = cardsFromSuggestions([catalogSuggestion('o2', 'TRN_002')]);
  cards = updateCard(cards, 'code:TRN_002', { selected: true, text: ' ' });
  assert.deepEqual(buildPhotoDraftApply(cards).invalidItemIds, ['code:TRN_002']);

  cards = removeCard(cards, 'code:TRN_002');
  assert.equal(cards.length, 1);
  assert.equal(cards[0].selected, false);
});

test('다시 불러와도 고친 목록 추천 카드는 이어받는다', () => {
  const previous = updateCard(cardsFromSuggestions([catalogSuggestion('o2', 'TRN_002')]), 'code:TRN_002', {
    selected: true,
    text: '고친 목록 문장',
  });
  const merged = mergeCards(previous, cardsFromSuggestions([catalogSuggestion('o2', 'TRN_002')]));
  assert.equal(merged.length, 1);
  assert.equal(merged[0].text, '고친 목록 문장');
  assert.equal(merged[0].selected, true);
});

test('예전 서버 응답(inChecklist 없음)은 내 항목 추천으로 본다', () => {
  const cards = cardsFromSuggestions([suggestion('o1', 3)]);
  assert.equal(cards[0].checklistItemId, 3);
  assert.equal(cards[0].itemCode, null);
});
