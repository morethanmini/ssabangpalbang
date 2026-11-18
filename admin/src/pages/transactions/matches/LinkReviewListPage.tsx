import { HistoryOutlined, SwapOutlined } from '@ant-design/icons';
import { keepPreviousData, useQuery } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Card,
  Empty,
  Flex,
  Input,
  Segmented,
  Select,
  Table,
  Typography,
} from 'antd';
import type { ReactNode } from 'react';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';

import { describeApiError, isForbiddenError } from '@/api/apiErrors';
import { ApiError } from '@/api/client';
import {
  LINK_REVIEW_STATUSES,
  MATCH_METHODS,
  SOURCE_WARNING_CODES,
  getTransactionLinks,
  transactionLinkKeys,
  type LinkReviewStatus,
  type MatchMethod,
  type SourceWarningCode,
  type TransactionLinkItem,
} from '@/api/transactionLinks';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { MatchKeyText } from '@/components/MatchKeyText';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { SEOUL_DISTRICTS } from '@/constants/seoulDistricts';
import { EMPTY_LABEL, formatDateTime, formatNumber } from '@/utils/format';

import { LIST_COPY, SOURCE_COPY, sourceMissingTag } from './copy';
import {
  MATCH_METHOD_LABELS,
  REVIEW_STATUS_LABELS,
  WARNING_SHORT_LABELS,
  scopeLabel,
} from './labels';
import {
  LINK_PAGE_SIZE,
  MATCHER_VERSION_OPTIONS,
  QUICK_VIEWS,
  SUSPECT_PAGE_SIZE,
  SUSPECT_WARNING,
  applyQuickView,
  hasLinkFilter,
  isQuickViewActive,
  parseLinkFilters,
  toLinkFilterSearch,
  toLinkListRequest,
  toSuspectRequest,
  updateLinkFilters,
  warningNeedsScopeHint,
  type LinkFilters,
} from './linkFilters';
import {
  buildLinkDetailUrl,
  formatActor,
  linkKey,
  listAddressTexts,
  toLinkRef,
} from './linkReview';
import { MatchMethodTags, ReviewStatusTag, ToneTag, WarningTags } from './LinkTags';
import { RELINK_PATH } from './relinkLink';

const SOURCE_OPTIONS = [
  { label: '원문 전체', value: '' },
  { label: '원문 모두 있음', value: 'true' },
  { label: '원문 없는 거래 있음', value: 'false' },
];

