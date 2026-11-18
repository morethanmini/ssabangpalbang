import assert from 'node:assert/strict';
import { Buffer } from 'node:buffer';
import { readFile } from 'node:fs/promises';
import test from 'node:test';
import * as ts from 'typescript';

const source = await readFile(new URL('./mapSheetControls.ts', import.meta.url), 'utf8');
const { outputText } = ts.transpileModule(source, {
  compilerOptions: {
    module: ts.ModuleKind.ESNext,
    target: ts.ScriptTarget.ES2022,
  },
});
const { isMapSheetExpanded } = await import(
  `data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`
);

test('시트를 위로 움직이는 즉시 펼침 상태로 판단한다', () => {
  assert.equal(isMapSheetExpanded(0), false);
  assert.equal(isMapSheetExpanded(0.01), true);
  assert.equal(isMapSheetExpanded(1), true);
  assert.equal(isMapSheetExpanded(3), true);
});

test('열린 시설 필터 전체가 목록 시트보다 앞에 그려진다', async () => {
  const screen = await readFile(new URL('../../../app/(app)/(tabs)/map.tsx', import.meta.url), 'utf8');
  assert.match(screen, /filterPanel:\s*\{[^}]*zIndex:\s*SHEET_LAYER_Z_INDEX\s*\+\s*1,/);
  assert.match(screen, /sheetWindow:\s*\{[^}]*zIndex:\s*SHEET_LAYER_Z_INDEX,/);
});

test('지도 차원 전환은 위치 추적을 끊지 않고 자유 탐색·위치 추적에 같은 기울기를 적용한다', async () => {
  const mapScreen = await readFile(new URL('../../../app/(app)/(tabs)/map.tsx', import.meta.url), 'utf8');
  const toggle = mapScreen.match(/const toggleMapDimension = ([\s\S]+?);/)?.[1];
  assert.ok(toggle?.includes('setIs3dEnabled'));
  assert.doesNotMatch(toggle, /moveCamera|setIsFollowingUser/);
  assert.match(mapScreen, /const dimensionPitch = is3dEnabled \? 35 : 0/);
  assert.match(mapScreen, /if \(!isFollowingUser\)\s*\{\s*cameraRef\.current\?\.setCamera\(\{\s*pitch: dimensionPitch/);
  assert.match(mapScreen, /if \(lastDimensionPitch\.current === dimensionPitch\) return/);
  const camera = mapScreen.match(/<Mapbox\.Camera\s+[\s\S]*?\/>/)?.[0];
  assert.ok(camera);
  assert.match(camera, /followPitch=\{dimensionPitch\}/);
  assert.doesNotMatch(camera, /\bpitch=\{0\}/);
});
