import type { RecollectRequest, TransactionGapGroup } from '@/api/transactionGaps';
import { isSeoulDistrictCode } from '@/constants/seoulDistricts';

import { RECOLLECT_COPY } from './copy';
import { monthRange } from './groupSummary';

/**
 * 원문 재수집 입력 기본값·검증·요청(순수 함수). 서버와 같은 값으로 미리 막습니다:
 * lawdCodes 1~25개 숫자 5자리(화면은 서울 25구만), fromYm·toYm yyyyMM, 200601 ≤ fromYm ≤ toYm ≤ 현재 월(Asia/Seoul).
 * 최대 개월 수(서버 설정)는 서버 400(field=fromYm)으로만 확인합니다.
 */
export const RECOLLECT_MIN_YM = '200601';
export const RECOLLECT_MAX_DISTRICTS = 25;
const YM_PATTERN = /^[0-9]{4}(0[1-9]|1[0-2])$/;

export interface RecollectInput {
  lawdCodes: string[];
  fromYm: string;
  toYm: string;
}

export type RecollectErrors = Partial<Record<'lawdCodes' | 'fromYm' | 'toYm', string>>;

const ymFormatter = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Seoul',
  year: 'numeric',
  month: '2-digit',
});

/** 현재 월(Asia/Seoul) yyyyMM */
export function currentYearMonth(now: Date): string {
  const parts = Object.fromEntries(ymFormatter.formatToParts(now).map((p) => [p.type, p.value]));
  return `${parts.year}${parts.month}`;
}

/** 기본값: 묶음 시군구(서울 25구만)·계약월 최소~최대(현재 월 넘으면 현재 월) */
export function defaultRecollect(
  group: Pick<TransactionGapGroup, 'sigunguCodes' | 'countsByMonth'>,
  now: Date,
): RecollectInput {
  const current = currentYearMonth(now);
  const range = monthRange(group.countsByMonth);
  const clamp = (ym: string) => (ym > current ? current : ym);
  return {
    lawdCodes: [...new Set(group.sigunguCodes.filter((code) => isSeoulDistrictCode(code)))],
    fromYm: range ? clamp(range.from) : current,
    toYm: range ? clamp(range.to) : current,
  };
}

export function validateRecollect(input: RecollectInput, now: Date): RecollectErrors {
  const errors: RecollectErrors = {};
  const codes = [...new Set(input.lawdCodes)];
  if (
    codes.length === 0 ||
    codes.length > RECOLLECT_MAX_DISTRICTS ||
    !codes.every(isSeoulDistrictCode)
  )
    errors.lawdCodes = RECOLLECT_COPY.districtRequired;
  const current = currentYearMonth(now);
  const from = input.fromYm.trim();
  const to = input.toYm.trim();
  if (!YM_PATTERN.test(from)) errors.fromYm = RECOLLECT_COPY.ymFormat;
  else if (from < RECOLLECT_MIN_YM) errors.fromYm = RECOLLECT_COPY.ymTooEarly;
  else if (from > current) errors.fromYm = RECOLLECT_COPY.ymFuture;
  if (!YM_PATTERN.test(to)) errors.toYm = RECOLLECT_COPY.ymFormat;
  else if (to < RECOLLECT_MIN_YM) errors.toYm = RECOLLECT_COPY.ymTooEarly;
  else if (to > current) errors.toYm = RECOLLECT_COPY.ymFuture;
  if (!errors.fromYm && !errors.toYm && from > to) errors.fromYm = RECOLLECT_COPY.ymOrder;
  return errors;
}

export function hasRecollectErrors(errors: RecollectErrors): boolean {
  return Object.values(errors).some(Boolean);
}

export function toRecollectRequest(input: RecollectInput): RecollectRequest {
  return {
    lawdCodes: [...new Set(input.lawdCodes)],
    fromYm: input.fromYm.trim(),
    toYm: input.toYm.trim(),
  };
}
