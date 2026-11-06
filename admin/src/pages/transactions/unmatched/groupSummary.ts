import type { AdminApartmentDetail, DuplicateCheckRequest } from '@/api/apartments';
import type {
  CandidateWarning,
  GapRecommendationCandidate,
  TransactionGapGroup,
} from '@/api/transactionGaps';
import { findSeoulDistrictName } from '@/constants/seoulDistricts';
import type { ApartmentRegisterPrefill } from '@/pages/apartments/registerLink';
import {
  COMPLETION_YEAR_LABEL,
  compareKeys,
  completionYear,
  rawKeyRow,
  type CompareRowData,
} from '@/pages/transactions/matchKeyCompare';
import { EMPTY_LABEL, formatNumber } from '@/utils/format';

import { STATE_TAG_COPY, noDongTag, reviewRequiredTag, ruleStateTag, storedTag } from './copy';
import { NO_DONG_LABEL, type CandidateOrigin } from './labels';

/**
 * 묶음(서버 집계) → 화면 요약·판정·상태 태그·등록 prefill·중복 확인 입력(순수 함수).
 * 작업 화면 요약은 묶음 조회 aptSeq 필터 결과(서버 집계)만 씁니다(2026-10-27 결정, 결손 표본으로 요약을 만들지 않음).
 */
export type Tone = 'success' | 'warning' | 'error' | 'info' | 'neutral';

export type WorkspaceGroupState =
  | { kind: 'found'; group: TransactionGapGroup }
  | { kind: 'empty' }
  /** 응답 묶음이 화면 aptSeq 와 다름 = 서버가 aptSeq 필터를 모름(무시하고 전체 1위 묶음을 돌려줌) */
  | { kind: 'mismatch'; receivedAptSeq: string };

/**
 * 작업 화면 묶음 조회(aptSeq 필터, size 1) 결과 → 화면 aptSeq 의 묶음.
 * 응답 묶음의 aptSeq 가 화면 aptSeq 와 다르면 그 묶음을 쓰지 않습니다(다른 단지 요약·후보·규칙 적용·제외를 막음).
 */
export function resolveWorkspaceGroup(
  content: readonly TransactionGapGroup[] | undefined,
  aptSeq: string,
): WorkspaceGroupState {
  const head = content?.[0];
  if (!head) return { kind: 'empty' };
  if (head.aptSeq.trim() !== aptSeq.trim())
    return { kind: 'mismatch', receivedAptSeq: head.aptSeq };
  return { kind: 'found', group: head };
}

export interface DongCount {
  /** '' = 동 없음 */
  dong: string;
  count: number;
}

const dongCollator = new Intl.Collator('ko', { numeric: true });

/** 이름 있는 동은 건수↓(같으면 이름순), "동 없음"('')은 맨 뒤 */
export function dongCountsOf(countsByDong: Record<string, number>): DongCount[] {
  const entries = Object.entries(countsByDong)
    .filter(([, count]) => count > 0)
    .map(([dong, count]) => ({ dong: dong.trim(), count }));
  const named = entries
    .filter((entry) => entry.dong !== '')
    .sort((a, b) => b.count - a.count || dongCollator.compare(a.dong, b.dong));
  const none = entries.filter((entry) => entry.dong === '').reduce((sum, e) => sum + e.count, 0);
  return none > 0 ? [...named, { dong: '', count: none }] : named;
}

/** `101 7 · 102 5 · 동 없음 4`. limit 을 넘으면 "외 n개 동" */
export function dongText(countsByDong: Record<string, number>, limit?: number): string {
  const counts = dongCountsOf(countsByDong);
  if (counts.length === 0) return EMPTY_LABEL;
  const shown = limit !== undefined && counts.length > limit ? counts.slice(0, limit) : counts;
  const text = shown
    .map((entry) => `${entry.dong || NO_DONG_LABEL} ${formatNumber(entry.count)}`)
    .join(' · ');
  return shown.length < counts.length ? `${text} 외 ${counts.length - shown.length}개` : text;
}

/** "특정 동" 선택지: 빈 키 제외, 건수↓ */
export function dongOptions(countsByDong: Record<string, number>): string[] {
  return dongCountsOf(countsByDong)
    .filter((entry) => entry.dong !== '')
    .map((entry) => entry.dong);
}

export function noDongCount(countsByDong: Record<string, number>): number {
  return countsByDong[''] ?? 0;
}

const YM_PATTERN = /^[0-9]{4}(0[1-9]|1[0-2])$/;

/** 계약월(yyyyMM) 최소~최대. 형식이 맞는 키가 없으면 null */
export function monthRange(
  countsByMonth: Record<string, number>,
): { from: string; to: string } | null {
  const months = Object.keys(countsByMonth)
    .filter((month) => YM_PATTERN.test(month) && (countsByMonth[month] ?? 0) > 0)
    .sort();
  if (months.length === 0) return null;
  return { from: months[0], to: months[months.length - 1] };
}

