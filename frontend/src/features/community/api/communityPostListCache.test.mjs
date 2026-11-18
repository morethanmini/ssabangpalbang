import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';
import * as ts from 'typescript';

// 목록 캐시가 무한스크롤(pages) 모양이어도 댓글·좋아요 성공 후 갱신이 터지지 않아야 한다.
// 예전 코드는 current.content.map 을 바로 불러 "Cannot read property 'map' of undefined"로
// 이미 등록된 댓글을 실패로 보여 줬고, 다시 누르면 같은 댓글이 두 번 달렸다.
const source = readFileSync(new URL('./communityPostListCache.ts', import.meta.url), 'utf8');
const tree = ts.createSourceFile('cache.ts', source, ts.ScriptTarget.Latest, true);
const code = ts.transpileModule(
  tree.statements.filter((node) => !ts.isImportDeclaration(node)).map((node) => node.getText(tree)).join('\n'),
  { compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 } },
).outputText;
const context = { exports: {}, Array };
vm.runInNewContext(code, context);
const { patchCommunityPostListCache } = context.exports;

const page = (ids) => ({
  boardType: 'FREE',
  sort: 'LATEST',
  keyword: null,
  content: ids.map((postId) => ({ postId, commentCount: 0, likeCount: 0 })),
  pageInfo: { size: 20, nextCursor: null, hasNext: false },
});

test('무한스크롤 목록 캐시(pages)에서 해당 글만 바꾼다', () => {
  const current = { pages: [page([1, 2]), page([3])], pageParams: [null, 'c1'] };
  const next = patchCommunityPostListCache(current, 3, { commentCount: 2 });

  assert.equal(next.pages[1].content[0].commentCount, 2);
  assert.equal(next.pages[0].content[0].commentCount, 0);
  assert.equal(next.pageParams, current.pageParams);
  assert.equal(current.pages[1].content[0].commentCount, 0, '원본 캐시는 바꾸지 않는다');
});

test('단일 페이지 목록 캐시도 그대로 바꾼다', () => {
  const next = patchCommunityPostListCache(page([7]), 7, { likeCount: 5 });
  assert.equal(next.content[0].likeCount, 5);
});

test('비어 있거나 모르는 모양이면 건드리지 않는다', () => {
  assert.equal(patchCommunityPostListCache(undefined, 1, { likeCount: 1 }), undefined);
  const odd = { something: true };
  assert.equal(patchCommunityPostListCache(odd, 1, { likeCount: 1 }), odd);
  const broken = { pages: [{ pageInfo: {} }] };
  assert.doesNotThrow(() => patchCommunityPostListCache(broken, 1, { likeCount: 1 }));
});
