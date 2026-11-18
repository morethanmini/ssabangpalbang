import { describe, expect, it } from 'vitest';

import { ApiError, ForbiddenError, SessionExpiredError } from '@/api/client';

import { RESULT_COPY, resultSuccessTitle } from './copy';
import {
  RELINK_INGEST_RUNNING_MESSAGE,
  canRetry,
  describeRelinkError,
  failedWithoutChanges,
  getRuleConflict,
  isOutcomeUnknown,
  isRelinkBlockedError,
  needsRuleReload,
  relinkStatusTitle,
  resultKind,
  targetInvalidMessage,
  toRelinkFieldErrors,
} from './relinkErrors';

const invalid = (field: string, reason = '형식 오류', code = 'COMMON_INVALID_REQUEST') =>
  new ApiError(400, code, '입력값을 확인해 주세요.', { field, reason });

describe('실행 중 409', () => {
  it('RELINK_INGEST_RUNNING 과 224 실행 중 코드를 모두 판별', () => {
    expect(isRelinkBlockedError(new ApiError(409, 'RELINK_INGEST_RUNNING', 'x'))).toBe(true);
    expect(isRelinkBlockedError(new ApiError(409, 'ADMIN_TRANSACTION_INGEST_RUNNING', 'x'))).toBe(
      true,
    );
    expect(isRelinkBlockedError(new ApiError(409, 'MATCH_RULE_CONFLICT', 'x'))).toBe(false);
  });

  it('안내 문구: 실행하지 않았고 아무것도 바뀌지 않음', () => {
    const message = describeRelinkError(new ApiError(409, 'RELINK_INGEST_RUNNING', 'server'));
    expect(message).toBe(RELINK_INGEST_RUNNING_MESSAGE);
    expect(message).toContain('실행하지 않았어요. 아무것도 바뀌지 않았어요');
    expect(describeRelinkError(new ApiError(409, 'APARTMENT_MERGE_INGEST_RUNNING', 'x'))).toBe(
      RELINK_INGEST_RUNNING_MESSAGE,
    );
  });
});

describe('필드 매핑', () => {
  it.each([
    ['aptSeq', 'aptSeq'],
    ['aptDong', 'aptDong'],
    ['fromYm', 'fromYm'],
    ['toYm', 'toYm'],
    ['target.type', 'targetType'],
    ['target.apartmentId', 'apartmentId'],
    ['reason', 'reason'],
  ])('%s → %s', (field, name) => {
    expect(toRelinkFieldErrors(invalid(field, '이유'))).toEqual([{ name, errors: ['이유'] }]);
    expect(toRelinkFieldErrors(invalid(field, '이유', 'RELINK_SCOPE_INVALID'))).toEqual([
      { name, errors: ['이유'] },
    ]);
  });

  it('target.ruleId·모르는 필드는 칸 없음(상단 경고) + ruleId 는 규칙 다시 불러옴', () => {
    expect(toRelinkFieldErrors(invalid('target.ruleId'))).toEqual([]);
    expect(needsRuleReload(invalid('target.ruleId'))).toBe(true);
    expect(toRelinkFieldErrors(invalid('somethingElse'))).toEqual([]);
    expect(describeRelinkError(invalid('somethingElse', '서버 이유'))).toBe('서버 이유');
  });

  it('기간 칸이 없으면(규칙 작업) 기간 오류도 상단 경고', () => {
    expect(toRelinkFieldErrors(invalid('fromYm'), { periodVisible: false })).toEqual([]);
  });

  it('다른 코드의 data.field 는 매핑하지 않는다', () => {
    expect(
      toRelinkFieldErrors(
        new ApiError(409, 'MATCH_RULE_CONFLICT', 'x', { field: 'aptSeq', reason: 'r' }),
      ),
    ).toEqual([]);
  });
});

describe('404·409 문구', () => {
  it('대상 아파트·규칙 없음', () => {
    expect(
      describeRelinkError(new ApiError(404, 'APARTMENT_NOT_FOUND', 'x', { apartmentId: 4001 })),
    ).toContain('대상 아파트 #4001를 찾을 수 없어요');
    const ruleMissing = new ApiError(404, 'MATCH_RULE_NOT_FOUND', 'x', { ruleId: 17 });
    expect(describeRelinkError(ruleMissing)).toContain('규칙 #17');
    expect(needsRuleReload(ruleMissing)).toBe(true);
  });

  it('규칙 충돌: 안내 + relinkRequest', () => {
    const error = new ApiError(409, 'MATCH_RULE_CONFLICT', 'x', {
      ruleId: 17,
      apartmentId: 3383,
      relinkPreviewPath: '/api/v1/admin/apartment/relinks/preview',
      relinkRequest: { aptSeq: '11680-9999', aptDong: '', target: { type: 'RULE_UPDATE' } },
    });
    expect(describeRelinkError(error)).toBe(
      '같은 범위에 #3383으로 가는 규칙 #17이 있어요. 규칙 변경으로 바꿀 수 있어요.',
    );
    expect(getRuleConflict(error)?.relinkRequest).toMatchObject({ aptSeq: '11680-9999' });
    expect(getRuleConflict(new ApiError(409, 'RELINK_INGEST_RUNNING', 'x'))).toBeNull();
  });

  it('재시도 목표 무효: cause 라벨 + 새 미리보기 안내, 모르는 cause 는 코드+reason', () => {
    const deleted = new ApiError(409, 'RELINK_TARGET_INVALID', 'x', {
      historyId: 12,
      cause: 'RULE_DELETED',
      reason: 'rule 17 deleted',
    });
    expect(targetInvalidMessage(deleted)).toBe(
      '이 재연결이 만든 규칙이 지워졌어요. 이력은 실패로 끝났어요. 새로 미리보기해 주세요.',
    );
    const other = new ApiError(409, 'RELINK_TARGET_INVALID', 'x', {
      historyId: 12,
      cause: 'SOMETHING_NEW',
      reason: '서버 설명',
    });
    expect(targetInvalidMessage(other)).toContain('SOMETHING_NEW: 서버 설명');
    expect(targetInvalidMessage(new ApiError(409, 'RELINK_INGEST_RUNNING', 'x'))).toBeNull();
  });

  it('완료된 이력 재시도', () => {
    expect(
      describeRelinkError(
        new ApiError(409, 'RELINK_HISTORY_NOT_RETRYABLE', 'x', {
          historyId: 12,
          status: 'SUCCEEDED',
        }),
      ),
    ).toBe('이미 완료된 이력이에요.');
  });

  it('세션 만료는 문구 없음, 403 은 224 변경 문구', () => {
    expect(describeRelinkError(new SessionExpiredError('AUTH', 'x'))).toBeNull();
    expect(describeRelinkError(new ForbiddenError('COMMON_FORBIDDEN', 'x'))).toContain(
      '권한이 없거나',
    );
  });
});

