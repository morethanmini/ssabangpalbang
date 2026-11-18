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
      `export function create(available,width,setActiveId,galleryIndexForOffset,galleryStep,pager,view,fullscreen=false) {return {selectPage:${expression('selectPage')},adjustPage:${expression('adjustPage')}};}`,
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
export async function fullscreenGalleryHandlers() {
  const file = await source('../AdPhotoGallery.tsx');
  const fn = find(file, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'SwipeGallery');
  const expression = (name) => {
    const variable = find(fn, (n) => ts.isVariableDeclaration(n) && n.name.getText(file) === name);
    assert.ok(variable?.initializer, `real ${name} handler must exist`);
    return variable.initializer.getText(file);
  };
  return (
    await compile(
      `export function create(available,view,width,setActiveId,setFullscreen,pager){return {openPhoto:${expression('openPhoto')},closeViewer:${expression('closeViewer')}};}`,
    )
  ).create;
}
export async function inlinePagerKey() {
  const file = await source('../AdPhotoGallery.tsx');
  const fn = find(file, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'SwipeGallery');
  const pager = find(
    fn,
    (n) => ts.isJsxSelfClosingElement(n) && n.tagName.getText(file) === 'PhotoPager',
  );
  const key = pager.attributes.properties.find(
    (n) => ts.isJsxAttribute(n) && n.name.getText(file) === 'key',
  ).initializer.expression;
  return (
    await compile(
      `export function create(available,width,fullscreen){return ${key.getText(file)};}`,
    )
  ).create;
}
export async function inlinePagerPresentation() {
  const file = await source('../AdPhotoGallery.tsx');
  const fn = find(file, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'SwipeGallery');
  const pager = find(
    fn,
    (n) => ts.isJsxSelfClosingElement(n) && n.tagName.getText(file) === 'PhotoPager',
  );
  const value = (name) => {
    const attr = pager.attributes.properties.find(
      (n) => ts.isJsxAttribute(n) && n.name.getText(file) === name,
    );
    if (!attr) return 'undefined';
    return ts.isJsxExpression(attr.initializer)
      ? attr.initializer.expression.getText(file)
      : attr.initializer.getText(file);
  };
  return (
    await compile(
      `export function propsFor(width){return {fit:${value('fit')},height:${value('height')}};}`,
    )
  ).propsFor;
}
export async function fullscreenPageHandler() {
  const file = await source('../AdPhotoGallery.tsx');
  const fn = find(file, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'FullscreenGallery');
  assert.ok(fn, 'fullscreen gallery must exist');
  const handler = find(
    fn,
    (n) => ts.isVariableDeclaration(n) && n.name.getText(file) === 'selectPage',
  );
  return (
    await compile(
      `export function create(viewport,photos,onSelect,galleryIndexForOffset,visible=true){return ${handler.initializer.getText(file)};}`,
    )
  ).create;
}
export async function fullscreenModalContract() {
  const file = await source('../AdPhotoGallery.tsx');
  const fn = find(file, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'FullscreenGallery');
  assert.ok(fn, 'fullscreen gallery must exist');
  const modal = find(fn, (n) => ts.isJsxOpeningElement(n) && n.tagName.getText(file) === 'Modal');
  const pager = find(
    fn,
    (n) => ts.isJsxSelfClosingElement(n) && n.tagName.getText(file) === 'PhotoPager',
  );
  const value = (node, name) => {
    const init = node.attributes.properties.find(
      (n) => ts.isJsxAttribute(n) && n.name.getText(file) === name,
    ).initializer;
    return ts.isJsxExpression(init) ? init.expression.getText(file) : init.getText(file);
  };
  return (
    await compile(
      `export function propsFor(visible,onClose,viewport,view){return {visible:${value(modal, 'visible')},onRequestClose:${value(modal, 'onRequestClose')},fit:${value(pager, 'fit')},width:${value(pager, 'width')},height:${value(pager, 'height')},initialIndex:${value(pager, 'initialIndex')}};}`,
    )
  ).propsFor;
}
export async function pagerPhotoPress() {
  const file = await source('../AdPhotoGallery.tsx');
  const fn = find(file, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'PhotoPager');
  const pressable = find(
    fn,
    (n) => ts.isJsxOpeningElement(n) && n.tagName.getText(file) === 'Pressable',
  );
  assert.ok(pressable, 'photo pager needs a tappable image');
  const callback = pressable.attributes.properties.find(
    (n) => ts.isJsxAttribute(n) && n.name.getText(file) === 'onPress',
  ).initializer.expression;
  return (
    await compile(`export function create(photo,onPhotoPress){return ${callback.getText(file)};}`)
  ).create;
}

