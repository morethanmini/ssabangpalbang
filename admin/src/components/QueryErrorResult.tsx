import { Button, Result } from 'antd';
import type { ReactNode } from 'react';

import { describeApiError, isForbiddenError, isNotFoundError } from '@/api/apiErrors';
import { SessionExpiredError } from '@/api/client';

/**
 * 조회 실패 자리 표시.
 * - 401: 아무것도 그리지 않음(client 만료 처리기가 로그인 이동·안내 1회)
 * - 403: "권한 없음"(재시도 버튼 없음 — 다시 눌러도 같음)
 * - 404: notFoundTitle(+notFoundExtra)
 * - 그 외(5xx·네트워크): 실패 + "다시 시도"
 */
export function QueryErrorResult({
  error,
  onRetry,
  notFoundTitle = '찾을 수 없어요',
  notFoundDescription,
  notFoundExtra,
}: {
  error: unknown;
  onRetry: () => void;
  notFoundTitle?: ReactNode;
  notFoundDescription?: ReactNode;
  notFoundExtra?: ReactNode;
}) {
  if (error instanceof SessionExpiredError) return null;
  if (isForbiddenError(error)) {
    return (
      <Result
        status="403"
        title="권한이 없어요"
        subTitle="이 정보를 볼 권한이 없어요. 권한이 필요하면 운영 담당자에게 요청해 주세요."
      />
    );
  }
  if (isNotFoundError(error)) {
    return (
      <Result
        status="404"
        title={notFoundTitle}
        subTitle={notFoundDescription}
        extra={notFoundExtra}
      />
    );
  }
  return (
    <Result
      status="warning"
      title="불러오지 못했어요"
      subTitle={describeApiError(error)}
      extra={
        <Button type="primary" onClick={onRetry}>
          다시 시도
        </Button>
      }
    />
  );
}
