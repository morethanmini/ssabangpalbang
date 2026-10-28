import assert from 'node:assert/strict';
import { test } from 'node:test';

import { checklistChipNote, checklistTotalNote } from './checklistCountLabel.ts';

test('1인 스터디는 보조 문구가 없다(총합이 곧 한 사람의 체크 수)', () => {
  assert.equal(checklistTotalNote(9, 1), null);
});

test('여러 명이고 나누어떨어지면 합산이며 1인당은 평균으로만 보여 준다', () => {
  assert.equal(checklistTotalNote(12, 3), '참여자 3명 합산 · 1인당 평균 4개');
});

test('나누어떨어지지 않으면 합산임을 알린다(항목 수가 사람마다 다른 경우)', () => {
  assert.equal(checklistTotalNote(10, 3), '참여자 3명의 체크 항목을 합산한 수예요');
});

test('체크 항목이 없거나 인원 정보가 이상하면 문구를 만들지 않는다', () => {
  assert.equal(checklistTotalNote(0, 3), null);
  assert.equal(checklistTotalNote(6, 0), null);
});

test('칩 안내는 숫자가 순번이 아니라 항목 수임을 말하고 다인일 때 합산을 알린다', () => {
  assert.match(checklistChipNote(1), /항목 수/);
  assert.doesNotMatch(checklistChipNote(1), /합산/);
  assert.match(checklistChipNote(4), /참여자 전원 합산/);
});
