import { PlusOutlined } from '@ant-design/icons';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Button, Card, Empty, Flex, Select, Table, Tag, Typography } from 'antd';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';

import { businessKeys, getBusinesses, type Business, type BusinessType } from '@/api/businesses';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { formatDateTime, formatNumber } from '@/utils/format';

import { BusinessCreateModal } from './BusinessCreateModal';
import { BusinessDrawer } from './BusinessDrawer';
import {
  BUSINESS_STATUS_COLORS,
  BUSINESS_STATUS_LABELS,
  BUSINESS_TYPE_LABELS,
} from './businessModel';

const PAGE_SIZE = 20;

/** 계약 사업자 목록·등록·상세(FE-036). 사업자가 직접 신청하는 화면은 없고 운영자만 입력합니다. */
export function BusinessListPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const pageParam = Number(searchParams.get('page'));
  const page = Number.isInteger(pageParam) && pageParam >= 1 ? pageParam : 1;
  const typeParam = searchParams.get('type') as BusinessType | null;
  const type = typeParam && typeParam in BUSINESS_TYPE_LABELS ? typeParam : undefined;
  const types = type ? [type] : [];
  const [creating, setCreating] = useState(false);
  const [selectedId, setSelectedId] = useState<number | null>(null);

  const query = useQuery({
    queryKey: businessKeys.list(page - 1, PAGE_SIZE, types),
    queryFn: () => getBusinesses(page - 1, PAGE_SIZE, types),
    placeholderData: keepPreviousData,
  });

  return (
    <>
      <PageHeader
        title="사업자 관리"
        description="분양 광고주·이사·인테리어·중개사 계약 업체를 등록하고 상태를 관리해요. 활성 업체만 광고·제휴·매물을 노출할 수 있어요."
        extra={
          <Button type="primary" icon={<PlusOutlined />} onClick={() => setCreating(true)}>
            업체 등록
          </Button>
        }
      />

      <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
        <Flex vertical gap={16}>
          <Select
            style={{ width: 160 }}
            value={type}
            placeholder="유형 전체"
            allowClear
            options={Object.entries(BUSINESS_TYPE_LABELS).map(([value, label]) => ({
              value,
              label,
            }))}
            onChange={(value?: BusinessType) => setSearchParams(value ? { type: value } : {})}
          />
          {query.isError && !query.data ? (
            <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
          ) : (
            <Table<Business>
              rowKey="businessId"
              loading={query.isFetching}
              dataSource={query.data?.items}
              onRow={(item) => ({
                onClick: () => setSelectedId(item.businessId),
                style: { cursor: 'pointer' },
              })}
              locale={{
                emptyText: query.isLoading ? ' ' : <Empty description="등록된 업체가 없어요." />,
              }}
              columns={[
                {
                  title: '상호',
                  render: (_, item) => (
                    <Typography.Link onClick={() => setSelectedId(item.businessId)}>
                      {item.details.businessName}
                    </Typography.Link>
                  ),
                },
                {
                  title: '유형',
                  width: 120,
                  render: (_, item) => BUSINESS_TYPE_LABELS[item.details.businessType],
                },
                {
                  title: '상태',
                  width: 100,
                  render: (_, item) => (
                    <Tag color={BUSINESS_STATUS_COLORS[item.status]}>
                      {BUSINESS_STATUS_LABELS[item.status]}
                    </Tag>
                  ),
                },
                {
                  title: '노출',
                  width: 90,
                  render: (_, item) =>
                    item.displayEligible ? (
                      <Tag color="green">가능</Tag>
                    ) : (
                      <Typography.Text style={{ color: BRAND.muted }}>안 됨</Typography.Text>
                    ),
                },
                { title: '담당자', width: 120, render: (_, item) => item.details.contactName },
                { title: '연락처', width: 150, render: (_, item) => item.details.contactPhone },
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
                onChange: (next) =>
                  setSearchParams({
                    ...(type ? { type } : {}),
                    ...(next > 1 ? { page: String(next) } : {}),
                  }),
              }}
            />
          )}
        </Flex>
      </Card>

      <BusinessCreateModal
        open={creating}
        onClose={() => setCreating(false)}
        onCreated={(created) => {
          setCreating(false);
          setSelectedId(created.businessId);
        }}
      />
      <BusinessDrawer id={selectedId} onClose={() => setSelectedId(null)} />
    </>
  );
}
