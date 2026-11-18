import assert from 'node:assert/strict';
import { test } from 'node:test';

import { ACCOUNT_DELETION_URL, buildAccountDeletionUrl, buildSupportMailUrl } from './support.ts';

test('문의 메일은 받는 사람·제목·앱 정보가 채워진 mailto 주소다', () => {
  const url = buildSupportMailUrl('help@example.com', {
    appVersion: '1.0.1',
    releaseTrack: 'core',
    platform: 'android',
    osVersion: 34,
  });

  assert.ok(url.startsWith('mailto:help@example.com?'));
  const params = new URLSearchParams(url.slice(url.indexOf('?') + 1));
  assert.equal(params.get('subject'), '[싸방팔방 문의] ');
  assert.match(params.get('body') ?? '', /앱 버전: 1\.0\.1 \(core\)/);
  assert.match(params.get('body') ?? '', /기기: android 34/);
});

test('본문 줄바꿈·한글이 인코딩되어 메일 앱에서 깨지지 않는다', () => {
  const url = buildSupportMailUrl('help@example.com', {
    appVersion: '',
    releaseTrack: 'gps',
    platform: 'ios',
    osVersion: '18.0',
  });

  assert.ok(!url.includes(' '));
  assert.ok(!url.includes('\n'));
  assert.match(decodeURIComponent(url), /앱 버전: 알 수 없음 \(gps\)/);
});

test('웹 계정 삭제 주소는 도메인 뒤의 /account/delete 다', () => {
  assert.equal(
    buildAccountDeletionUrl('https://api.example.com'),
    'https://api.example.com/account/delete',
  );
  assert.equal(
    buildAccountDeletionUrl('https://api.example.com/'),
    'https://api.example.com/account/delete',
  );
});

test('앱의 웹 계정 삭제 주소는 Play Console 에 등록할 출시 도메인 주소다', () => {
  assert.equal(ACCOUNT_DELETION_URL, 'https://ssabangpalbang.kr/account/delete');
});
