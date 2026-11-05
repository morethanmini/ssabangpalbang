import type { KaptAlias, MatchKeySet, MatchKeyValue } from '@/api/apartments';
import type { MatchKeyCompare } from '@/api/transactionGaps';
import { MATCH_METHODS, type TransactionLinkItem } from '@/api/transactionLinks';
import { EMPTY_LABEL } from '@/utils/format';

/**
 * 매칭 기준 값 비교(227 연결 상세·225 작업 화면 공용, 순수 함수).
 * 정제(시도 제거·0 제거·"아파트" 제거 등)는 서버만 합니다. 화면은 서버가 준 key 문자열이 같은지만 봅니다.
 * 도로명 주소: same = 원문 key 가 있고 (아파트 key === 원문 key 또는 흡수(ABSORBED) 별칭의 도로명 key === 원문 key). 칸 독립.
 * 법정동·단지명: 매처 이름 키(`법정동|단지명`)처럼 한 행 조합으로 판정합니다. 아파트 행 또는 같은 흡수 별칭 하나가
 * 두 칸 모두 원문과 같으면 두 칸 모두 그 행 값으로 same. 그런 행이 없으면 아파트 행과만 칸별로 비교합니다
 * (별칭 A 의 법정동 + 아파트 행의 단지명처럼 행을 섞어 같다고 보지 않음).
 * 원래 값(raw)끼리 비교해 색을 정하지 않습니다. 비교 결과를 연결이 틀렸다고 확정하지 않습니다.
 */
export type KeyField = 'roadAddress' | 'legalDong' | 'name';
export type KeyTone = 'same' | 'different';

/** 비교 카드 행 순서와 같은 순서 */
export const KEY_FIELDS: readonly KeyField[] = ['name', 'roadAddress', 'legalDong'];

export const KEY_FIELD_LABELS: Readonly<Record<KeyField, string>> = {
  name: '단지명',
  roadAddress: '도로명 주소',
  legalDong: '법정동',
};

/**
 * 연도 비교 행 이름. 원문 buildYear(연도)와 아파트 completionYearMonth(YYYY-MM)를 같은 "준공연도"로 보여 줍니다.
 */
export const COMPLETION_YEAR_LABEL = '준공연도';

/** "1977-06" → "1977". 4자리 연도로 시작하지 않으면 그대로 */
export function completionYear(yearMonth: string | null | undefined): string | null {
  if (!yearMonth) return null;
  return /^[0-9]{4}/.test(yearMonth) ? yearMonth.slice(0, 4) : yearMonth;
}

export const MATCH_KEY_COPY = {
  rawPrefix: '원래 값: ',
  noRaw: '원래 값 없음',
  /** 원래 값을 글자로 보여 줄 때(225 추천 표) 툴팁 첫 줄 */
  keyPrefix: '비교한 정제 값: ',
  noKey: '정제 값을 만들 수 없어 비교하지 못해요',
  aliasSame: (kaptCode: string) => `병합으로 흡수한 단지코드 ${kaptCode}의 값과 같아요`,
  /** 227·225 비교 카드 위 안내 */
  colorNote:
    '단지명·도로명 주소·법정동은 매처가 비교하는 정제 값이에요. 같으면 초록, 다르면 빨강 글자예요. 글자에 마우스를 올리면 원래 값이 보여요.',
  // 225 판정 줄
  verdictCaption: '대표 원문을 지금 아파트·수동 규칙으로 다시 판정한 결과예요',
  sourceUnreadable: '원문을 읽지 못해 기준 값을 비교할 수 없어요',
  sourceVariants: (count: number) =>
    `원문 기준 값이 ${count}가지예요. 가장 많은 값으로 비교했어요.`,
  sourceOnlyLeft: '원문 기준 값',
  sourceOnlyRight: '같은 값의 아파트',
  noSameApartment: '같은 값의 아파트 없음',
} as const;

