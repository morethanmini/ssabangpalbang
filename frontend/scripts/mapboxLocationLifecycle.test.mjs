import assert from 'node:assert/strict';
import { mkdtempSync, mkdirSync, readFileSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, dirname } from 'node:path';
import { createRequire } from 'node:module';
import test from 'node:test';
const require = createRequire(import.meta.url);
const {
  patchLocationModule,
  patchPackage,
} = require('../plugins/with-mapbox-location-lifecycle.js');
const packageRoot = dirname(require.resolve('@rnmapbox/maps/package.json'));
const relative = 'android/src/main/java/com/rnmapbox/rnmbx/modules/RNMBXLocationModule.kt';
const installed = readFileSync(join(packageRoot, relative), 'utf8');

test('설치된 Mapbox 위치 모듈의 중복 시작을 제거하고 단일 start/stop 균형을 유지한다', () => {
  const patched = patchLocationModule(installed);
  const start = patched.match(
    /override fun start\(minDisplacement: Double\) \{([\s\S]*?)\n    }/,
  )[1];
  assert.match(start, /if \(isEnabled\) return/);
  assert.doesNotMatch(start, /startCounted\(/);
  assert.equal(start.match(/startLocationManager\(\)/g).length, 1);
  assert.match(
    patched,
    /private fun startLocationManager\(\)[\s\S]*?locationManager.startCounted\(\)/,
  );
  assert.match(
    patched,
    /private fun stopLocationManager\(\)[\s\S]*?locationManager.stopCounted\(\)/,
  );
  assert.equal(patchLocationModule(patched), patched);
});
test('prebuild 패치는 고정 SDK의 실제 파일에 한 번만 적용되며 SDK 변경 시 실패한다', () => {
  const root = mkdtempSync(join(tmpdir(), 'fe015-mapbox-'));
  try {
    mkdirSync(dirname(join(root, relative)), { recursive: true });
    writeFileSync(join(root, 'package.json'), JSON.stringify({ version: '10.3.5' }));
    writeFileSync(join(root, relative), installed);
    patchPackage(root);
    const patched = readFileSync(join(root, relative), 'utf8');
    patchPackage(root);
    assert.equal(readFileSync(join(root, relative), 'utf8'), patched);
    writeFileSync(join(root, 'package.json'), JSON.stringify({ version: 'changed' }));
    assert.throws(() => patchPackage(root), /재검토/);
  } finally {
    rmSync(root, { recursive: true, force: true });
  }
});
test('예상하지 않은 네이티브 소스에 패치를 조용히 적용하지 않는다', () => {
  assert.throws(() => patchLocationModule('unexpected source'), /구조가 달라졌습니다/);
  assert.match(
    readFileSync(new URL('../app.config.ts', import.meta.url), 'utf8'),
    /with-mapbox-location-lifecycle/,
  );
});
