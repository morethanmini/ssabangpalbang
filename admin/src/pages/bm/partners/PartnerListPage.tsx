import { PlusOutlined } from '@ant-design/icons';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Button, Card, Empty, Flex, Segmented, Select, Table, Tag, Typography } from 'antd';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';

import {
  getPartners,
  partnerKeys,
  type Partner,
  type PartnerListFilter,
  type PartnerServiceType,
} from '@/api/partners';
import { SOFT_SHADOW } from '@/brand';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { REGION_OPTIONS } from '@/pages/bm/ads/campaignModel';
import { formatDateTime, formatNumber } from '@/utils/format';

import { PartnerDrawer } from './PartnerDrawer';
import { PartnerFormDrawer } from './PartnerFormDrawer';
import { PARTNER_STATUS_COLORS, PARTNER_STATUS_LABELS, SERVICE_TYPE_LABELS } from './partnerModel';

const PAGE_SIZE = 20;
const REGION_CODES = new Set(REGION_OPTIONS.map((option) => option.value));

function readFilter(params: URLSearchParams): PartnerListFilter {
  const type = params.get('type');
  const regionCode = params.get('regionCode');
  return {
    type: type === 'MOVING_PARTNER' || type === 'INTERIOR_PARTNER' ? type : undefined,
    regionCode: regionCode && REGION_CODES.has(regionCode) ? regionCode : undefined,
  };
}

/** 이사·인테리어 제휴 프로필 목록·등록·검수(FE-036). 앱 노출·문의 기능은 서버에서 아직 꺼져 있습니다. */
export function PartnerListPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const filter = readFilter(searchParams);
  const pageParam = Number(searchParams.get('page'));
  const page = Number.isInteger(pageParam) && pageParam >= 1 ? pageParam : 1;
  const [selectedId, setSelectedId] = useState<number | null>(null);
  const [form, setForm] = useState<Partner | 'new' | null>(null);

  const query = useQuery({
    queryKey: partnerKeys.list(filter, page - 1, PAGE_SIZE),
    queryFn: () => getPartners(filter, page - 1, PAGE_SIZE),
    placeholderData: keepPreviousData,
  });

  const update = (next: PartnerListFilter & { page?: number }) => {
    const merged = { ...filter, page: 1, ...next };
    const params = new URLSearchParams();
    if (merged.type) params.set('type', merged.type);
    if (merged.regionCode) params.set('regionCode', merged.regionCode);
    if (merged.page > 1) params.set('page', String(merged.page));
    setSearchParams(params);
  };

  return (
    <>
      <PageHeader
        title="이사·인테리어 제휴"
        description="계약한 이사·인테리어 업체의 소개·지역·사례·가격 안내를 관리하고 검수해요. 승인돼도 앱 노출·문의 기능이 켜지기 전까지는 사용자에게 보이지 않아요."
        extra={
          <Button type="primary" icon={<PlusOutlined />} onClick={() => setForm('new')}>
            제휴 등록
          </Button>
        }
      />

      <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
        <Flex vertical gap={16}>
          <Flex gap={12} wrap>
            <Segmented
              value={filter.type ?? ''}
              options={[
                { value: '', label: '전체' },
                { value: 'MOVING_PARTNER', label: '이사' },
                { value: 'INTERIOR_PARTNER', label: '인테리어' },
              ]}
              onChange={(value) =>
                update({ type: (value || undefined) as PartnerServiceType | undefined })
              }
            />
            <Select
              style={{ width: 160 }}
              value={filter.regionCode}
              placeholder="지역 전체"
              allowClear
              showSearch={{ optionFilterProp: 'label' }}
              options={REGION_OPTIONS}
              onChange={(value?: string) => update({ regionCode: value })}
            />
          </Flex>
          {query.isError && !query.data ? (
            <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
          ) : (
            <Table<Partner>
              rowKey="partnerId"
              loading={query.isFetching}
              dataSource={query.data?.items}
              onRow={(item) => ({
                onClick: () => setSelectedId(item.partnerId),
                style: { cursor: 'pointer' },
              })}
              locale={{
                emptyText: query.isLoading ? ' ' : <Empty description="등록된 제휴가 없어요." />,
              }}
              columns={[
                {
                  title: '표시 이름',
                  render: (_, item) => (
                    <Typography.Link onClick={() => setSelectedId(item.partnerId)}>
                      {item.details.content.displayName}
                    </Typography.Link>
                  ),
                },
                {
                  title: '업종',
                  width: 90,
                  render: (_, item) => SERVICE_TYPE_LABELS[item.details.serviceType],
                },
                {
                  title: '상태',
                  width: 100,
                  render: (_, item) => (
                    <Tag color={PARTNER_STATUS_COLORS[item.status]}>
                      {PARTNER_STATUS_LABELS[item.status]}
                    </Tag>
                  ),
                },
                {
                  title: '노출 후보',
                  width: 100,
                  render: (_, item) => (item.readiness.candidateEligible ? '준비 완료' : '아님'),
                },
                {
                  title: '지역',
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
                onChange: (next) => update({ page: next }),
              }}
            />
          )}
        </Flex>
      </Card>

      <PartnerDrawer
        id={selectedId}
        onClose={() => setSelectedId(null)}
        onEdit={(partner) => setForm(partner)}
      />
      <PartnerFormDrawer
        open={form !== null}
        partner={form === 'new' ? null : form}
        onClose={() => setForm(null)}
        onSaved={(saved) => {
          setForm(null);
          setSelectedId(saved.partnerId);
        }}
      />
    </>
  );
}
