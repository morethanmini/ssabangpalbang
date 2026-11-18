import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Alert, Card, Flex, Table, Typography } from 'antd';
import { useEffect, useRef, useState } from 'react';
import { Link, useLocation } from 'react-router-dom';

import {
  getTransactionLinks,
  transactionLinkKeys,
  type TransactionLinkFilter,
  type TransactionLinkItem,
} from '@/api/transactionLinks';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { scopeLabel } from '@/pages/transactions/matches/labels';
import { MatchMethodTags } from '@/pages/transactions/matches/LinkTags';
import { buildLinkDetailUrl, linkKey, toLinkRef } from '@/pages/transactions/matches/linkReview';
import { EMPTY_LABEL, formatNumber } from '@/utils/format';

import {
  LINKED_COPY,
  LINKED_SECTION_HASH,
  LINKED_SECTION_ID,
  linkedResponseState,
} from './linkedTransactions';

const PAGE_SIZE = 20;

/**
 * 상세의 "연결된 실거래" 구역: 227 연결 목록 API(apartmentId 필터)로 이 아파트에 붙은 (aptSeq, 동) 연결을 보여 줍니다.
 * 비교 색은 쓰지 않습니다. 오류는 이 구역 안에서만 보여 주고 페이지 전체 오류로 만들지 않습니다.
 * 주소 해시가 #linked-transactions 면 첫 로드 뒤 이 구역으로 스크롤합니다.
 */
export function LinkedTransactionsSection({ apartmentId }: { apartmentId: number }) {
  const location = useLocation();
  const [page, setPage] = useState(0);
  const filter: TransactionLinkFilter = { apartmentId, page, size: PAGE_SIZE };
  const query = useQuery({
    queryKey: transactionLinkKeys.list(filter),
    queryFn: () => getTransactionLinks(filter),
    placeholderData: keepPreviousData,
  });
  const cardRef = useRef<HTMLDivElement>(null);
  const scrolled = useRef(false);
  const wantsScroll = location.hash === LINKED_SECTION_HASH;
  const settled = !query.isLoading;

  useEffect(() => {
    if (!wantsScroll || !settled || scrolled.current) return;
    scrolled.current = true;
    cardRef.current?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  }, [wantsScroll, settled]);

  const content = query.data?.content ?? [];
  const mismatch = query.data ? linkedResponseState(content, apartmentId) === 'mismatch' : false;

  return (
    <div id={LINKED_SECTION_ID} ref={cardRef} style={{ scrollMarginTop: 16 }}>
      <Card
        title={LINKED_COPY.sectionTitle}
        variant="borderless"
        style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
      >
        <Flex vertical gap={12}>
          <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
            {LINKED_COPY.sectionNote}
          </Typography.Text>
          {query.isError && !query.data ? (
            <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
          ) : mismatch ? (
            <Alert type="warning" showIcon title={LINKED_COPY.filterUnsupported} />
          ) : (
            <Table<TransactionLinkItem>
              size="small"
              rowKey={linkKey}
              loading={query.isFetching}
              dataSource={content}
              locale={{ emptyText: query.isLoading ? ' ' : LINKED_COPY.sectionEmpty }}
              columns={[
                { title: 'aptSeq', dataIndex: 'aptSeq', width: 130 },
                {
                  title: '연결 동',
                  dataIndex: 'aptDong',
                  width: 110,
                  render: (aptDong: string) => scopeLabel(aptDong),
                },
                {
                  title: '원문 단지명',
                  render: (_, item) => item.sourceSample?.aptNm ?? EMPTY_LABEL,
                },
                {
                  title: '거래 수',
                  dataIndex: 'transactionCount',
                  width: 90,
                  align: 'right',
                  render: (count: number) => formatNumber(count),
                },
                {
                  title: '매칭 방식',
                  dataIndex: 'matchMethods',
                  render: (methods: string[]) => <MatchMethodTags methods={methods} />,
                },
                {
                  title: '',
                  width: 100,
                  render: (_, item) => (
                    <Link to={buildLinkDetailUrl(toLinkRef(item))}>{LINKED_COPY.linkDetail}</Link>
                  ),
                },
              ]}
              pagination={{
                current: page + 1,
                pageSize: PAGE_SIZE,
                total: query.data?.totalElements ?? 0,
                showSizeChanger: false,
                hideOnSinglePage: true,
                showTotal: (total) => `총 ${formatNumber(total)}건`,
                onChange: (next) => setPage(next - 1),
              }}
            />
          )}
        </Flex>
      </Card>
    </div>
  );
}
