import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { Buffer } from 'node:buffer';
import test from 'node:test';
import * as ts from 'typescript';
const source = await readFile(new URL('./adPhotos.ts', import.meta.url), 'utf8');
const { outputText } = ts.transpileModule(source, {
  compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022 },
});
const model = await import(
  `data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`
);
const now = Date.parse('2026-10-27T01:00:00Z');
const photo = (id, overrides = {}) => ({
  id,
  url: `https://cdn.example.test/${id}.png`,
  ...overrides,
});
test('photo normalization excludes expired, unsafe, private and duplicate entries without copying metadata', () => {
  const input = [
    photo('a', { storageKey: 'private', rightsEvidence: 'private', adminId: 5 }),
    photo('a'),
    photo('b', { url: 'http://cdn.example.test/b' }),
    photo('c', { url: 'https://user:password@cdn.example.test/c' }),
    photo('d', { url: 'https://cdn.example.test/d#fragment' }),
    photo('e', { expiresAt: '2026-10-27T00:59:59Z' }),
    photo('f', { url: 'https://localhost/f' }),
    photo('g', { url: 'https://127.0.0.1/g' }),
    photo('h', { url: 'https://cdn.example.test/api/v1/admin/bm/photos' }),
    photo('i', { expiresAt: 'invalid' }),
    photo('j', { expiresAt: '2026-10-27T02:00:00Z' }),
  ];
  assert.deepEqual(model.normalizeAdPhotos(input, now), [
    photo('a'),
    photo('j', { expiresAt: '2026-10-27T02:00:00Z' }),
  ]);
});
test('only twenty valid photos are accepted and unknown/empty payloads are empty', () => {
  assert.equal(
    model.normalizeAdPhotos(
      Array.from({ length: 21 }, (_, i) => photo(String(i))),
      now,
    ).length,
    20,
  );
  for (const input of [null, {}, 'photos', [], [{ id: '', url: 'https://example.test/x' }]])
    assert.deepEqual(model.normalizeAdPhotos(input, now), []);
});
test('gallery starts at the representative, clamps navigation and falls back when the active image fails', () => {
  const photos = [photo('a'), photo('b'), photo('c')];
  assert.deepEqual(model.galleryView(photos, 'b', null, []), {
    photo: photo('b'),
    index: 1,
    count: 3,
  });
  assert.equal(model.galleryStep(0, -1, 3), 0);
  assert.equal(model.galleryStep(2, 1, 3), 2);
  assert.equal(model.galleryStep(1, 1, 3), 2);
  assert.deepEqual(model.galleryView(photos, 'b', 'c', ['https://cdn.example.test/c.png']), {
    photo: photo('b'),
    index: 1,
    count: 2,
  });
  assert.deepEqual(model.galleryView([photo('x')], 'x', 'b', []), {
    photo: photo('x'),
    index: 0,
    count: 1,
  });
});
test('empty and all-failed galleries have no invented counter or image', () => {
  assert.deepEqual(model.galleryView([], null, null, []), { photo: null, index: 0, count: 0 });
  assert.deepEqual(model.galleryView([photo('a')], 'a', null, ['https://cdn.example.test/a.png']), {
    photo: null,
    index: 0,
    count: 0,
  });
});
test('card chooses a normalized representative before the old fallback image', () => {
  assert.equal(
    model.representativePhoto([photo('a'), photo('b')], 'b', now)?.url,
    'https://cdn.example.test/b.png',
  );
  assert.equal(model.representativePhoto([photo('a')], 'missing', now)?.id, 'a');
  assert.equal(model.representativePhoto([], null, now), null);
});
