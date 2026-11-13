import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';
import * as ts from 'typescript';

function compile(name) {
  const source = readFileSync(new URL(name, import.meta.url), 'utf8');
  const tree = ts.createSourceFile(name, source, ts.ScriptTarget.Latest, true);
  return ts.transpileModule(
    tree.statements
      .filter((n) => !ts.isImportDeclaration(n) && !ts.isExportDeclaration(n))
      .map((n) => n.getText(tree))
      .join('\n'),
    { compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 } },
  ).outputText;
}
const context = { exports: {} };
vm.runInNewContext(compile('./controller.ts'), context);
const { createLocationConsentController, LOCATION_NOTICE_VERSION } = context.exports;
const agreed = {
  state: 'AGREED',
  noticeVersion: LOCATION_NOTICE_VERSION,
  decidedAt: '2026-11-13T11:00:00+09:00',
};
const none = { state: 'NONE', noticeVersion: null, decidedAt: null };
const withdrawn = { ...agreed, state: 'WITHDRAWN' };
const deferred = () => {
  let resolve;
  const promise = new Promise((r) => {
    resolve = r;
  });
  return { promise, resolve };
};
function setup(options = {}) {
  let owner = '85:1',
    pending = false;
  const calls = [];
  const deps = {
    session: () => owner,
    readPending: async () => pending,
    writePending: async (_, value) => {
      pending = value;
    },
    confirm: async () => true,
    request: async (method) => {
      calls.push(method);
      return method === 'GET' ? none : method === 'PUT' ? agreed : withdrawn;
    },
    ...options,
  };
  return {
    deps,
    calls,
    make: () => createLocationConsentController(deps),
    owner: (value) => {
      owner = value;
    },
    pending: () => pending,
  };
}

test('미동의 조회만으로 허용하지 않고 명시적 동의 후 서버 버전·시각을 사용한다', async () => {
  const s = setup(),
    c = s.make();
  await c.load();
  assert.equal(c.allowed(), false);
  assert.equal(await c.ensure(), true);
  assert.equal(c.getSnapshot().noticeVersion, LOCATION_NOTICE_VERSION);
  assert.equal(c.getSnapshot().decidedAt, agreed.decidedAt);
  assert.deepEqual(s.calls, ['GET', 'PUT']);
});
test('거부와 이전 고지 버전은 허용하지 않는다', async () => {
  const s = setup({
      confirm: async () => false,
      request: async () => ({ ...agreed, noticeVersion: 'old' }),
    }),
    c = s.make();
  assert.equal(await c.ensure(), false);
  assert.equal(c.allowed(), false);
});
test('조회·동의 저장 실패 시 허용하지 않는다', async () => {
  for (const method of ['GET', 'PUT']) {
    const s = setup({
        request: async (m) => {
          if (m === method) throw Error('offline');
          return none;
        },
      }),
      c = s.make();
    await assert.rejects(c.ensure());
    assert.equal(c.allowed(), false);
  }
});
test('동시 첫 사용은 고지와 PUT을 한 번만 실행한다', async () => {
  let prompts = 0;
  const s = setup({
      confirm: async () => {
        prompts++;
        return true;
      },
    }),
    c = s.make();
  assert.deepEqual(await Promise.all([c.ensure(), c.ensure()]), [true, true]);
  assert.equal(prompts, 1);
  assert.equal(s.calls.filter((x) => x === 'PUT').length, 1);
});
test('철회는 서버 응답 전에 차단하고 실패 뒤 재시작해도 차단·재요청할 수 있다', async () => {
  let fail = true;
  const s = setup({
    request: async (m) => {
      if (m === 'DELETE' && fail) throw Error('offline');
      return m === 'DELETE' ? withdrawn : agreed;
    },
  });
  const c = s.make();
  await c.load();
  assert.equal(c.allowed(), true);
  let stopped = false;
  c.subscribe(() => {
    if (!c.allowed()) stopped = true;
  });
  const result = c.withdraw();
  assert.equal(stopped, true);
  assert.equal(c.allowed(), false);
  await assert.rejects(result);
  assert.equal(s.pending(), true);
  const restarted = s.make();
  await restarted.load();
  assert.equal(restarted.allowed(), false);
  assert.equal(await restarted.ensure(), false);
  fail = false;
  await restarted.withdraw();
  assert.equal(s.pending(), false);
  assert.equal(restarted.getSnapshot().state, 'WITHDRAWN');
});
test('철회 뒤 도착한 이전 GET·PUT이 동의를 되살리지 않는다', async () => {
  for (const method of ['GET', 'PUT']) {
    const late = deferred();
    const s = setup({
        request: async (m) => (m === method ? late.promise : m === 'DELETE' ? withdrawn : none),
      }),
      c = s.make();
    const operation = method === 'GET' ? c.load() : c.ensure();
    await new Promise((resolve) => setImmediate(resolve));
    const withdrawal = c.withdraw();
    late.resolve(agreed);
    await operation;
    await withdrawal;
    assert.equal(c.allowed(), false);
    assert.equal(c.getSnapshot().state, 'WITHDRAWN');
  }
});
test('계정 교체 후 이전 계정 응답·허용을 재사용하지 않는다', async () => {
  const late = deferred(),
    s = setup({ request: async () => late.promise }),
    c = s.make();
  const load = c.load();
  s.owner('4:2');
  c.reset();
  late.resolve(agreed);
  await load;
  assert.equal(c.allowed(), false);
  assert.equal(c.getSnapshot().owner, '4:2');
});