export function formatYm(ym: string): string {
  return YM_PATTERN.test(ym) ? `${ym.slice(0, 4)}-${ym.slice(4)}` : ym;
}

/** `2026-08 ~ 2026-09`(같은 달이면 하나) */
export function periodText(countsByMonth: Record<string, number>): string {
  const range = monthRange(countsByMonth);
  if (!range) return EMPTY_LABEL;
  return range.from === range.to
    ? formatYm(range.from)
    : `${formatYm(range.from)} ~ ${formatYm(range.to)}`;
}

/** 사유 → 건수(건수↓) */
export function reasonCounts(countsByReason: Record<string, number>) {
  return Object.entries(countsByReason)
    .filter(([, count]) => count > 0)
    .map(([code, count]) => ({ code, count }))
    .sort((a, b) => b.count - a.count);
}

export interface GroupSummary {
  aptSeq: string;
  pendingGapCount: number;
  names: string[];
  districtCode: string | null;
  districtName: string | null;
  legalDong: { code: string; name: string | null } | null;
  roadAddress: string | null;
  jibun: string | null;
  buildYear: string | null;
  dongs: DongCount[];
  period: { from: string; to: string } | null;
  reasons: { code: string; count: number }[];
}

function first<T>(values: readonly T[] | null | undefined): T | null {
  return values && values.length > 0 ? values[0] : null;
}

function firstText(values: readonly string[] | null | undefined): string | null {
  const value = (values ?? []).find((item) => item.trim() !== '');
  return value ? value.trim() : null;
}

export function summaryFromGroup(group: TransactionGapGroup): GroupSummary {
  const districtCode = firstText(group.sigunguCodes);
  return {
    aptSeq: group.aptSeq,
    pendingGapCount: group.pendingGapCount,
    names: group.aptNames.filter((name) => name.trim() !== ''),
    districtCode,
    districtName: findSeoulDistrictName(districtCode),
    legalDong: first(group.legalDongs),
    roadAddress: firstText(group.roadAddresses),
    jibun: firstText(group.jibuns),
    buildYear: firstText(group.buildYears),
    dongs: dongCountsOf(group.countsByDong),
    period: monthRange(group.countsByMonth),
    reasons: reasonCounts(group.countsByReason),
  };
}

export interface StateTag {
  key: string;
  label: string;
  tone: Tone;
}

/** 후보 ≥2 또는 저장 거래 연결 아파트 ≥2 */
export function isSplitSuspect(
  group: Pick<TransactionGapGroup, 'candidateApartmentIds' | 'linkedApartments'>,
): boolean {
  return (
    new Set(group.candidateApartmentIds).size >= 2 ||
    new Set(group.linkedApartments.map((link) => link.apartmentId)).size >= 2
  );
}

/** 목록 행·작업 화면 머리의 상태 태그(묶음 필드로 만든 근사 상태) */
export function groupStateTags(group: TransactionGapGroup): StateTag[] {
  const tags: StateTag[] = [];
  const review = group.countsByReason.REVIEW_REQUIRED ?? 0;
  if (review > 0) tags.push({ key: 'review', label: reviewRequiredTag(review), tone: 'warning' });
  if (group.activeRules.length > 0)
    tags.push({ key: 'rule', label: ruleStateTag(group.pendingGapCount), tone: 'info' });
  if (group.storedTransactionCount > 0)
    tags.push({ key: 'stored', label: storedTag(group.storedTransactionCount), tone: 'info' });
  if (group.activeRules.length === 0 && group.storedTransactionCount === 0)
    tags.push({ key: 'untouched', label: STATE_TAG_COPY.untouched, tone: 'neutral' });
  if (isSplitSuspect(group))
    tags.push({ key: 'split', label: STATE_TAG_COPY.splitSuspect, tone: 'warning' });
  const noDong = noDongCount(group.countsByDong);
  if (noDong > 0) tags.push({ key: 'noDong', label: noDongTag(noDong), tone: 'neutral' });
  if (group.jibuns.length === 0 && group.buildYears.length === 0)
    tags.push({ key: 'noJibunYear', label: STATE_TAG_COPY.noJibunYear, tone: 'neutral' });
  return tags;
}

/**
 * 224 중복 확인을 부를 묶음: 매처 후보가 없고 "기존 단지를 찾지 못함" 결손이 있음.
 * 거리 추천(Q4-B) 뒤로 중복 확인 후보는 표 행으로 쓰지 않고, K-apt 수집 실패(KAPT_LOAD_FAILED) 안내에만 씁니다.
 */
