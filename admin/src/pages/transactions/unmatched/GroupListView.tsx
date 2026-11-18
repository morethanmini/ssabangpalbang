import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Alert, Empty, Flex, Select } from 'antd';
import { useSearchParams } from 'react-router-dom';

import { describeApiError } from '@/api/apiErrors';
import { ApiError } from '@/api/client';
import { getTransactionGapGroups, transactionGapKeys } from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { SEOUL_DISTRICTS } from '@/constants/seoulDistricts';
import { formatNumber } from '@/utils/format';

import { LIST_COPY } from './copy';
import { GroupTable } from './GroupTable';
import { SectionCard } from './parts';
import {
  GROUP_PAGE_SIZE,
  hasListFilter,
  toGroupRequest,
  toUnmatchedSearch,
  updateListState,
  type UnmatchedListState,
} from './unmatchedFilters';

/** 묶음 목록: 전체 묶음(서버 순서). 필터는 URL 쿼리와 맞춥니다. */
export function GroupListView({ list }: { list: UnmatchedListState }) {
  const [, setSearchParams] = useSearchParams();

  const request = toGroupRequest(list);
  const query = useQuery({
    queryKey: transactionGapKeys.groups(request),
    queryFn: () => getTransactionGapGroups(request),
    placeholderData: keepPreviousData,
  });

  const go = (next: UnmatchedListState) =>
    setSearchParams(new URLSearchParams(toUnmatchedSearch({ list: next })));
  const update = (patch: Partial<Pick<UnmatchedListState, 'districtCode'>>) =>
    go(updateListState(list, patch));

  const filtered = hasListFilter(list);
  const isBadRequest = query.error instanceof ApiError && query.error.status === 400;
  const showErrorResult = query.isError && !isBadRequest && !query.data;

  return (
    <>
      <PageHeader
        title={
          <Flex align="center" gap={10} wrap>
            {LIST_COPY.title}
            {query.data && (
              <span style={{ color: BRAND.error }}>{formatNumber(query.data.totalElements)}개</span>
            )}
            <Select
              style={{
                width: 140,
                marginLeft: 6,
                fontSize: 14,
                fontWeight: 400,
                letterSpacing: 'normal',
              }}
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
          </Flex>
        }
      />

      <Flex vertical gap={16}>
        <SectionCard>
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
