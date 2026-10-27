import { ArrowLeftOutlined, SwapOutlined } from '@ant-design/icons';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Alert, Button, Card, Empty, Flex, Input, Select, Table, Typography } from 'antd';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';

import { describeApiError } from '@/api/apiErrors';
import { ApiError } from '@/api/client';
import {
  RELINK_STATUSES,
  getRelinkHistories,
  relinkKeys,
  type RelinkHistoryItem,
  type RelinkStatus,
} from '@/api/relinks';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { formatDateTime, formatNumber } from '@/utils/format';

import { ApartmentIdLabel } from './ApartmentIdLabel';
import { HISTORY_COPY } from './copy';
import { RELINK_OPERATION_LABELS, RELINK_STATUS_LABELS, labelOf } from './labels';
import { LINK_LIST_PATH } from './linkFilters';
import { formatActor } from './linkReview';
import { RelinkStatusTag } from './LinkTags';
import {
  RELINK_HISTORY_PAGE_SIZE,
  historyScopeText,
  historyTargetParts,
  parseHistoryFilters,
  toHistoryFilterSearch,
  type HistoryFilters,
} from './relinkHistory';
import { RELINK_PATH } from './relinkLink';

/** 재연결 이력 목록(최근순). aptSeq·상태 필터와 페이지를 URL 과 맞춥니다. */
export function RelinkHistoryListPage() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const filters = parseHistoryFilters(searchParams.toString());
  const [aptSeqInput, setAptSeqInput] = useState(filters.aptSeq ?? '');
  useEffect(() => setAptSeqInput(filters.aptSeq ?? ''), [filters.aptSeq]);

  const params = { aptSeq: filters.aptSeq, status: filters.status, page: filters.page - 1 };
  const query = useQuery({
    queryKey: relinkKeys.list(params),
    queryFn: () => getRelinkHistories({ ...params, size: RELINK_HISTORY_PAGE_SIZE }),
    placeholderData: keepPreviousData,
  });

  const go = (next: HistoryFilters) =>
    setSearchParams(new URLSearchParams(toHistoryFilterSearch(next)));
  const isBadRequest = query.error instanceof ApiError && query.error.status === 400;

  return (
    <>
      <PageHeader
        title={HISTORY_COPY.listTitle}
        description={HISTORY_COPY.listDescription}
        extra={
          <Flex gap={8} style={{ flexShrink: 0 }}>
            <Button icon={<ArrowLeftOutlined />} onClick={() => navigate(LINK_LIST_PATH)}>
              검수 목록
            </Button>
            <Button type="primary" icon={<SwapOutlined />} onClick={() => navigate(RELINK_PATH)}>
              재연결
            </Button>
          </Flex>
        }
      />
      <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
        <Flex vertical gap={16}>
          <Flex gap={12} wrap align="center">
            <Input.Search
              style={{ width: 240 }}
              value={aptSeqInput}
              maxLength={20}
              allowClear
              placeholder="aptSeq"
              enterButton="찾기"
              onChange={(event) => setAptSeqInput(event.target.value)}
              onSearch={(value) => go({ ...filters, aptSeq: value.trim() || undefined, page: 1 })}
            />
            <Select<RelinkStatus>
              style={{ width: 150 }}
              value={filters.status}
              placeholder="상태 전체"
              allowClear
              options={RELINK_STATUSES.map((status) => ({
                value: status,
                label: RELINK_STATUS_LABELS[status],
              }))}
              onChange={(status) => go({ ...filters, status, page: 1 })}
            />
          </Flex>
          {isBadRequest && <Alert type="warning" showIcon title={describeApiError(query.error)} />}
          {query.isError && !isBadRequest && !query.data ? (
            <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
          ) : (
            <Table<RelinkHistoryItem>
              rowKey="historyId"
              size="middle"
              loading={query.isFetching}
              dataSource={isBadRequest ? [] : query.data?.content}
              locale={{
                emptyText: query.isLoading ? ' ' : <Empty description={HISTORY_COPY.empty} />,
              }}
              scroll={{ x: 1300 }}
              columns={[
                {
                  title: '#',
                  dataIndex: 'historyId',
                  width: 70,
                  render: (id: number) => (
                    <Link to={`/transactions/matches/relinks/${id}`}>#{id}</Link>
                  ),
                },
                {
                  title: '작업',
                  dataIndex: 'operation',
                  width: 140,
                  render: (value: string) => labelOf(RELINK_OPERATION_LABELS, value),
                },
                { title: '범위', render: (_, item) => historyScopeText(item) },
                {
                  title: '대상',
                  width: 200,
                  render: (_, item) => <HistoryTarget item={item} />,
                },
                {
                  title: '상태',
                  dataIndex: 'status',
                  width: 100,
                  render: (status: string) => <RelinkStatusTag status={status} />,
                },
                {
                  title: '건수',
                  width: 200,
                  render: (_, item) => (
                    <Typography.Text style={{ fontSize: 12 }}>
                      판정 {formatNumber(item.counts?.scanned ?? 0)} · 옮김{' '}
                      {formatNumber(item.counts?.relinked ?? 0)} · 결손{' '}
                      {formatNumber(item.counts?.detached ?? 0)}
                    </Typography.Text>
                  ),
                },
                {
                  title: '요청자',
                  dataIndex: 'requestedBy',
                  width: 100,
                  render: (value: string) => formatActor(value),
                },
                {
                  title: '시작 / 종료',
                  width: 160,
                  render: (_, item) => (
                    <>
                      <div>{formatDateTime(item.startedAt)}</div>
                      <div style={{ fontSize: 12, color: BRAND.muted }}>
                        {formatDateTime(item.finishedAt)}
                      </div>
                    </>
                  ),
                },
                {
                  title: '시도',
                  dataIndex: 'attemptCount',
                  width: 60,
                  align: 'right',
                },
              ]}
              pagination={{
                current: filters.page,
                pageSize: RELINK_HISTORY_PAGE_SIZE,
                total: query.data?.totalElements ?? 0,
                showSizeChanger: false,
                showTotal: (total) => `총 ${formatNumber(total)}건`,
                onChange: (page) => go({ ...filters, page }),
              }}
            />
          )}
        </Flex>
      </Card>
    </>
  );
}

export function HistoryTarget({ item }: { item: RelinkHistoryItem }) {
  const { apartmentId, ruleId } = historyTargetParts(item);
  if (item.operation === 'NAME_PARTIAL_CONVERSION') return <>—</>;
  return (
    <Flex vertical gap={2}>
      {apartmentId !== null && <ApartmentIdLabel id={apartmentId} />}
      {ruleId !== null && (
        <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
          규칙 #{ruleId}
        </Typography.Text>
      )}
      {apartmentId === null && ruleId === null && '—'}
    </Flex>
  );
}
