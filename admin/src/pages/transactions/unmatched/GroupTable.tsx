import { Flex, Table, Typography } from 'antd';
import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';

import type { TransactionGapGroup } from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { formatNumber } from '@/utils/format';

import { nameWithMore } from './copy';
import { StateTags } from './parts';
import { reasonTags } from './reasonTags';
import { workspaceUrl, type UnmatchedListState } from './unmatchedFilters';

/**
 * 묶음 표. 서버 순서(미매칭 건수↓, aptSeq↑) 그대로 보여 주고 화면이 다시 정렬하지 않습니다(열 정렬 없음).
 * 아파트명·고유번호(aptSeq)·미매칭 건수·사유·후보 수만 보여 줍니다.
 */
export function GroupTable({
  items,
  loading,
  total,
  page,
  pageSize,
  onPageChange,
  emptyText,
  list,
}: {
  items: TransactionGapGroup[] | undefined;
  loading: boolean;
  total: number;
  page: number;
  pageSize: number;
  onPageChange: (page: number) => void;
  emptyText: ReactNode;
  /** "처리하기" 주소에 넣을 목록 조건 */
  list: UnmatchedListState;
}) {
  return (
    <Table<TransactionGapGroup>
      size="middle"
      rowKey="aptSeq"
      loading={loading}
      dataSource={items}
      locale={{ emptyText }}
      // 다섯 열을 같은 너비로 둬 간격을 고르게 맞춥니다(아파트명만 왼쪽, 나머지는 가운데 정렬)
      tableLayout="fixed"
      // 좁은 화면에서는 열을 짓누르지 않고 가로 스크롤
      scroll={{ x: 760 }}
      columns={[
        {
          title: '아파트명 / 고유번호',
          width: '20%',
          render: (_, group) => (
            <Flex vertical gap={2}>
              <Typography.Text strong>{nameWithMore(group.aptNames)}</Typography.Text>
              <Typography.Text
                copyable={{ text: group.aptSeq }}
                style={{ fontSize: 12, color: BRAND.muted }}
              >
                {group.aptSeq}
              </Typography.Text>
            </Flex>
          ),
        },
        {
          title: '미매칭',
          width: '20%',
          align: 'center',
          render: (_, group) => (
            <Typography.Text strong>{formatNumber(group.pendingGapCount)}건</Typography.Text>
          ),
        },
        {
          title: '사유',
          width: '20%',
          align: 'center',
          render: (_, group) => <StateTags tags={reasonTags(group)} vertical />,
        },
        {
          title: '후보',
          width: '20%',
          align: 'center',
          render: (_, group) => `${formatNumber(group.candidateApartmentIds.length)}개`,
        },
        {
          title: '',
          width: '20%',
          align: 'center',
          render: (_, group) => <Link to={workspaceUrl(list, group.aptSeq)}>처리하기</Link>,
        },
      ]}
      pagination={{
        current: page,
        pageSize,
        total,
        showSizeChanger: false,
        showTotal: (count) => `총 ${formatNumber(count)}묶음`,
        onChange: onPageChange,
      }}
    />
  );
}
