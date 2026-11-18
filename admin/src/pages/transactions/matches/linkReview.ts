import type { AdminApartmentDetail } from '@/api/apartments';
import type {
  LinkReviewRequest,
  StorableReviewStatus,
  TransactionLinkItem,
} from '@/api/transactionLinks';
import {
  COMPLETION_YEAR_LABEL,
  compareKey,
  compareKeys,
  completionYear,
  keyRow,
  type CompareRowData,
  type KeyTone,
} from '@/pages/transactions/matchKeyCompare';
import { EMPTY_LABEL, formatNumber, formatOptional } from '@/utils/format';

import { REVIEW_COPY, SOURCE_COPY } from './copy';

/**
 * 연결 상세·검수 판단 로직(순수 함수).
 * 비교 행의 배경 강조(differs)는 서버 경고 BUILD_YEAR_GAP 의 준공연도 행에만 둡니다. 화면이 경고 규칙을 다시 계산하지 않습니다.
 * 키 3행 색은 서버 정제 값(matchKeys) 문자열 비교만(matchKeyCompare.ts).
 */
export const LINK_DETAIL_PATH = '/transactions/matches/links';
export const REVIEW_NOTE_MAX = 500;
const APT_SEQ_MAX = 20;
const APT_DONG_MAX = 30;
const POSITIVE_ID = /^[1-9][0-9]{0,15}$/;

export interface LinkRef {
  aptSeq: string;
  aptDong: string;
  apartmentId: number;
}

export function linkKey(link: Pick<TransactionLinkItem, 'aptSeq' | 'aptDong' | 'apartment'>) {
  return `${link.aptSeq}|${link.aptDong}|${link.apartment.id}`;
}

export function toLinkRef(link: Pick<TransactionLinkItem, 'aptSeq' | 'aptDong' | 'apartment'>) {
  return { aptSeq: link.aptSeq, aptDong: link.aptDong, apartmentId: link.apartment.id };
}

/** `/transactions/matches/links/11680-9001?aptDong=&apartmentId=501` */
export function buildLinkDetailUrl(ref: LinkRef): string {
  const params = new URLSearchParams();
  params.set('aptDong', ref.aptDong);
  params.set('apartmentId', String(ref.apartmentId));
  return `${LINK_DETAIL_PATH}/${encodeURIComponent(ref.aptSeq)}?${params.toString()}`;
}

export function parsePositiveId(value: string | null | undefined): number | null {
  if (!value || !POSITIVE_ID.test(value)) return null;
  const id = Number(value);
  return Number.isSafeInteger(id) ? id : null;
}

/** 경로 aptSeq(라우터가 디코딩한 값) + 쿼리 → 연결 키. 형식이 틀리면 null(API 없이 404 화면) */
export function parseLinkDetailParams(
  aptSeqParam: string | undefined,
  search: string,
): LinkRef | null {
  const aptSeq = aptSeqParam?.trim();
  if (!aptSeq || aptSeq.length > APT_SEQ_MAX) return null;
  const params = new URLSearchParams(search);
  const apartmentId = parsePositiveId(params.get('apartmentId'));
  if (apartmentId === null) return null;
  const aptDong = (params.get('aptDong') ?? '').trim();
  if (aptDong.length > APT_DONG_MAX) return null;
  return { aptSeq, aptDong, apartmentId };
}

export function findLink(links: readonly TransactionLinkItem[], ref: LinkRef) {
  return (
    links.find(
      (link) =>
        link.aptSeq === ref.aptSeq &&
        link.aptDong === ref.aptDong &&
        link.apartment.id === ref.apartmentId,
    ) ?? null
  );
}

/** 저장 막는 이유. null 이면 저장 가능 */
export function reviewNoteError(
  status: StorableReviewStatus | null,
  note: string | null | undefined,
): string | null {
  if (status === null) return REVIEW_COPY.chooseAction;
  const trimmed = (note ?? '').trim();
  if (trimmed.length > REVIEW_NOTE_MAX) return REVIEW_COPY.noteTooLong;
  if (status === 'ON_HOLD' && trimmed.length === 0) return REVIEW_COPY.holdNoteRequired;
  return null;
}

/** 완료·취소는 메모 선택, 보류는 메모 필수(1~500자) */
export function canSaveReview(
  status: StorableReviewStatus | null,
  note: string | null | undefined,
) {
  return reviewNoteError(status, note) === null;
}

/** 메모는 trim, 비면 키 생략 */
export function toLinkReviewRequest(
  link: LinkRef | Pick<TransactionLinkItem, 'aptSeq' | 'aptDong' | 'apartment'>,
  status: StorableReviewStatus,
  note: string | null | undefined,
): LinkReviewRequest {
  const ref = 'apartment' in link ? toLinkRef(link) : link;
  const trimmed = (note ?? '').trim();
  const request: LinkReviewRequest = {
    aptSeq: ref.aptSeq,
    aptDong: ref.aptDong,
    apartmentId: ref.apartmentId,
    status,
  };
  if (trimmed) request.note = trimmed;
  return request;
}

