import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { runInNewContext } from 'node:vm';
import ts from 'typescript';

// Exercise the screen's actual event handlers without a device or a live create request.
const file = new URL('../../../app/(app)/study/create.tsx', import.meta.url);
const { outputText } = ts.transpileModule(readFileSync(file, 'utf8'), {
  compilerOptions: {
    jsx: ts.JsxEmit.ReactJSX,
    module: ts.ModuleKind.CommonJS,
    target: ts.ScriptTarget.ES2022,
  },
});
const rows = [
  { apartmentId: 11, name: 'River A', address: '역삼로' },
  { apartmentId: 22, name: 'Tower B', address: '도곡로' },
];

function fixture() {
  let cursor = 0;
  const slots = [];
  const env = { calls: [], exits: [], dialogs: [], query: {} };
  const react = {
    useState(initial) {
      const i = cursor++;
      if (!(i in slots)) slots[i] = initial;
      return [
        slots[i],
        (v) => {
          slots[i] = typeof v === 'function' ? v(slots[i]) : v;
        },
      ];
    },
    useRef(value) {
      return (slots[cursor++] ??= { current: value });
    },
    useCallback: (fn) => fn,
    useEffect: () => {},
  };
  const jsx = (type, props) => ({ type, props });
  const native = new Proxy(
    {
      StyleSheet: { create: (x) => x },
      BackHandler: {
        addEventListener(_, fn) {
          env.hardwareBack = fn;
          return { remove() {} };
        },
      },
    },
    { get: (o, k) => o[k] ?? k },
  );
  const modules = {
    react,
    'react/jsx-runtime': { jsx, jsxs: jsx },
    'react-native': native,
    'react-native-reanimated': {
      __esModule: true,
      default: native,
      useAnimatedStyle: () => ({}),
      useAnimatedKeyboard: () => ({ height: { value: 0 } }),
    },
    'react-native-safe-area-context': {
      useSafeAreaInsets: () => ({ bottom: 0 }),
      SafeAreaView: 'SafeAreaView',
    },
    'expo-router': {
      useRouter: () => ({
        canGoBack: () => true,
        back: () => env.exits.push('back'),
        replace: (to) => env.exits.push(to),
      }),
      useFocusEffect: (fn) => fn(),
    },
    '@/components/AppDialog': { appAlert: (...args) => env.dialogs.push(args) },
    '@/features/region/api/useRegions': {
      useDistricts: () => ({
        data: { districts: [{ districtCode: 'd', districtName: '강남구' }] },
      }),
      useDongs: () => ({
        data: { dongs: [{ dongCode: 'a', dongName: '역삼동', hasApartment: true }] },
      }),
    },
    '@/features/apartment/api/useApartmentSearch': {
      useApartmentRegionSearch: ({ keyword }) => {
        const content = rows.filter((r) =>
          (r.name + r.address).toLowerCase().includes(keyword.trim().toLowerCase()),
        );
        return { isSuccess: true, data: { content, totalElements: content.length }, ...env.query };
      },
    },
    '@/features/apartment/format': { formatPurpose: (p) => p },
    '@/features/study/api/useCreateStudy': {
      useCreateStudy: () => ({
        mutateAsync: async (payload) => {
          env.calls.push(payload);
          return { studyId: 7 };
        },
      }),
    },
  };
  const exports = {};
  runInNewContext(outputText, { exports, require: (id) => modules[id] ?? native });
  function nodes() {
    cursor = 0;
    const all = [];
    function visit(node) {
      if (Array.isArray(node)) return node.forEach(visit);
      if (!node?.props) return;
      all.push(node);
      visit(node.props.children);
    }
    visit(exports.default());
    return all;
  }
  const props = (predicate) => {
    const node = nodes().find(predicate);
    assert.ok(node, 'expected screen control');
    return node.props;
  };
  const field = (label) => props((n) => n.props.accessibilityLabel === label);
  const search = (text) => field('아파트 이름 검색').onChangeText(text);
  const pick = (name) =>
    props(
      (n) =>
        n.type === 'Pressable' &&
        n.props.children?.[0]?.props?.children?.[0]?.props?.children === name,
    ).onPress();
  const button = () =>
    props((n) => n.type === 'Pressable' && 'disabled' in n.props && !n.props.accessibilityLabel);
  const chip = (label, index = 0) =>
    nodes()
      .filter((n) => n.type === 'SelectableChip' && n.props.label === label)
      [index].props.onPress();
  const fill = () => {
    field('스터디 제목').onChangeText('팀 산책');
    field('스터디 목표').onChangeText('주변 답사');
    props((n) => n.type === 'OptionButton' && n.props.label === 'RESIDENCE').onPress();
  };
  return {
    env,
    nodes,
    props,
    field,
    search,
    pick,
    button,
    chip,
    fill,
    has: (value) => nodes().some((n) => n.type === 'Text' && n.props.children === value),
  };
}

