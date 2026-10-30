import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { Buffer } from 'node:buffer';
import * as ts from 'typescript';
async function source(path) {
  return ts.createSourceFile(
    path,
    await readFile(new URL(path, import.meta.url), 'utf8'),
    ts.ScriptTarget.Latest,
    true,
    ts.ScriptKind.TSX,
  );
}
function find(node, test) {
  return test(node) ? node : ts.forEachChild(node, (child) => find(child, test));
}
const element = (file, name) =>
  find(file, (n) => ts.isJsxSelfClosingElement(n) && n.tagName.getText(file) === name);
function attribute(file, node, name) {
  const a = node?.attributes.properties.find(
    (a) => ts.isJsxAttribute(a) && a.name.getText(file) === name,
  );
  return a?.initializer && ts.isJsxExpression(a.initializer)
    ? a.initializer.expression.getText(file)
    : a
      ? 'true'
      : 'undefined';
}
async function compile(text) {
  const { outputText } = ts.transpileModule(text, {
    compilerOptions: {
      module: ts.ModuleKind.ESNext,
      target: ts.ScriptTarget.ES2022,
      jsx: ts.JsxEmit.React,
    },
  });
  return import(`data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`);
}
export async function listingModelsWiring() {
  const f = await source('../AdPlacements.tsx');
  const v = find(f, (n) => ts.isVariableDeclaration(n) && n.name.getText(f) === 'listingModels');
  assert.ok(v);
  return (
    await compile(
      `export function model(ads,liveListings,listingModelsFromSponsored){return ${v.initializer.getText(f)};}`,
    )
  ).model;
}
export async function listingOpenWiring() {
  const f = await source('../AdPlacements.tsx'),
    n = element(f, 'ListingSection');
  assert.ok(n);
  return (
    await compile(
      `export function handler(ads,source,liveListings,router,setOpen,listingNavigationTargets){return ${attribute(f, n, 'onOpenListing')};}`,
    )
  ).handler;
}
export async function listingGalleryWiring() {
  const f = await source('../ListingDetailScene.tsx'),
    photos = element(f, 'ListingDetailPhotos'),
    gallery = element(f, 'AdPhotoGallery');
  return (
    await compile(
      `export function props(row,media,photoRevision,imageSource){return {key:${attribute(f, photos, 'key')},imageSource:${attribute(f, gallery, 'imageSource')},swipe:${attribute(f, gallery, 'swipe')}};}`,
    )
  ).props;
}
export async function listingLiveRender() {
  const f = await source('../../../../app/(app)/listing/[id].tsx');
  const fn = find(f, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'ActiveListingDetail');
  assert.ok(fn, 'actual active listing route');
  const branch = find(fn, (n) => ts.isIfStatement(n) && n.expression.getText(f) === 'live');
  assert.ok(branch, 'validated LIVE branch');
  return (
    await compile(
      `export function render(React,live,listingCardForDisplay,listingDetailMedia,imageSource,back){const ListingDetailScene='scene',env={apiBaseUrl:'https://api.example.test'};${branch.getText(f)}return null;}`,
    )
  ).render;
}
