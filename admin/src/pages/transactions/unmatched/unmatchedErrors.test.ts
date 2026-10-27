import { describe, expect, it } from 'vitest';

import { INGEST_RUNNING_MESSAGE } from '@/api/apiErrors';
import { ApiError, SessionExpiredError } from '@/api/client';

import {
  describeUnmatchedError,
  exclusionExistingCount,
  recollectRejectedMessage,
  relinkUrlFromError,
  toExclusionFieldErrors,
  toLinkFieldErrors,
  toRecollectFieldErrors,
} from './unmatchedErrors';

const APT_SEQ = '11680-9999';
const returnTo = `/transactions/unmatched?aptSeq=${APT_SEQ}`;
const encodedReturn = encodeURIComponent(returnTo);

function invalid(field: string, reason = '확인해 주세요') {
  return new ApiError(400, 'COMMON_INVALID_REQUEST', '입력값을 확인해 주세요.', { field, reason });
}

describe('relinkUrlFromError', () => {
  it('MATCH_RULE_CONFLICT 의 relinkRequest → RULE_UPDATE URL', () => {
    const error = new ApiError(409, 'MATCH_RULE_CONFLICT', 'x', {
      ruleId: 17,
      apartmentId: 3382,
      relinkRequest: {
        aptSeq: APT_SEQ,
        aptDong: '101',
        target: { type: 'RULE_UPDATE', ruleId: 17, apartmentId: 3383 },
      },
    });
    expect(relinkUrlFromError(error, { aptSeq: APT_SEQ, scope: null }, returnTo)).toBe(
      `/transactions/matches/relink?aptSeq=${APT_SEQ}&scope=DONG&aptDong=101&type=RULE_UPDATE&ruleId=17&apartmentId=3383&from=unmatched&returnTo=${encodedReturn}`,
    );
  });

  it('MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED → RULE_APPLY URL', () => {
    const error = new ApiError(409, 'MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED', 'x', {
      relinkRequest: {
        aptSeq: APT_SEQ,
        aptDong: '',
        target: { type: 'RULE_APPLY', apartmentId: 3382 },
      },
    });
    expect(relinkUrlFromError(error, { aptSeq: APT_SEQ, scope: null }, returnTo)).toBe(
      `/transactions/matches/relink?aptSeq=${APT_SEQ}&scope=COMPLEX&type=RULE_APPLY&apartmentId=3382&from=unmatched&returnTo=${encodedReturn}`,
    );
  });

  it('relinkRequest 가 없거나 모양이 다르면 aptSeq·범위만', () => {
    const error = new ApiError(409, 'MATCH_RULE_CONFLICT', 'x', { relinkRequest: { aptSeq: 1 } });
    expect(
      relinkUrlFromError(error, { aptSeq: APT_SEQ, scope: { kind: 'DONG', aptDong: '101' } }, null),
    ).toBe(`/transactions/matches/relink?aptSeq=${APT_SEQ}&scope=DONG&aptDong=101&from=unmatched`);
  });

  it('단지 제외 409 는 범위만(type 없음)', () => {
    const error = new ApiError(409, 'EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED', 'x', {
      existingTransactions: 2,
    });
    expect(
      relinkUrlFromError(error, { aptSeq: APT_SEQ, scope: { kind: 'COMPLEX' } }, returnTo),
    ).toBe(
      `/transactions/matches/relink?aptSeq=${APT_SEQ}&scope=COMPLEX&from=unmatched&returnTo=${encodedReturn}`,
    );
    expect(exclusionExistingCount(error)).toBe(2);
    expect(describeUnmatchedError(error)).toContain('이미 저장된 거래 2건');
  });

  it('그 밖 오류는 null', () => {
    expect(
      relinkUrlFromError(
        new ApiError(409, 'ADMIN_TRANSACTION_INGEST_RUNNING', 'x'),
        {
          aptSeq: APT_SEQ,
          scope: null,
        },
        returnTo,
      ),
    ).toBeNull();
  });
});

describe('문구', () => {
  it('실행 중 409 는 224 문구', () => {
    expect(describeUnmatchedError(new ApiError(409, 'ADMIN_TRANSACTION_INGEST_RUNNING', 'x'))).toBe(
      INGEST_RUNNING_MESSAGE,
    );
  });

  it('재수집 거절 원인 라벨, 모르는 원인은 코드 그대로', () => {
    const rejected = (cause: unknown) =>
      new ApiError(409, 'ADMIN_TRANSACTION_RECOLLECT_REJECTED', 'x', { cause });
    expect(recollectRejectedMessage(rejected('RUN_KEY_EXHAUSTED'))).toContain(
      '오늘 실행 키를 다 썼어요',
    );
    expect(recollectRejectedMessage(rejected('LAUNCH_REJECTED'))).toContain(
      '적재 Job 등록이 거절됐어요',
    );
    expect(recollectRejectedMessage(rejected('OTHER'))).toContain('OTHER');
    expect(recollectRejectedMessage(new ApiError(409, 'X', 'x'))).toBeNull();
    expect(describeUnmatchedError(rejected('RUN_KEY_EXHAUSTED'))).toContain(
      '오늘 실행 키를 다 썼어요',
    );
  });

  it('대상 아파트 없음은 id 를 넣는다', () => {
    expect(
      describeUnmatchedError(new ApiError(404, 'APARTMENT_NOT_FOUND', 'x', { apartmentId: 3382 })),
    ).toContain('#3382');
  });

  it('세션 만료는 null, 400 은 서버 reason', () => {
    expect(describeUnmatchedError(new SessionExpiredError(null, 'x'))).toBeNull();
    expect(describeUnmatchedError(invalid('aptSeq', 'aptSeq는 20자 이하여야 합니다.'))).toBe(
      'aptSeq는 20자 이하여야 합니다.',
    );
    expect(describeUnmatchedError(new TypeError('Failed to fetch'))).toContain(
      '서버에 연결하지 못했어요',
    );
  });
});

describe('칸 오류 매핑', () => {
  it('규칙 폼: aptDong·apartmentId 만 칸, 그 밖은 상단', () => {
    expect(toLinkFieldErrors(invalid('aptDong', '동은 30자 이하'))).toEqual({
      aptDong: '동은 30자 이하',
    });
    expect(toLinkFieldErrors(invalid('apartmentId'))).toEqual({ apartmentId: '확인해 주세요' });
    expect(toLinkFieldErrors(invalid('aptSeq'))).toEqual({});
    expect(
      toLinkFieldErrors(
        new ApiError(409, 'MATCH_RULE_CONFLICT', 'x', { field: 'aptDong', reason: 'r' }),
      ),
    ).toEqual({});
  });

  it('제외 폼: reason·aptDong', () => {
    expect(toExclusionFieldErrors(invalid('reason'))).toEqual({ reason: '확인해 주세요' });
    expect(toExclusionFieldErrors(invalid('gapId'))).toEqual({});
  });

  it('재수집: lawdCodes·fromYm', () => {
    expect(toRecollectFieldErrors(invalid('lawdCodes'))).toEqual({ lawdCodes: '확인해 주세요' });
    expect(toRecollectFieldErrors(invalid('fromYm', '기간은 240개월 이하'))).toEqual({
      fromYm: '기간은 240개월 이하',
    });
  });
});
