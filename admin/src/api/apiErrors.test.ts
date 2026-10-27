import { describe, expect, it } from 'vitest';

import {
  FORBIDDEN_MUTATION_MESSAGE,
  FORBIDDEN_QUERY_MESSAGE,
  INGEST_RUNNING_MESSAGE,
  NETWORK_ERROR_MESSAGE,
  UNKNOWN_ERROR_MESSAGE,
  describeApiError,
  describeQueryError,
  getErrorData,
  getValidationError,
  hasErrorCode,
  isForbiddenError,
  isIngestRunningError,
  isNotFoundError,
  toFormFieldErrors,
} from './apiErrors';
import { ApiError, ForbiddenError, SessionExpiredError } from './client';

const invalidHousehold = new ApiError(400, 'COMMON_INVALID_REQUEST', '입력값을 확인해 주세요.', {
  field: 'householdCount',
  reason: '세대수는 1 이상이어야 합니다.',
});

describe('ApiError.data', () => {
  it('기존 3인자 생성자는 data 가 null 이다', () => {
    expect(new ApiError(500, null, 'x').data).toBeNull();
    expect(new SessionExpiredError(null, 'x').data).toBeNull();
    expect(new ForbiddenError('COMMON_FORBIDDEN', 'x').status).toBe(403);
  });
});

describe('코드 판별', () => {
  it('실행 중 409 세 코드를 모두 알아본다', () => {
    for (const code of [
      'ADMIN_APARTMENT_INGEST_RUNNING',
      'APARTMENT_MERGE_INGEST_RUNNING',
      'ADMIN_TRANSACTION_INGEST_RUNNING',
    ]) {
      expect(isIngestRunningError(new ApiError(409, code, 'x'))).toBe(true);
    }
    expect(isIngestRunningError(new ApiError(409, 'APARTMENT_DUPLICATE_SUSPECTED', 'x'))).toBe(
      false,
    );
    expect(isIngestRunningError(new Error('x'))).toBe(false);
  });

  it('hasErrorCode·403·404 판별', () => {
    expect(hasErrorCode(invalidHousehold, 'COMMON_INVALID_REQUEST')).toBe(true);
    expect(hasErrorCode(new Error('x'), 'COMMON_INVALID_REQUEST')).toBe(false);
    expect(isForbiddenError(new ForbiddenError('COMMON_FORBIDDEN', 'x'))).toBe(true);
    expect(isNotFoundError(new ApiError(404, 'APARTMENT_NOT_FOUND', 'x'))).toBe(true);
  });
});

describe('getValidationError / getErrorData', () => {
  it('field·reason 이 문자열일 때만 돌려준다', () => {
    expect(getValidationError(invalidHousehold)).toEqual({
      field: 'householdCount',
      reason: '세대수는 1 이상이어야 합니다.',
    });
    expect(getValidationError(new ApiError(400, 'COMMON_INVALID_REQUEST', 'x', null))).toBeNull();
    expect(
      getValidationError(new ApiError(400, 'COMMON_INVALID_REQUEST', 'x', { field: 1 })),
    ).toBeNull();
  });

  it('코드가 같을 때만 data 를 준다', () => {
    const conflict = new ApiError(409, 'APARTMENT_DUPLICATE_SUSPECTED', 'x', {
      verdict: 'DUPLICATE_SUSPECTED',
    });
    expect(getErrorData(conflict, 'APARTMENT_DUPLICATE_SUSPECTED')).toEqual({
      verdict: 'DUPLICATE_SUSPECTED',
    });
    expect(getErrorData(conflict, 'APARTMENT_KAPT_LOAD_FAILED')).toBeNull();
    expect(getErrorData(new ApiError(409, 'A', 'x', null), 'A')).toBeNull();
  });
});

