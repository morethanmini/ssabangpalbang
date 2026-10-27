import { useQuery } from '@tanstack/react-query';
import { Alert, Button, Descriptions, Flex, Modal, Skeleton, Typography } from 'antd';
import { Link } from 'react-router-dom';

import {
  getTransactionSources,
  transactionGapKeys,
  type TransactionSourceRecord,
} from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { EMPTY_LABEL, formatDateTime, formatNumber } from '@/utils/format';

import { SOURCE_COPY } from './copy';
import { dealDateText, payloadText, roadText } from './gapPayload';

/**
 * 결손 원문 보기(gapKey). 원문 행(처음 관측순)마다 받은 횟수·관측 시각·runKey 와 주요 필드만 보여 줍니다.
 * 원문이 없으면(원문 보관 배포 전 결손) 원문처럼 보이는 표를 그리지 않습니다.
 */
export function SourceRecordsModal({
  gapKey,
  onClose,
}: {
  gapKey: string | null;
  onClose: () => void;
}) {
  const query = useQuery({
    queryKey: transactionGapKeys.sources(gapKey ?? ''),
    queryFn: () => getTransactionSources({ gapKey: gapKey as string }),
    enabled: gapKey !== null,
  });
  const data = query.data;

  return (
    <Modal
      open={gapKey !== null}
      title={SOURCE_COPY.title}
      onCancel={onClose}
      width={760}
      destroyOnHidden
      footer={<Button onClick={onClose}>닫기</Button>}
    >
      <Flex vertical gap={12}>
        <Typography.Text copyable style={{ fontSize: 12, color: BRAND.muted }}>
          {gapKey}
        </Typography.Text>
        {query.isLoading && <Skeleton active />}
        {query.isError && (
          <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
        )}
        {data?.storedTransaction && (
          <Alert
            type="info"
            showIcon
            title={
              <>
                {SOURCE_COPY.stored(data.storedTransaction.id, data.storedTransaction.apartmentId)}{' '}
                <Link to={`/apartments/${data.storedTransaction.apartmentId}`}>아파트 보기</Link>
              </>
            }
            description={`가격 ${
              data.storedTransaction.price > 0
                ? `${formatNumber(data.storedTransaction.price)}만원`
                : EMPTY_LABEL
            }${data.storedTransaction.canceled ? ' · 해제됨' : ''}`}
          />
        )}
        {data && (!data.sourceAvailable || data.sources.length === 0) && (
          <Alert type="warning" showIcon title={SOURCE_COPY.unavailable} />
        )}
        {data?.sourceAvailable &&
          data.sources.map((source) => <SourceRecord key={source.id} source={source} />)}
      </Flex>
    </Modal>
  );
}

function SourceRecord({ source }: { source: TransactionSourceRecord }) {
  const p = source.payload;
  return (
    <Descriptions
      bordered
      size="small"
      column={2}
      title={`원문 #${source.id} · 받은 횟수 ${formatNumber(source.seenCount)}`}
      items={[
        {
          key: 'first',
          label: '처음 관측',
          children: `${formatDateTime(source.firstSeenAt)} (${source.firstSeenRunKey})`,
        },
        {
          key: 'last',
          label: '마지막 관측',
          children: `${formatDateTime(source.lastSeenAt)} (${source.lastSeenRunKey})`,
        },
        { key: 'aptNm', label: '단지명', children: payloadText(p, 'aptNm') ?? EMPTY_LABEL },
        { key: 'road', label: '도로명', children: roadText(p) ?? EMPTY_LABEL },
        { key: 'jibun', label: '지번', children: payloadText(p, 'jibun') ?? EMPTY_LABEL },
        {
          key: 'buildYear',
          label: '건축연도',
          children: payloadText(p, 'buildYear') ?? EMPTY_LABEL,
        },
        { key: 'umdNm', label: '법정동', children: payloadText(p, 'umdNm') ?? EMPTY_LABEL },
        { key: 'aptDong', label: '동', children: payloadText(p, 'aptDong') ?? EMPTY_LABEL },
        {
          key: 'amount',
          label: '거래금액(원문)',
          children: payloadText(p, 'dealAmount') ?? EMPTY_LABEL,
        },
        {
          key: 'date',
          label: '계약일',
          children: dealDateText(p) ?? EMPTY_LABEL,
        },
      ]}
    />
  );
}
