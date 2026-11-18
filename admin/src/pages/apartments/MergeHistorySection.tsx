import { useQuery } from '@tanstack/react-query';
import { Alert, Collapse, Flex, Table, Typography } from 'antd';
import { Link } from 'react-router-dom';

import {
  getMergeHistory,
  type AbsorbedApartmentSnapshot,
  type MergeHistoryItem,
} from '@/api/apartmentMerge';
import { apartmentKeys } from '@/api/apartments';
import { describeQueryError } from '@/api/apiErrors';
import { ApartmentSourceTag } from '@/components/apartment/ApartmentSourceTag';
import { ReferenceCountsTable } from '@/components/apartment/ReferenceCountsTable';
import { formatAdminId, formatDateTime, formatNumber } from '@/utils/format';

/** 상세 하단 병합 이력(최근순). 이력이 없으면 접힌 한 줄만 보입니다. */
export function MergeHistorySection({ apartmentId }: { apartmentId: number }) {
  const query = useQuery({
    queryKey: apartmentKeys.mergeHistory(apartmentId),
    queryFn: () => getMergeHistory(apartmentId),
  });
  const items = query.data ?? [];

  if (query.isError) {
    const text = describeQueryError(query.error);
    return text ? (
      <Alert type="warning" showIcon title={`병합 이력을 불러오지 못했어요. ${text}`} />
    ) : null;
  }

  return (
    <Collapse
      defaultActiveKey={items.length > 0 ? ['history'] : []}
      key={items.length > 0 ? 'has' : 'none'}
      items={[
        {
          key: 'history',
          label: query.isLoading ? '병합 이력 불러오는 중…' : `병합 이력 ${items.length}건`,
          collapsible: items.length > 0 ? undefined : 'disabled',
          children: (
            <Flex vertical gap={16}>
              {items.map((item) => (
                <MergeHistoryCard key={item.id} item={item} />
              ))}
            </Flex>
          ),
        },
      ]}
    />
  );
}

function MergeHistoryCard({ item }: { item: MergeHistoryItem }) {
  return (
    <Flex vertical gap={8}>
      <Typography.Text strong>
        이력 #{item.id} · 대표{' '}
        <Link to={`/apartments/${item.representativeId}`}>#{item.representativeId}</Link> ← 흡수{' '}
        {item.absorbedIds.map((id) => `#${id}`).join(', ')} · {formatAdminId(item.mergedBy)} ·{' '}
        {formatDateTime(item.mergedAt)}
      </Typography.Text>
      <Table<AbsorbedApartmentSnapshot>
        size="small"
        rowKey="id"
        pagination={false}
        dataSource={item.absorbedSnapshot}
        columns={[
          { title: '흡수 id', dataIndex: 'id', width: 80, render: (id: number) => `#${id}` },
          { title: '단지코드', dataIndex: 'complexCode', width: 130 },
          {
            title: '출처',
            dataIndex: 'source',
            width: 100,
            render: (source) => <ApartmentSourceTag source={source} />,
          },
          { title: '단지명', dataIndex: 'name' },
          { title: '주소', dataIndex: 'address', render: (value: string | null) => value ?? '—' },
          {
            title: '세대수',
            dataIndex: 'householdCount',
            width: 80,
            render: (value: number | null) => formatNumber(value),
          },
          {
            title: '주차',
            dataIndex: 'parkingSpaceCount',
            width: 80,
            render: (value: number | null) => formatNumber(value),
          },
        ]}
      />
      <ReferenceCountsTable moves={item.moves} deletions={item.deletions} />
    </Flex>
  );
}