export interface KeyCompare {
  tone: KeyTone;
  leftText: string;
  rightText: string;
  /** 줄바꿈('\n')으로 나눈 툴팁 */
  leftTooltip: string;
  rightTooltip: string;
}

const EMPTY_VALUE: MatchKeyValue = { key: null, display: null, raw: null };

function valueOf(set: MatchKeySet, field: KeyField): MatchKeyValue {
  return set[field] ?? EMPTY_VALUE;
}

/** 보이는 글자: display, 없으면(키 null) raw, 그것도 없으면 "—" */
export function keyText(value: MatchKeyValue): string {
  return value.display ?? value.raw ?? EMPTY_LABEL;
}

/** 툴팁: 원래 값 + (키가 null 이면) 비교 불가 안내 */
export function keyTooltip(value: MatchKeyValue, extra?: string): string {
  const lines = [value.raw ? `${MATCH_KEY_COPY.rawPrefix}${value.raw}` : MATCH_KEY_COPY.noRaw];
  if (value.key === null) lines.push(MATCH_KEY_COPY.noKey);
  if (extra) lines.push(extra);
  return lines.join('\n');
}

function absorbed(aliases: readonly KaptAlias[] | null | undefined): KaptAlias[] {
  return (aliases ?? []).filter((item) => item.role === 'ABSORBED' && item.matchKeys);
}

function sameCompare(left: MatchKeyValue, right: MatchKeyValue, aliasCode?: string): KeyCompare {
  return {
    tone: 'same',
    leftText: keyText(left),
    rightText: keyText(right),
    leftTooltip: keyTooltip(left),
    rightTooltip: keyTooltip(
      right,
      aliasCode === undefined ? undefined : MATCH_KEY_COPY.aliasSame(aliasCode),
    ),
  };
}

/** 원문 법정동·단지명 key 가 둘 다 있고 그 행(아파트·별칭)의 두 key 가 모두 같은가 */
function sameNamePair(source: MatchKeySet, row: MatchKeySet): boolean {
  const legalDong = valueOf(source, 'legalDong').key;
  const name = valueOf(source, 'name').key;
  return (
    legalDong !== null &&
    name !== null &&
    valueOf(row, 'legalDong').key === legalDong &&
    valueOf(row, 'name').key === name
  );
}

/**
 * 원문 ↔ 아파트 한 칸 비교. 어느 쪽이든 MatchKeySet 이 없으면 null(비교 불가 → 지금 화면처럼 색 없음).
 * 아파트 행이 다르고 흡수 별칭이 같으면 same 이고 오른쪽 글자·툴팁은 그 별칭 값입니다.
 * 도로명 주소는 칸 독립, 법정동·단지명은 행 조합(파일 머리 설명)으로 별칭을 찾습니다.
 */
export function compareKey(
  source: MatchKeySet | null | undefined,
  apartment: MatchKeySet | null | undefined,
  aliases: readonly KaptAlias[] | null | undefined,
  field: KeyField,
): KeyCompare | null {
  if (!source || !apartment) return null;
  const left = valueOf(source, field);
  const right = valueOf(apartment, field);
  if (field === 'roadAddress') {
    if (left.key !== null && right.key === left.key) return sameCompare(left, right);
    const alias =
      left.key === null
        ? undefined
        : absorbed(aliases).find((item) => item.matchKeys?.roadAddress?.key === left.key);
    if (alias?.matchKeys) return sameCompare(left, valueOf(alias.matchKeys, field), alias.kaptCode);
  } else {
    if (sameNamePair(source, apartment)) return sameCompare(left, right);
    const alias = absorbed(aliases).find(
      (item) => item.matchKeys && sameNamePair(source, item.matchKeys),
    );
    if (alias?.matchKeys) return sameCompare(left, valueOf(alias.matchKeys, field), alias.kaptCode);
    // 조합으로 같은 행이 없으면 아파트 행과 칸별 비교(별칭은 보지 않음)
    if (left.key !== null && right.key === left.key) return sameCompare(left, right);
  }
  return {
    tone: 'different',
    leftText: keyText(left),
    rightText: keyText(right),
    leftTooltip: keyTooltip(left),
    rightTooltip: keyTooltip(right),
  };
}

