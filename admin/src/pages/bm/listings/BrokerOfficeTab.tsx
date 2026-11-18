import { PlusOutlined } from '@ant-design/icons';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Button, Empty, Flex, Table, Tag, Typography } from 'antd';
import { useState } from 'react';

import { brokerKeys, getBrokerOffices, type BrokerOffice } from '@/api/brokerOffices';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { REGION_OPTIONS } from '@/pages/bm/ads/campaignModel';
import { formatDateTime, formatNumber } from '@/utils/format';

import { BrokerDrawer } from './BrokerDrawer';
import { BrokerFormDrawer } from './BrokerFormDrawer';
import { BROKER_STATUS_COLORS, BROKER_STATUS_LABELS } from './brokerModel';

const PAGE_SIZE = 20;

/** 중개사무소 목록·등록·확인 심사. 매물은 확인된 사무소에만 승인할 수 있습니다. */
export function BrokerOfficeTab() {
  const [page, setPage] = useState(1);
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [form, setForm] = useState<BrokerOffice | 'new' | null>(null);
  const query = useQuery({
    queryKey: brokerKeys.list(page - 1, PAGE_SIZE),
    queryFn: () => getBrokerOffices(page - 1, PAGE_SIZE),
    placeholderData: keepPreviousData,
  });

  return (
    <Flex vertical gap={16}>
      <Flex justify="flex-end">
        <Button type="primary" icon={<PlusOutlined />} onClick={() => setForm('new')}>
          사무소 등록
        </Button>
      </Flex>
      {query.isError && !query.data ? (
        <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
      ) : (
        <Table<BrokerOffice>
          rowKey="officeId"
          loading={query.isFetching}
          dataSource={query.data?.items}
          onRow={(item) => ({
            onClick: () => setSelectedId(item.officeId),
            style: { cursor: 'pointer' },
          })}
          locale={{
            emptyText: query.isLoading ? ' ' : <Empty description="등록된 중개사무소가 없어요." />,
          }}
          columns={[
            {
              title: '사무소',
              render: (_, item) => (
                <Typography.Link onClick={() => setSelectedId(item.officeId)}>
                  {item.details.officeName}
                </Typography.Link>
              ),
            },
            {
              title: '상태',
              width: 100,
              render: (_, item) => (
                <Tag color={BROKER_STATUS_COLORS[item.status]}>
                  {BROKER_STATUS_LABELS[item.status]}
                </Tag>
              ),
            },
            {
              title: '매물 검수',
              width: 100,
              render: (_, item) => (item.readiness.listingReady ? '가능' : '불가'),
            },
            { title: '대표', width: 110, render: (_, item) => item.details.representativeName },
            {
              title: '영업 지역',
              width: 180,
              render: (_, item) =>
                item.details.serviceRegionCodes
                  .map((code) => REGION_OPTIONS.find((o) => o.value === code)?.label ?? code)
                  .join(', '),
            },
            {
              title: '수정 시각',
              dataIndex: 'updatedAt',
              width: 150,
              render: (value: string) => formatDateTime(value),
            },
          ]}
          pagination={{
            current: page,
            pageSize: PAGE_SIZE,
            total: query.data?.totalElements ?? 0,
            showSizeChanger: false,
            showTotal: (total) => `총 ${formatNumber(total)}건`,
            onChange: setPage,
          }}
        />
      )}
      <BrokerDrawer
        id={selectedId}
        onClose={() => setSelectedId(null)}
        onEdit={(office) => setForm(office)}
      />
      <BrokerFormDrawer
        open={form !== null}
        office={form === 'new' ? null : form}
        onClose={() => setForm(null)}
        onSaved={(saved) => {
          setForm(null);
          setSelectedId(saved.officeId);
        }}
      />
    </Flex>
  );
}