function locationSetup(core = false) {
  const listeners = new Set();
  let allowed = true,
    snapshot = {},
    services = true;
  let position = { coords: { latitude: 37, longitude: 127, accuracy: 10 }, timestamp: Date.now() };
  let current = async () => position;
  const calls = { permission: 0, position: 0, start: 0, stop: 0, watchStop: 0 };
  const consent = {
    allowed: () => allowed,
    getSnapshot: () => snapshot,
    load: async () => {},
    ensure: async () => allowed,
    subscribe: (callback) => {
      listeners.add(callback);
      return () => listeners.delete(callback);
    },
  };
  const ctx = {
    exports: {},
    isCoreTrack: core,
    locationConsent: consent,
    appAlert() {},
    setTimeout,
    clearTimeout,
    NativeLocation: {
      PermissionStatus: { DENIED: 'denied' },
      getForegroundPermissionsAsync: async () => {
        calls.permission++;
        return { granted: true };
      },
      requestForegroundPermissionsAsync: async () => {
        calls.permission++;
        return { granted: true };
      },
      hasServicesEnabledAsync: async () => services,
      watchPositionAsync: async (_, callback) => {
        calls.position++;
        void current().then(callback);
        return {
          remove() {
            calls.watchStop++;
          },
        };
      },
      getLastKnownPositionAsync: async () => position,
      startLocationUpdatesAsync: async () => {
        calls.start++;
      },
      stopLocationUpdatesAsync: async () => {
        calls.stop++;
      },
    },
  };
  vm.runInNewContext(compile('./location.ts'), ctx);
  return {
    ...ctx.exports,
    calls,
    allow: (value) => {
      allowed = value;
      snapshot = {};
      listeners.forEach((callback) => callback());
    },
    position: (value) => {
      position = value;
    },
    services: (value) => {
      services = value;
    },
    current: (value) => {
      current = value;
    },
  };
}
test('core·미동의에서는 OS 권한·측위·FGS를 호출하지 않는다', async () => {
  for (const core of [true, false]) {
    const l = locationSetup(core);
    if (!core) l.allow(false);
    assert.equal((await l.getForegroundPermissionsAsync()).granted, false);
    assert.equal((await l.requestForegroundPermissionsAsync()).granted, false);
    await assert.rejects(l.getCurrentPositionAsync());
    await assert.rejects(l.startLocationUpdatesAsync('task'));
    assert.deepEqual(l.calls, { permission: 0, position: 0, start: 0, stop: 0, watchStop: 0 });
  }
});
test('정확도 부족·오래된·범위 밖 위치는 사용하지 않고 GPS 꺼짐에서는 측위하지 않는다', async () => {
  const l = locationSetup();
  for (const p of [
    { coords: { latitude: 37, longitude: 127, accuracy: 200 }, timestamp: Date.now() },
    { coords: { latitude: 37, longitude: 127, accuracy: 10 }, timestamp: Date.now() - 130000 },
    { coords: { latitude: 99, longitude: 127, accuracy: 10 }, timestamp: Date.now() },
  ]) {
    l.position(p);
    await assert.rejects(l.getCurrentPositionAsync());
    assert.equal(await l.getLastKnownPositionAsync(), null);
  }
  const count = l.calls.position;
  l.services(false);
  await assert.rejects(l.getCurrentPositionAsync());
  assert.equal(l.calls.position, count);
});
test('철회 뒤 도착한 측위 결과는 버린다', async () => {
  const l = locationSetup(),
    late = deferred();
  l.current(() => late.promise);
  const request = l.getCurrentPositionAsync();
  await new Promise((resolve) => setImmediate(resolve));
  l.allow(false);
  assert.ok(l.calls.watchStop >= 1);
  late.resolve({ coords: { latitude: 37, longitude: 127, accuracy: 10 }, timestamp: Date.now() });
  await assert.rejects(request);
});
test('유효한 최신 위치만 반환한다', async () => {
  const l = locationSetup();
  assert.equal((await l.getCurrentPositionAsync()).coords.latitude, 37);
  assert.equal((await l.getLastKnownPositionAsync()).coords.longitude, 127);
});

