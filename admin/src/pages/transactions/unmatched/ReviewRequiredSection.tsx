import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Empty, Flex, Typography } from 'antd';

import {
  getTransactionGapGroups,
  transactionGapKeys,
  type TransactionGapGroupFilter,
} from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { ToneTag } from '@/pages/transactions/matches/LinkTags';
import { formatNumber } from '@/utils/format';

import { LIST_COPY } from './copy';
import { GroupTable } from './GroupTable';
import { SectionCard } from './parts';
import { REVIEW_PAGE_SIZE, type UnmatchedListState } from './unmatchedFilters';

/**
 * 목록 맨 위 "부분일치 확인 필요" 구역(2026-10-27 결정 2): reasonCode=REVIEW_REQUIRED 별도 조회, 같은 시군구, 자체 페이지.
 * 사유 필터를 고르면 부모가 이 구역을 그리지 않습니다. 같은 묶음은 아래 전체 목록에도 다시 나옵니다.
 */
export function ReviewRequiredSection({
  request,
  list,
  onPageChange,
}: {
  request: TransactionGapGroupFilter;
  list: UnmatchedListState;
  onPageChange: (page: number) => void;
}) {
  const query = useQuery({
    queryKey: transactionGapKeys.groups(request),
    queryFn: () => getTransactionGapGroups(request),
    placeholderData: keepPreviousData,
  });

  return (
    <SectionCard
      title={
        <Flex align="center" gap={8} wrap>
          <Typography.Text strong style={{ fontSize: 16 }}>
            {LIST_COPY.reviewTitle}
          </Typography.Text>
          {query.data && (
            <ToneTag tone={query.data.totalElements > 0 ? 'warning' : 'neutral'}>
              {formatNumber(query.data.totalElements)}묶음
            </ToneTag>
          )}
        </Flex>
      }
    >
      <Typography.Text style={{ color: BRAND.muted }}>
        {LIST_COPY.reviewDescription}
      </Typography.Text>
      {query.isError && !query.data ? (
        <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
      ) : (
        <GroupTable
          items={query.data?.content}
          loading={query.isFetching}
          total={query.data?.totalElements ?? 0}
          page={list.reviewPage}
          pageSize={REVIEW_PAGE_SIZE}
          onPageChange={onPageChange}
          list={list}
          emptyText={
            query.isLoading ? (
              ' '
            ) : (
              <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={LIST_COPY.reviewEmpty} />
            )
          }
        />
      )}
    </SectionCard>
  );
}