export type KeyCompareSet = Record<KeyField, KeyCompare>;

/** 세 칸 비교. 비교 불가면 null */
export function compareKeys(
  source: MatchKeySet | null | undefined,
  apartment: MatchKeySet | null | undefined,
  aliases?: readonly KaptAlias[] | null,
): KeyCompareSet | null {
  const name = compareKey(source, apartment, aliases, 'name');
  const roadAddress = compareKey(source, apartment, aliases, 'roadAddress');
  const legalDong = compareKey(source, apartment, aliases, 'legalDong');
  if (!name || !roadAddress || !legalDong) return null;
  return { name, roadAddress, legalDong };
}

/** 원문 쪽만(225 후보가 하나도 없을 때 카드). 비교할 아파트가 없어 항상 different(빨강) */
export function sourceKeyCells(
  source: MatchKeySet,
): Record<KeyField, { text: string; tooltip: string }> {
  const cell = (field: KeyField) => {
    const value = valueOf(source, field);
    return { text: keyText(value), tooltip: keyTooltip(value) };
  };
  return { name: cell('name'), roadAddress: cell('roadAddress'), legalDong: cell('legalDong') };
}

const RESULT_COPY = {
  manualRule: (ruleId: number) => `수동 규칙 #${ruleId}로 연결 — 기준 값이 달라도 규칙이 우선해요`,
  manualRuleGone: '수동 규칙으로 연결됐지만 지금 살아 있는 규칙이 없어요',
  road: '도로명 주소가 같아서 연결',
  roadChanged: '도로명 주소가 같아서 연결됐지만 지금 값은 달라요',
  nameRoadDiffers: '도로명 주소는 다르지만 법정동·단지명이 같아서 연결',
  name: '법정동·단지명이 같아서 연결',
  nameChanged: '법정동·단지명이 같아서 연결됐지만 지금 값은 달라요',
  namePartial: '단지명 일부가 같아서 연결(옛 부분일치)',
  other: (code: string) => `매칭 방식 ${code}로 연결`,
} as const;

/** 매칭 방식 순서: MATCH_METHODS 순, 모르는 값은 받은 순서대로 뒤에 */
function orderedMethods(methods: readonly string[]): string[] {
  const unique = [...new Set(methods)];
  const known = MATCH_METHODS.filter((method) => unique.includes(method));
  const unknown = unique.filter((method) => !(MATCH_METHODS as readonly string[]).includes(method));
  return [...known, ...unknown];
}

/**
 * 227 결과 줄(매칭 방식마다 한 줄). 원문 표본이 없거나 원문 matchKeys 가 없으면(옛 백엔드) [] → 지금 화면과 같음.
 * 현재 아파트 matchKeys 가 없으면(상세 실패·옛 백엔드) "지금 값" 판단을 빼고 방식 문구만.
 */
export function linkResultLines(
  link: Pick<TransactionLinkItem, 'matchMethods' | 'activeRuleId' | 'sourceSample'>,
  apartmentKeys: MatchKeySet | null | undefined,
  aliases?: readonly KaptAlias[] | null,
): string[] {
  const sourceKeys = link.sourceSample?.matchKeys;
  if (!sourceKeys) return [];
  const keys = compareKeys(sourceKeys, apartmentKeys, aliases);
  const same = (field: KeyField) => keys === null || keys[field].tone === 'same';
  return orderedMethods(link.matchMethods).map((method) => {
    switch (method) {
      case 'MANUAL_RULE':
        return link.activeRuleId !== null && link.activeRuleId !== undefined
          ? RESULT_COPY.manualRule(link.activeRuleId)
          : RESULT_COPY.manualRuleGone;
      case 'ROAD_ADDRESS':
        return same('roadAddress') ? RESULT_COPY.road : RESULT_COPY.roadChanged;
      case 'NAME':
        if (keys === null) return RESULT_COPY.name;
        if (!same('legalDong') || !same('name')) return RESULT_COPY.nameChanged;
        return same('roadAddress') ? RESULT_COPY.name : RESULT_COPY.nameRoadDiffers;
      case 'NAME_PARTIAL':
        return RESULT_COPY.namePartial;
      default:
        return RESULT_COPY.other(method);
    }
  });
}

