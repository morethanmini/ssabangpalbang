import { Result } from 'antd';

import { describeApiError, hasErrorCode } from '@/api/apiErrors';
import { BLOCKING_CODES, VERIFICATION_ERROR_COPY } from '@/features/verifications/model';

/**
 * 기능 꺼짐·지정 심사자 아님은 다시 시도해도 같아서 재시도 버튼 없이 안내합니다.
 * 403 도 일반 "권한이 없어요" 대신 코드별 문구를 쓰려고 describeApiError(overrides 먼저)를 씁니다.
 */
export function ResidenceBlockedResult({ error }: { error: unknown }) {
  const reviewer = hasErrorCode(error, 'RESIDENCE_EVIDENCE_REVIEWER_REQUIRED');
  return (
    <Result
      status={reviewer ? '403' : 'info'}
      title={reviewer ? '지정 심사자만 볼 수 있어요' : '거주 인증 기능이 꺼져 있어요'}
      subTitle={describeApiError(error, VERIFICATION_ERROR_COPY)}
    />
  );
}

export function isBlocking(error: unknown) {
  return BLOCKING_CODES.some((code) => hasErrorCode(error, code));
}
