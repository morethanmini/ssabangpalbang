import { ReloadOutlined } from '@ant-design/icons';
import { useInfiniteQuery, useQuery } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Card,
  Descriptions,
  Drawer,
  Flex,
  Select,
  Segmented,
  Spin,
  Table,
  Tag,
  Timeline,
  Typography,
} from 'antd';
import { useMemo, useState } from 'react';

import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import {
  delta,
  failureCount,
  fallbackCount,
  fallbackText,
  FALLBACK_LABEL,
  FEATURE_LABEL,
  formatMs,
  formatNumber,
  label,
  lastDays,
  NOT_MEASURED,
  previousPeriod,
  ratio,
  RECORD_STATE_LABEL,
  resultSource,
  REUSE_LABEL,
  shortDetail,
  STATUS_LABEL,
  type Period,
} from '@/features/aiRuns/aiRunsModel';
import { loadRunDetail, loadRuns, loadSummary } from '@/features/aiRuns/api';
import type {
  FallbackTier,
  FeatureType,
  RunFilter,
  RunItem,
  RunStatus,
  Summary,
} from '@/features/aiRuns/types';

const PERIOD_OPTIONS = [
  { label: '최근 1일', value: 1 },
  { label: '최근 7일', value: 7 },
  { label: '최근 30일', value: 30 },
];

const ALL = '';
const options = (labels: Record<string, string>, keys: string[]) => [
  { label: '전체', value: ALL },
  ...keys.map((key) => ({ label: labels[key], value: key })),
];

function time(value: string | null) {
  return value ? new Date(value).toLocaleString('ko-KR') : '-';
}

function SummaryCard({
  title,
  current,
  previous,
}: {
  title: string;
  current: Summary;
  previous: Summary | null;
}) {
  const rows = [
    { name: '실행 건수', now: current.totalRuns, before: previous?.totalRuns ?? null },
    { name: '실패', now: failureCount(current), before: previous ? failureCount(previous) : null },
    {
      name: '폴백(기본값 사용)',
      now: fallbackCount(current),
      before: previous ? fallbackCount(previous) : null,
    },
    { name: '재시도된 실행', now: current.retriedRuns, before: previous?.retriedRuns ?? null },
  ];
  return (
    <Card size="small" title={title}>
      <Table
        size="small"
        pagination={false}
        rowKey="name"
        dataSource={rows}
        columns={[
          { title: '항목', dataIndex: 'name' },
          {
            title: '이번 기간',
            render: (_, row) => `${row.now}건 (${ratio(row.now, current.totalRuns)})`,
          },
          {
            title: '직전 같은 기간',
            render: (_, row) =>
              row.before == null || previous == null
                ? '비교 불가'
                : `${row.before}건 (${ratio(row.before, previous.totalRuns)})`,
          },
          { title: '변화', render: (_, row) => delta(row.now, row.before) },
        ]}
      />
      <Descriptions size="small" column={2} style={{ marginTop: 12 }}>
        <Descriptions.Item label="지연 평균·p95">
          {formatMs(current.latency.avgMs)} · {formatMs(current.latency.p95Ms)} (측정{' '}
          {current.latency.measuredRuns}건)
        </Descriptions.Item>
        <Descriptions.Item label="AI 호출·결과 채택">
          {current.aiCalledRuns}건 · {current.resultAdoptedRuns}건
        </Descriptions.Item>
        <Descriptions.Item label="토큰(입력·출력)">
          {formatNumber(current.usage.inputTokens)} · {formatNumber(current.usage.outputTokens)}{' '}
          (측정 {current.usage.tokenMeasuredAttempts}회)
        </Descriptions.Item>
        <Descriptions.Item label="비용">
          {current.usage.costAmount == null ? NOT_MEASURED : current.usage.costAmount} (측정{' '}
          {current.usage.costMeasuredAttempts}회)
        </Descriptions.Item>
        <Descriptions.Item label="모델별 시도">
          {current.attemptsByModel.length === 0
            ? '-'
            : current.attemptsByModel.map((m) => `${m.modelName} ${m.attempts}회`).join(', ')}
        </Descriptions.Item>
        <Descriptions.Item label="최종 원인 상위">
          {current.topReasonCodes.length === 0
            ? '-'
            : current.topReasonCodes.map((r) => `${r.reasonCode} ${r.count}`).join(', ')}
        </Descriptions.Item>
        <Descriptions.Item label="도입 전 기준선">없음(기록 도입 전 데이터 없음)</Descriptions.Item>
        <Descriptions.Item label="이력 보존기간·재시도 한도">
          보존 1년(자동 정리 미구현) · AI 제공자 호출 최대 3회, 처리권 재선점·재요청은 상한 없이 모두 기록
        </Descriptions.Item>
      </Descriptions>
    </Card>
  );
}

