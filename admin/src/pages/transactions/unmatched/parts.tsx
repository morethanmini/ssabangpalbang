import { ReloadOutlined } from '@ant-design/icons';
import { Alert, Button, Card, Flex } from 'antd';
import type { ReactNode } from 'react';

import { describeQueryError, isForbiddenError } from '@/api/apiErrors';
import { SOFT_SHADOW } from '@/brand';
import { ToneTag } from '@/pages/transactions/matches/LinkTags';

import type { StateTag } from './groupSummary';

/** 미매칭 화면 공용 조각(카드·조회 실패·태그). 색은 227 ToneTag(BRAND)만 씁니다. 사유 태그는 reasonTags.ts */
export function SectionCard({
  title,
  extra,
  children,
  id,
}: {
  title?: ReactNode;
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

/** vertical 이면 태그를 한 줄에 하나씩 가운데로 쌓습니다(묶음 표 사유 칸) */
export function StateTags({ tags, vertical }: { tags: readonly StateTag[]; vertical?: boolean }) {
  return (
    <Flex gap={4} wrap={!vertical} vertical={vertical} align={vertical ? 'center' : undefined}>
      {tags.map((tag) => (
        <ToneTag key={tag.key} tone={tag.tone}>
          {tag.label}
        </ToneTag>
      ))}
    </Flex>
  );
}
