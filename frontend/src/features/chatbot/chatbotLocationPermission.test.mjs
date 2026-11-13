import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';
import * as ts from 'typescript';
import { evaluateLocationFix, isLocationExpired } from './chatbotLocation.ts';

// Run the real hook's permission/refresh callbacks with deterministic OS and
// hook dependencies. This is not a physical OS permission-dialog test.
function setup() {
  const source = readFileSync(new URL('./useChatbotLocation.ts', import.meta.url), 'utf8');
  const tree = ts.createSourceFile('hook.ts', source, ts.ScriptTarget.Latest, true);
  const compiled = ts.transpileModule(tree.statements
    .filter((node) => !ts.isImportDeclaration(node))
    .map((node) => node.getText(tree)).join('\n'), {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 },
  }).outputText;
  const state = [], effects = new Set(), listeners = new Set();
  let cursor = 0, now = Date.now(), allowed = true;
  let permission = { granted: false, canAskAgain: true };
  const calls = { prompts: 0, permission: 0, position: 0 };
  const slot = (initial) => {
    const index = cursor++;
    if (!(index in state)) state[index] = initial;
    return index;
  };
  const context = {
    exports: {}, evaluateLocationFix, isLocationExpired,
    Date: { now: () => now },
    useState: (initial) => {
      const index = slot(initial);
      return [state[index], (value) => { state[index] = value; }];
    },
    useRef: (initial) => state[slot({ current: initial })],
    useCallback: (callback) => callback,
    useEffect: (callback) => {
      const index = cursor++;
      if (!effects.has(index)) { effects.add(index); callback(); }
    },
    useLocationConsent: () => ({ allowed }),
    locationConsent: {
      allowed: () => allowed,
      subscribe: (callback) => { listeners.add(callback); return () => listeners.delete(callback); },
    },
    appAlert: (_title, _message, actions) => {
      calls.prompts++;
      actions.find((action) => action.text === '계속').onPress();
    },
    Location: {
      Accuracy: { High: 4 },
      getForegroundPermissionsAsync: async () => permission,
      requestForegroundPermissionsAsync: async () => { calls.permission++; return permission; },
      hasServicesEnabledAsync: async () => true,
      getCurrentPositionAsync: async () => {
        calls.position++;
        return { coords: { latitude: 37, longitude: 127, accuracy: 10 }, timestamp: now };
      },
    },
  };
  vm.runInNewContext(compiled, context);
  return {
    calls,
    render() { cursor = 0; return context.exports.useChatbotLocation(); },
    permission(value) { permission = value; },
    expire() { now += 180_000; },
    withdraw() { allowed = false; listeners.forEach((callback) => callback()); },
  };
}

test('QA-002 OS 위치 거부 후 좌표를 재거나 보내지 않고 단지 기준을 유지한다', async () => {
  const s = setup();
  await s.render().requestCurrentLocation();
  const hook = s.render();
  assert.equal(hook.status, 'denied');
  assert.equal(hook.location, null);
  assert.equal(await hook.resolveForSend(), null);
  assert.deepEqual(s.calls, { prompts: 1, permission: 1, position: 0 });
});

test('QA-002 다시 묻기 차단 상태에서는 권한을 재요청하거나 측위하지 않는다', async () => {
  const s = setup();
  s.permission({ granted: false, canAskAgain: false });
  await s.render().requestCurrentLocation();
  assert.equal(s.render().status, 'blocked');
  assert.equal(await s.render().resolveForSend(), null);
  assert.deepEqual(s.calls, { prompts: 0, permission: 0, position: 0 });
});

test('QA-002 저장된 위치가 만료된 뒤 OS 권한이 철회되면 전송을 중단한다', async () => {
  const s = setup();
  s.permission({ granted: true, canAskAgain: true });
  await s.render().requestCurrentLocation();
  assert.equal(s.render().status, 'ready');
  s.expire();
  s.permission({ granted: false, canAskAgain: false });
  assert.equal(await s.render().resolveForSend(), undefined);
  assert.equal(s.render().status, 'blocked');
  assert.equal(s.render().location, null);
  assert.equal(s.calls.position, 1);
});

test('QA-002 서비스 동의 철회 후 이전에 얻은 좌표를 전송하지 않는다', async () => {
  const s = setup();
  s.permission({ granted: true, canAskAgain: true });
  await s.render().requestCurrentLocation();
  assert.equal(s.render().status, 'ready');
  s.withdraw();
  assert.equal(s.render().status, 'idle');
  assert.equal(s.render().location, null);
  assert.equal(await s.render().resolveForSend(), null);
});