export async function presaleSelectionFactory() {
  const file = await source('../AdPlacements.tsx');
  const fn = find(file, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'useSponsoredAds');
  assert.ok(fn);
  return (
    await compile(`export function create(selectSponsoredContent, inherited, isCoreTrack = false) {
    const SourceContext = {}, useContext = () => inherited;
    ${fn.getText(file).replace(/^export /, '')}
    return useSponsoredAds;
  }`)
  ).create;
}

export async function renderSponsoredMarker() {
  const file = await source('../SponsoredCard.tsx');
  const fn = find(file, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'SponsoredMarker');
  assert.ok(fn);
  const { outputText } = ts.transpileModule(
    `export function render(React, ad, onPress, useAdMetrics = () => ({ref:null,click(){}})) {
    const Pressable='button', Text='text', View='view', styles={};
    ${fn.getText(file).replace(/^export /, '')}
    return SponsoredMarker({ad,onPress,selected:true});
  }`,
    {
      compilerOptions: {
        jsx: ts.JsxEmit.React,
        module: ts.ModuleKind.ESNext,
        target: ts.ScriptTarget.ES2022,
      },
    },
  );
  return (await import(`data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`))
    .render;
}

export async function renderAdDisclosure() {
  const file = await source('../SponsoredCard.tsx');
  const fn = find(file, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'AdDisclosure');
  assert.ok(fn);
  const { outputText } = ts.transpileModule(
    `export function render(React, category, campaignType) {
      const Text='text', View='view', styles={};
      ${fn.getText(file).replace(/^export /, '')}
      return AdDisclosure({category,campaignType});
    }`,
    {
      compilerOptions: {
        jsx: ts.JsxEmit.React,
        module: ts.ModuleKind.ESNext,
        target: ts.ScriptTarget.ES2022,
      },
    },
  );
  return (await import(`data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`))
    .render;
}

