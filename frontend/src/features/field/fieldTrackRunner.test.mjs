import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';
import * as ts from 'typescript';

const source = readFileSync(new URL('./fieldTrackRunner.ts', import.meta.url), 'utf8');
const tree = ts.createSourceFile('fieldTrackRunner.ts', source, ts.ScriptTarget.Latest, true);
const code = ts.transpileModule(
  tree.statements
    .filter((node) => !ts.isImportDeclaration(node))
    .map((node) => node.getText(tree))
    .join('\n'),
  { compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 } },
).outputText;

function setup() {
  const calls = { start: 0, stop: 0, track: 0, persist: 0, subscribe: 0, finish: 0, clear: 0 };
  let registered = false;
  let granted = true;
  let consented = true;
  let consentChanged = () => {};
  let permission = async () => ({ granted });
  let failStart = false;
  const track = { sessionId: '42', points: [[127, 37]], totalDistanceMeters: 100 };
  const context = {
    exports: {},
    locationConsent: {
      allowed: () => consented,
      subscribe: (listener) => {
        consentChanged = listener;
        return () => {};
      },
    },
    Location: {
      Accuracy: { High: 4 },
      getForegroundPermissionsAsync: () => permission(),
      getLastKnownPositionAsync: async () => null,
      hasStartedLocationUpdatesAsync: async () => registered,
      stopLocationUpdatesAsync: async () => {
        calls.stop++;
        registered = false;
      },
      startLocationUpdatesAsync: async () => {
        calls.start++;
        if (failStart) throw Error('start denied');
        registered = true;
      },
    },
    TaskManager: { defineTask() {} },
    PRIMARY_COLOR: '#000000',
    MIN_POINT_INTERVAL_MS: 2000,
    MIN_POINT_DISTANCE_METERS: 5,
    MAX_ACCURACY_METERS: 50,
    loadPersistedFieldTrack: () => null,
    startPersistingFieldTrack: () => {
      calls.persist++;
    },
    stopPersistingFieldTrack() {},
    useFieldTrackStore: {
      getState: () => ({
        track,
        startTrack: () => {
          calls.track++;
        },
        appendPoint() {},
        restoreTrack() {},
        clearTrack: () => {
          calls.clear++;
        },
        finishTrack: () => {
          calls.finish++;
        },
      }),
    },
    useDeveloperLocationStore: {
      getState: () => ({ currentCoordinate: null }),
      subscribe: () => {
        calls.subscribe++;
        return () => {};
      },
    },
  };
  vm.runInNewContext(code, context);
  return {
    ...context.exports,
    calls,
    track,
    setConsented(value) {
      consented = value;
      consentChanged();
    },
    setGranted(value) {
      granted = value;
    },
    setPermission(value) {
      permission = value;
    },
    setFailStart(value) {
      failStart = value;
    },
    isRegistered: () => registered,
  };
}
const gps = { useDeveloperLocation: false };

test('서비스가 종료되고 태스크 등록만 남은 같은 임장에 재진입하면 재시작하고 경로는 유지한다', async () => {
  const run = setup();
  await run.startFieldTrackRunner('42', gps);
  // Expo 조회는 실제 서비스 실행 여부가 아니라 남은 태스크 등록을 반환한다.
  assert.equal(run.isRegistered(), true);
  await run.startFieldTrackRunner('42', gps);
  assert.equal(run.calls.start, 2);
  assert.equal(run.calls.stop, 1);
  assert.equal(run.calls.track, 1);
  assert.equal(run.calls.persist, 1);
  assert.equal(run.track.totalDistanceMeters, 100);
  assert.equal(run.track.points.length, 1);
});

test('동시에 같은 임장으로 진입해도 위치 서비스를 한 번만 시작한다', async () => {
  const run = setup();
  await Promise.all([run.startFieldTrackRunner('42', gps), run.startFieldTrackRunner('42', gps)]);
  assert.equal(run.calls.start, 1);
});

test('위치 권한을 철회한 뒤 재진입하면 기존 서비스를 중지하고 새 수집을 시작하지 않는다', async () => {
  const run = setup();
  await run.startFieldTrackRunner('42', gps);
  run.setGranted(false);
  await run.startFieldTrackRunner('42', gps);
  assert.equal(run.calls.start, 1);
  assert.equal(run.isRegistered(), false);
});

test('권한 확인 중 로그아웃하면 뒤늦게 위치 서비스가 시작되지 않는다', async () => {
  const run = setup();
  let resolve;
  run.setPermission(
    () =>
      new Promise((done) => {
        resolve = done;
      }),
  );
  const pending = run.startFieldTrackRunner('42', gps);
  run.discardFieldTrack();
  resolve({ granted: true });
  await pending;
  assert.equal(run.calls.start, 0);
});

test('같은 ID를 다시 시작해도 이전 실행의 권한 응답이 새 실행을 중단하지 않는다', async () => {
  const run = setup();
  let resolve;
  run.setPermission(
    () =>
      new Promise((done) => {
        resolve = done;
      }),
  );
  const pending = run.startFieldTrackRunner('42', gps);
  run.stopFieldTrackRunner();
  run.setPermission(async () => ({ granted: true }));
  await run.startFieldTrackRunner('42', gps);
  resolve({ granted: false });
  await pending;
  assert.equal(run.isRegistered(), true);
  assert.equal(run.calls.start, 1);
});

test('서비스 시작 실패 후 다음 재진입에서 다시 시도한다', async () => {
  const run = setup();
  run.setFailStart(true);
  await run.startFieldTrackRunner('42', gps);
  run.setFailStart(false);
  await run.startFieldTrackRunner('42', gps);
  assert.equal(run.calls.start, 2);
  assert.equal(run.isRegistered(), true);
});

test('개발자 좌표 모드의 재진입은 실제 GPS나 중복 구독을 만들지 않는다', async () => {
  const run = setup();
  await run.startFieldTrackRunner('42', { useDeveloperLocation: true });
  await run.startFieldTrackRunner('42', { useDeveloperLocation: true });
  assert.equal(run.calls.start, 0);
  assert.equal(run.calls.subscribe, 1);
});

test('재진입으로 복구한 뒤에도 임장 종료는 서비스를 중지하고 트랙을 확정한다', async () => {
  const run = setup();
  await run.startFieldTrackRunner('42', gps);
  await run.startFieldTrackRunner('42', gps);
  assert.equal(await run.stopAndFinishFieldTrack(), '42');
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(run.isRegistered(), false);
  assert.equal(run.calls.finish, 1);
});

test('재진입으로 복구한 뒤 로그아웃은 서비스를 중지하고 이전 경로를 지운다', async () => {
  const run = setup();
  await run.startFieldTrackRunner('42', gps);
  await run.startFieldTrackRunner('42', gps);
  run.discardFieldTrack();
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(run.isRegistered(), false);
  assert.equal(run.calls.clear, 1);
});

test('서비스 동의 철회 즉시 OS 허용 상태에서도 서비스와 임시 경로를 중지·파기한다', async () => {
  const run = setup();
  await run.startFieldTrackRunner('42', gps);
  run.setConsented(false);
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(run.isRegistered(), false);
  assert.equal(run.calls.clear, 1);
});
