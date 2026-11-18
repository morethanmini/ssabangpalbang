import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

import {
  DEFAULT_APP_LINK_ORIGIN,
  appLinkHost,
  resolveAppLinkOrigin,
} from '../../../appLinkOrigin.js';

test('값이 없으면 기본 도메인을 쓴다', () => {
  for (const value of [undefined, '', '   ']) {
    assert.equal(resolveAppLinkOrigin(value), DEFAULT_APP_LINK_ORIGIN);
  }
});

test('https://호스트 형태만 받고 앞뒤 공백은 지운다', () => {
  assert.equal(resolveAppLinkOrigin(' https://ssabangpalbang.kr '), 'https://ssabangpalbang.kr');
  assert.equal(resolveAppLinkOrigin('https://k15f104.p.ssafy.io'), 'https://k15f104.p.ssafy.io');
});

test('http·경로·끝 슬래시·포트·대문자는 거부한다', () => {
  for (const value of [
    'http://ssabangpalbang.kr',
    'https://ssabangpalbang.kr/',
    'https://ssabangpalbang.kr/report',
    'https://ssabangpalbang.kr:8443',
    'https://Ssabangpalbang.kr',
    'ssabangpalbang.kr',
    'https://localhost',
  ]) {
    assert.throws(() => resolveAppLinkOrigin(value), Error, value);
  }
});

test('intentFilters host 는 origin 에서 호스트만 뽑는다', () => {
  assert.equal(appLinkHost('https://k15f104.p.ssafy.io'), 'k15f104.p.ssafy.io');
  assert.throws(() => appLinkHost('http://k15f104.p.ssafy.io'));
});

test('앱 쪽 코드에 도메인을 직접 적지 않는다(단일 지점은 appLinkOrigin.js)', () => {
  const read = (path) => readFileSync(new URL(`../../../${path}`, import.meta.url), 'utf8');
  for (const path of [
    'app.config.ts',
    'plugins/with-installed-related-apps.js',
    'src/features/report/reportShareLink.ts',
  ]) {
    assert.doesNotMatch(read(path), /i15a701|k15f104|ssabangpalbang\.kr/, path);
  }
});
