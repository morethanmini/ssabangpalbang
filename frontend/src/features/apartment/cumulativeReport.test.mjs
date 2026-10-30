import assert from 'node:assert/strict';
import { Buffer } from 'node:buffer';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import * as ts from 'typescript';

const source = await readFile(new URL('./cumulativeReport.ts', import.meta.url), 'utf8');
const { outputText } = ts.transpileModule(source, {
  compilerOptions: {
    module: ts.ModuleKind.ESNext,
    target: ts.ScriptTarget.ES2022,
  },
});
const { buildCumulativeHighlights, formatVisitDate, pickEntries } = await import(
  `data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`
);

const entry = (reportId, visitedOn, positive, caution) => ({
  reportId,
  visitedOn,
  summary: `요약 ${reportId}`,
  positiveOpinionCount: positive,
  cautionOpinionCount: caution,
});

const category = (name, note, extra = {}) => ({
  category: name,
  signals: [],
  recentChange: null,
  note,
  entries: [entry(2, '2026-10-20', 1, 0), entry(1, '2026-09-01', 0, 2)],
  ...extra,
});

const report = (categories, visitCount = 2) => ({
  visitCount,
  firstVisitedOn: '2026-09-01',
  lastVisitedOn: '2026-10-20',
  categories,
});

test('방문이 한 번이거나 없으면 카드를 만들지 않는다', () => {
  assert.equal(buildCumulativeHighlights(undefined), null);
  assert.equal(buildCumulativeHighlights(report([category('주차·차량', '안내')], 1)), null);
});

test('안내 문구가 있는 분야만 서버 순서대로 4개까지 보여 준다', () => {
  const result = buildCumulativeHighlights(
    report([
      category('주차·차량', '안내1', { recentChange: 'IMPROVED', signals: ['CONFLICTING'] }),
      category('교통 접근', null),
      category('소음·환경', '안내2', { signals: ['REPEATED_CAUTION'] }),
      category('안전·재난', '안내3', { recentChange: 'WORSENED' }),
      category('녹지·여가', '안내4', { signals: ['NEW_IN_LATEST'] }),
      category('생활 편의', '안내5', { signals: ['REPEATED_POSITIVE'] }),
    ]),
  );

  assert.equal(result.title, '방문 2번 누적 요약');
  assert.equal(result.periodLabel, '2026.09.01 ~ 2026.10.20');
  assert.equal(result.refreshingNotice, null);
  assert.deepEqual(
    result.items.map((item) => [item.category, item.badge]),
    [
      ['주차·차량', '최근 나아짐'],
      ['소음·환경', '반복 주의'],
      ['안전·재난', '최근 주의'],
      ['녹지·여가', '새 관찰'],
    ],
  );
});

test('방문별 날짜와 의견 수를 출처 리포트와 함께 남긴다', () => {
  const result = buildCumulativeHighlights(report([category('주차·차량', '안내')]));
  assert.deepEqual(
    result.items[0].entries.map((e) => [e.reportId, e.dateLabel, e.countLabel]),
    [
      [2, '2026.10.20', '좋음 1'],
      [1, '2026.09.01', '주의 2'],
    ],
  );
});

test('아직 반영되지 않은 리포트가 있으면 안내한다', () => {
  const result = buildCumulativeHighlights({
    ...report([category('주차·차량', '안내')]),
    refreshingSourceCount: 1,
  });
  assert.equal(result.refreshingNotice, '만들고 있는 리포트 1개는 완료되면 반영돼요.');
});

test('안내할 분야가 없으면 카드를 만들지 않는다', () => {
  assert.equal(buildCumulativeHighlights(report([category('교통 접근', null)])), null);
});

test('날짜 형식이 다르면 그대로 둔다', () => {
  assert.equal(formatVisitDate('2026-10-20'), '2026.10.20');
  assert.equal(formatVisitDate('어제'), '어제');
});

test('의견이 갈린 분야는 오래된 반대 의견 방문도 하나는 보여 준다', () => {
  const entries = [
    entry(5, '2026-10-20', 0, 1),
    entry(4, '2026-10-10', 0, 1),
    entry(3, '2026-10-01', 0, 2),
    entry(2, '2026-09-20', 0, 1),
    entry(1, '2026-09-01', 3, 0),
  ];
  const picked = pickEntries(category('주차·차량', '안내', { signals: ['CONFLICTING'], entries }));
  assert.deepEqual(picked.map((e) => e.reportId), [5, 4, 1]);
  assert.deepEqual(
    pickEntries(category('주차·차량', '안내', { entries })).map((e) => e.reportId),
    [5, 4, 3],
  );
});
