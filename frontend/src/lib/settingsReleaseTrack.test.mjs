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

// Render the real JSX and its lookup-state expression, not a copy of the state machine.
function findNode(node, predicate) {
  return predicate(node) ? node : ts.forEachChild(node, (child) => findNode(child, predicate));
}
const stateExpr = findNode(
  tree,
  (n) => ts.isVariableDeclaration(n) && n.name.getText(tree) === 'notificationLookupState',
).initializer;
const rowFn = findNode(
  tree,
  (n) => ts.isFunctionDeclaration(n) && n.name?.text === 'NotificationRow',
);
const card = findNode(
  tree,
  (n) =>
    ts.isJsxElement(n) &&
    n.openingElement.tagName.getText(tree) === 'View' &&
    n.openingElement.attributes.getText(tree) === 'style={styles.card}' &&
    n.getText(tree).includes('notificationLookupState'),
);
const notificationCode = ts.transpileModule(
  `${rowFn.getText(tree)}
  const notificationLookupState = ${stateExpr.getText(tree)};
  export const rendered = ${card.getText(tree)};`,
  {
    fileName: 'notification-card.tsx',
    compilerOptions: { module: ts.ModuleKind.CommonJS, jsx: ts.JsxEmit.ReactJSX },
  },
).outputText;

function notificationCard(query) {
  const jsx = (type, props) => (typeof type === 'function' ? type(props) : { type, props });
  const retry = [],
    context = {
      exports: {},
      require: () => ({ jsx, jsxs: jsx, Fragment: 'Fragment' }),
      notificationSettings: query.data,
      notificationSettingsQuery: { refetch: (opts) => retry.push(opts), ...query },
      notificationSettingsMutation: { isPending: false },
      pendingNotificationField: null,
      View: 'View',
      Text: 'Text',
      Pressable: 'Pressable',
      Switch: 'Switch',
      ActivityIndicator: 'ActivityIndicator',
      Ionicons: 'Ionicons',
      BORDER_COLOR: 'border',
      DARK_GREEN_COLOR: 'green',
      SURFACE_COLOR: 'white',
      PRIMARY_COLOR: 'mint',
      styles: {},
    };
  vm.runInNewContext(notificationCode, context);
  const nodes = [];
  function walk(n) {
    if (!n || typeof n !== 'object') return;
    if (Array.isArray(n)) return n.forEach(walk);
    nodes.push(n);
    walk(n.props.children);
  }
  walk(context.exports.rendered);
  return { nodes, retry };
}

for (const [name, query, message, canRetry] of [
  ['최초 조회', { isFetching: true }, '알림 설정을 불러오는 중이에요', false],
  ['조회 실패', { isError: true }, '알림 설정을 불러오지 못했어요', true],
  ['재조회 중', { isError: true, isFetching: true }, '알림 설정을 불러오는 중이에요', false],
  ['오프라인 대기', { fetchStatus: 'paused' }, '인터넷 연결을 확인해 주세요', false],
]) {
  test(name + '에는 항목 이름만 유지하고 스위치나 잘못된 꺼짐 상태를 제공하지 않는다', () => {
    const { nodes, retry } = notificationCard(query);
    for (const label of ['서비스 알림', '혜택·광고성 알림', message])
      assert.ok(
        nodes.some((n) => n.props.children === label),
        label,
      );
    assert.ok(!nodes.some((n) => n.type === 'Switch' || n.props.accessibilityRole === 'switch'));
    const buttons = nodes.filter((n) => n.type === 'Pressable');
    assert.equal(buttons.length, canRetry ? 1 : 0);
    if (canRetry) {
      assert.equal(buttons[0].props.accessibilityLabel, '알림 설정 다시 불러오기');
      buttons[0].props.onPress();
      assert.equal(retry.length, 1);
    }
  });
}

test('조회 성공과 캐시가 있는 재조회 실패에서는 두 스위치가 실제 저장값을 표시한다', () => {
  for (const isError of [true, false])
    for (const enabled of [true, false]) {
      const { nodes } = notificationCard({
        isError,
        data: { serviceNotificationAgreed: enabled, adNotificationAgreed: !enabled },
      });
      assert.deepEqual(
        nodes.filter((n) => n.type === 'Switch').map((n) => n.props.value),
        [enabled, !enabled],
      );
      assert.deepEqual(
        nodes
          .filter((n) => n.props.accessibilityRole === 'switch')
          .map((n) => n.props.accessibilityState.checked),
        [enabled, !enabled],
      );
      assert.ok(!nodes.some((n) => n.props.accessibilityLabel === '알림 설정 다시 불러오기'));
    }
});
