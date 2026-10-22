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

/**
 * 면적 칩 목록. 상세의 최신 거래 면적과 조회 결과 면적을 합쳐 중복 없이 오름차순으로 돌려줍니다.
 * null·0 이하·숫자가 아닌 값은 버립니다.
 */
export function buildAreaChips(
  latestArea: number | null | undefined,
  transactionAreas: readonly (number | null)[],
): number[] {
  const areas = new Set<number>();

  for (const area of [latestArea, ...transactionAreas]) {
    if (typeof area === 'number' && Number.isFinite(area) && area > 0) {
      areas.add(roundArea(area));
    }
  }

  return [...areas].sort((left, right) => left - right);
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