describe('결과 판정', () => {
  it('네트워크 오류·5xx 는 결과 불명', () => {
    expect(isOutcomeUnknown(new TypeError('Failed to fetch'))).toBe(true);
    expect(isOutcomeUnknown(new ApiError(504, null, 'timeout'))).toBe(true);
    expect(isOutcomeUnknown(new ApiError(500, 'COMMON_INTERNAL_ERROR', 'x'))).toBe(true);
    expect(isOutcomeUnknown(new ApiError(409, 'RELINK_INGEST_RUNNING', 'x'))).toBe(false);
    expect(isOutcomeUnknown(new ApiError(400, 'COMMON_INVALID_REQUEST', 'x'))).toBe(false);
  });

  it('200 이어도 SUCCEEDED 가 아니면 성공 아님', () => {
    expect(resultKind({ status: 'SUCCEEDED' })).toBe('success');
    expect(resultKind({ status: 'PARTIAL' })).toBe('incomplete');
    expect(resultKind({ status: 'FAILED' })).toBe('incomplete');
    expect(resultKind({ status: 'RUNNING' })).toBe('unknown');
  });

  it('재시도는 SUCCEEDED 외', () => {
    expect(canRetry('PARTIAL')).toBe(true);
    expect(canRetry('FAILED')).toBe(true);
    expect(canRetry('RUNNING')).toBe(true);
    expect(canRetry('SUCCEEDED')).toBe(false);
    expect(canRetry(null)).toBe(false);
  });
});

describe('결과·이력 상태 제목', () => {
  const zero = { scanned: 0, ruleDetached: 0, recovery: null };
  const recovery = {
    targeted: 2,
    resolved: 1,
    stillFailed: 0,
    excluded: 0,
    skipped: 0,
    failedWithError: 1,
  };

  it('FAILED 인데 규칙 변경·판정·해제·복구가 모두 없으면 바뀐 것 없음', () => {
    expect(failedWithoutChanges(zero)).toBe(true);
    expect(failedWithoutChanges(zero, false)).toBe(true);
    expect(
      relinkStatusTitle({ historyId: 3, status: 'FAILED', counts: zero, ruleChanged: false }),
    ).toBe(RESULT_COPY.failed);
  });

  it('규칙 변경·일부 묶음 커밋 뒤 목표 무효로 FAILED 면 "바뀐 것 없음"이라 하지 않음', () => {
    expect(failedWithoutChanges(zero, true)).toBe(false);
    expect(failedWithoutChanges({ ...zero, scanned: 1000 })).toBe(false);
    expect(failedWithoutChanges({ ...zero, ruleDetached: 12 })).toBe(false);
    expect(failedWithoutChanges({ ...zero, recovery })).toBe(false);
    const title = relinkStatusTitle({
      historyId: 3,
      status: 'FAILED',
      counts: { ...zero, scanned: 1000 },
      ruleChanged: true,
    });
    expect(title).toBe(RESULT_COPY.failedAfterChanges);
    expect(title).not.toContain('바뀐 것이 없어요');
    expect(
      relinkStatusTitle({ historyId: 3, status: 'FAILED', counts: zero, ruleChanged: true }),
    ).toBe(RESULT_COPY.failedAfterChanges);
  });

  it('SUCCEEDED·PARTIAL·그 밖', () => {
    expect(relinkStatusTitle({ historyId: 12, status: 'SUCCEEDED', counts: zero })).toBe(
      resultSuccessTitle(12),
    );
    expect(relinkStatusTitle({ historyId: 12, status: 'PARTIAL', counts: zero })).toBe(
      RESULT_COPY.partial,
    );
    expect(relinkStatusTitle({ historyId: 12, status: 'RUNNING', counts: zero })).toBe(
      RESULT_COPY.unknownStatus,
    );
  });

  it('재시도 409 NOT_RETRYABLE 뒤 최신 상태를 못 받으면 이전 PARTIAL 제목 대신 상태 미확인', () => {
    expect(
      relinkStatusTitle(
        { historyId: 12, status: 'PARTIAL', counts: zero },
        { statusUnknown: true },
      ),
    ).toBe(RESULT_COPY.unknownStatus);
  });
});
