import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';
import * as ts from 'typescript';

// 403 거절 분기(FE-011 소통 제한, FE-012 이용 규칙 동의)의 순서를 고정한다.
// 실제 authenticatedFetch 를 import 만 걷어 내고 fetch·인증 저장소를 바꿔 끼워 돌린다.
const source = readFileSync(new URL('./authenticatedFetch.ts', import.meta.url), 'utf8');
const tree = ts.createSourceFile('authenticatedFetch.ts', source, ts.ScriptTarget.Latest, true);
const code = ts.transpileModule(
  tree.statements.filter((node) => !ts.isImportDeclaration(node)).map((node) => node.getText(tree)).join('\n'),
  { compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 } },
).outputText;

const envelope = (status, code, data = null) =>
  new Response(JSON.stringify({ success: status < 400, code, message: code, data }), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });

function setup(responses, { consent = true } = {}) {
  const auth = {
    accessToken: 'access-1',
    sessionVersion: 1,
    async replaceTokens(accessToken) { auth.accessToken = accessToken; return true; },
    async expireSession() { return true; },
  };
  const useAuthStore = { getState: () => auth };
  const calls = [];
  const restricted = [];
  const prompts = [];
  const context = {
    exports: {}, Headers, Response, Promise, JSON, Map, Error,
    env: { apiBaseUrl: 'https://api.test' },
    useAuthStore,
    tokenStorage: { getAccessToken: async () => null, getRefreshToken: async () => 'refresh-1' },
    DEFAULT_FETCH_TIMEOUT_MS: 1000,
    async fetchWithTimeout(url, init) {
      calls.push({ url, authorization: new Headers(init.headers).get('Authorization') });
      const next = responses.shift();
      assert.ok(next, `예상하지 못한 요청: ${url}`);
      return next();
    },
    RULES_AGREEMENT_REQUIRED: 'UGC_RULES_AGREEMENT_REQUIRED',
    COMMUNICATION_RESTRICTED: 'COMMUNICATION_RESTRICTED',
    readRestrictedUntil: (data) => (typeof data?.restrictedUntil === 'string' ? data.restrictedUntil : null),
    reportCommunicationRestricted: (until, options) => restricted.push({ until, options }),
    promptRulesConsent: async (session) => { prompts.push(session); return consent; },
  };
  vm.runInNewContext(code, context);
  return { authenticatedFetch: context.exports.authenticatedFetch, calls, restricted, prompts, responses };
}

const UNTIL = '2026-11-17T07:40:59Z';

test('403 COMMUNICATION_RESTRICTED면 restrictedUntil을 안내로 넘기고 응답은 그대로 돌려준다', async () => {
  const run = setup([() => envelope(403, 'COMMUNICATION_RESTRICTED', { restrictedUntil: UNTIL })]);
  const response = await run.authenticatedFetch('/api/v1/posts', { method: 'POST' });

  assert.equal(response.status, 403);
  assert.equal((await response.json()).code, 'COMMUNICATION_RESTRICTED');
  assert.equal(run.restricted.length, 1);
  assert.equal(run.restricted[0].until, UNTIL);
  assert.equal(run.restricted[0].options, undefined);
  assert.equal(run.prompts.length, 0, '제한 거절에 동의 팝업을 띄우지 않는다');
  assert.equal(run.calls.length, 1, '같은 요청을 다시 보내지 않는다');
});

test('토큰 재발급 뒤 응답이 제한 거절이어도 안내가 간다', async () => {
  const run = setup([
    () => envelope(401, 'AUTH_ACCESS_TOKEN_EXPIRED'),
    () => envelope(200, 'AUTH_REISSUE_SUCCESS', { accessToken: 'access-2', refreshToken: 'refresh-2' }),
    () => envelope(403, 'COMMUNICATION_RESTRICTED', { restrictedUntil: UNTIL }),
  ]);
  const response = await run.authenticatedFetch('/api/v1/posts', { method: 'POST' });

  assert.equal(response.status, 403);
  assert.equal(run.restricted.length, 1);
  assert.equal(run.restricted[0].until, UNTIL);
  assert.equal(run.calls[2].authorization, 'Bearer access-2');
});

test('UGC_RULES_AGREEMENT_REQUIRED는 그대로 동의 팝업으로 가고, 동의하면 한 번 더 보낸다', async () => {
  const run = setup([
    () => envelope(403, 'UGC_RULES_AGREEMENT_REQUIRED'),
    () => envelope(200, 'POST_CREATE_SUCCESS', { postId: 1 }),
  ]);
  const response = await run.authenticatedFetch('/api/v1/posts', { method: 'POST' });

  assert.equal(response.status, 200);
  assert.equal(run.prompts.length, 1);
  assert.equal(run.restricted.length, 0, '동의 거절에는 제한 안내를 띄우지 않는다');
  assert.equal(run.calls.length, 2);
});

test('동의하지 않으면 원래 403 응답을 돌려준다', async () => {
  const run = setup([() => envelope(403, 'UGC_RULES_AGREEMENT_REQUIRED')], { consent: false });
  const response = await run.authenticatedFetch('/api/v1/posts', { method: 'POST' });

  assert.equal(response.status, 403);
  assert.equal(run.prompts.length, 1);
  assert.equal(run.calls.length, 1);
});

test('다른 403은 안내도 팝업도 없이 그대로 돌려준다', async () => {
  const run = setup([() => envelope(403, 'STUDY_ACCESS_DENIED')]);
  const response = await run.authenticatedFetch('/api/v1/studies/1');

  assert.equal(response.status, 403);
  assert.equal(run.restricted.length, 0);
  assert.equal(run.prompts.length, 0);
});