/** 저장 선택지: 미검수 연결에는 "검수 취소"가 없음 */
export function reviewActions(
  current: TransactionLinkItem['reviewStatus'],
): StorableReviewStatus[] {
  return current === 'UNREVIEWED'
    ? ['CONFIRMED', 'ON_HOLD']
    : ['CONFIRMED', 'ON_HOLD', 'UNREVIEWED'];
}

export type SourceSampleState = 'present' | 'missing' | 'unreadable';

/**
 * 원문 표본 상태. sourceSample 이 null 이면 경고가 비어도 "문제 없음"이 아닙니다.
 * - missing: 원문 없는 거래가 있음(원문 보관 전 저장분)
 * - unreadable: 원문은 있는데 payload 를 읽지 못함
 */
export function sourceSampleState(
  link: Pick<TransactionLinkItem, 'sourceSample' | 'sourceMissingCount'>,
): SourceSampleState {
  if (link.sourceSample !== null) return 'present';
  return link.sourceMissingCount > 0 ? 'missing' : 'unreadable';
}

export type { CompareRowData } from '@/pages/transactions/matchKeyCompare';

/** 목록 주소 글자 한 칸. tone 이 없으면 색·툴팁 없이 글자만 */
export interface ListAddressText {
  text: string;
  tone?: KeyTone;
  tooltip?: string;
}

/**
 * 227 목록 "도로명 주소(원문 → 아파트) · 준공" 열의 주소 두 칸.
 * 원문 표본·연결 아파트 모두 matchKeys 가 있으면 두 칸 모두 정제 표시값(roadAddress.display)이고
 * 도로명 key 가 같으면 same(초록)·다르면 different(빨강), 툴팁은 원래 값. 목록 응답에는 흡수 별칭이 없어 아파트 행 key 만 봅니다.
 * 한쪽이라도 없으면(옛 백엔드) 지금처럼 원래 값(원문 roadAddress·아파트 address)만. source 가 null 이면 원문 표본 없음.
 */
export function listAddressTexts(link: Pick<TransactionLinkItem, 'sourceSample' | 'apartment'>): {
  source: ListAddressText | null;
  apartment: ListAddressText;
} {
  const sample = link.sourceSample;
  const compare = compareKey(sample?.matchKeys, link.apartment.matchKeys, [], 'roadAddress');
  if (compare)
    return {
      source: { text: compare.leftText, tone: compare.tone, tooltip: compare.leftTooltip },
      apartment: { text: compare.rightText, tone: compare.tone, tooltip: compare.rightTooltip },
    };
  return {
    source: sample ? { text: text(sample.roadAddress) } : null,
    apartment: { text: text(link.apartment.address) },
  };
}

function text(value: string | null | undefined): string {
  return formatOptional(value, EMPTY_LABEL);
}

function dongText(umdNm: string | null | undefined, legalDongCode: string | null | undefined) {
  const name = umdNm?.trim();
  const code = legalDongCode?.trim();
  if (name && code) return `${name} (${code})`;
  return name || code || EMPTY_LABEL;
}

function sourceMissingText(link: Pick<TransactionLinkItem, 'sourceSample' | 'sourceMissingCount'>) {
  return sourceSampleState(link) === 'missing'
    ? SOURCE_COPY.missingCell
    : SOURCE_COPY.unreadableCell;
}

/**
 * 원문 표본 ↔ 현재 연결 아파트.
 * 키 3행(단지명·도로명 주소·법정동)은 서버 정제 값(matchKeys)이 있으면 그 값과 글자색(keyTone)·툴팁으로 보여 주고
 * 배경 강조를 하지 않습니다. 없으면(옛 응답·현재 아파트 상세 실패) 지금처럼 원래 값만.
 * 배경 강조는 준공연도 행(서버 경고 BUILD_YEAR_GAP)만. 지번은 아파트 쪽 값이 없어 비교하지 않음.
 */