test('replacing A with a new search cannot submit A; explicit selection sends only B', async () => {
  const h = fixture();
  h.search('river');
  h.pick('River A');
  h.fill();
  assert.equal(h.button().disabled, false);
  h.search('tower');
  assert.equal(h.button().disabled, true);
  h.button().onPress();
  assert.equal(h.env.calls.length, 0);
  h.pick('Tower B');
  h.button().onPress();
  h.button().onPress();
  await new Promise((resolve) => setImmediate(resolve));
  assert.deepEqual(
    h.env.calls.map((p) => p.apartmentId),
    [22],
  );
  assert.equal(h.env.exits[0].params.id, '7');
  assert.equal(h.env.dialogs.length, 0);
});
test('server matches remain selectable by address or lowercase name, not just literal name', () => {
  const h = fixture();
  h.fill();
  for (const term of ['역삼로', 'river']) {
    h.search(term);
    h.pick('River A');
    assert.equal(h.button().disabled, false);
  }
  h.env.query.data = { content: [], totalElements: 0 };
  assert.equal(h.button().disabled, true);
  h.button().onPress();
  assert.equal(h.env.calls.length, 0);
});
test('re-tapping selected district/dong preserves the draft; actual scope change clears only apartment fields', () => {
  const h = fixture();
  h.fill();
  h.search('river');
  h.pick('River A');
  h.chip('전체', 0);
  h.chip('전체', 1);
  assert.equal(h.button().disabled, false);
  assert.equal(h.field('아파트 이름 검색').value, 'river');
  h.chip('강남구');
  assert.equal(h.button().disabled, true);
  assert.equal(h.field('아파트 이름 검색').value, '');
  h.chip('역삼동');
  assert.ok(h.has('역삼동') && !h.has('강남구 전체'));
  h.search('river');
  h.pick('River A');
  h.chip('역삼동');
  h.chip('강남구');
  assert.equal(h.button().disabled, false);
  h.chip('전체', 1);
  assert.equal(h.button().disabled, true);
  assert.equal(h.field('스터디 제목').value, '팀 산책');
});
test('only confirmed, settled zero results show the appropriate empty message', () => {
  const h = fixture();
  const area = '선택한 지역에 등록된 단지가 없어요. 다른 지역을 선택해 주세요.';
  const keyword = '검색 결과가 없어요. 다른 검색어로 찾아보세요.';
  h.env.query.data = { content: [], totalElements: 0 };
  assert.ok(!h.has(area) && !h.has(keyword));
  h.chip('강남구');
  assert.ok(h.has(area));
  h.search('absent');
  assert.ok(h.has(keyword) && !h.has(area));
  for (const flag of [
    { isSuccess: false, isLoading: true },
    { isSuccess: false, isError: true },
    { isPlaceholderData: true },
    { isFetching: true },
  ]) {
    h.env.query = { data: { content: [], totalElements: 0 }, ...flag };
    assert.ok(!h.has(area) && !h.has(keyword));
  }
});
test('empty form exits directly; both back paths confirm a changed form and cancel preserves it', () => {
  const fresh = fixture();
  fresh.field('뒤로 가기').onPress();
  assert.deepEqual(fresh.env.exits, ['back']);
  assert.equal(fresh.env.dialogs.length, 0);
  const h = fixture();
  h.field('스터디 제목').onChangeText('작성 중');
  h.field('뒤로 가기').onPress();
  assert.equal(h.env.dialogs[0][2][0].text, '계속 작성');
  h.env.dialogs[0][2][0].onPress?.();
  assert.equal(h.field('스터디 제목').value, '작성 중');
  assert.equal(h.env.hardwareBack(), true);
  assert.equal(h.env.dialogs.length, 2);
  assert.equal(h.env.exits.length, 0);
  h.env.dialogs[1][2].find((b) => b.style === 'destructive').onPress();
  assert.deepEqual(h.env.exits, ['back']);
});
