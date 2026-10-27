import { CheckSquareOutlined, StopOutlined } from '@ant-design/icons';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Alert, Button, Empty, Flex, Select, Typography } from 'antd';
import { useNavigate, useSearchParams } from 'react-router-dom';

import { describeApiError, isForbiddenError } from '@/api/apiErrors';
import { ApiError } from '@/api/client';
import {
  GAP_REASON_CODES,
  getTransactionGapGroups,
  transactionGapKeys,
  type GapReasonCode,
} from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { SEOUL_DISTRICTS } from '@/constants/seoulDistricts';
import { buildLinkListUrl } from '@/pages/transactions/matches/linkFilters';
import { ToneTag } from '@/pages/transactions/matches/LinkTags';
import { formatNumber } from '@/utils/format';

import { LIST_COPY } from './copy';
import { GroupTable } from './GroupTable';
import { GAP_REASON_LABELS } from './labels';
import { SectionCard } from './parts';
import { ReviewRequiredSection } from './ReviewRequiredSection';
import {
  GROUP_PAGE_SIZE,
  UNMATCHED_QUICK_VIEWS,
  exclusionListUrl,
  hasListFilter,
  toGroupRequest,
  toReviewRequest,
  toUnmatchedSearch,
  updateListState,
  type UnmatchedListState,
} from './unmatchedFilters';

/** 묶음 목록: 상단 "부분일치 확인 필요" 구역(별도 조회) + 전체 묶음(서버 순서). 필터는 URL 쿼리와 맞춥니다. */
export function GroupListView({ list }: { list: UnmatchedListState }) {
  const navigate = useNavigate();
  const [, setSearchParams] = useSearchParams();

  const request = toGroupRequest(list);
  const query = useQuery({
    queryKey: transactionGapKeys.groups(request),
    queryFn: () => getTransactionGapGroups(request),
    placeholderData: keepPreviousData,
  });
  const reviewRequest = toReviewRequest(list);

  const go = (next: UnmatchedListState) =>
    setSearchParams(new URLSearchParams(toUnmatchedSearch({ list: next })));
  const update = (patch: Partial<Pick<UnmatchedListState, 'districtCode' | 'reasonCode'>>) =>
    go(updateListState(list, patch));

  const filtered = hasListFilter(list);
  const isBadRequest = query.error instanceof ApiError && query.error.status === 400;
  const showErrorResult = query.isError && !isBadRequest && !query.data;
  const forbidden = isForbiddenError(query.error);

  return (
    <>
      <PageHeader
        title={LIST_COPY.title}
        description={LIST_COPY.description}
        extra={
          <Flex gap={8} style={{ flexShrink: 0 }}>
            <Button icon={<StopOutlined />} onClick={() => navigate(exclusionListUrl())}>
              {LIST_COPY.exclusionsButton}
            </Button>
            <Button
              icon={<CheckSquareOutlined />}
              onClick={() => navigate(buildLinkListUrl({ districtCode: list.districtCode }))}
            >
              {LIST_COPY.reviewButton}
            </Button>
          </Flex>
        }
      />

      <Flex vertical gap={16}>
        {reviewRequest !== null && !forbidden && (
          <ReviewRequiredSection
            request={reviewRequest}
            list={list}
            onPageChange={(reviewPage) => go({ ...list, reviewPage })}
          />
        )}

        <SectionCard
          title={
            <Flex align="center" gap={8} wrap>
              <Typography.Text strong style={{ fontSize: 16 }}>
                {LIST_COPY.fullListTitle}
              </Typography.Text>
              {query.data && (
                <ToneTag tone="neutral">{formatNumber(query.data.totalElements)}묶음</ToneTag>
              )}
            </Flex>
          }
        >
          <Flex gap={12} wrap align="center">
            <Select
              style={{ width: 140 }}
              value={list.districtCode}
              placeholder="시군구 전체"
              allowClear
              showSearch={{ optionFilterProp: 'label' }}
              options={SEOUL_DISTRICTS.map((district) => ({
                value: district.code,
                label: district.name,
              }))}
              onChange={(value?: string) => update({ districtCode: value })}
            />
            <Select<GapReasonCode>
              style={{ width: 220 }}
              value={list.reasonCode}
              placeholder="사유 전체"
              allowClear
              options={GAP_REASON_CODES.map((code) => ({
                value: code,
                label: GAP_REASON_LABELS[code],
              }))}
              onChange={(value) => update({ reasonCode: value })}
            />
            {filtered && (
              <Button type="link" onClick={() => go({ page: 1, reviewPage: 1 })}>
                필터 초기화
              </Button>
            )}
          </Flex>

          <Flex gap={8} wrap align="center">
            <Typography.Text style={{ color: BRAND.label, fontWeight: 600 }}>
              빠른 보기
            </Typography.Text>
            {UNMATCHED_QUICK_VIEWS.map((view) => {
              const active = list.reasonCode === view.reasonCode;
              return (
                <Button
                  key={view.key}
                  size="small"
                  type={active ? 'primary' : 'default'}
                  onClick={() => update({ reasonCode: active ? undefined : view.reasonCode })}
                >
                  {view.label}
                </Button>
              );
            })}
          </Flex>

          <Flex vertical gap={4}>
            <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
              {LIST_COPY.sortNote}
            </Typography.Text>
            <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
              {LIST_COPY.noSearchNote}
            </Typography.Text>
          </Flex>

          {list.reasonCode && <Alert type="info" showIcon title={LIST_COPY.reasonFilterNote} />}
          {isBadRequest && <Alert type="warning" showIcon title={describeApiError(query.error)} />}

          {showErrorResult ? (
            <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
          ) : (
            <GroupTable
              items={isBadRequest ? [] : query.data?.content}
              loading={query.isFetching}
              total={query.data?.totalElements ?? 0}
              page={list.page}
              pageSize={GROUP_PAGE_SIZE}
              onPageChange={(page) => go({ ...list, page })}
              list={list}
              emptyText={
                query.isLoading ? (
                  ' '
                ) : (
                  <Empty description={filtered ? LIST_COPY.emptyFiltered : LIST_COPY.emptyAll} />
                )
              }
            />
          )}
        </SectionCard>
      </Flex>
    </>
  );
}
