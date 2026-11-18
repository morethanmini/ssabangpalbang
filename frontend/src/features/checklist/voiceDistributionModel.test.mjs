import assert from 'node:assert/strict';
import { Buffer } from 'node:buffer';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import * as ts from 'typescript';

const modelSource = await readFile(new URL('./voiceDistributionModel.ts', import.meta.url), 'utf8');
const { outputText: modelJavaScript } = ts.transpileModule(modelSource, {
  compilerOptions: {
    module: ts.ModuleKind.ESNext,
    target: ts.ScriptTarget.ES2022,
  },
});
const model = await import(
  `data:text/javascript;base64,${Buffer.from(modelJavaScript).toString('base64')}`
);
const {
  assignItem,
  buildApplyPlan,
  canMergeWithNext,
  canSplit,
  draftsFromSuggestion,
  editText,
  formatOffset,
  mergeWithNext,
  split,
} = model;

function idFactory() {
  let next = 0;
  return () => `id-${(next += 1)}`;
}

function spans() {
  return [
    {
      seq: 0,
      charStart: 0,
      charEnd: 13,
      text: '놀이터 바닥이 푹신해요.',
      startMs: 0,
      status: 'SUGGESTED',
      candidates: [{ checklistItemId: 501 }, { checklistItemId: 503 }],
    },
    {
      seq: 0,
      charStart: 14,
      charEnd: 22,
      text: '날씨가 좋아요.',
      startMs: 2500,
      status: 'UNCLASSIFIED',
      candidates: [],
    },
    {
      seq: 1,
      charStart: 0,
      charEnd: 12,
      text: '주차장 입구가 좁아요.',
      startMs: 4000,
      status: 'SUGGESTED',
      candidates: [{ checklistItemId: 502 }],
    },
  ];
}

test('제안 문장마다 초안을 만들고 미분류는 항목 없이 시작한다', () => {
  const drafts = draftsFromSuggestion(spans(), idFactory());

  assert.equal(drafts.length, 3);
  assert.equal(drafts[0].checklistItemId, 501);
  assert.deepEqual(drafts[0].suggestedItemIds, [501, 503]);
  assert.equal(drafts[1].checklistItemId, null);
  assert.deepEqual(drafts[1].sources, [
    { seq: 0, charStart: 14, charEnd: 22, text: '날씨가 좋아요.', startMs: 2500 },
  ]);
});

test('항목이 정해진 초안만 반영하고 미분류 수를 센다', () => {
  const plan = buildApplyPlan(draftsFromSuggestion(spans(), idFactory()));

  assert.equal(plan.unassignedCount, 1);
  assert.deepEqual(
    plan.entries.map((entry) => [entry.checklistItemId, entry.textContent, entry.sources]),
    [
      [501, '놀이터 바닥이 푹신해요.', [{ seq: 0, charStart: 0, charEnd: 13 }]],
      [502, '주차장 입구가 좁아요.', [{ seq: 1, charStart: 0, charEnd: 12 }]],
    ],
  );
});

test('미분류를 직접 배치하면 반영 대상이 되고 새 키를 받는다', () => {
  const newId = idFactory();
  const drafts = draftsFromSuggestion(spans(), newId);
  const before = drafts[1].clientRequestId;

  const assigned = assignItem(drafts, drafts[1].key, 503, newId);

  assert.equal(assigned[1].checklistItemId, 503);
  assert.notEqual(assigned[1].clientRequestId, before);
  assert.equal(assigned[0].clientRequestId, drafts[0].clientRequestId);
  assert.equal(buildApplyPlan(assigned).entries.length, 3);
});

test('바뀌지 않은 초안은 같은 키를 유지해 재시도가 중복되지 않는다', () => {
  const newId = idFactory();
  const drafts = draftsFromSuggestion(spans(), newId);

  const same = editText(assignItem(drafts, drafts[0].key, 501, newId), drafts[0].key, drafts[0].text, newId);

  assert.equal(same[0].clientRequestId, drafts[0].clientRequestId);
  const edited = editText(drafts, drafts[0].key, '바닥이 푹신함', newId);
  assert.notEqual(edited[0].clientRequestId, drafts[0].clientRequestId);
  assert.equal(edited[0].text, '바닥이 푹신함');
});

test('합치면 출처 범위를 모두 가지고 나누면 원래 문장으로 돌아간다', () => {
  const newId = idFactory();
  const drafts = draftsFromSuggestion(spans(), newId);

  assert.equal(canMergeWithNext(drafts, drafts[2].key), false);
  const merged = mergeWithNext(drafts, drafts[1].key, newId);
  assert.equal(merged.length, 2);
  assert.equal(merged[1].text, '날씨가 좋아요. 주차장 입구가 좁아요.');
  assert.equal(merged[1].checklistItemId, 502);
  assert.equal(merged[1].sources.length, 2);
  assert.equal(canSplit(merged[1]), true);
  assert.equal(canSplit(merged[0]), false);

  const restored = split(editText(merged, merged[1].key, '고친 문장', newId), merged[1].key, newId);
  assert.deepEqual(restored.map((draft) => draft.text), [
    '놀이터 바닥이 푹신해요.',
    '날씨가 좋아요.',
    '주차장 입구가 좁아요.',
  ]);
  assert.equal(new Set(restored.map((draft) => draft.key)).size, 3);
  assert.equal(new Set(restored.map((draft) => draft.clientRequestId)).size, 3);
});

test('비었거나 2000자를 넘는 초안은 반영하지 않고 알려준다', () => {
  const newId = idFactory();
  const drafts = draftsFromSuggestion(spans(), newId);
  const blank = editText(drafts, drafts[0].key, '   ', newId);
  const long = editText(blank, drafts[2].key, '가'.repeat(2001), newId);

  const plan = buildApplyPlan(long);

  assert.deepEqual(plan.invalidKeys, [drafts[0].key, drafts[2].key]);
  assert.equal(plan.entries.length, 0);
});

test('녹음 위치를 분:초로 보여주고 시각이 없으면 null', () => {
  assert.equal(formatOffset(65_400), '1:05');
  assert.equal(formatOffset(null), null);
});
