import assert from 'node:assert/strict';
import { test } from 'node:test';

import { isPathBlockedInCore, parseReleaseTrack } from './releaseTrack.ts';

test('core 만 core 트랙이고, 비었거나 다른 값은 전체 기능(gps)이다', () => {
  assert.equal(parseReleaseTrack('core'), 'core');
  assert.equal(parseReleaseTrack(' CORE '), 'core');
  assert.equal(parseReleaseTrack('gps'), 'gps');
  assert.equal(parseReleaseTrack(undefined), 'gps');
  assert.equal(parseReleaseTrack(''), 'gps');
  assert.equal(parseReleaseTrack('cor'), 'gps');
});

test('core 에서 남기는 화면은 막지 않는다', () => {
  for (const pathname of [
    '/',
    '/map',
    '/wishlist',
    '/my',
    '/apartment/12',
    '/settings',
    '/profile-edit',
    '/(app)/(tabs)/map',
  ]) {
    assert.equal(isPathBlockedInCore(pathname), false, pathname);
  }
});

test('core 에서 제외한 화면은 하위 경로까지 막는다', () => {
  for (const pathname of [
    '/home',
    '/community',
    '/member/3',
    '/message/3',
    '/chat/9',
    '/post/create',
    '/post/4',
    '/study/create',
    '/study/7/records',
    '/field/1',
    '/field-summary/1',
    '/field-visit-waiting/2',
    '/report/5',
    '/report-generating/5',
    '/report-publication/8',
    '/blocked-members',
    '/open/report/5',
    '/chatbot',
    '/ads-preview',
    '/listing/411',
    '/partner-inquiry/41',
    '/partner-inquiries',
    '/(app)/listing/411',
    '/(app)/ads-preview',
    '/(app)/(tabs)/home',
  ]) {
    assert.equal(isPathBlockedInCore(pathname), true, pathname);
  }
});
