const { withDangerousMod } = require('@expo/config-plugins');
const { readFileSync, writeFileSync } = require('node:fs');
const { dirname, join } = require('node:path');

const SOURCE = 'android/src/main/java/com/rnmapbox/rnmbx/modules/RNMBXLocationModule.kt';
const ORIGINAL = `    override fun start(minDisplacement: Double) {
        isEnabled = true
        mMinDisplacement = minDisplacement.toFloat()
        locationManager?.startCounted()
        startLocationManager()
    }`;
const PATCHED = `    override fun start(minDisplacement: Double) {
        // FE-015: one counted start per native module; stopLocationManager balances it.
        if (isEnabled) return
        isEnabled = true
        mMinDisplacement = minDisplacement.toFloat()
        startLocationManager()
    }`;

/** 10.3.5는 start와 startLocationManager에서 각각 +1, stop에서는 -1만 수행한다. */
function patchLocationModule(source) {
  const normalized = source.replace(/\r\n/g, '\n');
  if (normalized.includes(PATCHED)) return normalized;
  if (normalized.split(ORIGINAL).length !== 2) {
    throw Error('FE-015: Mapbox 위치 모듈 구조가 달라졌습니다. 시작/종료 균형을 재검토하세요.');
  }
  return normalized.replace(ORIGINAL, PATCHED);
}

function patchPackage(packageRoot) {
  const version = JSON.parse(readFileSync(join(packageRoot, 'package.json'), 'utf8')).version;
  if (version !== '10.3.5')
    throw Error(`FE-015: @rnmapbox/maps ${version}의 위치 종료 동작을 재검토하세요.`);
  const file = join(packageRoot, SOURCE);
  const source = readFileSync(file, 'utf8');
  const patched = patchLocationModule(source);
  if (patched !== source) writeFileSync(file, patched);
}

module.exports = (config) =>
  withDangerousMod(config, [
    'android',
    async (mod) => {
      const packageRoot = dirname(
        require.resolve('@rnmapbox/maps/package.json', {
          paths: [mod.modRequest.projectRoot],
        }),
      );
      patchPackage(packageRoot);
      return mod;
    },
  ]);
module.exports.patchLocationModule = patchLocationModule;
module.exports.patchPackage = patchPackage;
