import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { Buffer } from 'node:buffer';
import test from 'node:test';
import * as ts from 'typescript';
import {
  swipeGalleryHandlers,
  photoPagerInitializer,
  fullscreenGalleryHandlers,
  fullscreenPageHandler,
  fullscreenModalContract,
  pagerPhotoPress,
  inlinePagerKey,
  inlinePagerPresentation,
} from './testUtils/componentContracts.mjs';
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
test('swipe offset selects the nearest page and clamps bounce/overflow without accepting invalid measurements', () => {
  for (const [offset, width, count, want] of [
    [0, 100, 3, 0],
    [49, 100, 3, 0],
    [51, 100, 3, 1],
    [200, 100, 3, 2],
    [-70, 100, 3, 0],
    [900, 100, 3, 2],
    [50, 100, 1, 0],
    [1, 0, 3, null],
    [NaN, 100, 3, null],
    [Infinity, 100, 3, null],
    [1, Infinity, 3, null],
    [1, 100, 0, null],
    [1, 100, 1.5, null],
  ])
    assert.equal(model.galleryIndexForOffset(offset, width, count), want);
});
test('actual swipe handlers select photo IDs from scroll offsets and navigate via accessibility without visible arrows', async () => {
  const photos = [photo('a'), photo('b'), photo('c')],
    selected = [],
    scrolled = [];
  const handlers = (await swipeGalleryHandlers())(
    photos,
    100,
    (id) => selected.push(id),
    model.galleryIndexForOffset,
    model.galleryStep,
    { current: { scrollTo: (arg) => scrolled.push(arg) } },
    { index: 1, count: 3 },
  );
  handlers.selectPage({ nativeEvent: { contentOffset: { x: 200 } } });
  handlers.selectPage({ nativeEvent: { contentOffset: { x: NaN } } });
  handlers.selectPage({ nativeEvent: { contentOffset: { x: -40 } } });
  handlers.adjustPage({ nativeEvent: { actionName: 'increment' } });
  handlers.adjustPage({ nativeEvent: { actionName: 'decrement' } });
  handlers.adjustPage({ nativeEvent: { actionName: 'activate' } });
  assert.deepEqual(selected, ['c', 'a', 'c', 'a']);
  assert.deepEqual(scrolled, [
    { x: 200, y: 0, animated: true },
    { x: 0, y: 0, animated: true },
  ]);
});
test('representative image positions the real pager after content layout, not on every counter render', async () => {
  const calls = [],
    initialized = { current: false },
    ref = { current: null };
  const initialize = (await photoPagerInitializer())({ x: 344, y: 0 }, initialized, ref);
  initialize();
  assert.equal(initialized.current, false);
  ref.current = { scrollTo: (value) => calls.push(value) };
  initialize();
  initialize();
  assert.deepEqual(calls, [{ x: 344, y: 0, animated: false }]);
});
test('only a currently available photo opens fullscreen and closing restores the inline page without resetting the photo ID', async () => {
  const selected = [],
    visible = [],
    scrolled = [];
  const actions = (await fullscreenGalleryHandlers())(
    [photo('a'), photo('b')],
    { index: 1 },
    344,
    (id) => selected.push(id),
    (flag) => visible.push(flag),
    { current: { scrollTo: (arg) => scrolled.push(arg) } },
  );
  actions.openPhoto('private-or-expired');
  assert.deepEqual(visible, []);
  actions.openPhoto('b');
  assert.deepEqual(selected, ['b']);
  assert.deepEqual(visible, [true]);
  actions.closeViewer();
  assert.deepEqual(visible, [true, false]);
  assert.deepEqual(selected, ['b']);
  // A pre-unmount scroll can be undone by the modal restoring focus to the old thumbnail.
  assert.deepEqual(scrolled, []);
});
test('inline pager remounts across viewer visibility changes and initializes at the retained selection', async () => {
  const keyFor = await inlinePagerKey(),
    photos = [photo('a'), photo('b')];
  assert.notEqual(keyFor(photos, 344, true), keyFor(photos, 344, false));
  const calls = [];
  const initialize = (await photoPagerInitializer())(
    { x: 344, y: 0 },
    { current: false },
    { current: { scrollTo: (arg) => calls.push(arg) } },
  );
  initialize();
  assert.deepEqual(calls, [{ x: 344, y: 0, animated: false }]);
});
test('fullscreen scroll uses its own measured viewport width rather than the inline thumbnail width', async () => {
  const selected = [];
  const scroll = (await fullscreenPageHandler())(
    { width: 390, height: 700 },
    [photo('a'), photo('b')],
    (id) => selected.push(id),
    model.galleryIndexForOffset,
  );
  scroll({ nativeEvent: { contentOffset: { x: 390 } } });
  scroll({ nativeEvent: { contentOffset: { x: 0 } } });
  scroll({ nativeEvent: { contentOffset: { x: NaN } } });
  assert.deepEqual(selected, ['b', 'a']);
});
test('inline presale thumbnails fill the compact frame while fullscreen retains the whole photo', async () => {
  const propsFor = await inlinePagerPresentation();
  for (const width of [274, 320, 344, 390]) {
    const props = propsFor(width);
    assert.equal(props.fit, 'cover');
    assert.equal(props.height, 190);
  }
  const fullscreenProps = (await fullscreenModalContract())(
    true,
    () => {},
    { width: 390, height: 700 },
    { index: 1 },
  );
  assert.equal(fullscreenProps.fit, 'contain');
  assert.equal(fullscreenProps.height, 700);
});
test('native modal request-close uses the real close callback and fullscreen pager contains the image at viewport height', async () => {
  let closed = 0;
  const close = () => closed++;
  const props = (await fullscreenModalContract())(
    true,
    close,
    { width: 390, height: 700 },
    { index: 1 },
  );
  assert.equal(props.visible, true);
  assert.equal(props.onRequestClose, close);
  props.onRequestClose();
  assert.equal(closed, 1);
  assert.equal(props.fit, 'contain');
  assert.equal(props.width, 390);
  assert.equal(props.height, 700);
  assert.equal(props.initialIndex, 1);
});
test('actual image press callback opens the tapped photo ID rather than the representative or row index', async () => {
  const selected = [];
  const press = (await pagerPhotoPress())(photo('b'), (id) => selected.push(id));
  press();
  assert.deepEqual(selected, ['b']);
});
