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

test('조회 범위(±0.05㎡) 안의 면적은 칩 하나로 합치고 최신 거래 면적을 대표로 쓴다', () => {
  assert.deepEqual(buildAreaChips(84.8, [84.79, 84.8, 84.85]), [84.8]);
  assert.deepEqual(buildAreaChips(null, [84.79, 84.8]), [84.79]);
});

test('0.1㎡ 이상 떨어진 면적은 별도 칩으로 둔다', () => {
  assert.deepEqual(buildAreaChips(null, [84.6, 84.9, 84.4]), [84.4, 84.6, 84.9]);
});

test('칩 조회 범위(±0.05㎡) 밖의 면적은 0.1㎡ 안쪽이어도 합치지 않는다', () => {
  assert.deepEqual(buildAreaChips(null, [84.9, 84.98]), [84.9, 84.98]);
  assert.deepEqual(buildAreaChips(null, [84.9, 84.95, 85]), [84.9, 85]);
});

test('모든 면적은 자기가 합쳐진 칩의 조회 범위 안에 있다', () => {
  const areas = [59.97, 84.86, 84.9, 84.92, 84.95, 84.97, 85, 85.02, 85.08, 114.5];
  const chips = buildAreaChips(84.97, areas);
  for (const area of areas) {
    assert.ok(
      chips.some((chip) => Math.abs(Math.round(chip * 100) - Math.round(area * 100)) <= 5),
      `${area}㎡가 어느 칩 조회에도 포함되지 않음: ${chips.join(', ')}`,
    );
  }
});

/** 상세 API의 면적 조건과 같은 판정: 칩 값 ±0.05㎡, 양 끝 포함(서버 저장 정밀도 0.01㎡). */
const inServerWindow = (chip, area) => Math.abs(Math.round(chip * 100) - Math.round(area * 100)) <= 5;

test('조회 범위 경계: 정확히 0.05㎡ 차이는 합치고 0.06㎡ 차이는 나눈다', () => {
  assert.deepEqual(buildAreaChips(null, [84.92, 84.97]), [84.92]);
  assert.deepEqual(buildAreaChips(null, [84.91, 84.97]), [84.91, 84.97]);
  assert.deepEqual(buildAreaChips(null, [84.97, 85.02], 84.97), [84.97]);
  assert.deepEqual(buildAreaChips(null, [84.92, 84.97, 85.02], 84.97), [84.97]);
});

test('부동소수 오차가 있는 면적은 같은 0.01㎡ 값으로 본다', () => {
  assert.deepEqual(buildAreaChips(null, [84.97000001, 84.969999, 84.97]), [84.97]);
  assert.deepEqual(buildAreaChips(84.970000001, [84.92], 84.97), [84.97]);
});

test('0.05㎡ 간격으로 이어진 면적은 칩 조회 범위마다 끊어 칩을 만든다', () => {
  assert.deepEqual(buildAreaChips(null, [84.85, 84.9, 84.95, 85, 85.05]), [84.85, 84.95, 85.05]);
});

test('챗봇 조건 면적이 최신 거래 면적과 겹치면 챗봇 면적을 대표로 쓰고 두 면적 모두 그 칩 조회에 들어간다', () => {
  const chips = buildAreaChips(84.95, [84.92, 84.95, 84.97, 59.97], 84.97);
  assert.deepEqual(chips, [59.97, 84.97]);
  for (const area of [84.92, 84.95, 84.97]) assert.ok(inServerWindow(84.97, area));
});

test('무작위 면적 500가지: 누락 없음·적용 면적 칩 유지·입력에 없는 칩 없음', () => {
  let seed = 20261030;
  const random = () => {
    seed = (seed + 0x6d2b79f5) | 0;
    let value = Math.imul(seed ^ (seed >>> 15), 1 | seed);
    value ^= value + Math.imul(value ^ (value >>> 7), 61 | value);
    return ((value ^ (value >>> 14)) >>> 0) / 4294967296;
  };
  const pick = (items) => items[Math.floor(random() * items.length)];

  for (let run = 0; run < 500; run += 1) {
    const bases = [59.9, 84.8, 114.6];
    const areas = Array.from({ length: 1 + Math.floor(random() * 8) }, () =>
      Math.round((pick(bases) + Math.floor(random() * 25) / 100) * 100) / 100,
    );
    const latest = pick([null, undefined, pick(areas), 74.5]);
    const selected = pick([undefined, null, pick(areas), pick(areas)]);
    const chips = buildAreaChips(latest, [...areas, null], selected);
    const inputs = [latest, selected, ...areas].filter((area) => typeof area === 'number');
    const context = JSON.stringify({ latest, selected, areas, chips });

    assert.deepEqual(chips, [...new Set(chips)].sort((a, b) => a - b), `정렬·중복 ${context}`);
    for (const area of inputs) {
      assert.ok(chips.some((chip) => inServerWindow(chip, area)), `누락 ${area} ${context}`);
    }
    for (const chip of chips) {
      assert.ok(inputs.some((area) => Math.round(area * 100) === Math.round(chip * 100)), `없는 값 ${context}`);
    }
    if (typeof selected === 'number') {
      assert.ok(chips.includes(Math.round(selected * 100) / 100), `적용 면적 칩 없음 ${context}`);
    }
  }
});

test('지금 적용된 면적(챗봇 조건 등)이 있으면 그 값을 칩 대표로 쓴다', () => {
  assert.deepEqual(buildAreaChips(59.97, [84.92, 84.97]), [59.97, 84.92]);
  assert.deepEqual(buildAreaChips(59.97, [84.92, 84.97], 84.97), [59.97, 84.97]);
  assert.deepEqual(buildAreaChips(59.97, [84.92, 84.97], null), [59.97, 84.92]);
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