export function needsDuplicateCheck(
  group: Pick<TransactionGapGroup, 'candidateApartmentIds' | 'countsByReason'>,
): boolean {
  return (
    group.candidateApartmentIds.length === 0 && (group.countsByReason.APARTMENT_NOT_FOUND ?? 0) > 0
  );
}

/** 224 등록·중복 확인에 넣을 주소: 구 이름 + 대표 도로명, 없으면 구 + 법정동 이름 + 지번, 그것도 없으면 null */
export function representativeAddress(group: TransactionGapGroup): string | null {
  const summary = summaryFromGroup(group);
  const parts = (values: (string | null | undefined)[]) =>
    values.filter((value): value is string => Boolean(value && value.trim())).join(' ');
  if (summary.roadAddress) return parts([summary.districtName, summary.roadAddress]);
  if (summary.jibun && summary.legalDong?.name)
    return parts([summary.districtName, summary.legalDong.name, summary.jibun]);
  return null;
}

/** 224 등록 prefill. aptSeq 는 화면(URL) 값을 씁니다(응답 묶음 값이 아님) */
export function registerPrefill(
  group: TransactionGapGroup,
  aptSeq: string,
): ApartmentRegisterPrefill {
  const summary = summaryFromGroup(group);
  const prefill: ApartmentRegisterPrefill = { aptSeq: aptSeq.trim() };
  if (summary.names[0]) prefill.name = summary.names[0];
  const address = representativeAddress(group);
  if (address) prefill.address = address;
  if (summary.legalDong?.code) prefill.legalDongCode = summary.legalDong.code;
  if (summary.legalDong?.name) prefill.dongName = summary.legalDong.name;
  return prefill;
}

const LEGAL_DONG_CODE = /^[0-9]{10}$/;

/** 224 중복 확인 입력. 이름·법정동코드·주소(도로명 또는 지번) 중 하나라도 없으면 null(확인하지 않음) */
export function duplicateCheckInput(group: TransactionGapGroup): DuplicateCheckRequest | null {
  const summary = summaryFromGroup(group);
  const name = summary.names[0]?.trim();
  const legalDongCode = summary.legalDong?.code?.trim();
  const address = representativeAddress(group);
  if (!name || !legalDongCode || !LEGAL_DONG_CODE.test(legalDongCode) || !address) return null;
  return { name, address, legalDongCode };
}

/** 추천 아파트 표의 거리 추천 행 최대 수(서버도 최대 3개) */
export const MAX_GEO_CANDIDATES = 3;

export interface CandidateEntry {
  apartmentId: number;
  origins: CandidateOrigin[];
  /** 거리 추천 행이면 서버 후보(순위·거리·근거·원래 단지명·주소) */
  geo: GapRecommendationCandidate | null;
  /** 거리 추천 행 단지가 묶음 매처 후보이면 그 서버 경고(준공연도 강조·상세 못 불렀을 때 이름·주소) */
  matcherWarning: CandidateWarning | null;
}

/**
 * 추천 아파트 표 행(Q4-B 완전 대체): 거리 추천(rank 순, 최대 3) → 검색 선택 → 방금 등록.
 * 매처 후보·같은 값 아파트·저장 거래 연결 단지·224 중복 확인 후보로는 행을 만들지 않습니다(매처 후보 여부·기존 연결 수는
 * 거리 추천 행의 근거 태그로만 보입니다). 같은 id 는 한 행으로 합치고 출처를 모읍니다.
 * 묶음의 candidateWarnings 경고는 그 단지가 거리 추천 행에 있을 때만 그 행에 붙입니다.
 */
export function collectCandidates(input: {
  group: TransactionGapGroup;
  geo?: readonly GapRecommendationCandidate[];
  searchedId?: number | null;
  registeredId?: number | null;
}): CandidateEntry[] {
  const entries = new Map<number, CandidateEntry>();
  const add = (id: number, origin: CandidateOrigin, patch: Partial<CandidateEntry> = {}) => {
    const current = entries.get(id) ?? {
      apartmentId: id,
      origins: [],
      geo: null,
      matcherWarning: null,
    };
    if (!current.origins.includes(origin)) current.origins.push(origin);
    entries.set(id, { ...current, ...patch, origins: current.origins });
  };
  const warnings = new Map(input.group.candidateWarnings.map((w) => [w.apartmentId, w]));
  const geo = [...(input.geo ?? [])].sort((a, b) => a.rank - b.rank).slice(0, MAX_GEO_CANDIDATES);
  for (const candidate of geo)
    add(candidate.apartmentId, 'GEO', {
      geo: candidate,
      matcherWarning: warnings.get(candidate.apartmentId) ?? null,
    });
  if (input.searchedId) add(input.searchedId, 'SEARCH');
  if (input.registeredId) add(input.registeredId, 'REGISTERED');
  return [...entries.values()];
}

