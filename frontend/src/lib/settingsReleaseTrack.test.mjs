import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';
import * as ts from 'typescript';

// 실제 설정 화면의 음성 섹션 JSX를 실행한다. 별도의 조건 복사본을 테스트하지 않는다.
const source = readFileSync(new URL('../../app/(app)/settings.tsx', import.meta.url), 'utf8');
const tree = ts.createSourceFile(
  'settings.tsx',
  source,
  ts.ScriptTarget.Latest,
  true,
  ts.ScriptKind.TSX,
);
let voiceTitle;
function visit(node) {
  if (ts.isJsxText(node) && node.text.trim() === '음성 안내') voiceTitle = node;
  ts.forEachChild(node, visit);
}
visit(tree);
assert.ok(voiceTitle, '음성 섹션이 GPS 설정에 존재해야 한다');
let section = voiceTitle.parent;
while (section && !ts.isJsxExpression(section)) section = section.parent;
assert.ok(section, '제목과 토글을 포함한 음성 섹션에 트랙별 렌더 조건이 있어야 한다');
const code = ts.transpileModule(`export const rendered = <>${section.getText(tree)}</>;`, {
  fileName: 'voice-section.tsx',
  compilerOptions: { module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX },
}).outputText;

function render(isCoreTrack, { enabled = true, loaded = true } = {}) {
  const updates = [];
  const jsx = (type, props) => ({ type, props });
  const context = {
    exports: {},
    require: () => ({ jsx, jsxs: jsx, Fragment: 'Fragment' }),
    isCoreTrack,
    SectionTitle: 'SectionTitle',
    View: 'View',
    NotificationRow: 'NotificationRow',
    styles: { card: 'card' },
    palbangiPreference: { enabled, loaded, setEnabled: (value) => updates.push(value) },
  };
  vm.runInNewContext(code, context);
  const nodes = [];
  function collect(node) {
    if (!node || typeof node !== 'object') return;
    if (Array.isArray(node)) return node.forEach(collect);
    nodes.push(node);
    collect(node.props?.children);
  }
  collect(context.exports.rendered);
  return { nodes, updates };
}

test('core 설정에는 음성 안내 제목과 자동 음성 토글이 모두 없다', () => {
  const { nodes } = render(true);
  assert.equal(
    nodes.some((node) => node.type === 'SectionTitle'),
    false,
  );
  assert.equal(
    nodes.some((node) => node.type === 'NotificationRow'),
    false,
  );
});

test('GPS 설정은 자동 음성 토글의 켜기·끄기를 유지한다', () => {
  for (const enabled of [true, false]) {
    const { nodes, updates } = render(false, { enabled });
    assert.ok(
      nodes.some((node) => node.type === 'SectionTitle' && node.props.children === '음성 안내'),
    );
    const row = nodes.find((node) => node.type === 'NotificationRow');
    assert.equal(row.props.title, '자동 음성 안내');
    assert.equal(row.props.value, enabled);
    assert.equal(row.props.isDisabled, false);
    row.props.onPress();
    assert.deepEqual(updates, [!enabled]);
  }
});

test('GPS 설정을 아직 읽지 못한 상태에서는 음성 토글이 비활성이다', () => {
  const { nodes } = render(false, { loaded: false });
  assert.equal(nodes.find((node) => node.type === 'NotificationRow').props.isDisabled, true);
});
