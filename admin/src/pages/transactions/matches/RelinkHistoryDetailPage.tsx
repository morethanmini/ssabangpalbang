import { ArrowLeftOutlined, RedoOutlined } from '@ant-design/icons';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Alert, Button, Card, Descriptions, Flex, Skeleton, Table, Typography } from 'antd';
import { useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';

import {
  getRelinkHistory,
  getRelinkItems,
  relinkKeys,
  type RelinkItem,
  type RelinkResult,
} from '@/api/relinks';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { NotFoundPage } from '@/pages/NotFoundPage';
import { EMPTY_LABEL, formatDateTime, formatNumber } from '@/utils/format';

import { ApartmentIdLabel } from './ApartmentIdLabel';
import { HISTORY_COPY, RESULT_COPY, releasePendingCopy, releaseRemainingCopy } from './copy';
import {
  GAP_REASON_LABELS,
  MATCH_METHOD_LABELS,
  RELINK_ITEM_RESULT_LABELS,
  RELINK_OPERATION_LABELS,
  labelOf,
} from './labels';
import { formatActor } from './linkReview';
import { RelinkStatusTag, ToneTag } from './LinkTags';
import { RelinkCountsTable } from './RelinkCountsTable';
import { canRetry, relinkStatusTitle, resultKind } from './relinkErrors';
import { summarizeRelease } from './relinkForm';
import { HistoryTarget } from './RelinkHistoryListPage';
import {
  RELINK_HISTORY_PATH,
  RELINK_ITEMS_PAGE_SIZE,
  historyScopeText,
  parseHistoryId,
} from './relinkHistory';
import { useRelinkRetry } from './RelinkResultView';

/** 재연결 이력 상세: 머리(사유·요청자·범위·대상·단계 플래그·lastError·건수) + 항목 + 재시도(SUCCEEDED 외) */
export function RelinkHistoryDetailPage() {
  const { historyId: param } = useParams();
  const historyId = parseHistoryId(param);
  if (historyId === null) return <NotFoundPage />;
  return <RelinkHistoryDetail key={historyId} historyId={historyId} />;
}

function RelinkHistoryDetail({ historyId }: { historyId: number }) {
  const navigate = useNavigate();
  const [itemsPage, setItemsPage] = useState(0);
  const [retried, setRetried] = useState<RelinkResult | null>(null);
  const detail = useQuery({
    queryKey: relinkKeys.detail(historyId),
    queryFn: () => getRelinkHistory(historyId),
  });
  const items = useQuery({
    queryKey: relinkKeys.items(historyId, itemsPage),
    queryFn: () => getRelinkItems(historyId, { page: itemsPage, size: RELINK_ITEMS_PAGE_SIZE }),
    enabled: detail.isSuccess,
    placeholderData: keepPreviousData,
  });
  // 재시도 응답 뒤 ['admin','apartment'] 전체(이 이력 상세·항목 포함)를 hook 이 무효화합니다.
  // 409 NOT_RETRYABLE 이면 hook 이 이 이력 상세를 다시 받아 캐시를 갱신하므로, 이전 재시도 결과 안내는 지웁니다.
  const retry = useRelinkRetry(setRetried, { onLatest: () => setRetried(null) });

  const back = (
    <Button icon={<ArrowLeftOutlined />} onClick={() => navigate(RELINK_HISTORY_PATH)}>
      이력 목록
    </Button>
  );
  const title = `${HISTORY_COPY.detailTitle} #${historyId}`;

  if (detail.isLoading) {
    return (
      <>
        <PageHeader title={title} extra={back} />
        <Skeleton active />
      </>
    );
  }
  if (detail.isError || !detail.data) {
    return (
      <>
        <PageHeader title={title} extra={back} />
        <QueryErrorResult
          error={detail.error}
          onRetry={() => void detail.refetch()}
          notFoundTitle={HISTORY_COPY.notFound}
          notFoundExtra={
            <Link to={RELINK_HISTORY_PATH}>
              <Button type="primary">이력 목록으로</Button>
            </Link>
          }
        />
      </>
    );
  }

  const history = detail.data;
  const conversion = history.operation === 'NAME_PARTIAL_CONVERSION';
  const release =
    history.operation === 'RULE_RELEASE'
      ? summarizeRelease(history.counts, {
          status: history.status,
          recoveryDone: history.recoveryDone,
        })
      : null;
  const retriedKind = retried ? resultKind(retried) : null;
  const showRetry = canRetry(history.status) && !retry.hidden;
  const flag = (value: boolean) =>
    value ? <ToneTag tone="success">끝남</ToneTag> : <ToneTag tone="neutral">안 됨</ToneTag>;

  return (
    <Flex vertical gap={16}>
      <PageHeader
        title={title}
        description={`${labelOf(RELINK_OPERATION_LABELS, history.operation)} · ${historyScopeText(history)}`}
        extra={
          <Flex gap={8} style={{ flexShrink: 0 }}>
            {back}
            {showRetry && (
              <Button
                type="primary"
                icon={<RedoOutlined />}
                loading={retry.retrying}
                disabled={retry.retrying}
                onClick={() => void retry.retry(historyId)}
              >
                {RESULT_COPY.retry}
              </Button>
            )}
          </Flex>
        }
      />

      {retried && (
        <Alert
          type={retriedKind === 'success' ? 'success' : 'warning'}
          showIcon
          title={relinkStatusTitle(retried)}
        />
      )}
      {retry.message && <Alert type="error" showIcon title={retry.message} />}
      {history.status !== 'SUCCEEDED' && !retried && (
        <Alert type="warning" showIcon title={relinkStatusTitle(history)} />
      )}

      <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
        <Flex vertical gap={16}>
          <Descriptions
            size="small"
            bordered
            column={{ xs: 1, md: 2, xl: 3 }}
            items={[
              {
                key: 'operation',
                label: '작업',
                children: labelOf(RELINK_OPERATION_LABELS, history.operation),
              },
              {
                key: 'status',
                label: '상태',
                children: <RelinkStatusTag status={history.status} />,
              },
              { key: 'attempt', label: '시도 횟수', children: `${history.attemptCount}회` },
              { key: 'scope', label: '범위', children: historyScopeText(history) },
              { key: 'target', label: '대상', children: <HistoryTarget item={history} /> },
              {
                key: 'requestedBy',
                label: '요청자',
                children: formatActor(history.requestedBy),
              },
              { key: 'started', label: '시작', children: formatDateTime(history.startedAt) },
              { key: 'finished', label: '종료', children: formatDateTime(history.finishedAt) },
              {
                key: 'lastError',
                label: '마지막 오류',
                children: history.lastError ? (
                  <Typography.Text code>{history.lastError}</Typography.Text>
                ) : (
                  EMPTY_LABEL
                ),
              },
              {
                key: 'steps',
                label: '단계',
                span: 'filled',
                children: (
                  <Flex gap={12} wrap>
                    <span>규칙 변경 {flag(history.ruleChanged)}</span>
                    <span>거래 갱신 {flag(history.transactionsDone)}</span>
                    <span>결손 복구 {flag(history.recoveryDone)}</span>
                  </Flex>
                ),
              },
              {
                key: 'reason',
                label: '사유',
                span: 'filled',
                children: (
                  <Typography.Paragraph style={{ margin: 0 }}>
                    {history.reason}
                  </Typography.Paragraph>
                ),
              },
            ]}
          />
          {conversion && (
            <Typography.Text style={{ color: BRAND.muted }}>
              부분일치 전환은 운영 절차로 실행한 이력이에요. 이 화면에서는 조회만 해요.
            </Typography.Text>
          )}
          <RelinkCountsTable counts={history.counts} />
          {release && !release.settled && release.ruleDetached > 0 && (
            <Alert type="info" showIcon title={releasePendingCopy(release.ruleDetached)} />
          )}
          {release &&
            release.remainingDetached !== null &&
            release.remainingDetached > 0 &&
            history.aptSeq && (
              <Alert
                type="warning"
                showIcon
                title={releaseRemainingCopy(release.remainingDetached)}
                action={
                  <Link to={`/transactions/unmatched?aptSeq=${encodeURIComponent(history.aptSeq)}`}>
                    <Button size="small">미매칭 화면에서 보기</Button>
                  </Link>
                }
              />
            )}
        </Flex>
      </Card>

      <Card
        title={HISTORY_COPY.itemsTitle}
        variant="borderless"
        style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
      >
        {items.isError && !items.data ? (
          <QueryErrorResult error={items.error} onRetry={() => void items.refetch()} />
        ) : (
          <Table<RelinkItem>
            size="small"
            rowKey="itemId"
            loading={items.isFetching}
            dataSource={items.data?.content}
            locale={{ emptyText: items.isLoading ? ' ' : '항목이 없어요' }}
            scroll={{ x: 1100 }}
            columns={[
              {
                title: '거래',
                dataIndex: 'transactionId',
                width: 110,
                render: (id: number | null) => (id === null ? HISTORY_COPY.detachedItem : `#${id}`),
              },
              {
                title: 'dedupKey',
                dataIndex: 'dedupKey',
                render: (value: string) => (
                  <Typography.Text style={{ fontSize: 12 }} copyable={{ text: value }}>
                    {value}
                  </Typography.Text>
                ),
              },
              {
                title: '아파트 전 → 후',
                width: 260,
                render: (_, item) => (
                  <Flex gap={4} wrap>
                    <ApartmentIdLabel id={item.beforeApartmentId} />
                    <span>→</span>
                    <ApartmentIdLabel id={item.afterApartmentId} />
                  </Flex>
                ),
              },
              {
                title: '방식 전 → 후',
                width: 200,
                render: (_, item) =>
                  `${labelOf(MATCH_METHOD_LABELS, item.beforeMatchMethod)} → ${labelOf(MATCH_METHOD_LABELS, item.afterMatchMethod)}`,
              },
              {
                title: '결과',
                dataIndex: 'result',
                width: 130,
                render: (value: string) => labelOf(RELINK_ITEM_RESULT_LABELS, value),
              },
              {
                title: '결손 사유',
                dataIndex: 'gapReasonCode',
                width: 200,
                render: (value: string | null) =>
                  value ? labelOf(GAP_REASON_LABELS, value) : EMPTY_LABEL,
              },
            ]}
            pagination={{
              current: itemsPage + 1,
              pageSize: RELINK_ITEMS_PAGE_SIZE,
              total: items.data?.totalElements ?? 0,
              showSizeChanger: false,
              showTotal: (total) => `총 ${formatNumber(total)}건`,
              onChange: (page) => setItemsPage(page - 1),
            }}
          />
        )}
      </Card>
    </Flex>
  );
}
