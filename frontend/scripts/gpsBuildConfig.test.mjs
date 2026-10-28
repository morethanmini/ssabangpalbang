import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { existsSync, readFileSync } from 'node:fs';
import test from 'node:test';
import { fileURLToPath } from 'node:url';
import ignore from 'ignore';

const eas = JSON.parse(readFileSync(new URL('../eas.json', import.meta.url), 'utf8'));
const projectRoot = fileURLToPath(new URL('..', import.meta.url));
function evaluate(overrides = {}) {
  const result = spawnSync(
    process.execPath,
    [
      '-e',
      "const {getConfig} = require('@expo/config'); console.log(JSON.stringify(getConfig(process.cwd()).exp));",
    ],
    {
      encoding: 'utf8',
      cwd: projectRoot,
      env: {
        ...process.env,
        EXPO_NO_DOTENV: '1',
        EXPO_PUBLIC_APP_LINK_ORIGIN: '',
        EAS_BUILD_PROFILE: 'preview-gps',
        APP_ENV: 'preview',
        APP_VARIANT: 'gps-test',
        EAS_BUILD: '',
        GOOGLE_SERVICES_JSON: '',
        EXPO_PUBLIC_RELEASE_TRACK: 'gps',
        EXPO_PUBLIC_API_BASE_URL: 'https://k15f104.p.ssafy.io',
        EXPO_PUBLIC_WS_URL: 'wss://k15f104.p.ssafy.io/ws',
        EXPO_PUBLIC_DEMO_MODE_ENABLED: 'false',
        EXPO_PUBLIC_MAPBOX_TOKEN: 'pk.test-public-token-0000000000000',
        EXPO_PUBLIC_KAKAO_APP_KEY: 'test-native-app-id',
        EXPO_PUBLIC_KAKAO_REST_API_KEY: 'test-rest-app-id',
        EXPO_PUBLIC_NAVER_CLIENT_ID: 'test-client-id',
        ...overrides,
      },
    },
  );
  return { ...result, config: result.status === 0 ? JSON.parse(result.stdout) : null };
}
const internalProfiles = [
  ['preview-gps', 'gps-test', 'gps', false],
  ['preview-gps-developer', 'gps-developer-test', 'gps', true],
  ['preview-core', 'core-test', 'core', false],
  ['verify-core-aab', 'core-test', 'core', false],
];

test('GPS 테스트 프로필은 전용 APK 채널을 사용하고 기존 운영 채널을 유지한다', () => {
  const gps = eas.build['preview-gps'];
  assert.ok(gps, 'preview-gps profile is required');
  const base = eas.build[gps.extends];
  assert.equal(gps.channel, 'preview-gps');
  assert.notEqual(gps.channel, eas.build.preview.channel);
  assert.notEqual(gps.channel, eas.build.production.channel);
  assert.equal(gps.env.EXPO_PUBLIC_RELEASE_TRACK, 'gps');
  assert.equal(gps.env.APP_VARIANT, 'gps-test');
  assert.equal(gps.environment ?? base.environment, 'preview');
  assert.equal(gps.android?.buildType ?? base.android.buildType, 'apk');
  assert.equal(eas.build.production.channel, 'production');
  assert.equal(eas.build.production.android.buildType, 'app-bundle');
});

test('GPS 테스트 APK는 로컬/원격 동일 런타임으로 설치 코드만 실행한다', () => {
  const local = evaluate({ EAS_BUILD_PROFILE: '' });
  const remote = evaluate();
  assert.equal(local.status, 0, local.stderr);
  assert.equal(remote.status, 0, remote.stderr);
  assert.equal(local.config.runtimeVersion, 'gps-test-20261023-1');
  assert.equal(local.config.runtimeVersion, remote.config.runtimeVersion);
  assert.equal(local.config.updates.enabled, false);
  assert.equal(remote.config.updates.enabled, false);
});

test('일반 preview와 production/core의 fingerprint 및 OTA 정책을 유지한다', () => {
  for (const profile of ['preview', 'production']) {
    for (const track of ['gps', 'core']) {
      const result = evaluate({
        APP_VARIANT: '',
        APP_ENV: profile,
        EAS_BUILD_PROFILE: profile,
        EXPO_PUBLIC_RELEASE_TRACK: track,
      });
      assert.equal(result.status, 0, result.stderr);
      assert.deepEqual(result.config.runtimeVersion, { policy: 'fingerprint' });
      assert.notEqual(result.config.updates.enabled, false);
    }
  }
});

