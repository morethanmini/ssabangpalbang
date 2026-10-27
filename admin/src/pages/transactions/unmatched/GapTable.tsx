import { FileSearchOutlined, StopOutlined } from '@ant-design/icons';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import { Alert, Button, Empty, Flex, Form, Input, Select, Table, Tooltip, Typography } from 'antd';
import { useState, type ReactNode } from 'react';
import { Link } from 'react-router-dom';

import { describeApiError } from '@/api/apiErrors';
import { ApiError } from '@/api/client';
import {
  GAP_REASON_CODES,
  getTransactionGaps,
  transactionGapKeys,
  type GapReasonCode,
  type TransactionGap,
  type TransactionGapFilter,
} from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { ToneTag } from '@/pages/transactions/matches/LinkTags';
import { EMPTY_LABEL, formatDateTime, formatNumber } from '@/utils/format';

import { SOURCE_COPY, WORKSPACE_COPY } from './copy';
import { dealDateText, payloadText } from './gapPayload';
import { dongOptions } from './groupSummary';
import { GAP_REASON_LABELS, NO_DONG_LABEL, WARNING_SHORT_LABELS, labelOf } from './labels';
import { SectionCard } from './parts';
import { gapPeriodErrors } from './unmatchedFilters';

const PAGE_SIZE = 20;

function SubText({ children }: { children: ReactNode }) {
  return <div style={{ fontSize: 12, color: BRAND.muted }}>{children}</div>;
}

/**
 * 결손 목록(최근 id 순). 필터: 동(묶음 동 목록)·기간(YYYYMM)·사유. "동 없음"만 거르는 필터는 API 에 없습니다.
 * 행: 원문 보기·이 거래 제외. 결손 선택 재처리는 두지 않습니다(규칙 적용이 범위 안 결손 재처리, 2026-10-27 결정 3-2).
 */
