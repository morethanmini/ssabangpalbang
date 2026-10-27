import { ReloadOutlined } from '@ant-design/icons';
import { Alert, Button, Card, Flex, Typography } from 'antd';
import type { ReactNode } from 'react';

import { describeQueryError, isForbiddenError } from '@/api/apiErrors';
import { SOFT_SHADOW } from '@/brand';
import { ToneTag } from '@/pages/transactions/matches/LinkTags';
import { formatNumber } from '@/utils/format';

import type { StateTag } from './groupSummary';
import { GAP_REASON_LABELS, labelOf } from './labels';

/** 미매칭 화면 공용 조각(카드·조회 실패·태그). 색은 227 ToneTag(BRAND)만 씁니다. */
export function SectionCard({
  title,
  extra,
  children,
  id,
}: {
  title: ReactNode;
  extra?: ReactNode;
  children: ReactNode;
  id?: string;
}) {
  return (
    <Card
      id={id}
      variant="borderless"
      title={title}
      extra={extra}
      style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
      styles={{ body: { display: 'flex', flexDirection: 'column', gap: 16 } }}
    >
      {children}
    </Card>
  );
}

/** 조회 실패 안내(빈 결과로 보이지 않게). 403 이면 다시 시도 버튼 없음 */
export function LoadFailedAlert({
  title,
  error,
  onRetry,
}: {
  title: ReactNode;
  error: unknown;
  onRetry: () => void;
}) {
  return (
    <Alert
      type="warning"
      showIcon
      title={title}
      description={describeQueryError(error)}
      action={
        isForbiddenError(error) ? undefined : (
          <Button size="small" icon={<ReloadOutlined />} onClick={onRetry}>
            다시 시도
          </Button>
        )
      }
    />
  );
}

export function StateTags({ tags }: { tags: readonly StateTag[] }) {
  return (
    <Flex gap={4} wrap>
      {tags.map((tag) => (
        <ToneTag key={tag.key} tone={tag.tone}>
          {tag.label}
        </ToneTag>
      ))}
    </Flex>
  );
}

const REASON_TONES: Record<string, 'warning' | 'info' | 'neutral' | 'error'> = {
  REVIEW_REQUIRED: 'warning',
  AMBIGUOUS_MATCH: 'info',
  APARTMENT_NOT_FOUND: 'neutral',
  INVALID_FIELD: 'error',
  PARSE_ERROR: 'error',
};

/** 사유 태그(건수 포함) */
export function ReasonTags({ reasons }: { reasons: readonly { code: string; count?: number }[] }) {
  if (reasons.length === 0) return <Typography.Text>—</Typography.Text>;
  return (
    <Flex gap={4} wrap>
      {reasons.map((reason) => (
        <ToneTag key={reason.code} tone={REASON_TONES[reason.code] ?? 'neutral'}>
          {labelOf(GAP_REASON_LABELS, reason.code)}
          {reason.count !== undefined ? ` ${formatNumber(reason.count)}` : ''}
        </ToneTag>
      ))}
    </Flex>
  );
}