const CANDIDATE_COPY = {
  allSame: '도로명 주소·법정동·단지명이 모두 같아요',
  roadSame: '도로명 주소가 같아요',
  nameSame: '법정동·단지명이 같아요',
  none: '도로명 주소도, 법정동·단지명도 달라요',
} as const;

/** 후보 카드 결과 줄(227 후보·225 모든 후보). 비교 불가면 null(줄 없음) */
export function candidateResultLine(
  source: MatchKeySet | null | undefined,
  apartment: MatchKeySet | null | undefined,
  aliases?: readonly KaptAlias[] | null,
): string | null {
  const keys = compareKeys(source, apartment, aliases);
  if (!keys) return null;
  const road = keys.roadAddress.tone === 'same';
  const name = keys.legalDong.tone === 'same' && keys.name.tone === 'same';
  if (road && name) return CANDIDATE_COPY.allSame;
  if (road) return CANDIDATE_COPY.roadSame;
  if (name) return CANDIDATE_COPY.nameSame;
  return CANDIDATE_COPY.none;
}

const VERDICT_COPY = {
  manualRule: (id: number | null) =>
    `지금 기준으로는 수동 규칙으로 #${id}에 연결돼요. 재처리하면 연결돼요`,
  road: (id: number | null) =>
    `지금 기준으로는 도로명 주소가 같은 #${id}에 연결돼요. 재처리하면 연결돼요`,
  name: (id: number | null) =>
    `지금 기준으로는 법정동·단지명이 같은 #${id}에 연결돼요. 재처리하면 연결돼요`,
  otherMatched: (method: string | null, id: number | null) =>
    `지금 기준으로는 ${method ?? '—'} 방식으로 #${id}에 연결돼요. 재처리하면 연결돼요`,
  notFound: '도로명 주소가 같은 아파트도, 법정동·단지명이 같은 아파트도 없어 미매칭',
  blockedByDeletedRule: '같은 값의 아파트가 지운 수동 규칙의 아파트라 자동 연결하지 않아 미매칭',
  ambiguous: '같은 값의 아파트가 여러 개라 하나로 정하지 못해 미매칭',
  reviewRequired: '단지명 일부만 같은 아파트가 있어 확인 대기',
  invalidField: '원문 시군구·법정동 코드가 잘못돼 기준 값을 만들 수 없어 미매칭',
  other: (code: string | null) => `미매칭(${code ?? '—'})`,
} as const;

/**
 * 225 판정 줄. undefined(옛 백엔드, 키 없음)면 null → 줄 없음(지금 화면과 같음).
 * null(읽을 수 있는 원문 없음)이면 "원문을 읽지 못해…".
 */
