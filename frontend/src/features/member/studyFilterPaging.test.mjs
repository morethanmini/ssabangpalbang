import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';
import vm from 'node:vm';
import ts from 'typescript';

async function load(file) {
  const source = await readFile(new URL(file, import.meta.url), 'utf8');
  const { outputText } = ts.transpileModule(source, {
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
  });
  const context = { exports: {}, require: () => ({}), setTimeout: (fn) => fn() };
  vm.runInNewContext(outputText, context);
  return context.exports;
}

test('상태별 캐시는 같은 계정에서도 독립적이며 전체 목록 키를 유지한다', async () => {
  const { myPageQueryKeys: keys } = await load('./api/myPageQueryKeys.ts');
  const key = (status) => JSON.stringify(keys.studies(1, 'api', status));
  assert.equal(key('ALL'), key(undefined));
  assert.equal(new Set(['ALL', 'ACTIVE', 'COMPLETED'].map(key)).size, 3);
});

test('완료 스터디가 전체 첫 페이지에 없더라도 상태 필터는 페이지를 자르기 전에 적용한다', async () => {
  const { getDevelopmentMyStudies: page } = await load('./developmentMyPageData.ts');
  const all = await page(0, 100, 'ALL');
  for (const filter of ['ACTIVE', 'COMPLETED']) {
    const expected = all.content.filter(s => (s.status === 'COMPLETED') === (filter === 'COMPLETED'));
    for (const index of [0, 1, expected.length]) {
      const result = await page(index, 1, filter);
      assert.equal(result.totalElements, expected.length);
      assert.equal(result.content[0]?.studyId, expected[index]?.studyId);
    }
  }
});