function RunDetailDrawer({ runId, onClose }: { runId: number | null; onClose: () => void }) {
  const query = useQuery({
    queryKey: ['admin', 'ai-ops', 'run', runId],
    queryFn: ({ signal }) => loadRunDetail(runId as number, signal),
    enabled: runId != null,
    retry: false,
  });
  const detail = query.data;
  return (
    <Drawer open={runId != null} onClose={onClose} width={640} title={`AI 실행 #${runId ?? ''}`}>
      {query.isLoading && <Spin />}
      {query.isError && <QueryErrorResult error={query.error} onRetry={() => query.refetch()} />}
      {detail && (
        <Flex vertical gap={16}>
          <Descriptions size="small" column={1} bordered>
            <Descriptions.Item label="기능">
              {label(FEATURE_LABEL, detail.run.featureType)}
            </Descriptions.Item>
            <Descriptions.Item label="상태">
              {label(STATUS_LABEL, detail.run.status)} ·{' '}
              {label(RECORD_STATE_LABEL, detail.run.recordState)}
            </Descriptions.Item>
            <Descriptions.Item label="결과 출처">{resultSource(detail.run)}</Descriptions.Item>
            <Descriptions.Item label="폴백 단계">{fallbackText(detail.run)}</Descriptions.Item>
            <Descriptions.Item label="재사용">
              {detail.run.reuseType ? label(REUSE_LABEL, detail.run.reuseType) : '없음'}
            </Descriptions.Item>
            <Descriptions.Item label="원인(처음→최종)">
              {detail.run.firstReasonCode ?? '-'} → {detail.run.finalReasonCode ?? '-'}
            </Descriptions.Item>
            <Descriptions.Item label="소요">{formatMs(detail.run.durationMs)}</Descriptions.Item>
          </Descriptions>
          <Typography.Title level={5}>시도({detail.attempts.length})</Typography.Title>
          <Table
            size="small"
            pagination={false}
            rowKey="attemptNo"
            dataSource={detail.attempts}
            columns={[
              { title: '#', dataIndex: 'attemptNo', width: 40 },
              {
                title: '종류·상태',
                render: (_, a) => `${a.attemptKind ?? '-'} · ${a.status ?? '-'}`,
              },
              { title: '모델', render: (_, a) => a.modelName ?? UNKNOWN_TEXT },
              {
                title: '프롬프트·배포 버전',
                render: (_, a) =>
                  `${a.promptVersion ?? UNKNOWN_TEXT} · ${a.deployVersion ?? UNKNOWN_TEXT}`,
              },
              {
                title: '토큰·비용',
                render: (_, a) =>
                  `${formatNumber(a.inputTokens)}/${formatNumber(a.outputTokens)} · ${
                    a.costAmount == null ? NOT_MEASURED : a.costAmount
                  }`,
              },
              { title: '오류', render: (_, a) => a.errorCode ?? '-' },
            ]}
          />
          <Typography.Title level={5}>이벤트 타임라인</Typography.Title>
          <Timeline
            items={detail.events.map((e) => ({
              children: (
                <>
                  <Typography.Text strong>{e.eventType}</Typography.Text>{' '}
                  <Typography.Text type="secondary">
                    {time(e.occurredAt)}
                    {e.attemptNo != null ? ` · 시도 ${e.attemptNo}` : ''}
                    {e.stage ? ` · ${e.stage}` : ''}
                    {e.reasonCode ? ` · ${e.reasonCode}` : ''}
                    {e.fallbackTier ? ` · ${label(FALLBACK_LABEL, e.fallbackTier)}` : ''}
                  </Typography.Text>
                  {e.detailJson && (
                    <Typography.Paragraph type="secondary" style={{ marginBottom: 0 }} code>
                      {shortDetail(e.detailJson)}
                    </Typography.Paragraph>
                  )}
                </>
              ),
            }))}
          />
        </Flex>
      )}
    </Drawer>
  );
}

const UNKNOWN_TEXT = 'unknown';

