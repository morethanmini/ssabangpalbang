import assert from 'node:assert/strict';
import { test } from 'node:test';

import { findTransactionLink } from './chatbotTransactionLink.ts';

const transactionSource = (transactionFilter) => ({
  sourceType: 'REAL_ESTATE_TRANSACTION',
  sourceId: null,
  title: '래미안 옥수 리버젠 실거래가',
  url: null,
  transactionFilter,
});

test('실거래 출처의 면적·시작일을 그대로 돌려준다', () => {
  const sources = [transactionSource({ exclusiveArea: 84.97, fromDate: '2026-04-30' })];
  assert.deepEqual(findTransactionLink(sources), { exclusiveArea: 84.97, fromDate: '2026-04-30' });
});

test('면적이 없으면 전체 면적(null)으로 연다', () => {
  assert.deepEqual(findTransactionLink([transactionSource({ exclusiveArea: null, fromDate: '2026-07-30' })]), {
    exclusiveArea: null,
    fromDate: '2026-07-30',
  });
  assert.deepEqual(findTransactionLink([transactionSource({ fromDate: '2026-07-30' })]), {
    exclusiveArea: null,
    fromDate: '2026-07-30',
  });
});

test('리포트·웹 출처나 조건이 없는 이전 답변은 버튼을 만들지 않는다', () => {
  assert.equal(findTransactionLink(undefined), null);
  assert.equal(findTransactionLink(null), null);
  assert.equal(findTransactionLink([]), null);
  assert.equal(
    findTransactionLink([
      { sourceType: 'REPORT', transactionFilter: { exclusiveArea: 84.97, fromDate: '2026-04-30' } },
    ]),
    null,
  );
  assert.equal(findTransactionLink([transactionSource(undefined)]), null);
  assert.equal(findTransactionLink([transactionSource(null)]), null);
});

test('잘못된 날짜·면적은 버리고 다음 실거래 출처를 본다', () => {
  for (const bad of [
    { exclusiveArea: 84.97, fromDate: '2026-02-30' },
    { exclusiveArea: 84.97, fromDate: '2026/04/30' },
    { exclusiveArea: 84.97, fromDate: 20260430 },
    { exclusiveArea: 0, fromDate: '2026-04-30' },
    { exclusiveArea: -1, fromDate: '2026-04-30' },
    { exclusiveArea: Number.NaN, fromDate: '2026-04-30' },
    { exclusiveArea: '84.97', fromDate: '2026-04-30' },
  ]) {
    assert.equal(findTransactionLink([transactionSource(bad)]), null, JSON.stringify(bad));
  }
  const sources = [
    transactionSource({ exclusiveArea: 84.97, fromDate: 'x' }),
    transactionSource({ exclusiveArea: 59.97, fromDate: '2025-10-30' }),
  ];
  assert.deepEqual(findTransactionLink(sources), { exclusiveArea: 59.97, fromDate: '2025-10-30' });
});
