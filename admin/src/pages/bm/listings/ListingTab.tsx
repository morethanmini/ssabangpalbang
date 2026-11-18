import { PlusOutlined } from '@ant-design/icons';
import { keepPreviousData, useQuery, useQueryClient } from '@tanstack/react-query';
import { Button, Checkbox, Empty, Flex, Segmented, Select, Table, Tag, Typography } from 'antd';
import { useState } from 'react';

import { hasErrorCode } from '@/api/apiErrors';
import {
  getListings,
  listingKeys,
  type Listing,
  type ListingFilter,
  type ListingStatus,
  type TradeType,
} from '@/api/listings';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { formatDateTime, formatNumber } from '@/utils/format';

import { ListingDrawer } from './ListingDrawer';
import { ListingFormDrawer } from './ListingFormDrawer';
import { ListingLifecycleModal } from './ListingLifecycleModal';
import {
  EFFECTIVE_STATE_COLORS,
  EFFECTIVE_STATE_LABELS,
  LISTING_STATUS_LABELS,
  priceText,
} from './listingModel';

const PAGE_SIZE = 20;
const STATUS_OPTIONS = Object.entries(LISTING_STATUS_LABELS).map(([value, label]) => ({
  value,
  label,
}));

/** 매물 목록·등록·검수. 검수 요청·승인은 확인된 사무소의 매물만 됩니다. */
export function ListingTab() {
  const [filter, setFilter] = useState<ListingFilter>({});
  const [page, setPage] = useState(1);
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [form, setForm] = useState<Listing | 'new' | null>(null);
  // 삭제한 매물은 상세 조회가 404라 목록에서 바로 복구합니다.
  const [restoring, setRestoring] = useState<Listing | null>(null);
  const queryClient = useQueryClient();
  const open = (item: Listing) =>
    item.deletedAt ? setRestoring(item) : setSelectedId(item.listingId);
  const query = useQuery({
    queryKey: listingKeys.list(filter, page - 1, PAGE_SIZE),
    queryFn: () => getListings(filter, page - 1, PAGE_SIZE),
    placeholderData: keepPreviousData,
  });
  const update = (next: ListingFilter) => {
    setFilter({ ...filter, ...next });
    setPage(1);
  };

  return (
    <Flex vertical gap={16}>
      <Flex gap={12} wrap justify="space-between">
        <Flex gap={12} wrap>
          <Segmented
            value={filter.tradeType ?? ''}
            options={[
              { value: '', label: '전체' },
              { value: 'SALE', label: '매매' },
              { value: 'JEONSE', label: '전세' },
              { value: 'MONTHLY_RENT', label: '월세' },
            ]}
            onChange={(value) =>
              update({ tradeType: (value || undefined) as TradeType | undefined })
            }
          />
          <Select
            style={{ width: 140 }}
            value={filter.status}
            placeholder="상태 전체"
            allowClear
            options={STATUS_OPTIONS}
            onChange={(value?: ListingStatus) => update({ status: value })}
          />
          <Checkbox
            checked={filter.includeDeleted ?? false}
            onChange={(event) => update({ includeDeleted: event.target.checked || undefined })}
          >
            삭제 포함
          </Checkbox>
        </Flex>
        <Button type="primary" icon={<PlusOutlined />} onClick={() => setForm('new')}>
          매물 등록
        </Button>
      </Flex>
      {query.isError && !query.data ? (
        <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
      ) : (
        <Table<Listing>
          rowKey="listingId"
          loading={query.isFetching}
          dataSource={query.data?.items}
          onRow={(item) => ({
            onClick: () => open(item),
            style: { cursor: 'pointer' },
          })}
          locale={{
            emptyText: query.isLoading ? ' ' : <Empty description="등록된 매물이 없어요." />,
          }}
          columns={[
            {
              title: '매물',
              render: (_, item) => (
                <Typography.Link onClick={() => open(item)}>
                  {item.details.content.title}
                </Typography.Link>
              ),
            },
            { title: '단지', width: 180, render: (_, item) => item.apartment?.name ?? '—' },
            { title: '호가', width: 200, render: (_, item) => priceText(item.details.content) },
            {
              title: '상태',
              width: 100,
              render: (_, item) => (
                <Tag color={EFFECTIVE_STATE_COLORS[item.effectiveState]}>
                  {EFFECTIVE_STATE_LABELS[item.effectiveState]}
                </Tag>
              ),
            },
            {
              title: '노출 후보',
              width: 90,
              render: (_, item) => (item.readiness.candidateEligible ? '준비 완료' : '아님'),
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
      <ListingDrawer
        id={selectedId}
        onClose={() => setSelectedId(null)}
        onEdit={(listing) => setForm(listing)}
      />
      {restoring && (
        <ListingLifecycleModal
          listing={restoring}
          action="RESTORE"
          onClose={() => setRestoring(null)}
          onSaved={(saved) => {
            setRestoring(null);
            void queryClient.invalidateQueries({ queryKey: listingKeys.all });
            setSelectedId(saved.listingId);
          }}
          onError={(error) => {
            if (hasErrorCode(error, 'LISTING_VERSION_CONFLICT'))
              void queryClient.invalidateQueries({ queryKey: listingKeys.lists() });
            return false;
          }}
        />
      )}
      <ListingFormDrawer
        open={form !== null}
        listing={form === 'new' ? null : form}
        onClose={() => setForm(null)}
        onSaved={(saved) => {
          setForm(null);
          setSelectedId(saved.listingId);
        }}
      />
    </Flex>
  );
}
