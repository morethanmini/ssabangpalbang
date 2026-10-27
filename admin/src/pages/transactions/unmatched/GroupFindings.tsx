import { ReloadOutlined } from '@ant-design/icons';
import { Alert, Button, Flex, Skeleton, Table, Typography } from 'antd';

import { describeQueryError, isForbiddenError } from '@/api/apiErrors';
import type { DuplicateCheckResult, KaptLoadFailure } from '@/api/apartments';
import type { TransactionGapGroup } from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { ToneTag } from '@/pages/transactions/matches/LinkTags';

import { FINDING_COPY, WORKSPACE_COPY } from './copy';
import { groupFindings, type FindingOptions } from './groupSummary';
import { KAPT_LOAD_FAILURE_REASON_LABELS, labelOf } from './labels';
import { SectionCard } from './parts';

export type DuplicateState =
  | { status: 'none' }
  | { status: 'uncheckable' }
  | { status: 'loading' }
  | { status: 'error'; error: unknown; retry: () => void }
  | { status: 'done'; result: DuplicateCheckResult };

/**
 * 판정 Alert(서로 다른 제목·색·설명). 224 중복 확인은 매처 후보 없는 묶음에서 부모가 1회 부르고, 그 상태를 받아 보여 줍니다.
 * 중복 확인이 실패해도 다른 영역은 그대로 씁니다(이 칸에만 실패 + 다시 시도).
 */
export function GroupFindings({
  group,
  duplicate,
  sourceMissing,
}: {
  group: TransactionGapGroup;
  duplicate: DuplicateState;
  sourceMissing: FindingOptions['sourceMissing'];
}) {
  const findings = groupFindings(group, {
    duplicate:
      duplicate.status === 'done'
        ? duplicate.result
        : duplicate.status === 'uncheckable'
          ? 'UNCHECKABLE'
          : null,
    sourceMissing,
  });
  const kaptFailures =
    duplicate.status === 'done' && duplicate.result.verdict === 'KAPT_LOAD_FAILED'
      ? duplicate.result.kaptLoadFailures
      : [];

  return (
    <SectionCard title={WORKSPACE_COPY.findingsTitle}>
      {findings.length === 0 && duplicate.status !== 'loading' && duplicate.status !== 'error' && (
        <Typography.Text style={{ color: BRAND.muted }}>
          {WORKSPACE_COPY.noFindings}
        </Typography.Text>
      )}
      {findings.map((finding) => (
        <Alert
          key={finding.kind}
          type={finding.tone}
          showIcon
          title={
            <Flex align="center" gap={8} wrap>
              <Typography.Text strong>{finding.title}</Typography.Text>
            </Flex>
          }
          description={
            <Flex vertical gap={8}>
              <span>{finding.description}</span>
              {finding.kind === 'KAPT_LOAD_FAILED' && <KaptFailureTable failures={kaptFailures} />}
            </Flex>
          }
        />
      ))}
      {duplicate.status === 'loading' && (
        <Flex vertical gap={4}>
          <Typography.Text style={{ color: BRAND.muted }}>
            주소·이름으로 기존 단지를 확인하고 있어요
          </Typography.Text>
          <Skeleton active paragraph={{ rows: 1 }} title={false} />
        </Flex>
      )}
      {duplicate.status === 'error' && (
        <Alert
          type="warning"
          showIcon
          title={FINDING_COPY.duplicateFailed.title}
          description={`${describeQueryError(duplicate.error) ?? ''} ${FINDING_COPY.duplicateFailed.description}`}
          action={
            isForbiddenError(duplicate.error) ? undefined : (
              <Button size="small" icon={<ReloadOutlined />} onClick={duplicate.retry}>
                다시 시도
              </Button>
            )
          }
        />
      )}
    </SectionCard>
  );
}

function KaptFailureTable({ failures }: { failures: KaptLoadFailure[] }) {
  if (failures.length === 0) return null;
  return (
    <Table<KaptLoadFailure>
      size="small"
      rowKey="gapId"
      pagination={false}
      dataSource={failures}
      columns={[
        { title: 'K-apt 단지코드', dataIndex: 'kaptCode', width: 140 },
        { title: '단지명', dataIndex: 'kaptName', render: (v: string | null) => v ?? '—' },
        {
          title: '사유',
          dataIndex: 'reasonCode',
          render: (v: string) => (
            <ToneTag tone="error">{labelOf(KAPT_LOAD_FAILURE_REASON_LABELS, v)}</ToneTag>
          ),
        },
        { title: '결손 id', dataIndex: 'gapId', width: 100 },
      ]}
    />
  );
}
