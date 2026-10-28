import assert from 'node:assert/strict';
import { test } from 'node:test';

import { evaluateManifest, FORBIDDEN_IN_CORE } from './androidPermissionPolicy.mjs';

test('core 는 인터넷 권한만 있으면 통과한다', () => {
  const result = evaluateManifest(
    {
      permissions: [
        'android.permission.INTERNET',
        'android.permission.ACCESS_NETWORK_STATE',
        'android.permission.VIBRATE',
      ],
      foregroundServiceTypes: [],
    },
    'core',
  );
  assert.deepEqual(result.errors, []);
});

test('core 에 위치·카메라·알림 등 금지 권한이 하나라도 있으면 실패한다', () => {
  for (const name of FORBIDDEN_IN_CORE) {
    const result = evaluateManifest(
      { permissions: ['android.permission.INTERNET', name], foregroundServiceTypes: [] },
      'core',
    );
    assert.equal(result.errors.length, 1, name);
  }
});

test('gps 는 사용 목적이 정해진 위치·카메라 권한을 허용한다', () => {
  const result = evaluateManifest(
    {
      permissions: [
        'android.permission.INTERNET',
        'android.permission.ACCESS_FINE_LOCATION',
        'android.permission.CAMERA',
        'android.permission.FOREGROUND_SERVICE_LOCATION',
      ],
      foregroundServiceTypes: ['location'],
    },
    'gps',
  );
  assert.deepEqual(result.errors, []);
  assert.deepEqual(result.warnings, []);
});

test('백그라운드 위치는 어떤 트랙에서도 실패한다', () => {
  for (const track of ['core', 'gps']) {
    const result = evaluateManifest(
      {
        permissions: [
          'android.permission.INTERNET',
          'android.permission.ACCESS_BACKGROUND_LOCATION',
        ],
        foregroundServiceTypes: [],
      },
      track,
    );
    assert.ok(
      result.errors.some((message) => message.includes('ACCESS_BACKGROUND_LOCATION')),
      track,
    );
  }
});

test('목적이 정해지지 않은 위험 권한이 새로 붙으면 경고한다', () => {
  const result = evaluateManifest(
    {
      permissions: ['android.permission.INTERNET', 'android.permission.READ_CONTACTS'],
      foregroundServiceTypes: [],
    },
    'gps',
  );
  assert.deepEqual(result.errors, []);
  assert.equal(result.warnings.length, 1);
});

test('모든 트랙에서 SYSTEM_ALERT_WINDOW 는 디버그만 허용하고 릴리즈에서는 실패다', () => {
  const permissions = ['android.permission.INTERNET', 'android.permission.SYSTEM_ALERT_WINDOW'];
  for (const track of ['core', 'gps']) {
    const debug = evaluateManifest(
      { permissions, foregroundServiceTypes: [], debuggable: true },
      track,
    );
    assert.deepEqual(debug.errors, [], track);
    assert.equal(debug.warnings.length, 2, track);
    const release = evaluateManifest(
      { permissions, foregroundServiceTypes: [], debuggable: false },
      track,
    );
    assert.equal(release.errors.length, 1, track);
  }
});

test('인터넷 권한이 없으면 실패한다', () => {
  const result = evaluateManifest({ permissions: [], foregroundServiceTypes: [] }, 'gps');
  assert.equal(result.errors.length, 1);
});