test('서비스 API 계약은 GET/PUT noticeVersion/DELETE 및 현재 세션을 사용한다', async () => {
  const calls = [],
    saved = new Map();
  const ctx = {
    exports: {},
    Platform: { OS: 'android' },
    getLocationConsentSession: () => '85:3',
    subscribeLocationConsentSession: () => () => {},
    require: () => ({ authenticatedFetch: ctx.authenticatedFetch }),
    isCoreTrack: false,
    createLocationConsentController,
    LOCATION_NOTICE_VERSION,
    useAuthStore: {
      getState: () => ({ status: 'authenticated', accessToken: 'test-only', sessionVersion: 3 }),
    },
    decodeMemberIdFromAccessToken: () => 85,
    SecureStore: {
      getItemAsync: async (k) => saved.get(k),
      setItemAsync: async (k, value) => {
        saved.set(k, value);
      },
      deleteItemAsync: async (k) => {
        saved.delete(k);
      },
    },
    appAlert: (_, __, buttons) => buttons[1].onPress(),
    authenticatedFetch: async (path, init, options) => {
      calls.push({ path, init, options });
      return {
        ok: true,
        json: async () => ({
          success: true,
          data: init.method === 'GET' ? none : init.method === 'PUT' ? agreed : withdrawn,
        }),
      };
    },
  };
  vm.runInNewContext(compile('./service.ts'), ctx);
  const c = ctx.exports.locationConsent;
  await c.ensure();
  await c.withdraw();
  assert.deepEqual(
    calls.map((c) => c.init.method),
    ['GET', 'PUT', 'DELETE'],
  );
  assert.ok(
    calls.every(
      (c) =>
        c.path === '/api/v1/members/me/location-consent' && c.options.expectedSessionVersion === 3,
    ),
  );
  assert.deepEqual(JSON.parse(calls[1].init.body), { noticeVersion: LOCATION_NOTICE_VERSION });
  assert.equal(c.getSnapshot().state, 'WITHDRAWN');
  assert.equal(saved.size, 0);
});

test('위치 요청 재시도 직전에 철회되면 챗봇 좌표를 제거하고 홈·임장 전송을 막는다', async () => {
  for (const [file, entry, args] of [
    [
      '../chatbot/api/sendChatbotMessage.ts',
      'sendChatbotMessage',
      [1, 1, 'test', { latitude: 37, longitude: 127 }],
    ],
    ['../home/api/getHomeSummary.ts', 'getHomeSummary', [{ latitude: 37, longitude: 127 }]],
    ['../study/api/startFieldVisit.ts', 'startFieldVisit', [1, 37, 127]],
  ]) {
    let allowed = true,
      sent;
    const ctx = {
      exports: {},
      __DEV__: false,
      URLSearchParams,
      locationConsent: { allowed: () => allowed },
      useAuthStore: { getState: () => ({ sessionVersion: 1, accessToken: 'test-only' }) },
      useDeveloperLocationStore: { getState: () => ({ isEnabled: false }) },
      isDeveloperLocationAvailable: false,
      Crypto: { randomUUID: () => 'test-only' },
      rethrowSessionFailure() {},
      HomeApiError: class extends Error {},
      ChatbotApiError: class extends Error {},
      parseChatbotResponse: () => ({}),
      authenticatedFetch: async (_, factory) => {
        allowed = false;
        sent = factory();
        return { ok: true, json: async () => ({ success: true, data: {} }) };
      },
    };
    vm.runInNewContext(compile(file), ctx);
    if (entry === 'sendChatbotMessage') {
      await ctx.exports[entry](...args);
      assert.deepEqual(JSON.parse(sent.body), { content: 'test' });
    } else {
      await assert.rejects(ctx.exports[entry](...args));
      assert.equal(sent, undefined);
    }
  }
});

test('진행 중 동의 PUT이 끝난 뒤 DELETE를 보내 서버의 마지막 결정을 철회로 남긴다', async () => {
  const late = deferred(),
    calls = [];
  const s = setup({
      request: async (method) => {
        calls.push(method);
        return method === 'GET' ? none : method === 'PUT' ? late.promise : withdrawn;
      },
    }),
    c = s.make();
  const agreement = c.ensure();
  await new Promise((resolve) => setImmediate(resolve));
  const withdrawal = c.withdraw();
  await new Promise((resolve) => setImmediate(resolve));
  assert.deepEqual(calls, ['GET', 'PUT']);
  assert.equal(c.allowed(), false);
  late.resolve(agreed);
  await agreement;
  await withdrawal;
  assert.deepEqual(calls, ['GET', 'PUT', 'DELETE']);
  assert.equal(c.getSnapshot().state, 'WITHDRAWN');
});

test('첫 위치 사용은 서비스 동의를 먼저 확인하고 core에서는 고지·동의를 요청하지 않는다', async () => {
  for (const track of ['gps', 'core']) {
    const calls = [];
    const ctx = {
      exports: {},
      releaseTrack: track,
      Platform: { OS: 'android' },
      Linking: {},
      locationPermissionMessage: () => 'OS purpose',
      locationConsent: {
        allowed: () => false,
        ensure: async () => {
          calls.push('service');
          return false;
        },
      },
      appAlert: () => calls.push('OS dialog'),
    };
    vm.runInNewContext(compile('../../lib/permissions.ts'), ctx);
    assert.equal(await ctx.exports.explainBeforeRequest('location'), false);
    assert.deepEqual(calls, track === 'gps' ? ['service'] : []);
  }
});