/** 관리자 AI 실행·폴백 모니터링(ADMIN-002). 읽기 전용이며 회원 식별자는 보여 주지 않는다. */
export function AiRunsPage() {
  const [days, setDays] = useState(7);
  const [period, setPeriod] = useState<Period>(() => lastDays(7));
  const [featureType, setFeatureType] = useState<string>(ALL);
  const [status, setStatus] = useState<string>(ALL);
  const [fallbackTier, setFallbackTier] = useState<string>(ALL);
  const [selectedRun, setSelectedRun] = useState<number | null>(null);

  const filter: RunFilter = useMemo(
    () => ({
      featureType: (featureType || undefined) as FeatureType | undefined,
      status: (status || undefined) as RunStatus | undefined,
      fallbackTier: (fallbackTier || undefined) as FallbackTier | undefined,
      from: period.from,
      to: period.to,
    }),
    [featureType, status, fallbackTier, period],
  );
  const previous = useMemo(() => previousPeriod(period), [period]);

  const summary = useQuery({
    queryKey: ['admin', 'ai-ops', 'summary', filter],
    queryFn: ({ signal }) => loadSummary(filter, signal),
    retry: false,
  });
  const previousSummary = useQuery({
    queryKey: ['admin', 'ai-ops', 'summary', { ...filter, ...previous }],
    queryFn: ({ signal }) => loadSummary({ ...filter, ...previous }, signal),
    retry: false,
  });
  const runs = useInfiniteQuery({
    queryKey: ['admin', 'ai-ops', 'runs', filter],
    queryFn: ({ pageParam, signal }) => loadRuns(filter, pageParam, signal),
    initialPageParam: null as number | null,
    getNextPageParam: (last) => (last.hasNext ? last.nextCursor : undefined),
    retry: false,
  });
  const rows = runs.data?.pages.flatMap((page) => page.content) ?? [];

  const refresh = () => setPeriod(lastDays(days));

  return (
    <>
      <PageHeader
        title="AI 실행 모니터링"
        description="리포트·체크리스트 AI 실행의 상태·폴백·원인·지연을 봅니다. 측정되지 않은 값은 '미측정'으로 표시하고, 실행 성공이 답변 품질을 보장하지는 않아요."
        extra={
          <Button
            icon={<ReloadOutlined />}
            loading={summary.isFetching || runs.isFetching}
            onClick={refresh}
          >
            새로고침
          </Button>
        }
      />
      <Flex gap={8} wrap style={{ marginBottom: 16 }}>
        <Segmented
          options={PERIOD_OPTIONS}
          value={days}
          onChange={(value) => {
            setDays(value as number);
            setPeriod(lastDays(value as number));
          }}
        />
        <Select
          style={{ width: 140 }}
          value={featureType}
          onChange={setFeatureType}
          options={options(FEATURE_LABEL, ['REPORT', 'CHECKLIST'])}
        />
        <Select
          style={{ width: 120 }}
          value={status}
          onChange={setStatus}
          options={options(STATUS_LABEL, ['PENDING', 'IN_PROGRESS', 'SUCCEEDED', 'FAILED'])}
        />
        <Select
          style={{ width: 160 }}
          value={fallbackTier}
          onChange={setFallbackTier}
          options={options(FALLBACK_LABEL, ['NONE', 'CATALOG', 'HARDCODED', 'DETERMINISTIC'])}
        />
      </Flex>

      {summary.isError && (
        <QueryErrorResult error={summary.error} onRetry={() => summary.refetch()} />
      )}
      {summary.isLoading && <Spin style={{ display: 'block', margin: '24px auto' }} />}
      {summary.data && (
        <SummaryCard
          title={`요약 · ${time(period.from)} ~ ${time(period.to)}`}
          current={summary.data}
          previous={previousSummary.data ?? null}
        />
      )}
      {previousSummary.isError && (
        <Alert
          style={{ marginTop: 8 }}
          type="warning"
          showIcon
          message="직전 기간 요약을 불러오지 못해 비교 불가로 표시해요."
        />
      )}

      <Card size="small" title="실행 목록" style={{ marginTop: 16 }}>
        {runs.isError && <QueryErrorResult error={runs.error} onRetry={() => runs.refetch()} />}
        <Table<RunItem>
          size="small"
          rowKey="runId"
          loading={runs.isLoading}
          pagination={false}
          dataSource={rows}
          onRow={(run) => ({
            onClick: () => setSelectedRun(run.runId),
            style: { cursor: 'pointer' },
          })}
          columns={[
            { title: '#', dataIndex: 'runId', width: 70 },
            { title: '요청 시각', render: (_, r) => time(r.requestedAt) },
            { title: '기능', render: (_, r) => label(FEATURE_LABEL, r.featureType) },
            {
              title: '상태',
              render: (_, r) => (
                <Tag
                  color={
                    r.recordState === 'INCOMPLETE'
                      ? 'default'
                      : r.status === 'FAILED'
                        ? 'red'
                        : r.status === 'SUCCEEDED'
                          ? 'green'
                          : 'blue'
                  }
                >
                  {r.recordState === 'INCOMPLETE'
                    ? RECORD_STATE_LABEL.INCOMPLETE
                    : label(STATUS_LABEL, r.status)}
                </Tag>
              ),
            },
            { title: '결과 출처', render: (_, r) => resultSource(r) },
            { title: '폴백', render: (_, r) => fallbackText(r) },
            { title: '시도', dataIndex: 'attemptCount', width: 60 },
            { title: '최종 원인', render: (_, r) => r.finalReasonCode ?? '-' },
            { title: '소요', render: (_, r) => formatMs(r.durationMs) },
          ]}
        />
        {runs.hasNextPage && (
          <Flex justify="center" style={{ marginTop: 12 }}>
            <Button loading={runs.isFetchingNextPage} onClick={() => runs.fetchNextPage()}>
              더 보기
            </Button>
          </Flex>
        )}
      </Card>

      <RunDetailDrawer runId={selectedRun} onClose={() => setSelectedRun(null)} />
    </>
  );
}
