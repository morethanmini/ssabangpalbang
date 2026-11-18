import type { AdminApartmentListItem } from '@/api/apartments';
import type { TransactionLinkItem } from '@/api/transactionLinks';
import { EMPTY_LABEL, formatNumber } from '@/utils/format';

/**
 * 224 목록 "연결 실거래" 열·상세 "연결된 실거래" 구역(순수 함수).
 * 목록은 목록 API 응답 필드(linked*)만 씁니다. 행마다 연결 API 를 부르지 않습니다.
 */
export const LINKED_SECTION_ID = 'linked-transactions';
export const LINKED_SECTION_HASH = `#${LINKED_SECTION_ID}`;
const SHOWN_APT_SEQS = 3;

export const LINKED_COPY = {
  columnTitle: '연결 실거래',
  none: '없음',
  sectionTitle: '연결된 실거래',
  sectionEmpty: '연결된 실거래가 없어요',
  sectionNote: 'aptSeq가 있는 저장 거래만 연결 단위로 보여요',
  filterUnsupported:
    '서버가 아파트 필터(apartmentId)를 지원하지 않아 다른 아파트의 연결이 섞여 왔어요',
  linkDetail: '연결 상세',
} as const;

export type LinkedState = 'unknown' | 'none' | 'some';

/** 필드가 없으면(옛 백엔드) unknown, 거래 0건이면 none */
export function linkedState(
  item: Pick<AdminApartmentListItem, 'linkedTransactionCount'>,
): LinkedState {
  const count = item.linkedTransactionCount;
  if (count === undefined || count === null) return 'unknown';
  return count === 0 ? 'none' : 'some';
}

/**
 * "11680-380, 11680-211 · 거래 5건" / "a, b, c 외 4 · 거래 40건" / 옛 행만 있으면 "거래 3건".
 * 거래 0건은 "없음", 필드가 없으면 "—".
 */
export function linkedTransactionsText(
  item: Pick<
    AdminApartmentListItem,
    'linkedTransactionCount' | 'linkedAptSeqCount' | 'linkedAptSeqs'
  >,
): string {
  const state = linkedState(item);
  if (state === 'unknown') return EMPTY_LABEL;
  if (state === 'none') return LINKED_COPY.none;
  const seqs = item.linkedAptSeqs ?? [];
  const total = `거래 ${formatNumber(item.linkedTransactionCount)}건`;
  if (seqs.length === 0) return total;
  const seqCount = item.linkedAptSeqCount ?? seqs.length;
  const shown = seqs.slice(0, SHOWN_APT_SEQS).join(', ');
  const more = seqCount > SHOWN_APT_SEQS ? ` 외 ${seqCount - SHOWN_APT_SEQS}` : '';
  return `${shown}${more} · ${total}`;
}

/** 목록 셀 링크: 상세의 "연결된 실거래" 구역 */
export function linkedSectionUrl(apartmentId: number): string {
  return `/apartments/${apartmentId}${LINKED_SECTION_HASH}`;
}

/**
 * apartmentId 필터 응답 확인. 필터를 모르는 서버는 쿼리를 무시하고 전체 연결을 돌려주므로,
 * 다른 아파트 연결이 하나라도 섞이면 mismatch(그 표를 보여 주지 않음).
 */
export function linkedResponseState(
  content: readonly Pick<TransactionLinkItem, 'apartment'>[],
  apartmentId: number,
): 'ok' | 'mismatch' {
  return content.every((item) => item.apartment.id === apartmentId) ? 'ok' : 'mismatch';
}
