const { AndroidConfig, withAndroidManifest } = require('@expo/config-plugins');

/**
 * core(GPS 없는 선행 버전) 빌드에서 라이브러리가 기본으로 선언하는 위치 포그라운드
 * 서비스까지 merged manifest 에서 지웁니다 (FE-017, PLAY-CORE-002).
 *
 * 권한(FOREGROUND_SERVICE_LOCATION)은 app.config.ts 의 blockedPermissions 로 이미 빠지지만,
 * expo-location 의 서비스 선언(foregroundServiceType=location)은 남아 Play 심사에서 위치
 * 포그라운드 서비스를 쓰는 앱으로 오해받을 수 있어 tools:node="remove" 로 제거합니다.
 * core 에는 임장 궤적 수집이 없어 이 서비스를 시작하는 코드 경로도 없습니다.
 */
const CORE_REMOVED_SERVICES = ['expo.modules.location.services.LocationTaskService'];

function withCoreManifestCleanup(config) {
  return withAndroidManifest(config, (manifestConfig) => {
    const manifest = AndroidConfig.Manifest.ensureToolsAvailable(manifestConfig.modResults);
    const application = AndroidConfig.Manifest.getMainApplicationOrThrow(manifest);
    const services = application.service ?? [];

    for (const name of CORE_REMOVED_SERVICES) {
      const existing = services.find((service) => service.$['android:name'] === name);
      if (existing) {
        existing.$['tools:node'] = 'remove';
      } else {
        services.push({ $: { 'android:name': name, 'tools:node': 'remove' } });
      }
    }

    application.service = services;
    manifestConfig.modResults = manifest;
    return manifestConfig;
  });
}

module.exports = withCoreManifestCleanup;