export type { CompareRowData } from '@/pages/transactions/matchKeyCompare';

function joined(values: readonly string[]): string {
  const list = values.map((value) => value.trim()).filter(Boolean);
  return list.length > 0 ? list.join(' · ') : EMPTY_LABEL;
}

function legalDongText(dongs: readonly { code: string; name: string | null }[]): string {
  if (dongs.length === 0) return EMPTY_LABEL;
  return dongs.map((dong) => (dong.name ? `${dong.name} (${dong.code})` : dong.code)).join(' · ');
}

function text(value: string | null | undefined): string {
  return value && value.trim() ? value : EMPTY_LABEL;
}

/** 추천 후보 표의 "현재 아파트"(원문) 행 값. 원래 표기 그대로(정제 값 아님) */
export function sourceCompareValues(group: TransactionGapGroup): {
  name: string;
  roadAddress: string;
  legalDong: string;
  year: string;
} {
  const district = findSeoulDistrictName(firstText(group.sigunguCodes));
  return {
    name: joined(group.aptNames),
    roadAddress: joined(
      group.roadAddresses.map((road) => (district ? `${district} ${road}` : road)),
    ),
    legalDong: legalDongText(group.legalDongs),
    year: joined(group.buildYears),
  };
}

/**
 * 원문 요약 ↔ 후보.
 * 키 3행(단지명·도로명 주소·법정동)은 글자를 항상 원래 값으로 둡니다("현재 아파트" 행과 같은 원문 표기).
 * 서버 matchKeyCompare.source(대표 원문) ↔ 후보 상세 matchKeys(+흡수 별칭)가 있으면 정제 값 비교 결과를 글자색(keyTone)으로,
 * 비교한 정제 값을 툴팁으로 보여 주고 배경 강조를 하지 않습니다. 없으면 색·툴팁 없이 원래 값만.
 * 배경 강조는 거리 추천 행에 붙은 매처 후보 서버 경고 BUILD_YEAR_GAP 의 준공연도 행만. 화면이 경고 규칙을 다시 계산하지 않습니다.
 * 후보 상세를 못 불렀으면 거리 추천 응답(원래 단지명·주소·법정동·준공연월) → 매처 경고 값 순으로 채웁니다.
 */
export function candidateCompareRows(
  group: TransactionGapGroup,
  entry: CandidateEntry,
  detail: AdminApartmentDetail | null | undefined,
): CompareRowData[] {
  const warnings = entry.matcherWarning?.warnings ?? [];
  const year = warnings.includes('BUILD_YEAR_GAP');
  const fallback = {
    name: entry.geo?.name ?? entry.matcherWarning?.apartmentName ?? null,
    address: entry.geo?.address ?? entry.matcherWarning?.address ?? null,
    completionYearMonth:
      entry.geo?.completionYearMonth ?? entry.matcherWarning?.completionYearMonth ?? null,
    legalDong: entry.geo
      ? entry.geo.dongName && entry.geo.legalDongCode
        ? `${entry.geo.dongName} (${entry.geo.legalDongCode})`
        : text(entry.geo.dongName ?? entry.geo.legalDongCode)
      : EMPTY_LABEL,
  };
  const district = findSeoulDistrictName(firstText(group.sigunguCodes));
  const roads = group.roadAddresses.map((road) => (district ? `${district} ${road}` : road));
  const keys = compareKeys(group.matchKeyCompare?.source, detail?.matchKeys, detail?.kaptAliases);
  return [
    rawKeyRow('name', keys?.name, {
      left: joined(group.aptNames),
      right: text(detail?.name ?? fallback.name),
    }),
    { label: '단지코드', left: EMPTY_LABEL, right: text(detail?.complexCode), differs: false },
    rawKeyRow('roadAddress', keys?.roadAddress, {
      left: joined(roads),
      right: text(detail?.address ?? fallback.address),
    }),
    { label: '지번', left: joined(group.jibuns), right: EMPTY_LABEL, differs: false },
    rawKeyRow('legalDong', keys?.legalDong, {
      left: legalDongText(group.legalDongs),
      right: detail
        ? detail.dongName && detail.legalDongCode
          ? `${detail.dongName} (${detail.legalDongCode})`
          : text(detail.dongName ?? detail.legalDongCode)
        : fallback.legalDong,
    }),
    {
      label: COMPLETION_YEAR_LABEL,
      left: joined(group.buildYears),
      right: text(completionYear(detail?.completionYearMonth ?? fallback.completionYearMonth)),
      differs: year,
    },
    {
      label: '세대수',
      left: EMPTY_LABEL,
      right: detail ? formatNumber(detail.householdCount) : EMPTY_LABEL,
      differs: false,
    },
  ];
}
