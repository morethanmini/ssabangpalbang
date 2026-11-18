import { readFile } from 'node:fs/promises';
import * as ts from 'typescript';
import { loadModule } from './loadModule.mjs';

// Execute production TSX and event handlers. Only native rendering/hooks are substituted.
export async function mount(name, props, extra = {}, relative) {
  const input = await readFile(new URL(relative ?? `../${name}.tsx`, import.meta.url), 'utf8');
  const file = ts.createSourceFile(name, input, ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX);
  const code =
    file.statements
      .filter((s) => !ts.isImportDeclaration(s))
      .map((s) => s.getText(file))
      .join('\n') + (relative ? `\nexport { ${name} };` : '');
  const { outputText } = ts.transpileModule(code, {
    compilerOptions: {
      module: ts.ModuleKind.CommonJS,
      target: ts.ScriptTarget.ES2022,
      jsx: ts.JsxEmit.React,
    },
  });
  const slots = [],
    effects = [],
    cleanups = [];
  let cursor = 0,
    dirty = false,
    tree;
  const same = (a, b) => a && b && a.length === b.length && a.every((x, i) => Object.is(x, b[i]));
  const useState = (initial) => {
    const i = cursor++;
    if (!(i in slots)) slots[i] = typeof initial === 'function' ? initial() : initial;
    return [
      slots[i],
      (next) => {
        slots[i] = typeof next === 'function' ? next(slots[i]) : next;
        dirty = true;
      },
    ];
  };
  const useRef = (initial) => {
    const i = cursor++;
    return (slots[i] ??= { current: initial });
  };
  const useEffect = (fn, deps) => {
    const i = cursor++;
    if (!same(slots[i], deps)) {
      slots[i] = deps;
      effects.push(() => {
        cleanups[i]?.();
        cleanups[i] = fn();
      });
    }
  };
  const useCallback = (fn, deps) => {
    const i = cursor++;
    if (!same(slots[i]?.deps, deps)) slots[i] = { fn, deps };
    return slots[i].fn;
  };
  const React = {
    createElement: (type, p, ...children) => ({ type, props: { ...p, children }, children }),
    Fragment: 'fragment',
  };
  const bindings = {
    React,
    useState,
    useRef,
    useEffect,
    useLayoutEffect: useEffect,
    useCallback,
    useId: () => 'synthetic-activation',
    useFocusEffect: (fn) => useEffect(fn, [fn]),
    StyleSheet: { create: (x) => x },
    View: 'View',
    Text: 'Text',
    Pressable: 'Pressable',
    TextInput: 'TextInput',
    ScrollView: 'ScrollView',
    FlatList: ({data,renderItem,ListHeaderComponent,ListEmptyComponent,ListFooterComponent}) => [ListHeaderComponent, ...data.map((item,index)=>renderItem({item,index})), data.length?null:ListEmptyComponent, ListFooterComponent],
    KeyboardAvoidingView: 'KeyboardAvoidingView',
    Modal: 'Modal',
    ActivityIndicator: 'Spinner',
    Platform: { OS: 'android' },
    AppState: { currentState: 'active', addEventListener: () => ({ remove() {} }) },
    Alert: { alert() {} },
    useSafeAreaInsets: () => ({ top: 0, bottom: 0 }),
    Ionicons: 'Icon',
    GlassIconButton: 'GlassIconButton',
    AdPhotoGallery: 'Gallery',
    DARK_GREEN_COLOR: '#10271E',
    LABEL_COLOR: '#374151',
    BORDER_COLOR: '#E5E9E6',
    SURFACE_COLOR: '#FFFFFF',
    SOFT_GREEN_COLOR: '#EDF7F0',
    MODAL_SCRIM_COLOR: 'rgba(16,39,30,.48)',
    ERROR_COLOR: '#E1483F',
    SCREEN_BACKGROUND_COLOR: '#F7F8F7',
    TAB_LABEL_FONT_BOLD: 'bold',
    TAB_LABEL_FONT_SEMIBOLD: 'semibold',
    ...(await loadModule('presaleDetail')),
    ...(await loadModule('presaleInquiry')),
    randomUUID: () => '00000000-0000-4000-8000-000000000001',
    ...extra,
  };
  const exports = {};
  new Function('exports', ...Object.keys(bindings), outputText)(
    exports,
    ...Object.values(bindings),
  );
  function render() {
    cursor = 0;
    dirty = false;
    tree = exports[name](props);
    while (effects.length) effects.shift()();
    return tree;
  }
  render();
  return {
    props,
    get tree() {
      return tree;
    },
    render,
    async settle() {
      for (let i = 0; i < 8; i++) {
        await new Promise(setImmediate);
        if (dirty) render();
      }
    },
    unmount() {
      cleanups.forEach((fn) => fn?.());
    },
  };
}
export function nodes(tree) {
  if (tree == null || typeof tree === 'boolean') return [];
  if (Array.isArray(tree)) return tree.flatMap(nodes);
  if (typeof tree !== 'object') return [tree];
  if (typeof tree.type === 'function') return nodes(tree.type(tree.props));
  return [tree, ...nodes(tree.children)];
}
export const control = (view, label) =>
  nodes(view.tree).find((n) => n?.props?.accessibilityLabel === label);
export const words = (view) =>
  nodes(view.tree)
    .filter((n) => typeof n === 'string')
    .join(' ');
