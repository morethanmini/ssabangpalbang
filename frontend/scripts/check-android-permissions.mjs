#!/usr/bin/env node
/**
 * 빌드 산출물(APK/AAB)의 merged manifest 권한을 출시 트랙 기준으로 검사합니다 (FE-017).
 *
 *   node scripts/check-android-permissions.mjs <app.apk|app.aab> --track core|gps [--json]
 *
 * - APK: Android SDK build-tools 의 aapt2 로 읽습니다 (ANDROID_HOME 또는 기본 SDK 경로).
 * - AAB: bundletool 이 필요합니다. BUNDLETOOL_JAR=<bundletool.jar 경로> 를 지정하세요.
 * 금지 권한이 있으면 종료 코드 1, 문제 없으면 0 입니다.
 */
import { execFileSync } from 'node:child_process';
import { existsSync, readdirSync } from 'node:fs';
import { homedir } from 'node:os';
import { extname, join } from 'node:path';

import { evaluateManifest } from './androidPermissionPolicy.mjs';

function parseArgs(argv) {
  const args = { file: undefined, track: undefined, json: false };
  for (let i = 0; i < argv.length; i += 1) {
    const value = argv[i];
    if (value === '--track') args.track = argv[++i];
    else if (value === '--json') args.json = true;
    else if (!args.file) args.file = value;
  }
  if (!args.file || (args.track !== 'core' && args.track !== 'gps')) {
    console.error(
      '사용법: node scripts/check-android-permissions.mjs <app.apk|app.aab> --track core|gps [--json]',
    );
    process.exit(2);
  }
  return args;
}

function findAapt2() {
  const sdkRoots = [
    process.env.ANDROID_HOME,
    process.env.ANDROID_SDK_ROOT,
    process.env.LOCALAPPDATA && join(process.env.LOCALAPPDATA, 'Android', 'Sdk'),
    join(homedir(), 'Library', 'Android', 'sdk'),
    join(homedir(), 'Android', 'Sdk'),
  ].filter(Boolean);
  for (const root of sdkRoots) {
    const buildTools = join(root, 'build-tools');
    if (!existsSync(buildTools)) continue;
    const versions = readdirSync(buildTools).sort((a, b) =>
      a.localeCompare(b, undefined, { numeric: true }),
    );
    for (const version of versions.reverse()) {
      for (const name of ['aapt2.exe', 'aapt2']) {
        const candidate = join(buildTools, version, name);
        if (existsSync(candidate)) return candidate;
      }
    }
  }
  throw new Error('aapt2 를 찾지 못했습니다. ANDROID_HOME 을 설정하세요.');
}

/** aapt2 dump xmltree 출력에서 uses-permission 이름과 foregroundServiceType 을 뽑습니다. */
function readApkManifest(file) {
  const aapt2 = findAapt2();
  const tree = execFileSync(aapt2, ['dump', 'xmltree', '--file', 'AndroidManifest.xml', file], {
    encoding: 'utf8',
    maxBuffer: 64 * 1024 * 1024,
  });
  const permissions = [];
  const foregroundServiceTypes = [];
  const debuggable = /android:debuggable\(0x0101000f\)=(true|\(type 0x12\)0xffffffff)/.test(tree);
  let inPermission = false;
  for (const line of tree.split(/\r?\n/)) {
    if (/E: uses-permission(-sdk-23)? /.test(line)) {
      inPermission = true;
      continue;
    }
    if (/^\s*E: /.test(line)) inPermission = false;
    const name = inPermission && line.match(/android:name\(0x01010003\)="([^"]+)"/);
    if (name) {
      permissions.push(name[1]);
      inPermission = false;
    }
    const fgs = line.match(/android:foregroundServiceType\(0x01010599\)=(0x[0-9a-f]+)/);
    if (fgs) foregroundServiceTypes.push(...decodeForegroundServiceType(Number(fgs[1])));
  }
  return { permissions, foregroundServiceTypes, debuggable };
}

/** AAB 는 bundletool dump manifest 의 XML 텍스트에서 읽습니다. */
function readAabManifest(file) {
  const jar = process.env.BUNDLETOOL_JAR;
  if (!jar || !existsSync(jar)) {
    throw new Error('AAB 검사는 BUNDLETOOL_JAR=<bundletool.jar 경로> 가 필요합니다.');
  }
  const xml = execFileSync('java', ['-jar', jar, 'dump', 'manifest', `--bundle=${file}`], {
    encoding: 'utf8',
    maxBuffer: 64 * 1024 * 1024,
  });
  const permissions = [
    ...xml.matchAll(/<uses-permission(?:-sdk-23)?[^>]*android:name="([^"]+)"/g),
  ].map((match) => match[1]);
  const foregroundServiceTypes = [
    ...xml.matchAll(/android:foregroundServiceType="([^"]+)"/g),
  ].flatMap((match) => match[1].split('|'));
  const debuggable = /android:debuggable="true"/.test(xml);
  return { permissions, foregroundServiceTypes, debuggable };
}

const FOREGROUND_SERVICE_TYPE_BITS = {
  1: 'dataSync',
  2: 'mediaPlayback',
  4: 'phoneCall',
  8: 'location',
  16: 'connectedDevice',
  32: 'mediaProjection',
  64: 'camera',
  128: 'microphone',
};

function decodeForegroundServiceType(value) {
  return Object.entries(FOREGROUND_SERVICE_TYPE_BITS)
    .filter(([bit]) => (value & Number(bit)) !== 0)
    .map(([, name]) => name);
}

const args = parseArgs(process.argv.slice(2));
const manifest =
  extname(args.file).toLowerCase() === '.aab'
    ? readAabManifest(args.file)
    : readApkManifest(args.file);
manifest.permissions = [...new Set(manifest.permissions)].sort();
const result = evaluateManifest(manifest, args.track);

if (args.json) {
  console.log(
    JSON.stringify({ file: args.file, track: args.track, ...manifest, ...result }, null, 2),
  );
} else {
  console.log(`산출물: ${args.file}`);
  console.log(`트랙: ${args.track}${manifest.debuggable ? ' (디버그 빌드)' : ''}`);
  console.log(`\n권한 ${manifest.permissions.length}개`);
  for (const name of manifest.permissions) console.log(`  - ${name}`);
  console.log(
    `\n포그라운드 서비스 유형: ${[...new Set(manifest.foregroundServiceTypes)].join(', ') || '없음'}`,
  );
  for (const message of result.warnings) console.log(`\n⚠️  ${message}`);
  for (const message of result.errors) console.log(`\n❌ ${message}`);
  console.log(result.errors.length === 0 ? '\n✅ 통과' : `\n❌ 실패 (${result.errors.length}건)`);
}

process.exit(result.errors.length === 0 ? 0 : 1);
