import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  evaluateLocationFix,
  isLocationExpired,
  locationBasisLabel,
  MAX_ACCURACY_METERS,
  MAX_LOCATION_AGE_MS,
} from './chatbotLocation.ts';

const NOW = Date.parse('2026-10-23T08:30:00.000Z');

test('정확하고 방금 잰 위치는 보낼 수 있고, 좌표는 소수 5자리로 줄인다', () => {
  const result = evaluateLocationFix(
    { latitude: 37.5133219, longitude: 127.1001234, accuracy: 35.4, timestamp: NOW - 5000 },
    NOW,
  );

  assert.equal(result.ok, true);
  assert.deepEqual(result.location, {
    latitude: 37.51332,
    longitude: 127.10012,
    accuracy: 35,
    capturedAt: '2026-10-23T08:29:55.000Z',
  });
});

test('좌표가 하나라도 빠지거나 범위를 벗어나면 incomplete', () => {
  for (const fix of [
    { longitude: 127.1, accuracy: 10, timestamp: NOW },
    { latitude: 37.5, longitude: null, accuracy: 10, timestamp: NOW },
    { latitude: Number.NaN, longitude: 127.1, accuracy: 10, timestamp: NOW },
    { latitude: 91, longitude: 127.1, accuracy: 10, timestamp: NOW },
  ]) {
    assert.deepEqual(evaluateLocationFix(fix, NOW), { ok: false, reason: 'incomplete' });
  }
});

test('오차를 모르거나 기준보다 크면 inaccurate', () => {
  for (const accuracy of [undefined, null, -1, MAX_ACCURACY_METERS + 1, 800]) {
    assert.deepEqual(
      evaluateLocationFix({ latitude: 37.5, longitude: 127.1, accuracy, timestamp: NOW }, NOW),
      { ok: false, reason: 'inaccurate' },
    );
  }
  assert.equal(
    evaluateLocationFix(
      { latitude: 37.5, longitude: 127.1, accuracy: MAX_ACCURACY_METERS, timestamp: NOW },
      NOW,
    ).ok,
    true,
  );
});

test('측정 시각이 없거나 기준보다 오래됐으면 stale', () => {
  for (const timestamp of [undefined, null, NOW - MAX_LOCATION_AGE_MS - 1]) {
    assert.deepEqual(
      evaluateLocationFix({ latitude: 37.5, longitude: 127.1, accuracy: 10, timestamp }, NOW),
      { ok: false, reason: 'stale' },
    );
  }
});

test('받아 둔 위치는 시간이 지나면 만료된다', () => {
  const location = {
    latitude: 37.5,
    longitude: 127.1,
    accuracy: 10,
    capturedAt: new Date(NOW).toISOString(),
  };

  assert.equal(isLocationExpired(location, NOW + MAX_LOCATION_AGE_MS), false);
  assert.equal(isLocationExpired(location, NOW + MAX_LOCATION_AGE_MS + 1), true);
  assert.equal(isLocationExpired({ ...location, capturedAt: 'not-a-date' }, NOW), true);
});

test('기준 표시는 단지 중심과 내 위치를 구분한다', () => {
  assert.equal(locationBasisLabel(null), '단지 중심 기준');
  assert.equal(
    locationBasisLabel({ latitude: 37.5, longitude: 127.1, accuracy: 35, capturedAt: '' }),
    '내 위치 기준 · 약 35m',
  );
});
