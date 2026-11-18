import { describe, expect, it } from 'vitest';

import { buildReferenceCountRows } from '@/components/apartment/referenceTables';
import { ApiError, SessionExpiredError } from '@/api/client';

import {
  MERGE_INGEST_RUNNING_MESSAGE,
  canExecuteMerge,
  describeMergeError,
  findAbsorbingRepresentative,
  mergePreviewKey,
  shouldClearPreviewAfterExecuteError,
  suggestFromCandidate,
  toMergeRequest,
  validateMergeSelection,
} from './mergeForm';

describe('validateMergeSelection', () => {
  it('대표 1개, 흡수 1~5개, 중복·대표 포함 금지', () => {
    expect(validateMergeSelection(null, [2])).not.toBeNull();
    expect(validateMergeSelection(1, [])).not.toBeNull();
    expect(validateMergeSelection(1, [null])).not.toBeNull();
    expect(validateMergeSelection(1, [2, 3, 4, 5, 6, 7])).not.toBeNull();
    expect(validateMergeSelection(1, [2, 2])).not.toBeNull();
    expect(validateMergeSelection(1, [1, 2])).not.toBeNull();
    expect(validateMergeSelection(1, [2, 3, 4, 5, 6])).toBeNull();
  });
});

describe('미리보기 무효화', () => {
  it('실행 본문은 대표·흡수만이고, 흡수 대상이 바뀌면 실행할 수 없다', () => {
    const previewed = toMergeRequest(2107, [2108, null]);
    expect(previewed).toEqual({ representativeId: 2107, absorbedIds: [2108] });
    expect(Object.keys(previewed).sort()).toEqual(['absorbedIds', 'representativeId']);
    const previewedKey = mergePreviewKey(previewed);
    expect(
      canExecuteMerge({ previewedKey, currentKey: mergePreviewKey(toMergeRequest(2107, [2108])) }),
    ).toBe(true);
    expect(
      canExecuteMerge({ previewedKey, currentKey: mergePreviewKey(toMergeRequest(2107, [2109])) }),
    ).toBe(false);
    expect(canExecuteMerge({ previewedKey: null, currentKey: mergePreviewKey(previewed) })).toBe(
      false,
    );
  });
});

describe('후보 묶음·병합 이력', () => {
  it('거래 수가 많은 단지를 대표로 제안한다', () => {
    expect(
      suggestFromCandidate({
        aptSeq: '11500-1',
        apartments: [
          { id: 3, name: 'b', transactionCount: 10 },
          { id: 1, name: 'a', transactionCount: 50 },
          { id: 2, name: 'c', transactionCount: 10 },
        ],
      }),
    ).toEqual({ representativeId: 1, absorbedIds: [2, 3] });
  });

  it('흡수된 id 의 대표를 찾는다', () => {
    const history = [
      {
        id: 9,
        representativeId: 2107,
        absorbedIds: [2108],
        absorbedSnapshot: [],
        moves: {},
        deletions: {},
        mergedBy: 1,
        mergedAt: '',
      },
    ];
    expect(findAbsorbingRepresentative(history, 2108)).toBe(2107);
    expect(findAbsorbingRepresentative(history, 2107)).toBeNull();
    expect(findAbsorbingRepresentative(undefined, 1)).toBeNull();
  });
});

describe('describeMergeError', () => {
  it('수동 단지 흡수는 이관 화면 안내와 id', () => {
    const error = new ApiError(400, 'APARTMENT_MERGE_MANUAL_NOT_ALLOWED', 'x', {
      manualApartmentIds: [3382],
      transferPath: '/api/v1/admin/apartment/apartments/{manualId}/transfer/preview',
    });
    const described = describeMergeError(error);
    expect(described?.manualApartmentIds).toEqual([3382]);
    expect(described?.message).toContain('삭제·이관');
  });

  it('시군구 다름·없는 아파트는 id 를 보여 준다', () => {
    expect(
      describeMergeError(
        new ApiError(400, 'APARTMENT_MERGE_DISTRICT_MISMATCH', 'x', {
          mismatchedApartmentIds: [5, 6],
        }),
      )?.message,
    ).toContain('#5, #6');
    expect(
      describeMergeError(
        new ApiError(404, 'APARTMENT_NOT_FOUND', 'x', { missingApartmentIds: [7] }),
      )?.message,
    ).toContain('#7');
  });

  it('실행 중 409 는 미리보기부터 다시, 세션 만료는 null', () => {
    expect(
      describeMergeError(new ApiError(409, 'APARTMENT_MERGE_INGEST_RUNNING', 'x'))?.message,
    ).toBe(MERGE_INGEST_RUNNING_MESSAGE);
    expect(describeMergeError(new SessionExpiredError(null, 'x'))).toBeNull();
  });

  it('실행 중 409 면 미리보기를 지워 실행 버튼이 꺼지고 안내와 맞는다', () => {
    const running = new ApiError(409, 'APARTMENT_MERGE_INGEST_RUNNING', 'x');
    expect(shouldClearPreviewAfterExecuteError(running)).toBe(true);
    expect(MERGE_INGEST_RUNNING_MESSAGE).toContain('미리보기부터 다시');
    // 미리보기를 지우면 previewedKey 가 없어 실행할 수 없다
    expect(canExecuteMerge({ previewedKey: null, currentKey: '1|2' })).toBe(false);
  });

  it('그 밖의 실행 오류는 미리보기를 지우지 않는다', () => {
    expect(
      shouldClearPreviewAfterExecuteError(new ApiError(409, 'ADMIN_APARTMENT_INGEST_RUNNING', 'x')),
    ).toBe(false);
    expect(shouldClearPreviewAfterExecuteError(new ApiError(404, 'APARTMENT_NOT_FOUND', 'x'))).toBe(
      false,
    );
    expect(shouldClearPreviewAfterExecuteError(new TypeError('Failed to fetch'))).toBe(false);
    expect(shouldClearPreviewAfterExecuteError(new SessionExpiredError(null, 'x'))).toBe(false);
  });
});

describe('buildReferenceCountRows', () => {
  it('고정 순서·한국어 라벨, 모르는 키는 이름 그대로 뒤에', () => {
    const rows = buildReferenceCountRows(
      { study: 1, apartment_transaction: 30, new_table: 2 },
      { apartment_favorite: 4, apartment_image: 0 },
    );
    expect(rows.map((row) => row.key)).toEqual([
      'apartment_transaction',
      'study',
      'apartment_favorite',
      'apartment_image',
      'new_table',
    ]);
    expect(rows[0]).toEqual({
      key: 'apartment_transaction',
      label: '실거래',
      moved: 30,
      deleted: null,
    });
    expect(rows[2]).toEqual({ key: 'apartment_favorite', label: '찜', moved: null, deleted: 4 });
    expect(rows[4].label).toBe('new_table');
  });
});
