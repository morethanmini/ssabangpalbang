import assert from 'node:assert/strict';
import { Buffer } from 'node:buffer';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import * as ts from 'typescript';

const source = await readFile(new URL('./transactionQuery.ts', import.meta.url), 'utf8');
const { outputText } = ts.transpileModule(source, {
  compilerOptions: {
    module: ts.ModuleKind.ESNext,
    target: ts.ScriptTarget.ES2022,
  },
});
const {
  buildAreaChips,
  formatChatbotConditionLabel,
  formatExactArea,
  periodToParams,
  resolveTransactionListState,
} =
  await import(`data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`);

test('전체 기간은 날짜 파라미터를 보내지 않는다', () => {
  assert.deepEqual(periodToParams('ALL', new Date(2026, 9, 22)), {});
});

test('최근 1년·3년은 양 끝 포함 기준으로 1년(3년) 전 다음 날부터이며 toDate는 서버에 맡긴다', () => {
  assert.deepEqual(periodToParams('ONE_YEAR', new Date(2026, 9, 22)), {
    fromDate: '2025-10-23',
  });
  assert.deepEqual(periodToParams('THREE_YEARS', new Date(2026, 0, 1)), {
    fromDate: '2023-01-02',
  });
});

test('윤일에서 1년 전은 2월 말일 다음 날인 3월 1일부터다', () => {
  assert.deepEqual(periodToParams('ONE_YEAR', new Date(2028, 1, 29)), {
    fromDate: '2027-03-01',
  });
});

test('월말에서 1년 전 다음 날은 다음 달 1일이다', () => {
  assert.deepEqual(periodToParams('ONE_YEAR', new Date(2026, 11, 31)), {
    fromDate: '2026-01-01',
  });
});

test('면적 칩은 최신 거래 면적과 조회 결과를 합쳐 중복 없이 오름차순이다', () => {
  assert.deepEqual(
    buildAreaChips(84.8, [59.97, 84.8, null, 84.80000001, 114.5]),
    [59.97, 84.8, 114.5],
  );
});

test('면적 칩은 null·0 이하·숫자가 아닌 값을 버린다', () => {
  assert.deepEqual(buildAreaChips(null, [0, -3, Number.NaN, null]), []);
  assert.deepEqual(buildAreaChips(undefined, [59.9]), [59.9]);
});

test('목록 상태는 로딩 → 오류 → 빈 결과 → 목록 순으로 정한다', () => {
  assert.equal(
    resolveTransactionListState({ isError: false, isPending: true, itemCount: 0 }),
    'loading',
  );
  assert.equal(
    resolveTransactionListState({ isError: true, isPending: false, itemCount: 3 }),
    'error',
  );
  assert.equal(
    resolveTransactionListState({ isError: false, isPending: false, itemCount: 0 }),
    'empty',
  );
  assert.equal(
    resolveTransactionListState({ isError: false, isPending: false, itemCount: 2 }),
    'ready',
  );
});

test('0.1㎡ 안쪽으로 붙은 면적은 칩 하나로 합치고 최신 거래 면적을 대표로 쓴다', () => {
  assert.deepEqual(buildAreaChips(84.8, [84.79, 84.8, 84.85]), [84.8]);
  assert.deepEqual(buildAreaChips(null, [84.79, 84.8]), [84.79]);
});

test('0.1㎡ 이상 떨어진 면적은 별도 칩으로 둔다', () => {
  assert.deepEqual(buildAreaChips(null, [84.6, 84.9, 84.4]), [84.4, 84.6, 84.9]);
});

test('면적 표기는 소수 둘째 자리까지 보이고 끝의 0은 뗀다', () => {
  assert.equal(formatExactArea(84.8), '84.8㎡');
  assert.equal(formatExactArea(59.97), '59.97㎡');
  assert.equal(formatExactArea(85), '85㎡');
  assert.equal(formatExactArea(114.5), '114.5㎡');
});

test('챗봇 조건 칩은 답변과 같은 면적·시작일을 보여 준다', () => {
  assert.equal(
    formatChatbotConditionLabel({ exclusiveArea: 84.97, fromDate: '2026-04-30' }),
    '챗봇 조건 · 84.97㎡ · 2026-04-30~',
  );
  assert.equal(
    formatChatbotConditionLabel({ exclusiveArea: null, fromDate: '2025-10-30' }),
    '챗봇 조건 · 전체 면적 · 2025-10-30~',
  );
});
