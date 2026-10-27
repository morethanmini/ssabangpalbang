import { Table, Typography } from 'antd';

import { BRAND } from '@/brand';
import { formatNumber } from '@/utils/format';

import { buildReferenceCountRows, type ReferenceCountRow } from './referenceTables';

/** 병합·이관의 참조 이전·삭제 수 표(한국어 라벨, 모르는 키는 원래 이름) */
export function ReferenceCountsTable({
  moves,
  deletions,
  movedTitle = '이전',
  deletedTitle = '삭제',
}: {
  moves: Record<string, number> | null | undefined;
  deletions: Record<string, number> | null | undefined;
  movedTitle?: string;
  deletedTitle?: string;
}) {
  const rows = buildReferenceCountRows(moves, deletions);
  return (
    <Table<ReferenceCountRow>
      size="small"
      rowKey="key"
      pagination={false}
      dataSource={rows}
      locale={{ emptyText: '옮기거나 지울 참조가 없어요' }}
      columns={[
        {
          title: '대상',
          dataIndex: 'label',
          render: (label: string, row) => (
            <>
              {label}{' '}
              <Typography.Text style={{ fontSize: 11, color: BRAND.muted }}>
                {row.key}
              </Typography.Text>
            </>
          ),
        },
        {
          title: movedTitle,
          dataIndex: 'moved',
          align: 'right',
          width: 100,
          render: (value: number | null) => formatNumber(value, '—'),
        },
        {
          title: deletedTitle,
          dataIndex: 'deleted',
          align: 'right',
          width: 100,
          render: (value: number | null) =>
            value === null ? (
              '—'
            ) : (
              <Typography.Text
                style={value > 0 ? { color: BRAND.error, fontWeight: 600 } : undefined}
              >
                {formatNumber(value)}
              </Typography.Text>
            ),
        },
      ]}
    />
  );
}