export function compareRowsForCurrent(
  link: TransactionLinkItem,
  currentDetail?: AdminApartmentDetail | null,
): CompareRowData[] {
  const sample = link.sourceSample;
  const year = link.warnings.includes('BUILD_YEAR_GAP');
  const missing = sample === null ? sourceMissingText(link) : null;
  const apt = link.apartment;
  const keys =
    sample === null
      ? null
      : compareKeys(sample.matchKeys, currentDetail?.matchKeys, currentDetail?.kaptAliases);
  return [
    keyRow('name', keys?.name, { left: missing ?? text(sample?.aptNm), right: apt.name }),
    keyRow('roadAddress', keys?.roadAddress, {
      left: missing ?? text(sample?.roadAddress),
      right: text(apt.address),
    }),
    { label: '지번', left: missing ?? text(sample?.jibun), right: EMPTY_LABEL, differs: false },
    keyRow('legalDong', keys?.legalDong, {
      left: missing ?? dongText(sample?.umdNm, sample?.legalDongCode),
      right: text(apt.legalDongCode),
    }),
    {
      label: COMPLETION_YEAR_LABEL,
      left: missing ?? text(sample?.buildYear),
      right: text(completionYear(apt.completionYearMonth)),
      differs: year,
    },
  ];
}

/**
 * 원문 표본 ↔ 같은 주소 후보(상세). 후보 쪽 경고는 서버가 계산하지 않으므로 배경 강조하지 않습니다.
 * 키 3행은 현재 연결과 같은 규칙(matchKeys 가 있으면 글자색·툴팁).
 * 출처(K-apt·수동 등록)는 카드 제목의 출처 태그로 보여 줍니다.
 */
export function compareRowsForCandidate(
  link: TransactionLinkItem,
  detail: AdminApartmentDetail,
): CompareRowData[] {
  const sample = link.sourceSample;
  const missing = sample === null ? sourceMissingText(link) : null;
  const keys =
    sample === null ? null : compareKeys(sample.matchKeys, detail.matchKeys, detail.kaptAliases);
  return [
    keyRow('name', keys?.name, { left: missing ?? text(sample?.aptNm), right: detail.name }),
    { label: '단지코드', left: EMPTY_LABEL, right: detail.complexCode, differs: false },
    keyRow('roadAddress', keys?.roadAddress, {
      left: missing ?? text(sample?.roadAddress),
      right: text(detail.address),
    }),
    { label: '지번', left: missing ?? text(sample?.jibun), right: EMPTY_LABEL, differs: false },
    keyRow('legalDong', keys?.legalDong, {
      left: missing ?? dongText(sample?.umdNm, sample?.legalDongCode),
      right: dongText(detail.dongName, detail.legalDongCode),
    }),
    {
      label: COMPLETION_YEAR_LABEL,
      left: missing ?? text(sample?.buildYear),
      right: text(completionYear(detail.completionYearMonth)),
      differs: false,
    },
    {
      label: '세대수',
      left: EMPTY_LABEL,
      right: formatNumber(detail.householdCount),
      differs: false,
    },
  ];
}

/** 현재 연결이 아닌 같은 주소 후보 id(순서 유지, 중복 제거) */
export function otherCandidateIds(
  link: Pick<TransactionLinkItem, 'roadCandidateIds' | 'apartment'>,
) {
  return [...new Set(link.roadCandidateIds)].filter((id) => id !== link.apartment.id);
}

/** 서버 형식 "ADMIN:9" → "관리자 #9". 형식이 다르면 원문 그대로, 없으면 "—" */
export function formatActor(value: string | null | undefined): string {
  if (value === null || value === undefined || value.trim() === '') return EMPTY_LABEL;
  const match = /^ADMIN:([0-9]+)$/.exec(value.trim());
  return match ? `관리자 #${match[1]}` : value;
}

export interface SourceFields {
  aptNm: string;
  road: string;
  jibun: string;
  buildYear: string;
  umdNm: string;
}

function stringField(source: Record<string, unknown>, key: string): string | null {
  const value = source[key];
  return typeof value === 'string' && value.trim() !== '' ? value.trim() : null;
}

/** 원문 payload 에서 화면에 보일 문자열 키만. 키가 없거나 문자열이 아니면 "—" */
export function pickSourceFields(source: Record<string, unknown> | null | undefined): SourceFields {
  const record = source && typeof source === 'object' && !Array.isArray(source) ? source : {};
  const roadNm = stringField(record, 'roadNm');
  const bonbun = stringField(record, 'roadNmBonbun');
  const bubun = stringField(record, 'roadNmBubun');
  const strip = (value: string | null) => (value ? value.replace(/^0+(?=\d)/, '') : null);
  const main = strip(bonbun);
  const sub = strip(bubun);
  const number = main ? (sub && sub !== '0' ? `${main}-${sub}` : main) : null;
  const road = roadNm ? (number ? `${roadNm} ${number}` : roadNm) : null;
  return {
    aptNm: stringField(record, 'aptNm') ?? EMPTY_LABEL,
    road: road ?? EMPTY_LABEL,
    jibun: stringField(record, 'jibun') ?? EMPTY_LABEL,
    buildYear: stringField(record, 'buildYear') ?? EMPTY_LABEL,
    umdNm: stringField(record, 'umdNm') ?? EMPTY_LABEL,
  };
}
