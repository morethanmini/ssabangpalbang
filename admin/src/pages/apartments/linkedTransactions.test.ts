import { describe, expect, it } from 'vitest';

import type { TransactionLinkItem } from '@/api/transactionLinks';

import { FORBIDDEN_PHRASES } from './copy';
import {
  LINKED_COPY,
  linkedResponseState,
  linkedSectionUrl,
  linkedState,
  linkedTransactionsText,
} from './linkedTransactions';

describe('목록 "연결 실거래" 열', () => {
  it('#159: aptSeq 2개 · 거래 5건', () => {
    expect(
      linkedTransactionsText({
        linkedTransactionCount: 5,
        linkedAptSeqCount: 2,
        linkedAptSeqs: ['11680-380', '11680-211'],
      }),
    ).toBe('11680-380, 11680-211 · 거래 5건');
  });

  it('aptSeq 7개면 앞 3개 + "외 4"', () => {
    expect(
      linkedTransactionsText({
        linkedTransactionCount: 40,
        linkedAptSeqCount: 7,
        linkedAptSeqs: ['a', 'b', 'c', 'd', 'e'],
      }),
    ).toBe('a, b, c 외 4 · 거래 40건');
  });

  it('거래 수는 천 단위 구분', () => {
    expect(
      linkedTransactionsText({
        linkedTransactionCount: 1234,
        linkedAptSeqCount: 1,
        linkedAptSeqs: ['11680-1'],
      }),
    ).toBe('11680-1 · 거래 1,234건');
  });

  it('거래 0건은 "없음"', () => {
    const item = { linkedTransactionCount: 0, linkedAptSeqCount: 0, linkedAptSeqs: [] };
    expect(linkedTransactionsText(item)).toBe('없음');
    expect(linkedState(item)).toBe('none');
  });

  it('aptSeq 없는 옛 행만 있으면 거래 수만', () => {
    expect(
      linkedTransactionsText({
        linkedTransactionCount: 3,
        linkedAptSeqCount: 0,
        linkedAptSeqs: [],
      }),
    ).toBe('거래 3건');
  });

  it('필드가 없으면(옛 백엔드) "—"', () => {
    expect(linkedTransactionsText({})).toBe('—');
    expect(linkedState({})).toBe('unknown');
  });

  it('셀 링크는 상세의 연결된 실거래 구역', () => {
    expect(linkedSectionUrl(159)).toBe('/apartments/159#linked-transactions');
  });
});

describe('상세 "연결된 실거래" 구역', () => {
  const item = (id: number) => ({ apartment: { id } }) as Pick<TransactionLinkItem, 'apartment'>;

  it('모든 연결이 이 아파트면 ok, 다른 아파트가 섞이면(apartmentId 필터 미지원 서버) mismatch', () => {
    expect(linkedResponseState([item(159), item(159)], 159)).toBe('ok');
    expect(linkedResponseState([], 159)).toBe('ok');
    expect(linkedResponseState([item(159), item(501)], 159)).toBe('mismatch');
  });

  it('문구에 금지어가 없다', () => {
    for (const text of Object.values(LINKED_COPY))
      for (const phrase of FORBIDDEN_PHRASES) expect(text).not.toContain(phrase);
  });
});
