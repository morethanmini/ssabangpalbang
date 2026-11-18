import assert from 'node:assert/strict';
import { test } from 'node:test';

import {
  isPlayable,
  palbangiPaths,
  parseStoredFlag,
  formatClock,
  progressRatio,
  seekSecondsAt,
  shouldHoldForVoice,
  PALBANGI_GIVE_UP_MS,
  shouldKeepWaiting,
} from './palbangiSpeechModel.ts';

test('준비 중일 때만 기다리고, 너무 오래면 포기한다', () => {
  assert.equal(shouldKeepWaiting(undefined, 0), true);
  assert.equal(shouldKeepWaiting('PREPARING', 10_000), true);
  assert.equal(shouldKeepWaiting('PREPARING', PALBANGI_GIVE_UP_MS), false);
  for (const state of ['READY', 'FAILED', 'DISABLED', 'NONE']) {
    assert.equal(shouldKeepWaiting(state, 0), false);
  }
});

test('READY이고 주소가 아직 살아 있어야 재생한다', () => {
  const now = Date.parse('2026-11-10T12:00:00Z');
  const ready = { state: 'READY', text: 't', audioUrl: 'https://a', audioUrlExpiresAt: '2026-11-10T12:05:00Z' };
  assert.equal(isPlayable(ready, now), true);
  assert.equal(isPlayable({ ...ready, audioUrlExpiresAt: '2026-11-10T12:00:03Z' }, now), false);
  assert.equal(isPlayable({ ...ready, state: 'FAILED' }, now), false);
  assert.equal(isPlayable({ ...ready, audioUrl: null }, now), false);
  assert.equal(isPlayable(null, now), false);
});

test('서버 경로', () => {
  assert.equal(palbangiPaths.reportSummary(3), '/api/v1/reports/3/speech/summary');
  assert.equal(palbangiPaths.visitWrapUp(3), '/api/v1/reports/3/speech/wrap-up');
  assert.equal(palbangiPaths.photoSuggestions(7, 9), '/api/v1/studies/7/field-visit/photo-drafts/9/speech');
});

test('음성 설정은 저장값이 없거나 이상하면 기본값을 쓴다', () => {
  assert.equal(parseStoredFlag(null, true), true);
  assert.equal(parseStoredFlag('false', true), false);
  assert.equal(parseStoredFlag('true', false), true);
  assert.equal(parseStoredFlag('yes', false), false);
});

test('사진 분석 화면은 음성이 준비될 때까지만 결과를 미룬다', () => {
  const base = { active: true, autoPlay: true, played: false, state: 'PREPARING', holdExpired: false };
  assert.equal(shouldHoldForVoice(base), true);
  assert.equal(shouldHoldForVoice({ ...base, state: undefined }), true);
  // READY인데 아직 재생 전(같은 렌더에서 재생이 시작됨)도 잠깐 미룬다.
  assert.equal(shouldHoldForVoice({ ...base, state: 'READY' }), true);
  assert.equal(shouldHoldForVoice({ ...base, played: true }), false);
  assert.equal(shouldHoldForVoice({ ...base, holdExpired: true }), false);
  for (const state of ['DISABLED', 'NONE', 'FAILED']) {
    assert.equal(shouldHoldForVoice({ ...base, state }), false, state);
  }
  assert.equal(shouldHoldForVoice({ ...base, active: false }), false);
  assert.equal(shouldHoldForVoice({ ...base, autoPlay: false }), false);
});

test('재생바 진행률과 시간 표시', () => {
  assert.equal(progressRatio(0, 0), 0);
  assert.equal(progressRatio(5, 20), 0.25);
  assert.equal(progressRatio(30, 20), 1);
  assert.equal(formatClock(0), '0:00');
  assert.equal(formatClock(65.9), '1:05');
  assert.equal(formatClock(Number.NaN), '0:00');
});

test('재생바 누른 위치를 재생 위치로 바꾼다', () => {
  assert.equal(seekSecondsAt(50, 200, 40), 10);
  assert.equal(seekSecondsAt(-10, 200, 40), 0);
  assert.equal(seekSecondsAt(300, 200, 40), 40);
  assert.equal(seekSecondsAt(50, 0, 40), 0);
  assert.equal(seekSecondsAt(50, 200, 0), 0);
});
