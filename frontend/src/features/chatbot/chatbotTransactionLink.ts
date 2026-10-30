/**
 * 챗봇 실거래 답변(AI-001)에서 상세 화면 실거래 목록을 같은 조건으로 여는 조건을 고릅니다.
 * 화면 코드와 떼어 `chatbotTransactionLink.test.mjs`로 시험합니다. 다른 모듈을 import 하지 않습니다.
 */

/** 실거래 목록 API의 `exclusiveArea`(㎡, null이면 전체 면적)·`fromDate`(yyyy-MM-dd)와 같은 뜻입니다. */
export interface TransactionLinkFilter {
  exclusiveArea: number | null;
  fromDate: string;
}

const TRANSACTION_SOURCE_TYPE = 'REAL_ESTATE_TRANSACTION';
const ISO_DATE = /^(\d{4})-(\d{2})-(\d{2})$/;

function isCalendarDate(value: string): boolean {
  const match = ISO_DATE.exec(value);
  if (!match) return false;
  const [year, month, day] = [Number(match[1]), Number(match[2]), Number(match[3])];
  const date = new Date(Date.UTC(year, month - 1, day));
  return (
    date.getUTCFullYear() === year && date.getUTCMonth() === month - 1 && date.getUTCDate() === day
  );
}

function toFilter(value: unknown): TransactionLinkFilter | null {
  if (typeof value !== 'object' || value === null) return null;
  const { exclusiveArea, fromDate } = value as { exclusiveArea?: unknown; fromDate?: unknown };
  if (typeof fromDate !== 'string' || !isCalendarDate(fromDate)) return null;
  if (exclusiveArea === null || exclusiveArea === undefined) {
    return { exclusiveArea: null, fromDate };
  }
  if (typeof exclusiveArea !== 'number' || !Number.isFinite(exclusiveArea) || exclusiveArea <= 0) {
    return null;
  }
  return { exclusiveArea, fromDate };
}

/**
 * 답변 출처 중 실거래 출처의 `transactionFilter`를 돌려줍니다. 없거나 값이 올바르지 않으면 null이라
 * 버튼을 그리지 않습니다(이전에 저장된 답변·다른 출처는 그대로 보입니다).
 */
export function findTransactionLink(
  sources: readonly { sourceType?: unknown; transactionFilter?: unknown }[] | null | undefined,
): TransactionLinkFilter | null {
  if (!Array.isArray(sources)) return null;
  for (const source of sources) {
    if (source?.sourceType !== TRANSACTION_SOURCE_TYPE) continue;
    const filter = toFilter(source.transactionFilter);
    if (filter) return filter;
  }
  return null;
}