export function verdictLine(compare: MatchKeyCompare | null | undefined): string | null {
  if (compare === undefined) return null;
  if (compare === null) return MATCH_KEY_COPY.sourceUnreadable;
  const { verdict } = compare;
  if (verdict.matched) {
    switch (verdict.matchMethod) {
      case 'MANUAL_RULE':
        return VERDICT_COPY.manualRule(verdict.apartmentId);
      case 'ROAD_ADDRESS':
        return VERDICT_COPY.road(verdict.apartmentId);
      case 'NAME':
        return VERDICT_COPY.name(verdict.apartmentId);
      default:
        return VERDICT_COPY.otherMatched(verdict.matchMethod, verdict.apartmentId);
    }
  }
  switch (verdict.reasonCode) {
    case 'APARTMENT_NOT_FOUND':
      return compare.sameRoadApartmentIds.length === 0 && compare.sameNameApartmentIds.length === 0
        ? VERDICT_COPY.notFound
        : VERDICT_COPY.blockedByDeletedRule;
    case 'AMBIGUOUS_MATCH':
      return VERDICT_COPY.ambiguous;
    case 'REVIEW_REQUIRED':
      return VERDICT_COPY.reviewRequired;
    case 'INVALID_FIELD':
      return VERDICT_COPY.invalidField;
    default:
      return VERDICT_COPY.other(verdict.reasonCode);
  }
}

/** 원문 기준 값이 여러 가지면 안내 문구, 아니면 null */
export function sourceVariantNote(compare: MatchKeyCompare | null | undefined): string | null {
  return compare && compare.sourceVariantCount > 1
    ? MATCH_KEY_COPY.sourceVariants(compare.sourceVariantCount)
    : null;
}

/** 금지어 검사용: 이 파일의 고정 문구 전부 */
export const MATCH_KEY_FIXED_COPY = { RESULT_COPY, CANDIDATE_COPY, VERDICT_COPY } as const;

/** 비교 카드 행 데이터(227 linkReview·225 groupSummary 공용). 키 3행만 keyTone·툴팁이 있음 */
export interface CompareRowData {
  label: string;
  left: string;
  right: string;
  /** 배경 강조. 준공연도 행(BUILD_YEAR_GAP)에만 씀. 키 3행은 글자색으로만 */
  differs: boolean;
  keyTone?: KeyTone;
  leftTooltip?: string;
  rightTooltip?: string;
}

/** 키 행 하나: 비교되면 정제 값·톤·툴팁, 아니면 fallback 글자(지금 화면) */
export function keyRow(
  field: KeyField,
  compare: KeyCompare | null | undefined,
  fallback: { left: string; right: string },
): CompareRowData {
  const label = KEY_FIELD_LABELS[field];
  if (!compare) return { label, left: fallback.left, right: fallback.right, differs: false };
  return {
    label,
    left: compare.leftText,
    right: compare.rightText,
    differs: false,
    keyTone: compare.tone,
    leftTooltip: compare.leftTooltip,
    rightTooltip: compare.rightTooltip,
  };
}

/**
 * keyTooltip 툴팁(첫 줄 = 원래 값)을 "원래 값을 글자로 보여 줄 때" 툴팁으로: 첫 줄을 정제 값으로 바꾸고 나머지 안내는 그대로.
 * 키가 없어 비교 불가면(noKey 줄) 정제 값 줄을 넣지 않습니다(그때 text 는 원래 값이라서).
 */
function keyValueTooltip(text: string, tooltip: string): string {
  const rest = tooltip.split('\n').slice(1);
  return (
    rest.includes(MATCH_KEY_COPY.noKey) ? rest : [`${MATCH_KEY_COPY.keyPrefix}${text}`, ...rest]
  ).join('\n');
}

/**
 * 키 행 하나(225 추천 표): 글자는 원래 값(fallback) 그대로, 색은 정제 값 비교 결과, 툴팁은 비교한 정제 값.
 * 비교 불가면 keyRow 와 같이 fallback 글자만.
 */
export function rawKeyRow(
  field: KeyField,
  compare: KeyCompare | null | undefined,
  fallback: { left: string; right: string },
): CompareRowData {
  const row = keyRow(field, compare, fallback);
  if (!compare) return row;
  return {
    ...row,
    left: fallback.left,
    right: fallback.right,
    leftTooltip: keyValueTooltip(compare.leftText, compare.leftTooltip),
    rightTooltip: keyValueTooltip(compare.rightText, compare.rightTooltip),
  };
}
