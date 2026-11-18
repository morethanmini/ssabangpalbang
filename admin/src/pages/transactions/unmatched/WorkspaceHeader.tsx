import { Flex } from 'antd';

import type { TransactionGapGroup } from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { PageHeader } from '@/components/PageHeader';

import { nameWithMore } from './copy';
import { summaryFromGroup } from './groupSummary';

/** 작업 화면 머리: 대표 단지명·aptSeq, 아래 도로명 주소(초록). 버튼은 두지 않습니다 */
export function WorkspaceHeader({
  aptSeq,
  group,
}: {
  aptSeq: string;
  group: TransactionGapGroup | null;
}) {
  const summary = group ? summaryFromGroup(group) : null;
  const roadAddress = summary?.roadAddress
    ? [summary.districtName, summary.roadAddress].filter(Boolean).join(' ')
    : null;

  return (
    <PageHeader
      title={
        <Flex align="baseline" gap={10} wrap>
          {summary ? nameWithMore(summary.names) : aptSeq}
          {summary && (
            <span
              style={{ fontSize: 16, fontWeight: 500, letterSpacing: 'normal', color: BRAND.muted }}
            >
              {aptSeq}
            </span>
          )}
        </Flex>
      }
      description={
        roadAddress ? (
          <span style={{ color: BRAND.primary, fontWeight: 600 }}>{roadAddress}</span>
        ) : undefined
      }
    />
  );
}