describe('describeApiError', () => {
  it('세션 만료는 화면 문구가 없다(client 가 1회 안내)', () => {
    expect(describeApiError(new SessionExpiredError(null, 'x'))).toBeNull();
  });

  it('403 은 권한·보안 토큰 안내, 실행 중 409 는 아무것도 바뀌지 않았다는 안내', () => {
    expect(describeApiError(new ForbiddenError('COMMON_FORBIDDEN', 'x'))).toBe(
      FORBIDDEN_MUTATION_MESSAGE,
    );
    const running = describeApiError(new ApiError(409, 'ADMIN_APARTMENT_INGEST_RUNNING', 'x'));
    expect(running).toBe(INGEST_RUNNING_MESSAGE);
    expect(running).toContain('저장하지 않았어요');
    expect(running).toContain('아무것도 바뀌지 않았어요. 끝난 뒤 다시 시도해 주세요.');
  });

  it('overrides 가 우선하고, 없으면 서버 message', () => {
    const error = new ApiError(409, 'APARTMENT_MERGE_INGEST_RUNNING', '서버 문구');
    expect(describeApiError(error, { APARTMENT_MERGE_INGEST_RUNNING: '덮어쓴 문구' })).toBe(
      '덮어쓴 문구',
    );
    expect(describeApiError(new ApiError(400, 'X', '서버 문구'))).toBe('서버 문구');
  });

  it('네트워크(TypeError)·그 밖의 오류', () => {
    expect(describeApiError(new TypeError('Failed to fetch'))).toBe(NETWORK_ERROR_MESSAGE);
    expect(describeApiError('?')).toBe(UNKNOWN_ERROR_MESSAGE);
  });
});

describe('describeQueryError', () => {
  it('조회 403 은 "권한이 없어요"만(보안 토큰·재시도 안내 없음)', () => {
    for (const error of [
      new ForbiddenError('COMMON_FORBIDDEN', 'x'),
      new ApiError(403, 'COMMON_FORBIDDEN', 'x'),
    ]) {
      const text = describeQueryError(error);
      expect(text).toBe(FORBIDDEN_QUERY_MESSAGE);
      expect(text).toBe('권한이 없어요.');
      expect(text).not.toContain('다시 시도');
      expect(text).not.toContain('보안 토큰');
    }
  });

  it('403 이 아니면 describeApiError 와 같다', () => {
    expect(describeQueryError(new SessionExpiredError(null, 'x'))).toBeNull();
    expect(describeQueryError(new TypeError('Failed to fetch'))).toBe(NETWORK_ERROR_MESSAGE);
    expect(
      describeQueryError(new ApiError(404, 'APARTMENT_NOT_FOUND', 'x'), {
        APARTMENT_NOT_FOUND: '찾을 수 없는 단지',
      }),
    ).toBe('찾을 수 없는 단지');
    expect(describeQueryError(new ApiError(500, null, '서버 문구'))).toBe('서버 문구');
  });
});

describe('toFormFieldErrors', () => {
  const fields = ['name', 'householdCount', 'latitude', 'legalDongCode'] as const;

  it('폼에 있는 필드면 그 칸 오류로 바꾼다', () => {
    expect(toFormFieldErrors(invalidHousehold, fields)).toEqual([
      { name: 'householdCount', errors: ['세대수는 1 이상이어야 합니다.'] },
    ]);
    const coordinate = new ApiError(400, 'APARTMENT_COORDINATE_INVALID', 'x', {
      field: 'latitude',
      reason: '위도는 33.0 이상 38.7 이하여야 합니다.',
    });
    expect(toFormFieldErrors(coordinate, fields)[0].name).toBe('latitude');
  });

  it('data 가 null 이거나 폼에 없는 필드면 빈 배열(상단 경고로)', () => {
    expect(
      toFormFieldErrors(new ApiError(400, 'COMMON_INVALID_REQUEST', 'x', null), fields),
    ).toEqual([]);
    const unknown = new ApiError(400, 'COMMON_INVALID_REQUEST', 'x', {
      field: 'confirmedCandidateIds',
      reason: 'r',
    });
    expect(toFormFieldErrors(unknown, fields)).toEqual([]);
  });
});
