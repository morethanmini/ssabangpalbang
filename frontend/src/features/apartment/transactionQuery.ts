/**
 * 실거래 목록 시트의 순수 로직. 화면 코드와 떼어 `transactionQuery.test.mjs`로 시험합니다.
 * 다른 모듈을 import 하지 않습니다(테스트가 이 파일만 트랜스파일합니다).
 */

export type TransactionPeriodPreset = 'ONE_YEAR' | 'THREE_YEARS' | 'ALL';

export type TransactionListSort = 'DEAL_DATE_DESC' | 'PRICE_DESC';

export type TransactionListState = 'loading' | 'error' | 'empty' | 'ready';

export const TRANSACTION_PERIOD_PRESETS: readonly {
  label: string;
  value: TransactionPeriodPreset;
}[] = [
  { label: '최근 1년', value: 'ONE_YEAR' },
  { label: '최근 3년', value: 'THREE_YEARS' },
  { label: '전체', value: 'ALL' },
];

export const TRANSACTION_LIST_SORTS: readonly { label: string; value: TransactionListSort }[] = [
  { label: '최신순', value: 'DEAL_DATE_DESC' },
  { label: '가격순', value: 'PRICE_DESC' },
];

const PRESET_YEARS: Record<Exclude<TransactionPeriodPreset, 'ALL'>, number> = {
  ONE_YEAR: 1,
  THREE_YEARS: 3,
};

function toIsoDate(date: Date): string {
  const year = date.getFullYear();
  const month = String(date.getMonth() + 1).padStart(2, '0');
  const day = String(date.getDate()).padStart(2, '0');

  return `${year}-${month}-${day}`;
}

/**
 * 기간 프리셋 → API 파라미터. 서버는 양 끝을 포함하므로 '최근 1년'은 1년 전 다음 날부터 오늘까지입니다.
 * '전체'는 파라미터를 보내지 않습니다.
 *
 * `toDate`는 보내지 않습니다. 서버가 서버 기준(Asia/Seoul) 오늘로 채우므로, 기기 시간대가 한국보다
 * 빠를 때 '내일'을 보내 400(toDate 미래)을 받는 일을 막습니다. `fromDate`는 기기 현지 날짜 기준입니다.
 */
export function periodToParams(
  preset: TransactionPeriodPreset,
  today: Date,
): { fromDate?: string } {
  if (preset === 'ALL') return {};

  const from = new Date(
    today.getFullYear() - PRESET_YEARS[preset],
    today.getMonth(),
    today.getDate(),
  );
  // 2월 29일처럼 없는 날짜는 Date가 다음 달로 넘기므로 그 달 말일로 되돌립니다.
  if (from.getMonth() !== today.getMonth()) from.setDate(0);
  from.setDate(from.getDate() + 1);

  return { fromDate: toIsoDate(from) };
}

/** 면적 값을 서버 저장 정밀도(소수 둘째 자리)로 맞춥니다. */
function roundArea(area: number): number {
  return Math.round(area * 100) / 100;
}

/** 서버 상세 조회의 면적 범위(±0.05㎡, 양 끝 포함)를 0.01㎡ 단위 정수로 나타낸 값입니다. */
const AREA_WINDOW_CENTI = 5;

function isValidArea(area: number | null | undefined): area is number {
  return typeof area === 'number' && Number.isFinite(area) && area > 0;
}

/**
 * 면적 칩 목록. 상세의 최신 거래 면적과 조회 결과 면적을 합쳐 오름차순으로 돌려줍니다.
 * 칩 하나는 그 칩 면적으로 조회했을 때 서버가 함께 돌려주는 면적(±0.05㎡)만 합칩니다.
 * 그래서 칩에 합쳐진 면적의 거래가 그 칩 조회에서 빠지지 않습니다.
 * 대표 값은 지금 적용된 면적(selectedArea) → 최신 거래 면적 → 남은 면적 중 가장 작은 값 순으로 정합니다.
 * null·0 이하·숫자가 아닌 값은 버립니다.
 */
export function buildAreaChips(
  latestArea: number | null | undefined,
  transactionAreas: readonly (number | null)[],
  selectedArea?: number | null,
): number[] {
  const toCenti = (area: number) => Math.round(roundArea(area) * 100);
  const remaining = new Set<number>();

  for (const area of [selectedArea, latestArea, ...transactionAreas]) {
    if (isValidArea(area)) remaining.add(toCenti(area));
  }

  const chips: number[] = [];
  const claim = (center: number) => {
    chips.push(center);
    for (const area of [...remaining]) {
      if (Math.abs(area - center) <= AREA_WINDOW_CENTI) remaining.delete(area);
    }
  };

  for (const area of [selectedArea, latestArea]) {
    if (isValidArea(area) && remaining.has(toCenti(area))) claim(toCenti(area));
  }
  for (const area of [...remaining].sort((left, right) => left - right)) {
    if (remaining.has(area)) claim(area);
  }

  return chips.sort((left, right) => left - right).map((centi) => centi / 100);
}

/** 전용면적 표기. 소수 둘째 자리까지 보여 주되 끝의 0은 뗍니다. 예: 84.8㎡, 59.97㎡, 85㎡ */
export function formatExactArea(area: number): string {
  return `${Number(area.toFixed(2))}㎡`;
}

/**
 * 챗봇 실거래 답변에서 열었을 때 보이는 조건 칩 문구(AI-001). 답변과 같은 면적·시작일이며 끝은 오늘입니다.
 * 예: '챗봇 조건 · 84.97㎡ · 2026-04-30~', 면적이 없으면 '챗봇 조건 · 전체 면적 · 2026-04-30~'
 */
export function formatChatbotConditionLabel(filter: {
  exclusiveArea: number | null;
  fromDate: string;
}): string {
  const area = filter.exclusiveArea === null ? '전체 면적' : formatExactArea(filter.exclusiveArea);
  return `챗봇 조건 · ${area} · ${filter.fromDate}~`;
}

/** 목록 영역에 무엇을 그릴지 정합니다. 이전 데이터가 있어도 오류면 오류를 우선합니다. */
export function resolveTransactionListState({
  isError,
  isPending,
  itemCount,
}: {
  isError: boolean;
  isPending: boolean;
  itemCount: number;
}): TransactionListState {
  if (isPending) return 'loading';
  if (isError) return 'error';
  if (itemCount === 0) return 'empty';

  return 'ready';
}
