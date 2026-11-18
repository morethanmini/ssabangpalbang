import { PlusOutlined } from '@ant-design/icons';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Button, Card, Empty, Table, Tag, Typography } from 'antd';
import { useState } from 'react';
import { useSearchParams } from 'react-router-dom';

import { campaignKeys, getCampaigns, type Campaign } from '@/api/campaigns';
import { SOFT_SHADOW } from '@/brand';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { formatDateTime, formatNumber } from '@/utils/format';

import { CampaignDrawer } from './CampaignDrawer';
import { CampaignFormDrawer } from './CampaignFormDrawer';
import {
  CAMPAIGN_STATUS_COLORS,
  CAMPAIGN_STATUS_LABELS,
  CAMPAIGN_TYPE_LABELS,
  PHASE_LABELS,
} from './campaignModel';

const PAGE_SIZE = 20;

/** 분양·미분양 광고 목록·등록·검수(FE-036). 앱 광고 노출 기능은 서버에서 아직 꺼져 있습니다. */
export function CampaignListPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const pageParam = Number(searchParams.get('page'));
  const page = Number.isInteger(pageParam) && pageParam >= 1 ? pageParam : 1;
  const [selectedId, setSelectedId] = useState<number | null>(null);
  // null = 닫힘, 'new' = 등록, Campaign = 수정
  const [form, setForm] = useState<Campaign | 'new' | null>(null);

  const query = useQuery({
    queryKey: campaignKeys.list(page - 1, PAGE_SIZE),
    queryFn: () => getCampaigns(page - 1, PAGE_SIZE),
    placeholderData: keepPreviousData,
  });

  return (
    <>
      <PageHeader
        title="분양 광고"
        description="분양·미분양 광고 소재를 등록하고 검수해요. 승인돼도 앱 광고 노출 기능이 켜지기 전까지는 사용자에게 보이지 않아요."
        extra={
          <Button type="primary" icon={<PlusOutlined />} onClick={() => setForm('new')}>
            광고 등록
          </Button>
        }
      />

      <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
        {query.isError && !query.data ? (
          <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
        ) : (
          <Table<Campaign>
            rowKey="campaignId"
            loading={query.isFetching}
            dataSource={query.data?.items}
            onRow={(item) => ({
              onClick: () => setSelectedId(item.campaignId),
              style: { cursor: 'pointer' },
            })}
            locale={{
              emptyText: query.isLoading ? ' ' : <Empty description="등록된 광고가 없어요." />,
            }}
            columns={[
              {
                title: '제목 / 현장',
                render: (_, item) => (
                  <Typography.Link onClick={() => setSelectedId(item.campaignId)}>
                    {item.details.title ?? item.details.siteName ?? `광고 #${item.campaignId}`}
                  </Typography.Link>
                ),
              },
              {
                title: '유형',
                width: 80,
                render: (_, item) =>
                  item.details.type ? CAMPAIGN_TYPE_LABELS[item.details.type] : '—',
              },
              {
                title: '상태',
                width: 100,
                render: (_, item) => (
                  <Tag color={CAMPAIGN_STATUS_COLORS[item.status]}>
                    {CAMPAIGN_STATUS_LABELS[item.status]}
                  </Tag>
                ),
              },
              {
                title: '노출 준비',
                width: 120,
                render: (_, item) => PHASE_LABELS[item.eligibility.phase] ?? item.eligibility.phase,
              },
              {
                title: '광고 기간',
                width: 260,
                render: (_, item) =>
                  item.details.startsAt || item.details.endsAt
                    ? `${formatDateTime(item.details.startsAt)} ~ ${formatDateTime(item.details.endsAt)}`
                    : '—',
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
              onChange: (next) => setSearchParams(next > 1 ? { page: String(next) } : {}),
            }}
          />
        )}
      </Card>

      <CampaignDrawer
        id={selectedId}
        onClose={() => setSelectedId(null)}
        onEdit={(campaign) => setForm(campaign)}
      />
      <CampaignFormDrawer
        open={form !== null}
        campaign={form === 'new' ? null : form}
        onClose={() => setForm(null)}
        onSaved={(saved) => {
          setForm(null);
          setSelectedId(saved.campaignId);
        }}
      />
    </>
  );
}
