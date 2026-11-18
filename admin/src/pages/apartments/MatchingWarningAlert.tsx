import { Alert, Typography } from 'antd';

import type { MatchingImpactWarning } from '@/api/apartments';

import { matchingWarningSummary } from './copy';

/** 저장(등록·수정)·중복 확인의 매칭 영향 경고: 거래 수 요약 + 서버 message */
export function MatchingWarningAlert({
  warning,
  title = '매칭이 바뀔 수 있어요',
}: {
  warning: MatchingImpactWarning | null | undefined;
  title?: string;
}) {
  if (!warning) return null;
  return (
    <Alert
      type="warning"
      showIcon
      title={title}
      description={
        <>
          <Typography.Paragraph strong style={{ margin: 0 }}>
            {matchingWarningSummary(warning)}
          </Typography.Paragraph>
          {warning.message && (
            <Typography.Paragraph style={{ margin: '4px 0 0' }}>
              {warning.message}
            </Typography.Paragraph>
          )}
        </>
      }
    />
  );
}
