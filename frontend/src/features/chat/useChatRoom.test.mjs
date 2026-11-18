import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';
import * as ts from 'typescript';

const read = (path) => readFileSync(new URL(path, import.meta.url), 'utf8');
const hookSource = read('./useChatRoom.ts');
const hookTree = ts.createSourceFile('hook.ts', hookSource, ts.ScriptTarget.Latest, true);
const hookCode = ts.transpileModule(
  hookTree.statements.filter((node) => !ts.isImportDeclaration(node)).map((node) => node.getText(hookTree)).join('\n'),
  { compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 } },
).outputText;
const screenSource = read('../../../app/(app)/chat/[roomId].tsx');
const screenTree = ts.createSourceFile('screen.tsx', screenSource, ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
function find(node, predicate) {
  if (predicate(node)) return node;
  return ts.forEachChild(node, (child) => find(child, predicate));
}
const sameDeps = (a, b) => a && b && a.length === b.length && a.every((value, index) => Object.is(value, b[index]));

// Run the production hook with controlled React effects, auth updates and STOMP connections.
function room() {
  const slots = [];
  let cursor = 0, dirty = false, effects = [], value, studyId = 26, nextId = 0;
  const auth = { accessToken: 'old-token', sessionVersion: 1 };
  const clients = [], prompts = [], restricted = [];
  class Client {
    connected = false;
    handlers = new Map();
    published = [];
    constructor(options) { Object.assign(this, options); clients.push(this); }
    activate() {}
    async deactivate() { this.connected = false; }
    subscribe(path, handler) { this.handlers.set(path, handler); }
    publish(frame) {
      if (this.failPublish) throw new Error('connection closed');
      this.published.push(JSON.parse(frame.body));
    }
    connect() { this.connected = true; this.onConnect(); }
  }
  const useAuthStore = (selector) => selector(auth);
  useAuthStore.getState = () => auth;
  const context = {
    exports: {}, console, Client, useAuthStore,
    env: { wsUrl: 'ws://test' }, Crypto: { randomUUID: () => `send-${++nextId}` },
    RULES_AGREEMENT_REQUIRED: 'UGC_RULES_AGREEMENT_REQUIRED',
    COMMUNICATION_RESTRICTED: 'COMMUNICATION_RESTRICTED',
    readRestrictedUntil: (data) => data?.restrictedUntil ?? null,
    reportCommunicationRestricted: (until, options) => restricted.push({ until, options }),
    restrictionNoticeMessage: (until) => `notice until ${until}`,
    decodeMemberIdFromAccessToken: () => 10,
    ChatApiError: class extends Error {},
    getChatMessages: async () => ({ content: [], hasNext: false, nextCursor: null }),
    markChatRead: async () => {}, deleteChatMessage: async () => {}, editChatMessage: async () => {},
    promptRulesConsent: (session) => new Promise((resolve) => prompts.push({ session, resolve })),
    useState(initial) {
      const index = cursor++;
      slots[index] ??= { value: typeof initial === 'function' ? initial() : initial };
      return [slots[index].value, (next) => {
        const result = typeof next === 'function' ? next(slots[index].value) : next;
        if (!Object.is(result, slots[index].value)) { slots[index].value = result; dirty = true; }
      }];
    },
    useRef(initial) { const index = cursor++; return slots[index] ??= { current: initial }; },
    useMemo(factory, deps) {
      const index = cursor++;
      if (!sameDeps(slots[index]?.deps, deps)) slots[index] = { deps, value: factory() };
      return slots[index].value;
    },
    useCallback(callback, deps) { return context.useMemo(() => callback, deps); },
    useEffect(callback, deps) {
      const index = cursor++;
      if (!sameDeps(slots[index]?.deps, deps)) {
        const previous = slots[index];
        slots[index] = { deps };
        effects.push(() => { previous?.cleanup?.(); slots[index].cleanup = callback(); });
      }
    },
  };
  vm.runInNewContext(hookCode, context);
  function render() {
    let count = 0;
    do {
      assert.ok(count++ < 20, 'hook should settle');
      cursor = 0; dirty = false; effects = [];
      value = context.exports.useChatRoom(studyId);
      const commit = effects; effects = []; commit.forEach((effect) => effect());
    } while (dirty);
  }
  async function flush() { for (let i = 0; i < 8; i++) { await Promise.resolve(); if (dirty) render(); } }
  render();
  return {
    auth, clients, prompts, restricted, render, flush,
    get value() { return value; },
    async start() { await flush(); clients.at(-1).connect(); await flush(); },
    reject(client = clients.at(-1), id = client.published.at(-1).clientMessageId) {
      client.handlers.get('/user/queue/errors')({ body: JSON.stringify({ code: 'UGC_RULES_AGREEMENT_REQUIRED', message: 'consent required', clientMessageId: id }) });
    },
    changeRoom(next) { studyId = next; render(); },
    unmount() { slots.forEach((slot) => slot?.cleanup?.()); },
  };
}

test('소통 제한 거절이면 동의창 없이 채팅 창에 제한 문구로 글을 돌려주고 공통 창은 띄우지 않는다(FE-011)', async () => {
  const h = room(); await h.start(); h.value.sendText('blocked text');
  const client = h.clients.at(-1), id = client.published[0].clientMessageId;
  client.handlers.get('/user/queue/errors')({ body: JSON.stringify({
    code: 'COMMUNICATION_RESTRICTED', message: '소통 제한 기간에는 글·댓글·채팅·쪽지·리뷰를 쓸 수 없어요.',
    clientMessageId: id, data: { restrictedUntil: '2026-11-16T06:00:00Z' },
  }) });
  await h.flush();
  assert.equal(h.prompts.length, 0);
  assert.equal(h.value.blockedSend?.text, 'blocked text');
  assert.equal(h.value.blockedSend?.message, 'notice until 2026-11-16T06:00:00Z');
  // vm 안에서 만든 객체라 프로토타입이 달라 값만 비교한다.
  assert.equal(h.restricted.length, 1);
  assert.equal(h.restricted[0].until, '2026-11-16T06:00:00Z');
  assert.equal(h.restricted[0].options.notify, false);
  assert.equal(client.published.length, 1);
});

test('토큰 갱신으로 소켓이 교체돼도 동의 후 현재 소켓에서 같은 전송 ID로 재전송한다', async () => {
  const h = room(); await h.start(); h.value.sendText('keep this');
  const old = h.clients.at(-1), sent = old.published[0]; h.reject();
  h.auth.accessToken = 'new-token'; h.render(); await h.flush();
  const latest = h.clients.at(-1); assert.notEqual(latest, old); latest.connect();
  h.prompts[0].resolve(true); await h.flush();
  assert.equal(latest.published.length, 1);
  assert.deepEqual(latest.published[0], sent);
  assert.equal(old.published.length, 1);
  assert.equal(h.value.blockedSend, null);
});

test('동의 직후 새 소켓이 아직 연결되지 않았으면 메시지를 복구한다', async () => {
  const h = room(); await h.start(); h.value.sendText('restore this'); h.reject();
  h.auth.accessToken = 'new-token'; h.render(); await h.flush();
  h.prompts[0].resolve(true); await h.flush();
  assert.equal(h.clients.at(-1).published.length, 0);
  assert.equal(h.value.blockedSend?.text, 'restore this');
});

test('사진 전송 후 나중에를 누르면 업로드 파일 ID와 미리보기 URI를 복구한다', async () => {
  const h = room(); await h.start(); h.value.sendImage(41, 'file:///photo.jpg'); h.reject();
  h.prompts[0].resolve(false); await h.flush();
  assert.equal(h.value.blockedSend?.image?.fileId, 41);
  assert.equal(h.value.blockedSend?.image?.uri, 'file:///photo.jpg');
  assert.equal(h.value.blockedSend?.image?.status, 'ready');
});

test('사진도 소켓 교체 뒤 같은 ID로 재전송하며 로컬 URI는 서버에 보내지 않는다', async () => {
  const h = room(); await h.start(); h.value.sendImage(41, 'file:///photo.jpg');
  const sent = h.clients.at(-1).published[0]; h.reject();
  h.auth.accessToken = 'new-token'; h.render(); await h.flush(); h.clients.at(-1).connect();
  h.prompts[0].resolve(true); await h.flush();
  assert.equal(h.clients.at(-1).published.length, 1);
  assert.deepEqual(h.clients.at(-1).published[0], sent);
  assert.deepEqual(Object.keys(sent).sort(), ['clientMessageId', 'content', 'imageFileId', 'messageType']);
});

test('로그인 세션 변경·방 이동·화면 종료 뒤에는 이전 전송을 보내거나 복구하지 않는다', async () => {
  for (const change of [(h) => { h.auth.sessionVersion++; h.render(); }, (h) => h.changeRoom(27), (h) => h.unmount()]) {
    const h = room(); await h.start(); h.value.sendText('old account draft'); h.reject();
    change(h); h.prompts[0].resolve(true); await h.flush();
    assert.equal(h.clients.reduce((count, client) => count + client.published.length, 0), 1);
    assert.equal(h.value.blockedSend, null);
  }
});

test('같은 거절 알림이 반복돼도 동의 요청과 재전송은 한 번만 한다', async () => {
  const h = room(); await h.start(); h.value.sendText('once'); h.reject(); h.reject();
  assert.equal(h.prompts.length, 1);
  h.prompts[0].resolve(true); await h.flush();
  assert.equal(h.clients.at(-1).published.length, 2);
});

test('재전송 도중 소켓 전송이 실패하면 사진을 복구한다', async () => {
  const h = room(); await h.start(); h.value.sendImage(41, 'file:///photo.jpg'); h.reject();
  h.clients.at(-1).failPublish = true; h.prompts[0].resolve(true); await h.flush();
  assert.equal(h.value.blockedSend?.image?.fileId, 41);
});

test('사진과 글을 함께 보낸 뒤 동의를 미뤄도 두 내용을 모두 복구한다', async () => {
  const h = room(); await h.start();
  h.value.sendImage(41, 'file:///photo.jpg'); h.value.sendText('photo caption');
  const client = h.clients.at(-1);
  h.reject(client, client.published[0].clientMessageId); h.reject(client, client.published[1].clientMessageId);
  h.prompts.forEach((prompt) => prompt.resolve(false)); await h.flush();
  assert.equal(h.value.blockedSend?.text, 'photo caption');
  assert.equal(h.value.blockedSend?.image?.fileId, 41);
});

test('동의 후 재전송도 거절되면 동의창을 반복하지 않고 복구한다', async () => {
  const h = room(); await h.start(); h.value.sendText('retry once'); h.reject();
  h.prompts[0].resolve(true); await h.flush(); h.reject(); await h.flush();
  assert.equal(h.prompts.length, 1);
  assert.equal(h.clients.at(-1).published.length, 2);
  assert.equal(h.value.blockedSend?.text, 'retry once');
});

test('실제 화면의 전송 핸들러가 사진 미리보기 URI도 훅에 넘긴다', () => {
  const declaration = find(screenTree, (node) => ts.isVariableDeclaration(node) && node.name.getText(screenTree) === 'handleSend');
  const code = ts.transpileModule(`const handleSend = ${declaration.initializer.getText(screenTree)}; handleSend();`, { compilerOptions: { target: ts.ScriptTarget.ES2022 } }).outputText;
  const calls = [];
  vm.runInNewContext(code, { editingMessage: null, isConnected: true, isStudyCompleted: false, pendingImage: { fileId: 41, uri: 'file:///photo.jpg', status: 'ready' }, inputText: '', sendImage: (...args) => { calls.push(args); return true; }, setPendingImage: () => {} });
  assert.deepEqual(calls, [[41, 'file:///photo.jpg']]);
});

test('실제 화면의 복구 콜백이 사진을 첨부칸에 돌려놓고 새 첨부는 덮어쓰지 않는다', () => {
  const call = find(screenTree, (node) => ts.isCallExpression(node) && node.expression.getText(screenTree) === 'useEffect' && node.arguments[0]?.getText(screenTree).includes('if (!blockedSend) return;'));
  const code = ts.transpileModule(`const effect = ${call.arguments[0].getText(screenTree)}; effect();`, { compilerOptions: { target: ts.ScriptTarget.ES2022 } }).outputText;
  const image = { fileId: 41, uri: 'file:///photo.jpg', status: 'ready' };
  for (const existing of [null, { fileId: 42, uri: 'file:///new.jpg', status: 'ready' }]) {
    let pendingImage = existing, callback, cleared = false;
    vm.runInNewContext(code, { blockedSend: { message: 'consent required', text: null, image }, appAlert: (_title, _message, actions) => { callback = actions[0].onPress; }, setInputText: () => {}, setPendingImage: (update) => { pendingImage = update(pendingImage); }, clearBlockedSend: () => { cleared = true; } });
    callback(); assert.equal(pendingImage, existing ?? image); assert.equal(cleared, true);
  }
});
