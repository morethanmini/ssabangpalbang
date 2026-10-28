import assert from 'node:assert/strict';
import { Buffer } from 'node:buffer';
import { readFile } from 'node:fs/promises';
import * as ts from 'typescript';

// Execute the real component's wiring expressions, without mocking cache/media behavior.
// AST extraction deliberately fails if the component seam moves instead of silently testing a copy.
async function source(relative) {
  const url = new URL(relative, import.meta.url);
  return ts.createSourceFile(
    url.pathname,
    await readFile(url, 'utf8'),
    ts.ScriptTarget.Latest,
    true,
    ts.ScriptKind.TSX,
  );
}
function find(node, predicate) {
  if (predicate(node)) return node;
  return ts.forEachChild(node, (child) => find(child, predicate));
}
async function compile(code) {
  const { outputText } = ts.transpileModule(code, {
    compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022 },
  });
  return import(`data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`);
}
export async function listingCardPropsExpression() {
  const parent = await source('../AdPlacements.tsx');
  const section = find(
    parent,
    (n) => ts.isJsxSelfClosingElement(n) && n.tagName.getText(parent) === 'ListingSection',
  );
  assert.ok(section, 'real ContextualDetailAds ListingSection must exist');
  const media = section.attributes.properties.find(
    (n) => ts.isJsxAttribute(n) && n.name.getText(parent) === 'sponsoredAds',
  );
  assert.ok(
    media?.initializer && ts.isJsxExpression(media.initializer),
    'parent must pass public ad media',
  );
  const file = await source('../ListingSection.tsx');
  const card = find(
    file,
    (n) => ts.isJsxSelfClosingElement(n) && n.tagName.getText(file) === 'SponsoredCard',
  );
  assert.ok(card, 'real ListingSection SponsoredCard must exist');
  const attribute = card.attributes.properties.find(
    (n) => ts.isJsxAttribute(n) && n.name.getText(file) === 'ad',
  );
  assert.ok(attribute?.initializer && ts.isJsxExpression(attribute.initializer));
  return (
    await compile(
      `export function propsFor(item, ads, formatListingPrice, listingSponsoredCard) { const sponsoredAds = ${media.initializer.expression.getText(parent)}; return ${attribute.initializer.expression.getText(file)}; }`,
    )
  ).propsFor;
}
export async function apartmentFavoriteSuccessFactory() {
  const file = await source('../../../../app/(app)/apartment/[id].tsx');
  const variable = (name) =>
    find(file, (n) => ts.isVariableDeclaration(n) && n.name.getText(file) === name);
  const mutation = variable('favoriteMutation');
  assert.ok(mutation && ts.isCallExpression(mutation.initializer));
  const options = mutation.initializer.arguments[0];
  assert.ok(ts.isObjectLiteralExpression(options));
  const success = options.properties.find(
    (n) => ts.isPropertyAssignment(n) && n.name.getText(file) === 'onSuccess',
  );
  const key = variable('apartmentDetailQueryKey');
  assert.ok(success && key?.initializer, 'actual favorite success and detail key must exist');
  return (
    await compile(
      `const apartmentDetailQueryKey = ${key.initializer.getText(file)}; export function create(queryClient, apartmentId) { return ${success.initializer.getText(file)}; }`,
    )
  ).create;
}

export async function listingDetailSelectionFactory() {
  const file = await source('../AdPreviewExperience.tsx');
  const variable = find(
    file,
    (n) => ts.isVariableDeclaration(n) && n.name.getText(file) === 'source',
  );
  assert.ok(variable && ts.isObjectLiteralExpression(variable.initializer));
  const open = variable.initializer.properties.find(
    (n) => ts.isPropertyAssignment(n) && n.name.getText(file) === 'open',
  );
  return (
    await compile(
      `export function create(setSelectedListing, setNotice, normalizeListingCard, buildListingDetailPresentation, setSelectedPresale = () => {}, buildPresaleDetail = () => null, now = Date.now()) { return ${open.initializer.getText(file)}; }`,
    )
  ).create;
}
export async function presaleGalleryProps() {
  const file = await source('../PresaleDetailScene.tsx');
  const gallery = find(
    file,
    (n) => ts.isJsxSelfClosingElement(n) && n.tagName.getText(file) === 'AdPhotoGallery',
  );
  assert.ok(gallery, 'presale must use the shared gallery');
  const value = (name) =>
    gallery.attributes.properties
      .find((n) => ts.isJsxAttribute(n) && n.name.getText(file) === name)
      .initializer.expression.getText(file);
  return (
    await compile(
      `export function propsFor(item) { return {photos:${value('photos')},representativeId:${value('representativeId')}}; }`,
    )
  ).propsFor;
}
export async function listingDetailGalleryProps() {
  const file = await source('../ListingDetailScene.tsx');
  const gallery = find(
    file,
    (n) => ts.isJsxSelfClosingElement(n) && n.tagName.getText(file) === 'AdPhotoGallery',
  );
  assert.ok(gallery, 'detail must render its shared photo viewer');
  const value = (name) =>
    gallery.attributes.properties
      .find((n) => ts.isJsxAttribute(n) && n.name.getText(file) === name)
      .initializer.expression.getText(file);
  return (
    await compile(
      `export function propsFor(media, row) { return {photos:${value('photos')},representativeId:${value('representativeId')}}; }`,
    )
  ).propsFor;
}
export async function presaleSwipeEnabled() {
  const file = await source('../PresaleDetailScene.tsx');
  const gallery = find(
    file,
    (n) => ts.isJsxSelfClosingElement(n) && n.tagName.getText(file) === 'AdPhotoGallery',
  );
  const attr = gallery.attributes.properties.find(
    (n) => ts.isJsxAttribute(n) && n.name.getText(file) === 'swipe',
  );
  const expression = !attr ? 'false' : (attr.initializer?.expression?.getText(file) ?? 'true');
  return (await compile(`export const enabled=${expression};`)).enabled;
}
export async function swipeGalleryHandlers() {
  const file = await source('../AdPhotoGallery.tsx');
  const fn = find(file, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'SwipeGallery');
  assert.ok(fn, 'swipe gallery implementation must exist');
  const expression = (name) =>
    find(
      fn,
      (n) => ts.isVariableDeclaration(n) && n.name.getText(file) === name,
    ).initializer.getText(file);
  return (
    await compile(
      `export function create(available,width,setActiveId,galleryIndexForOffset,galleryStep,pager,view) {return {selectPage:${expression('selectPage')},adjustPage:${expression('adjustPage')}};}`,
    )
  ).create;
}
export async function photoPagerInitializer() {
  const file = await source('../AdPhotoGallery.tsx');
  const fn = find(file, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'PhotoPager');
  const variable = find(
    fn,
    (n) => ts.isVariableDeclaration(n) && n.name.getText(file) === 'initialize',
  );
  assert.ok(variable?.initializer, 'pager needs real layout initialization');
  return (
    await compile(
      `export function create(initialOffset,initialized,pagerRef){return ${variable.initializer.getText(file)};}`,
    )
  ).create;
}