export async function presaleStatusFactory() {
  const file = await source('../usePresaleFeedStatus.ts');
  const fn = find(
    file,
    (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'usePresaleFeedStatus',
  );
  assert.ok(fn);
  return (
    await compile(`export function create(useQuery, useAuthStore, authenticatedFetch, buildPresaleFeedRequest, canRequestPresaleFeed, presaleFeedQueryOptions) {
    const isCoreTrack=false;
    ${fn.getText(file).replace(/^export /, '')}
    return usePresaleFeedStatus;
  }`)
  ).create;
}

export async function presalePresentFactory() {
  const file = await source('../usePresaleAdvertising.ts');
  const variable = find(
    file,
    (n) => ts.isVariableDeclaration(n) && n.name.getText(file) === 'present',
  );
  assert.ok(variable && ts.isCallExpression(variable.initializer));
  const callback = variable.initializer.arguments[0];
  return (
    await compile(
      `export function create(isCurrent, session, revalidating) { return ${callback.getText(file)}; }`,
    )
  ).create;
}

export async function presaleImageSourceContract() {
  const file = await source('../AdPhotoGallery.tsx');
  const pager = find(file, (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'PhotoPager');
  const image = find(
    pager,
    (n) => ts.isJsxSelfClosingElement(n) && n.tagName.getText(file) === 'Image',
  );
  const attr = image.attributes.properties.find(
    (n) => ts.isJsxAttribute(n) && n.name.getText(file) === 'source',
  );
  return (
    await compile(
      `export function sourceFor(photo,imageSource){return ${attr.initializer.expression.getText(file)};}`,
    )
  ).sourceFor;
}
export async function presaleImageForwarding() {
  const file = await source('../AdPhotoGallery.tsx');
  const values = [];
  function walk(n) {
    if (
      ts.isJsxSelfClosingElement(n) &&
      ['SwipeGallery', 'Gallery', 'PhotoPager', 'FullscreenGallery'].includes(
        n.tagName.getText(file),
      )
    ) {
      const attr = n.attributes.properties.find(
        (a) => ts.isJsxAttribute(a) && a.name.getText(file) === 'imageSource',
      );
      values.push(
        attr?.initializer && ts.isJsxExpression(attr.initializer)
          ? attr.initializer.expression.getText(file)
          : 'undefined',
      );
    }
    ts.forEachChild(n, walk);
  }
  walk(file);
  return (await compile(`export function forward(imageSource){return [${values.join(',')}];}`))
    .forward;
}

export async function renderPresaleLiveBranch() {
  const file = await source('../../../../app/(app)/presale/[id].tsx');
  const fn = find(
    file,
    (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'ActivePresaleDetail',
  );
  assert.ok(fn, 'actual active detail route must exist');
  const branch = find(fn, (n) => ts.isIfStatement(n) && n.expression.getText(file) === 'live');
  assert.ok(branch, 'actual route must gate the success Scene on validated live data');
  const code = `export function render(React,live,presaleDetailWithPhotos,imageSource,followOfficial,back,openInquiry=()=>{}){ const inquiryOpen=false,PresaleDetailScene='scene',env={apiBaseUrl:'https://api.example.test'}; ${branch.getText(file)} return null; }`;
  const { outputText } = ts.transpileModule(code, {
    compilerOptions: {
      module: ts.ModuleKind.ESNext,
      target: ts.ScriptTarget.ES2022,
      jsx: ts.JsxEmit.React,
    },
  });
  return (await import(`data:text/javascript;base64,${Buffer.from(outputText).toString('base64')}`))
    .render;
}

export async function presaleCurrentGuard() {
  const file = await source('../../../../app/(app)/presale/[id].tsx');
  const fn = find(
    file,
    (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'ActivePresaleDetail',
  );
  const variable = find(
    fn,
    (n) => ts.isVariableDeclaration(n) && n.name.getText(file) === 'isCurrent',
  );
  assert.ok(variable);
  return (
    await compile(
      `export function create(mounted,screenLive,AppState,useAuthStore,sessionVersion){const useCallback=(fn)=>fn;return ${variable.initializer.getText(file)};}`,
    )
  ).create;
}

export async function presaleOfficialAction() {
  const file = await source('../../../../app/(app)/presale/[id].tsx');
  const variable = find(
    file,
    (n) => ts.isVariableDeclaration(n) && n.name.getText(file) === 'followOfficial',
  );
  assert.ok(variable, 'production official navigation handler must exist');
  return (
    await compile(
      `export function create(confirmPresaleOfficial,query,isCurrent,telemetry,Linking,campaignId){return ${variable.initializer.getText(file)};}`,
    )
  ).create;
}

export async function presaleGalleryResetKey() {
  const file = await source('../PresaleDetailScene.tsx');
  const gallery = find(
    file,
    (n) => ts.isJsxSelfClosingElement(n) && n.tagName.getText(file) === 'AdPhotoGallery',
  );
  const key = gallery.attributes.properties.find(
    (n) => ts.isJsxAttribute(n) && n.name.getText(file) === 'key',
  );
  return (
    await compile(
      `export function keyFor(item){return ${key.initializer.expression.getText(file)};}`,
    )
  ).keyFor;
}
