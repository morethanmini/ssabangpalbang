import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Alert, Card, Descriptions, Flex, Table, Typography } from 'antd';
import { useState } from 'react';

import {
  getLinkTransactions,
  transactionLinkKeys,
  type LinkTransactionItem,
  type TransactionLinkItem,
} from '@/api/transactionLinks';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { EMPTY_LABEL, formatNumber } from '@/utils/format';

import { DETAIL_COPY } from './copy';
import { MATCH_METHOD_LABELS, labelOf } from './labels';
import { pickSourceFields } from './linkReview';
import { ToneTag } from './LinkTags';

const PAGE_SIZE = 20;

/**
 * 연결의 저장 거래(최근 계약일순). 연결 동이 ''(단지 전체)면 aptDong 을 생략해 부르므로 서버가 모든 동을 돌려주고,
 * 동 규칙이 있는 동의 거래가 섞여 연결 거래 수보다 많을 수 있습니다(R3) — 표 위에 안내하고 건수는 표 기준으로 따로 보여 줍니다.
 */
export function LinkTransactionsTable({ link }: { link: TransactionLinkItem }) {
  const [page, setPage] = useState(0);
  const query = useQuery({
    queryKey: transactionLinkKeys.transactions(link.aptSeq, link.aptDong, link.apartment.id, page),
    queryFn: () =>
      getLinkTransactions(link.aptSeq, {
        aptDong: link.aptDong || undefined,
        apartmentId: link.apartment.id,
        page,
        size: PAGE_SIZE,
      }),
    placeholderData: keepPreviousData,
  });

  return (
    <Card
      variant="borderless"
      style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
      title={
        <Flex align="center" gap={8}>
          <span>{DETAIL_COPY.transactionsTitle}</span>
          {query.data && (
            <ToneTag tone="neutral">표 {formatNumber(query.data.totalElements)}건</ToneTag>
          )}
        </Flex>
      }
    >
      <Flex vertical gap={12}>
        {link.aptDong === '' && <Alert type="info" showIcon title={DETAIL_COPY.mixedDongNote} />}
        {query.isError && !query.data ? (
          <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
        ) : (
          <Table<LinkTransactionItem>
            size="small"
            rowKey="id"
            loading={query.isFetching}
            dataSource={query.data?.content}
            scroll={{ x: 1000 }}
            locale={{ emptyText: query.isLoading ? ' ' : '저장 거래가 없어요' }}
            expandable={{
              expandedRowRender: (item) => <SourceDetail item={item} />,
            }}
            columns={[
              { title: '계약일', dataIndex: 'dealDate', width: 110 },
              {
                title: '전용면적(㎡)',
                dataIndex: 'exclusiveArea',
                width: 110,
                align: 'right',
                render: (value: number) => formatNumber(value),
              },
              {
                title: '가격(만원)',
                dataIndex: 'price',
                width: 110,
                align: 'right',
                render: (value: number | null) => formatNumber(value),
              },
              {
                title: '층',
                dataIndex: 'floor',
                width: 60,
                align: 'right',
                render: (value: number | null) => formatNumber(value, EMPTY_LABEL),
              },
              {
                title: '동',
                dataIndex: 'aptDong',
                width: 90,
                render: (value: string) =>
                  value.trim() ? value : <ToneTag tone="neutral">동 없음</ToneTag>,
              },
              {
                title: '취소',
                width: 110,
                render: (_, item) =>
                  item.canceled ? (
                    <ToneTag tone="warning">취소 {item.canceledDate ?? ''}</ToneTag>
                  ) : (
                    EMPTY_LABEL
                  ),
              },
              {
                title: '방식',
                dataIndex: 'matchMethod',
                width: 110,
                render: (value: string | null) => labelOf(MATCH_METHOD_LABELS, value),
              },
              {
                title: '버전',
                dataIndex: 'matcherVersion',
                width: 90,
                render: (value: string | null) => value ?? EMPTY_LABEL,
              },
              {
                title: '원문',
                dataIndex: 'sourceAvailable',
                width: 80,
                render: (value: boolean) =>
                  value ? '있음' : <ToneTag tone="warning">없음</ToneTag>,
              },
            ]}
            pagination={{
              current: page + 1,
              pageSize: PAGE_SIZE,
              total: query.data?.totalElements ?? 0,
              showSizeChanger: false,
              showTotal: (total) => `총 ${formatNumber(total)}건`,
              onChange: (next) => setPage(next - 1),
            }}
          />
        )}
      </Flex>
    </Card>
  );
}

function SourceDetail({ item }: { item: LinkTransactionItem }) {
  if (!item.sourceAvailable || item.source === null) {
    return (
      <Typography.Text style={{ color: BRAND.muted }}>
        원문 없음(원문 보관 전 저장분){item.sourceId !== null ? ` · 원문 #${item.sourceId}` : ''}
      </Typography.Text>
    );
  }
  const fields = pickSourceFields(item.source);
  return (
    <Descriptions
      size="small"
      column={{ xs: 1, md: 3 }}
      items={[
        { key: 'aptNm', label: '원문 단지명', children: fields.aptNm },
        { key: 'road', label: '도로명', children: fields.road },
        { key: 'jibun', label: '지번', children: fields.jibun },
        { key: 'buildYear', label: '건축연도', children: fields.buildYear },
        { key: 'umdNm', label: '법정동', children: fields.umdNm },
        { key: 'dedupKey', label: 'dedupKey', children: item.dedupKey },
      ]}
    />
  );
}