test('GPS 설정은 최신 공통 앱 링크·현장 권한·오버레이 차단·평문 차단을 포함한다', () => {
  const { status, stderr, config } = evaluate();
  assert.equal(status, 0, stderr);
  assert.equal(config.android.intentFilters[0].data.host, 'ssabangpalbang.kr');
  assert.equal(config.android.intentFilters[0].data.pathPrefix, '/open/report/');
  assert.ok(config.android.permissions.includes('android.permission.CAMERA'));
  assert.ok(config.android.permissions.includes('android.permission.ACCESS_FINE_LOCATION'));
  assert.ok(
    config.android.blockedPermissions.includes('android.permission.ACCESS_BACKGROUND_LOCATION'),
  );
  assert.ok(config.android.blockedPermissions.includes('android.permission.SYSTEM_ALERT_WINDOW'));
  assert.equal(
    config.plugins.find((p) => Array.isArray(p) && p[0] === 'expo-build-properties')[1].android
      .usesCleartextTraffic,
    false,
  );
});

test('core APK/AAB 설정은 전용 채널·OTA 차단·위치와 FCM 차단 선언을 유지한다', () => {
  const core = eas.build['preview-core'];
  const aab = eas.build['verify-core-aab'];
  assert.equal(core?.channel, 'preview-core');
  assert.equal(core?.env.EXPO_PUBLIC_RELEASE_TRACK, 'core');
  assert.equal(core?.env.APP_VARIANT, 'core-test');
  assert.equal(aab?.extends, 'preview-core');
  assert.equal(aab?.distribution, 'store');
  assert.equal(aab?.android.buildType, 'app-bundle');
  for (const profile of ['preview-core', 'verify-core-aab']) {
    const result = evaluate({
      EAS_BUILD_PROFILE: profile,
      APP_VARIANT: 'core-test',
      EXPO_PUBLIC_RELEASE_TRACK: 'core',
      EAS_BUILD: 'true',
    });
    assert.equal(result.status, 0, result.stderr);
    assert.equal(result.config.runtimeVersion, 'core-test-20261023-1');
    assert.equal(result.config.updates.enabled, false);
    assert.deepEqual(result.config.android.intentFilters, []);
    assert.ok(!result.config.android.googleServicesFile);
    // Config plugins can re-declare permissions; blockedPermissions is applied during prebuild.
    assert.ok(result.config.android.blockedPermissions.includes('android.permission.CAMERA'));
    assert.ok(
      result.config.android.blockedPermissions.includes('android.permission.ACCESS_FINE_LOCATION'),
    );
    assert.equal(
      result.config.plugins.find((p) => Array.isArray(p) && p[0] === 'expo-location')[1]
        .isAndroidForegroundServiceEnabled,
      false,
    );
  }
});

test('development 클라이언트는 개발용 오버레이를 차단하지 않는다', () => {
  const result = evaluate({
    APP_ENV: 'development',
    EAS_BUILD_PROFILE: 'development',
    APP_VARIANT: '',
  });
  assert.equal(result.status, 0, result.stderr);
  assert.ok(
    !result.config.android.blockedPermissions.includes('android.permission.SYSTEM_ALERT_WINDOW'),
  );
});

test('사용자 정의 GPS 프로필에서도 HTTP/WSS 오류와 트랙 오타를 거부한다', () => {
  assert.notEqual(evaluate({ EXPO_PUBLIC_API_BASE_URL: 'http://localhost:8080' }).status, 0);
  assert.notEqual(evaluate({ EXPO_PUBLIC_WS_URL: 'ws://localhost/ws' }).status, 0);
  assert.notEqual(evaluate({ EXPO_PUBLIC_RELEASE_TRACK: 'gp' }).status, 0);
});

test('원격 GPS는 Firebase 파일 없으면 실패하고 일반 core는 파일을 요구하지 않는다', () => {
  const missing = evaluate({ EAS_BUILD: 'true' });
  assert.notEqual(missing.status, 0);
  assert.match(missing.stderr, /GOOGLE_SERVICES_JSON must be set/);
  const core = evaluate({
    EAS_BUILD: 'true',
    EAS_BUILD_PROFILE: 'preview',
    APP_VARIANT: '',
    EXPO_PUBLIC_RELEASE_TRACK: 'core',
  });
  assert.equal(core.status, 0, core.stderr);
});

test('개발자 메뉴 APK는 독립 실행 GPS 프로필과 전용 채널을 사용한다', () => {
  const developer = eas.build['preview-gps-developer'];
  assert.ok(developer, 'dedicated GPS developer profile is required');
  assert.equal(developer.extends, 'preview-gps');
  assert.equal(developer.channel, 'preview-gps-developer');
  assert.equal(developer.env.APP_ENV, 'preview');
  assert.equal(developer.env.APP_VARIANT, 'gps-developer-test');
  assert.equal(developer.env.EXPO_PUBLIC_DEMO_MODE_ENABLED, 'true');
  assert.notEqual(developer.developmentClient, true);
  const result = evaluate({
    EAS_BUILD_PROFILE: 'preview-gps-developer',
    APP_VARIANT: 'gps-developer-test',
    EXPO_PUBLIC_DEMO_MODE_ENABLED: 'true',
  });
  assert.equal(result.status, 0, result.stderr);
  assert.equal(result.config.runtimeVersion, 'gps-developer-test-20261023-1');
  assert.equal(result.config.updates.enabled, false);
});