/** 매칭 검수 목록: 상단 "의심 연결" 구역(별도 조회) + 전체 목록(서버 순서 그대로). 필터는 URL 쿼리와 맞춤 */
export function LinkReviewListPage() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const filters = parseLinkFilters(searchParams.toString());
  const [aptSeqInput, setAptSeqInput] = useState(filters.aptSeq ?? '');

  // 뒤로가기 등으로 URL 이 바뀌면 입력칸도 따라가게
  useEffect(() => setAptSeqInput(filters.aptSeq ?? ''), [filters.aptSeq]);

  const request = toLinkListRequest(filters);
  const query = useQuery({
    queryKey: transactionLinkKeys.list(request),
    queryFn: () => getTransactionLinks(request),
    placeholderData: keepPreviousData,
  });
  const suspectRequest = toSuspectRequest(filters);
  const suspect = useQuery({
    queryKey: transactionLinkKeys.list(suspectRequest ?? {}),
    queryFn: () => getTransactionLinks(suspectRequest ?? {}),
    enabled: suspectRequest !== null,
    placeholderData: keepPreviousData,
  });

  const go = (next: LinkFilters) => setSearchParams(new URLSearchParams(toLinkFilterSearch(next)));
  const update = (patch: Partial<Omit<LinkFilters, 'page' | 'suspectPage'>>) =>
    go(updateLinkFilters(filters, patch));

  const filtered = hasLinkFilter(filters);
  const isBadRequest = query.error instanceof ApiError && query.error.status === 400;
  const showErrorResult = query.isError && !isBadRequest && !query.data;
  // 403 이면 두 구역이 같은 안내를 띄우지 않도록 본 목록만 보여 줍니다.
  const forbidden = isForbiddenError(query.error) || isForbiddenError(suspect.error);

  return (
    <>
      <PageHeader
        title={LIST_COPY.title}
        description={LIST_COPY.description}
        extra={
          <Flex gap={8} style={{ flexShrink: 0 }}>
            <Button
              icon={<HistoryOutlined />}
              onClick={() =>
                navigate(
                  filters.aptSeq
                    ? `/transactions/matches/relinks?aptSeq=${encodeURIComponent(filters.aptSeq)}`
                    : '/transactions/matches/relinks',
                )
              }
            >
              재연결 이력
            </Button>
            <Button
              type="primary"
              icon={<SwapOutlined />}
              onClick={() =>
                navigate(
                  filters.aptSeq
                    ? `${RELINK_PATH}?aptSeq=${encodeURIComponent(filters.aptSeq)}&from=review`
                    : RELINK_PATH,
                )
              }
            >
              재연결
            </Button>
          </Flex>
        }
      />

      <Flex vertical gap={16}>
        {suspectRequest !== null && !forbidden && (
          <Card
            variant="borderless"
            style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
            title={
              <Flex align="center" gap={8} wrap>
                <Typography.Text strong style={{ fontSize: 16 }}>
                  {LIST_COPY.suspectTitle}
                </Typography.Text>
                {suspect.data && (
                  <ToneTag tone={suspect.data.totalElements > 0 ? 'error' : 'neutral'}>
                    {formatNumber(suspect.data.totalElements)}건
                  </ToneTag>
                )}
              </Flex>
            }
          >
            <Flex vertical gap={12}>
              <Typography.Text style={{ color: BRAND.muted }}>
                {LIST_COPY.suspectDescription}
              </Typography.Text>
              {warningNeedsScopeHint({ ...filters, warning: SUSPECT_WARNING }) && (
                <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
                  {LIST_COPY.warningScopeHint}
                </Typography.Text>
              )}
              {suspect.isError && !suspect.data ? (
                <QueryErrorResult error={suspect.error} onRetry={() => void suspect.refetch()} />
              ) : (
                <LinkTable
                  items={suspect.data?.content}
                  loading={suspect.isFetching}
                  total={suspect.data?.totalElements ?? 0}
                  page={filters.suspectPage}
                  pageSize={SUSPECT_PAGE_SIZE}
                  onPageChange={(page) => go({ ...filters, suspectPage: page })}
                  emptyText={
                    suspect.isLoading ? (
                      ' '
                    ) : (
                      <Empty
                        image={Empty.PRESENTED_IMAGE_SIMPLE}
                        description={LIST_COPY.suspectEmpty}
                      />
                    )
                  }
                />
              )}
            </Flex>
          </Card>
        )}

        <Card
          variant="borderless"
          style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
          title={
            <Flex align="center" gap={8} wrap>
              <Typography.Text strong style={{ fontSize: 16 }}>
                {LIST_COPY.fullListTitle}
              </Typography.Text>
              {query.data && (
                <ToneTag tone="neutral">{formatNumber(query.data.totalElements)}건</ToneTag>
              )}
            </Flex>
          }
        >
          <Flex vertical gap={16}>
            <Flex gap={12} wrap align="center">
              <Select
                style={{ width: 140 }}
                value={filters.districtCode}
                placeholder="시군구 전체"
                allowClear
                showSearch={{ optionFilterProp: 'label' }}
                options={SEOUL_DISTRICTS.map((district) => ({
                  value: district.code,
                  label: district.name,
                }))}
                onChange={(value?: string) => update({ districtCode: value })}
              />
              <Input.Search
                style={{ width: 220 }}
                value={aptSeqInput}
                maxLength={20}
                allowClear
                placeholder="aptSeq (예: 11680-4220)"
                onChange={(event) => setAptSeqInput(event.target.value)}
                onSearch={(value) => update({ aptSeq: value.trim() || undefined })}
                enterButton="찾기"
              />
              <Select<MatchMethod>
                style={{ width: 150 }}
                value={filters.matchMethod}
                placeholder="매칭 방식 전체"
                allowClear
                options={MATCH_METHODS.map((method) => ({
                  value: method,
                  label: MATCH_METHOD_LABELS[method],
                }))}
                onChange={(value) => update({ matchMethod: value })}
              />
              <Select<string>
                style={{ width: 150 }}
                value={filters.matcherVersion}
                placeholder="매처 버전 전체"
                allowClear
                options={MATCHER_VERSION_OPTIONS.map((version) => ({
                  value: version,
                  label: version,
                }))}
                onChange={(value) => update({ matcherVersion: value })}
              />
              <Select<LinkReviewStatus>
                style={{ width: 140 }}
                value={filters.reviewStatus}
                placeholder="검수 상태 전체"
                allowClear
                options={LINK_REVIEW_STATUSES.map((status) => ({
                  value: status,
                  label: REVIEW_STATUS_LABELS[status],
                }))}
                onChange={(value) => update({ reviewStatus: value })}
              />
              <Select<SourceWarningCode>
                style={{ width: 190 }}
                value={filters.warning}
                placeholder="경고 전체"
                allowClear
                options={SOURCE_WARNING_CODES.map((code) => ({
                  value: code,
                  label: WARNING_SHORT_LABELS[code],
                }))}
                onChange={(value) => update({ warning: value })}
              />
              <Segmented
                value={filters.sourceAvailable === undefined ? '' : String(filters.sourceAvailable)}
                options={SOURCE_OPTIONS}
                onChange={(value) =>
                  update({ sourceAvailable: value === '' ? undefined : value === 'true' })
                }
              />
              {filtered && (
                <Button type="link" onClick={() => go({ page: 1, suspectPage: 1 })}>
                  필터 초기화
                </Button>
              )}
            </Flex>

            <Flex gap={8} wrap align="center">
              <Typography.Text style={{ color: BRAND.label, fontWeight: 600 }}>
                빠른 보기
              </Typography.Text>
              {QUICK_VIEWS.map((view) => {
                const active = isQuickViewActive(filters, view);
                return (
                  <Button
                    key={view.key}
                    size="small"
                    type={active ? 'primary' : 'default'}
                    onClick={() =>
                      active
                        ? update({ [view.field]: undefined })
                        : go(applyQuickView(filters, view))
                    }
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
                {LIST_COPY.noPeriodFilter}
              </Typography.Text>
              {filters.warning === SUSPECT_WARNING && (
                <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
                  {LIST_COPY.suspectInMainList}
                </Typography.Text>
              )}
            </Flex>

            {warningNeedsScopeHint(filters) && (
              <Alert type="info" showIcon title={LIST_COPY.warningScopeHint} />
            )}
            {isBadRequest && (
              <Alert type="warning" showIcon title={describeApiError(query.error)} />
            )}

            {showErrorResult ? (
              <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
            ) : (
              <LinkTable
                items={isBadRequest ? [] : query.data?.content}
                loading={query.isFetching}
                total={query.data?.totalElements ?? 0}
                page={filters.page}
                pageSize={LINK_PAGE_SIZE}
                onPageChange={(page) => go({ ...filters, page })}
                emptyText={
                  query.isLoading ? (
                    ' '
                  ) : (
                    <Empty description={filtered ? LIST_COPY.emptyFiltered : LIST_COPY.emptyAll} />
                  )
                }
              />
            )}
          </Flex>
        </Card>
      </Flex>
    </>
  );
}

function SubText({ children }: { children: ReactNode }) {
  return <div style={{ fontSize: 12, color: BRAND.muted }}>{children}</div>;
}

/** 연결 표. 서버가 준 순서를 그대로 보여 주고 화면이 다시 정렬하지 않습니다(열 정렬 없음). */
function LinkTable({
  items,
  loading,
  total,
  page,
  pageSize,
  onPageChange,
  emptyText,
}: {
  items: TransactionLinkItem[] | undefined;
  loading: boolean;
  total: number;
  page: number;
  pageSize: number;
  onPageChange: (page: number) => void;
  emptyText: ReactNode;
}) {
  return (
    <Table<TransactionLinkItem>
      size="middle"
      rowKey={linkKey}
      loading={loading}
      dataSource={items}
      locale={{ emptyText }}
      scroll={{ x: 1280 }}
      columns={[
        {
          title: '방식 / 버전',
          width: 150,
          render: (_, item) => (
            <Flex vertical gap={4}>
              <MatchMethodTags methods={item.matchMethods} />
              <SubText>{item.matcherVersions.join(', ') || EMPTY_LABEL}</SubText>
            </Flex>
          ),
        },
        {
          title: 'aptSeq / 연결 동',
          width: 140,
          render: (_, item) => (
            <>
              <Typography.Text copyable={{ text: item.aptSeq }}>{item.aptSeq}</Typography.Text>
              <SubText>{scopeLabel(item.aptDong)}</SubText>
            </>
          ),
        },
        {
          title: '원문 단지명 → 연결 아파트',
          render: (_, item) => (
            <>
              <div>{item.sourceSample?.aptNm ?? <SampleMissing item={item} />}</div>
              <SubText>
                → {item.apartment.name} #{item.apartment.id}
              </SubText>
            </>
          ),
        },
        {
          title: '도로명 주소(원문 → 아파트) · 준공',
          render: (_, item) => {
            const address = listAddressTexts(item);
            return (
              <>
                <div>
                  {address.source && item.sourceSample ? (
                    <>
                      <MatchKeyText tone={address.source.tone} tooltip={address.source.tooltip}>
                        {address.source.text}
                      </MatchKeyText>
                      {` · ${item.sourceSample.buildYear ?? EMPTY_LABEL}`}
                    </>
                  ) : (
                    <SampleMissing item={item} />
                  )}
                </div>
                <SubText>
                  →{' '}
                  <MatchKeyText tone={address.apartment.tone} tooltip={address.apartment.tooltip}>
                    {address.apartment.text}
                  </MatchKeyText>
                  {` · ${item.apartment.completionYearMonth ?? EMPTY_LABEL}`}
                </SubText>
              </>
            );
          },
        },
        {
          title: '확인 필요',
          width: 170,
          render: (_, item) => <WarningTags warnings={item.warnings} />,
        },
        {
          title: '거래 수',
          dataIndex: 'transactionCount',
          width: 80,
          align: 'right',
          render: (value: number) => formatNumber(value),
        },
        {
          title: '원문',
          width: 150,
          render: (_, item) =>
            item.sourceMissingCount > 0 ? (
              <ToneTag tone="warning">{sourceMissingTag(item.sourceMissingCount)}</ToneTag>
            ) : (
              <SubText>{SOURCE_COPY.allPresent}</SubText>
            ),
        },
        {
          title: '검수',
          width: 160,
          render: (_, item) => (
            <Flex vertical gap={2} align="flex-start">
              <ReviewStatusTag status={item.reviewStatus} />
              {item.reviewedBy && (
                <SubText>
                  {formatActor(item.reviewedBy)} · {formatDateTime(item.reviewedAt)}
                </SubText>
              )}
            </Flex>
          ),
        },
        {
          title: '',
          width: 80,
          fixed: 'right',
          render: (_, item) => <Link to={buildLinkDetailUrl(toLinkRef(item))}>자세히</Link>,
        },
      ]}
      pagination={{
        current: page,
        pageSize,
        total,
        showSizeChanger: false,
        showTotal: (count) => `총 ${formatNumber(count)}건`,
        onChange: onPageChange,
      }}
    />
  );
}

function SampleMissing({ item }: { item: TransactionLinkItem }) {
  return (
    <Typography.Text style={{ color: BRAND.muted }}>
      {item.sourceMissingCount > 0 ? SOURCE_COPY.missingCell : SOURCE_COPY.unreadableCell}
    </Typography.Text>
  );
}