export function GapTable({
  aptSeq,
  countsByDong,
  onViewSource,
  onExclude,
}: {
  aptSeq: string;
  countsByDong: Record<string, number>;
  onViewSource: (gapKey: string) => void;
  onExclude: (gap: TransactionGap) => void;
}) {
  const [aptDong, setAptDong] = useState<string | undefined>();
  const [reasonCode, setReasonCode] = useState<GapReasonCode | undefined>();
  const [fromInput, setFromInput] = useState('');
  const [toInput, setToInput] = useState('');
  const [period, setPeriod] = useState<{ fromYm?: string; toYm?: string }>({});
  const [page, setPage] = useState(1);
  const periodErrors = gapPeriodErrors(fromInput, toInput);

  const filter: TransactionGapFilter = {
    aptSeq,
    aptDong,
    reasonCode,
    fromYm: period.fromYm,
    toYm: period.toYm,
    page: page - 1,
    size: PAGE_SIZE,
  };
  const query = useQuery({
    queryKey: transactionGapKeys.gaps(filter),
    queryFn: () => getTransactionGaps(filter),
    placeholderData: keepPreviousData,
  });
  const isBadRequest = query.error instanceof ApiError && query.error.status === 400;

  const applyPeriod = () => {
    if (periodErrors.fromYm || periodErrors.toYm) return;
    setPeriod({ fromYm: fromInput.trim() || undefined, toYm: toInput.trim() || undefined });
    setPage(1);
  };

  return (
    <SectionCard id="gap-table" title={WORKSPACE_COPY.gapsTitle}>
      <Flex gap={12} wrap align="flex-start">
        <Select<string>
          style={{ width: 160 }}
          value={aptDong}
          placeholder="동 전체"
          allowClear
          options={dongOptions(countsByDong).map((dong) => ({ value: dong, label: dong }))}
          onChange={(value) => {
            setAptDong(value);
            setPage(1);
          }}
        />
        <Select<GapReasonCode>
          style={{ width: 220 }}
          value={reasonCode}
          placeholder="사유 전체"
          allowClear
          options={GAP_REASON_CODES.map((code) => ({
            value: code,
            label: GAP_REASON_LABELS[code],
          }))}
          onChange={(value) => {
            setReasonCode(value);
            setPage(1);
          }}
        />
        <Form.Item
          validateStatus={periodErrors.fromYm ? 'error' : undefined}
          help={periodErrors.fromYm}
          style={{ marginBottom: 0 }}
        >
          <Input
            style={{ width: 130 }}
            value={fromInput}
            maxLength={6}
            placeholder="시작 YYYYMM"
            onChange={(event) => setFromInput(event.target.value.replace(/[^0-9]/g, ''))}
            onPressEnter={applyPeriod}
          />
        </Form.Item>
        <Form.Item
          validateStatus={periodErrors.toYm ? 'error' : undefined}
          help={periodErrors.toYm}
          style={{ marginBottom: 0 }}
        >
          <Input
            style={{ width: 130 }}
            value={toInput}
            maxLength={6}
            placeholder="끝 YYYYMM"
            onChange={(event) => setToInput(event.target.value.replace(/[^0-9]/g, ''))}
            onPressEnter={applyPeriod}
          />
        </Form.Item>
        <Button disabled={Boolean(periodErrors.fromYm || periodErrors.toYm)} onClick={applyPeriod}>
          기간 적용
        </Button>
      </Flex>
      <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
        {WORKSPACE_COPY.noDongFilterNote}
      </Typography.Text>
      {isBadRequest && <Alert type="warning" showIcon title={describeApiError(query.error)} />}

      {query.isError && !query.data && !isBadRequest ? (
        <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
      ) : (
        <Table<TransactionGap>
          size="small"
          rowKey="id"
          loading={query.isFetching}
          dataSource={isBadRequest ? [] : query.data?.content}
          scroll={{ x: 1400 }}
          locale={{
            emptyText: query.isLoading ? ' ' : <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} />,
          }}
          columns={[
            {
              title: '계약일',
              width: 110,
              render: (_, gap) => dealDateText(gap.payload) ?? EMPTY_LABEL,
            },
            {
              title: '동',
              width: 90,
              render: (_, gap) => {
                const dong = payloadText(gap.payload, 'aptDong');
                return dong ?? <ToneTag tone="neutral">{NO_DONG_LABEL}</ToneTag>;
              },
            },
            {
              title: '층',
              width: 60,
              align: 'right',
              render: (_, gap) => payloadText(gap.payload, 'floor') ?? EMPTY_LABEL,
            },
            {
              title: '전용면적(㎡)',
              width: 100,
              align: 'right',
              render: (_, gap) => payloadText(gap.payload, 'excluUseAr') ?? EMPTY_LABEL,
            },
            {
              title: '거래금액(원문)',
              width: 120,
              align: 'right',
              render: (_, gap) => payloadText(gap.payload, 'dealAmount') ?? EMPTY_LABEL,
            },
            {
              title: '사유',
              width: 190,
              render: (_, gap) => (
                <Tooltip title={gap.reasonDetail ?? undefined}>
                  <span>{labelOf(GAP_REASON_LABELS, gap.reasonCode)}</span>
                </Tooltip>
              ),
            },
            {
              title: '후보',
              width: 200,
              render: (_, gap) =>
                gap.candidateApartmentIds.length === 0 ? (
                  EMPTY_LABEL
                ) : (
                  <Flex vertical gap={2}>
                    {gap.candidateApartmentIds.map((id) => {
                      const warning = gap.candidateWarnings.find((w) => w.apartmentId === id);
                      return (
                        <Flex key={id} gap={4} wrap align="center">
                          <Link to={`/apartments/${id}`}>#{id}</Link>
                          {warning?.exists === false && <SubText>없음</SubText>}
                          {(warning?.warnings ?? []).map((code) => (
                            <ToneTag key={code} tone="warning">
                              {labelOf(WARNING_SHORT_LABELS, code)}
                            </ToneTag>
                          ))}
                        </Flex>
                      );
                    })}
                  </Flex>
                ),
            },
            {
              title: '원문 보관',
              width: 100,
              render: (_, gap) =>
                gap.sourceRecordIds.length > 0 ? (
                  SOURCE_COPY.kept(gap.sourceRecordIds.length)
                ) : (
                  <ToneTag tone="warning">{SOURCE_COPY.notKept}</ToneTag>
                ),
            },
            {
              title: '재시도',
              dataIndex: 'retryCount',
              width: 70,
              align: 'right',
              render: (value: number) => formatNumber(value),
            },
            {
              title: '최근 관측',
              width: 140,
              render: (_, gap) => formatDateTime(gap.lastSeenAt),
            },
            {
              title: '',
              width: 190,
              fixed: 'right',
              render: (_, gap) => (
                <Flex gap={4}>
                  <Button
                    size="small"
                    icon={<FileSearchOutlined />}
                    onClick={() => onViewSource(gap.gapKey)}
                  >
                    {SOURCE_COPY.view}
                  </Button>
                  <Button size="small" icon={<StopOutlined />} onClick={() => onExclude(gap)}>
                    제외
                  </Button>
                </Flex>
              ),
            },
          ]}
          pagination={{
            current: page,
            pageSize: PAGE_SIZE,
            total: query.data?.totalElements ?? 0,
            showSizeChanger: false,
            showTotal: (count) => `총 ${formatNumber(count)}건`,
            onChange: setPage,
          }}
        />
      )}
    </SectionCard>
  );
}