test('일반 preview/core/production에는 내부 개발자 플래그를 허용하지 않는다', () => {
  for (const profile of [
    'preview',
    'preview-gps',
    'preview-core',
    'verify-core-aab',
    'production',
  ]) {
    const result = evaluate({
      EAS_BUILD_PROFILE: profile,
      APP_ENV: profile === 'production' ? 'production' : 'preview',
      APP_VARIANT: 'gps-developer-test',
      EXPO_PUBLIC_DEMO_MODE_ENABLED: 'true',
    });
    assert.notEqual(result.status, 0, profile);
  }
});

test('명시된 내부 EAS 프로필은 APP_ENV 오설정으로 릴리스 검증을 우회하지 못한다', () => {
  for (const [profile, variant, track] of internalProfiles) {
    const result = evaluate({
      EAS_BUILD_PROFILE: profile,
      APP_ENV: 'development',
      APP_VARIANT: variant,
      EXPO_PUBLIC_RELEASE_TRACK: track,
      EXPO_PUBLIC_API_BASE_URL: 'http://localhost',
    });
    assert.notEqual(result.status, 0, profile);
  }
});

test('production에서는 모든 내부 APP_VARIANT를 거부해 운영 OTA 정책을 보호한다', () => {
  for (const variant of ['gps-test', 'core-test', 'gps-developer-test']) {
    const result = evaluate({
      EAS_BUILD_PROFILE: 'production',
      APP_ENV: 'production',
      APP_VARIANT: variant,
    });
    assert.notEqual(result.status, 0, variant);
  }
});

test('내부 EAS 프로필과 변형·트랙이 어긋나면 빌드를 거부한다', () => {
  for (const [profile, variant, track, demo] of internalProfiles) {
    const good = {
      EAS_BUILD_PROFILE: profile,
      APP_VARIANT: variant,
      EXPO_PUBLIC_RELEASE_TRACK: track,
      EXPO_PUBLIC_DEMO_MODE_ENABLED: String(demo),
    };
    assert.equal(evaluate(good).status, 0, profile);
    assert.notEqual(evaluate({ ...good, APP_VARIANT: '' }).status, 0, profile);
    assert.notEqual(
      evaluate({ ...good, EXPO_PUBLIC_RELEASE_TRACK: track === 'core' ? 'gps' : 'core' }).status,
      0,
      profile,
    );
  }
});

test('EAS 아카이브는 앱/계약은 포함하고 로컬 비밀값·다른 서비스·생성물은 제외한다', () => {
  const boundary = new URL('../../.easignore', import.meta.url);
  assert.ok(existsSync(boundary), 'root EAS archive boundary is required');
  const matcher = ignore().add(readFileSync(boundary, 'utf8'));
  for (const file of [
    'frontend/app.config.ts',
    'frontend/assets/branding/icon.png',
    'frontend/.env.example',
    'frontend/.env.production.example',
    'contracts/ai/request.json',
  ]) {
    assert.equal(matcher.ignores(file), false, file);
  }
  for (const file of [
    '.git/config',
    'backend/src/App.java',
    'ai/app/main.py',
    'infra/.env.prod',
    'docs/notes.md',
    'frontend/.env',
    'frontend/.env.local',
    'frontend/google-services.json',
    'frontend/credentials.json',
    'frontend/upload.jks',
    'frontend/private.pem',
    'frontend/node_modules/a/index.js',
    'frontend/android/app/build/a.apk',
    'frontend/.expo/config.json',
    'frontend/dist/app.js',
    'frontend/client.log',
    'frontend/test.aab',
  ]) {
    assert.equal(matcher.ignores(file), true, file);
  }
});

test('EAS 아카이브는 기존 비밀 파일·임시 토큰 제외 규칙을 보존한다', () => {
  const matcher = ignore().add(readFileSync(new URL('../../.easignore', import.meta.url), 'utf8'));
  for (const file of [
    'frontend/firebase-service-account.json',
    'contracts/firebase-service-account-prod.json',
    'frontend/tmp_session.token',
    'contracts/tmp_import.token',
    'frontend/tmp_keys.json',
    'frontend/tmp_private/credentials.txt',
    'frontend/tmp/debug.txt',
    'frontend/.secrets/service-account.json',
    'frontend/application-secret.yml',
    'contracts/application-local-secret.yaml',
    'contracts/public-data-sync-kit/config.json',
    'frontend/build/local-output.txt',
  ]) {
    assert.equal(matcher.ignores(file), true, file);
  }
});
