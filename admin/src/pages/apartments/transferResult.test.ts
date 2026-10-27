import { describe, expect, it } from 'vitest';

import { ApiError } from '@/api/client';

import {
  TRANSFER_INGEST_RUNNING_MESSAGE,
  classifyTransferResult,
  describeTransferError,
  relinkScopeLabel,
  requiresOtherMovedAck,
  toTransferRequest,
  transferExecuteBlock,
  transferPreviewKey,
  validateTransferInput,
} from './transferResult';

const otherMoved = {
  code: 'OTHER_APARTMENT_TRANSACTIONS_MOVED',
  message: '다른 아파트 거래 3건도 옮겨져요.',
};

describe('입력·미리보기 키', () => {
  it('대상·사유 검증', () => {
    expect(validateTransferInput(3382, null, '사유')).not.toBeNull();
    expect(validateTransferInput(3382, 3382, '사유')).not.toBeNull();
    expect(validateTransferInput(3382, 2107, '  ')).not.toBeNull();
    expect(validateTransferInput(3382, 2107, '가'.repeat(501))).not.toBeNull();
    expect(validateTransferInput(3382, 2107, 'K-apt 같은 단지로 정리')).toBeNull();
  });

  it('실행 본문은 대상·사유만이고 사유 공백은 정리', () => {
    expect(toTransferRequest(2107, ' 정리 ')).toEqual({ targetApartmentId: 2107, reason: '정리' });
    expect(transferPreviewKey(toTransferRequest(2107, '정리'))).not.toBe(
      transferPreviewKey(toTransferRequest(2108, '정리')),
    );
  });
});

describe('transferExecuteBlock', () => {
  const key = transferPreviewKey(toTransferRequest(2107, '정리'));

  it('미리보기 전·입력 변경·실행 중이면 막는다', () => {
    expect(
      transferExecuteBlock({
        preview: null,
        previewedKey: null,
        currentKey: key,
        otherMovedAcknowledged: false,
      }),
    ).toBe('NO_PREVIEW');
    expect(
      transferExecuteBlock({
        preview: { warnings: [], ingestRunning: false },
        previewedKey: key,
        currentKey: transferPreviewKey(toTransferRequest(2108, '정리')),
        otherMovedAcknowledged: false,
      }),
    ).toBe('INPUT_CHANGED');
    expect(
      transferExecuteBlock({
        preview: { warnings: [], ingestRunning: true },
        previewedKey: key,
        currentKey: key,
        otherMovedAcknowledged: false,
      }),
    ).toBe('INGEST_RUNNING');
  });

  it('다른 아파트 거래 이동 경고는 별도 확인 체크가 있어야 실행', () => {
    const preview = { warnings: [otherMoved], ingestRunning: false };
    expect(requiresOtherMovedAck(preview)).toBe(true);
    expect(
      transferExecuteBlock({
        preview,
        previewedKey: key,
        currentKey: key,
        otherMovedAcknowledged: false,
      }),
    ).toBe('NEEDS_OTHER_MOVED_ACK');
    expect(
      transferExecuteBlock({
        preview,
        previewedKey: key,
        currentKey: key,
        otherMovedAcknowledged: true,
      }),
    ).toBeNull();
    expect(
      transferExecuteBlock({
        preview: { warnings: [], ingestRunning: false },
        previewedKey: key,
        currentKey: key,
        otherMovedAcknowledged: false,
      }),
    ).toBeNull();
  });
});

describe('결과 분기·라벨', () => {
  it('SUCCEEDED 만 완료, PARTIAL·FAILED 는 미완료', () => {
    expect(classifyTransferResult({ status: 'SUCCEEDED' })).toBe('SUCCEEDED');
    expect(classifyTransferResult({ status: 'PARTIAL' })).toBe('INCOMPLETE');
    expect(classifyTransferResult({ status: 'FAILED' })).toBe('INCOMPLETE');
  });

  it("aptDong '' 는 단지 전체", () => {
    expect(relinkScopeLabel('')).toBe('단지 전체');
    expect(relinkScopeLabel('101')).toBe('101동');
  });
});

describe('describeTransferError', () => {
  it('규칙 충돌은 규칙 id·가리키는 아파트 id 를 보여 준다', () => {
    const message = describeTransferError(
      new ApiError(409, 'MATCH_RULE_CONFLICT', 'x', {
        ruleId: 12,
        apartmentId: 2200,
        relinkPreviewPath: '/x',
      }),
    );
    expect(message).toContain('#12');
    expect(message).toContain('#2200');
  });

  it('수동 아님·시군구 다름·실행 중', () => {
    expect(
      describeTransferError(
        new ApiError(409, 'APARTMENT_TRANSFER_NOT_MANUAL', 'x', { apartmentId: 5, source: 'KAPT' }),
      ),
    ).toContain('#5');
    expect(
      describeTransferError(
        new ApiError(400, 'APARTMENT_TRANSFER_DISTRICT_MISMATCH', 'x', {
          manualDistrictCode: '11680',
          targetDistrictCode: '11650',
        }),
      ),
    ).toContain('11650');
    expect(describeTransferError(new ApiError(409, 'ADMIN_APARTMENT_INGEST_RUNNING', 'x'))).toBe(
      TRANSFER_INGEST_RUNNING_MESSAGE,
    );
  });
});
