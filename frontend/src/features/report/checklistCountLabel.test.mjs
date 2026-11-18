import assert from 'node:assert/strict';
import { test } from 'node:test';

import { checklistChipNote, checklistTotalNote } from './checklistCountLabel.ts';

const lineText = (line) => line.map((segment) => segment.text).join('');
const emphasized = (line) => line.filter((segment) => segment.emphasis).map((segment) => segment.text);

test('1인 스터디는 보조 문구가 없다(총합이 곧 한 사람의 체크 수)', () => {
  assert.equal(checklistTotalNote(9, 1), null);
});

test('여러 명이고 나누어떨어지면 두 줄로 인원과 1인 평균을 알려 준다', () => {
  const lines = checklistTotalNote(20, 2);
  assert.deepEqual(lines.map(lineText), [
    '2명이 함께 남긴 기록이에요.',
    '한 사람당 평균 10개 항목을 체크했어요.',
  ]);
});

test('나누어떨어지지 않으면 평균 대신 합계로 말한다(항목 수가 사람마다 다른 경우)', () => {
  const lines = checklistTotalNote(10, 3);
  assert.deepEqual(lines.map(lineText), [
    '3명이 함께 남긴 기록이에요.',
    '모두 합쳐 10개 항목을 체크했어요.',
  ]);
  assert.doesNotMatch(lines.map(lineText).join(' '), /평균/);
});

test('인원과 개수만 강조 조각이다', () => {
  assert.deepEqual(checklistTotalNote(12, 3).map(emphasized), [['3명'], ['4개']]);
  assert.deepEqual(checklistTotalNote(7, 2).map(emphasized), [['2명'], ['7개']]);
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
