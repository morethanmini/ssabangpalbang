import { Alert, Descriptions, Flex, Table, Typography } from 'antd';

import type { RelinkChange, RelinkPreview } from '@/api/relinks';
import { formatNumber } from '@/utils/format';

import { ApartmentIdLabel } from './ApartmentIdLabel';
import { HISTORY_COPY, SOURCE_COPY, releasePreviewCopy } from './copy';
import { GAP_REASON_LABELS, RELINK_OPERATION_LABELS, labelOf, scopeLabel } from './labels';
import { isRuleTarget } from './relinkForm';

/**
 * 미리보기 결과 본문(ImpactPreviewPanel children). 아파트 이름은 id 마다 상세를 불러 보여 줍니다(R4).
 * 실행 중(ingestRunning)·바뀔 것 없음 안내는 패널의 실행 비활성 이유로 한 번만 보여 줍니다.
 */
export function RelinkPreviewView({ preview }: { preview: RelinkPreview }) {
  const n = (value: number) => `${formatNumber(value)}건`;
  const reasons = Object.entries(preview.detachReasons ?? {});
  const period = isRuleTarget(preview.operation)
    ? '지정 불가(규칙 작업은 전체)'
    : preview.fromYm || preview.toYm
      ? `${preview.fromYm ?? '처음'} ~ ${preview.toYm ?? '마지막'}`
      : HISTORY_COPY.allPeriod;

  return (
    <Flex vertical gap={12}>
      <Descriptions
        size="small"
        bordered
        column={{ xs: 1, md: 2, xl: 3 }}
        items={[
          {
            key: 'operation',
            label: '작업',
            children: `${labelOf(RELINK_OPERATION_LABELS, preview.operation)}${preview.ruleId !== null ? ` · 규칙 #${preview.ruleId}` : ''}`,
          },
          {
            key: 'scope',
            label: '범위',
            children: `${preview.aptSeq} · ${scopeLabel(preview.aptDong)}(모든 저장 거래)`,
          },
          { key: 'period', label: '기간', children: period },
          { key: 'target', label: '범위 안 저장 거래', children: n(preview.targetTransactions) },
          { key: 'unchanged', label: '그대로', children: n(preview.unchangedCount) },
          {
            key: 'detach',
            label: '미매칭(결손)이 될 거래',
            children:
              reasons.length === 0 ? (
                n(preview.detachCount)
              ) : (
                <Flex vertical gap={2}>
                  <span>{n(preview.detachCount)}</span>
                  {reasons.map(([code, count]) => (
                    <Typography.Text key={code} type="secondary" style={{ fontSize: 12 }}>
                      {labelOf(GAP_REASON_LABELS, code)} {formatNumber(count)}건
                    </Typography.Text>
                  ))}
                </Flex>
              ),
          },
          {
            key: 'recover',
            label: '함께 복구될 결손',
            children: n(preview.pendingRecoverable),
          },
          {
            key: 'noSource',
            label: '원문 없어 재판정 못 함',
            children: n(preview.skippedNoSource),
          },
          ...(preview.operation === 'RULE_RELEASE'
            ? [
                {
                  key: 'ruleDetach',
                  label: '규칙 해제로 떼어낼 거래',
                  children: n(preview.ruleDetachCount),
                },
              ]
            : []),
        ]}
      />
      <Table<RelinkChange>
        size="small"
        rowKey={(change) => `${change.fromApartmentId}-${change.toApartmentId}`}
        pagination={false}
        title={() => '아파트가 바뀌는 거래(변경 전 → 후)'}
        locale={{ emptyText: '아파트가 바뀌는 거래가 없어요' }}
        dataSource={preview.changes}
        columns={[
          {
            title: '변경 전',
            dataIndex: 'fromApartmentId',
            render: (id: number) => <ApartmentIdLabel id={id} newTab />,
          },
          {
            title: '변경 후',
            dataIndex: 'toApartmentId',
            render: (id: number) => <ApartmentIdLabel id={id} newTab />,
          },
          {
            title: '건수',
            dataIndex: 'count',
            align: 'right',
            width: 100,
            render: (value: number) => formatNumber(value),
          },
        ]}
      />
      {preview.operation === 'RULE_RELEASE' && (
        <Alert
          type={preview.detachCount > 0 ? 'warning' : 'info'}
          showIcon
          title={releasePreviewCopy(preview)}
        />
      )}
      {preview.skippedNoSource > 0 && (
        <Alert type="info" showIcon title={SOURCE_COPY.rematchMayNotChange} />
      )}
    </Flex>
  );
}
