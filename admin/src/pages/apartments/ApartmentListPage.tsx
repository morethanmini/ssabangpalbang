import { MergeCellsOutlined, PlusOutlined, WarningOutlined } from '@ant-design/icons';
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
  type InputRef,
} from 'antd';
import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';

import {
  apartmentKeys,
  getKaptDuplicates,
  searchApartments,
  type AdminApartmentListItem,
  type ApartmentSearchParams,
  type ApartmentSource,
} from '@/api/apartments';
import { describeApiError } from '@/api/apiErrors';
import { ApiError } from '@/api/client';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { ApartmentSourceTag } from '@/components/apartment/ApartmentSourceTag';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { SEOUL_DISTRICTS, isSeoulDistrictCode } from '@/constants/seoulDistricts';
import { formatDateTime, formatNumber } from '@/utils/format';

import { LIST_COPY } from './copy';
import {
  LINKED_COPY,
  linkedSectionUrl,
  linkedState,
  linkedTransactionsText,
} from './linkedTransactions';
import { buildApartmentRegisterUrl } from './registerLink';

const PAGE_SIZE = 20;
const SOURCE_OPTIONS = [
  { label: '전체', value: '' },
  { label: 'K-apt', value: 'KAPT' },
  { label: '수동 등록', value: 'MANUAL' },
];

/** URL 쿼리 ↔ 목록 조건. 화면 페이지는 1부터, API 는 0부터 */
interface ListFilters {
  keyword: string;
  districtCode: string;
  source: ApartmentSource | '';
  page: number;
}

function readFilters(params: URLSearchParams): ListFilters {
  const keyword = (params.get('keyword') ?? '').slice(0, 100);
  const districtCode = params.get('districtCode');
  const source = params.get('source');
  const page = Number(params.get('page'));
  return {
    keyword,
    districtCode: isSeoulDistrictCode(districtCode) ? districtCode : '',
    source: source === 'KAPT' || source === 'MANUAL' ? (source as ApartmentSource) : '',
    page: Number.isInteger(page) && page >= 1 ? page : 1,
  };
}

export function ApartmentListPage() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const filters = readFilters(searchParams);
  const [keywordInput, setKeywordInput] = useState(filters.keyword);
  const keywordRef = useRef<InputRef>(null);

  // 뒤로가기 등으로 URL 이 바뀌면 입력칸도 따라가게
  useEffect(() => setKeywordInput(filters.keyword), [filters.keyword]);

  const request: ApartmentSearchParams = {
    keyword: filters.keyword || undefined,
    districtCode: filters.districtCode || undefined,
    source: filters.source || undefined,
    page: filters.page - 1,
    size: PAGE_SIZE,
  };
  const query = useQuery({
    queryKey: apartmentKeys.list(request),
    queryFn: () => searchApartments(request),
    placeholderData: keepPreviousData,
  });
  const kaptDuplicates = useQuery({
    queryKey: apartmentKeys.kaptDuplicates(),
    queryFn: getKaptDuplicates,
  });

  const update = (next: Partial<ListFilters>) => {
    const merged = { ...filters, page: 1, ...next };
    const params = new URLSearchParams();
    if (merged.keyword) params.set('keyword', merged.keyword);
    if (merged.districtCode) params.set('districtCode', merged.districtCode);
    if (merged.source) params.set('source', merged.source);
    if (merged.page > 1) params.set('page', String(merged.page));
    setSearchParams(params);
  };

  const hasFilter = Boolean(filters.keyword || filters.districtCode || filters.source);
  const isBadRequest = query.error instanceof ApiError && query.error.status === 400;
  const showErrorResult = query.isError && !isBadRequest && !query.data;

  return (
    <>
      <PageHeader
        title="아파트 기준정보"
        description={LIST_COPY.description}
        extra={
          <Flex gap={8} style={{ flexShrink: 0 }}>
            <Button icon={<MergeCellsOutlined />} onClick={() => navigate('/apartments/merge')}>
              분할 단지 병합
            </Button>
            <Button
              icon={<WarningOutlined />}
              onClick={() => navigate('/apartments/kapt-duplicates')}
            >
              K-apt 보류 목록{kaptDuplicates.data ? `(${kaptDuplicates.data.length}건)` : ''}
            </Button>
            <Button
              type="primary"
              icon={<PlusOutlined />}
              onClick={() => navigate('/apartments/new')}
            >
              수동 등록
            </Button>
          </Flex>
        }
      />

      <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
        <Flex vertical gap={16}>
          <Flex gap={12} wrap align="center">
            <Input.Search
              ref={keywordRef}
              style={{ width: 360 }}
              value={keywordInput}
              maxLength={100}
              allowClear
              placeholder="단지명·주소·단지코드"
              onChange={(event) => setKeywordInput(event.target.value)}
              onSearch={(value) => update({ keyword: value.trim() })}
              enterButton="검색"
            />
            <Select
              style={{ width: 160 }}
              value={filters.districtCode || undefined}
              placeholder="시군구 전체"
              allowClear
              showSearch={{ optionFilterProp: 'label' }}
              options={SEOUL_DISTRICTS.map((district) => ({
                value: district.code,
                label: district.name,
              }))}
              onChange={(value?: string) => update({ districtCode: value ?? '' })}
            />
            <Segmented
              value={filters.source}
              options={SOURCE_OPTIONS}
              onChange={(value) => update({ source: value as ApartmentSource | '' })}
            />
          </Flex>
          <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
            {LIST_COPY.dongSearchNote}
          </Typography.Text>

          {isBadRequest && <Alert type="warning" showIcon title={describeApiError(query.error)} />}

          {showErrorResult ? (
            <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
          ) : (
            <Table<AdminApartmentListItem>
              rowKey="id"
              loading={query.isFetching}
              dataSource={isBadRequest ? [] : query.data?.content}
              locale={{
                emptyText: query.isLoading ? (
                  ' '
                ) : hasFilter ? (
                  <Empty
                    image={Empty.PRESENTED_IMAGE_SIMPLE}
                    description={
                      <Flex vertical gap={4}>
                        <Typography.Text strong>{LIST_COPY.emptyFiltered}</Typography.Text>
                        <Typography.Text style={{ color: BRAND.muted }}>
                          {LIST_COPY.emptyFilteredHint}
                        </Typography.Text>
                      </Flex>
                    }
                  >
                    <Flex gap={8} justify="center">
                      <Button
                        onClick={() => {
                          keywordRef.current?.focus({ cursor: 'all' });
                        }}
                      >
                        {LIST_COPY.retryByAddress}
                      </Button>
                      <Button
                        type="primary"
                        onClick={() =>
                          navigate(buildApartmentRegisterUrl({ name: filters.keyword }))
                        }
                      >
                        {LIST_COPY.checkBeforeRegister}
                      </Button>
                    </Flex>
                  </Empty>
                ) : (
                  <Empty description={LIST_COPY.emptyAll} />
                ),
              }}
              columns={[
                {
                  title: '단지명',
                  dataIndex: 'name',
                  render: (name: string, item) => <Link to={`/apartments/${item.id}`}>{name}</Link>,
                },
                {
                  title: '출처',
                  dataIndex: 'source',
                  width: 100,
                  render: (source: ApartmentSource) => <ApartmentSourceTag source={source} />,
                },
                { title: '단지코드', dataIndex: 'complexCode', width: 150 },
                {
                  title: '주소',
                  dataIndex: 'address',
                  render: (value: string | null) => value ?? '—',
                },
                {
                  title: '시군구 / 법정동',
                  width: 150,
                  render: (_, item) => `${item.districtName ?? '—'} / ${item.dongName ?? '—'}`,
                },
                {
                  title: '세대수',
                  dataIndex: 'householdCount',
                  width: 90,
                  align: 'right',
                  render: (value: number | null) => formatNumber(value),
                },
                {
                  title: LINKED_COPY.columnTitle,
                  width: 240,
                  render: (_, item) => {
                    const state = linkedState(item);
                    const text = linkedTransactionsText(item);
                    if (state === 'unknown')
                      return (
                        <Typography.Text style={{ color: BRAND.muted }}>{text}</Typography.Text>
                      );
                    return (
                      <Link
                        to={linkedSectionUrl(item.id)}
                        style={state === 'none' ? { color: BRAND.muted } : undefined}
                      >
                        {text}
                      </Link>
                    );
                  },
                },
                {
                  title: '수정 시각',
                  dataIndex: 'updatedAt',
                  width: 150,
                  render: (value: string) => formatDateTime(value),
                },
              ]}
              pagination={{
                current: filters.page,
                pageSize: PAGE_SIZE,
                total: query.data?.totalElements ?? 0,
                showSizeChanger: false,
                showTotal: (total) => `총 ${formatNumber(total)}건`,
                onChange: (page) => update({ ...filters, page }),
              }}
            />
          )}
        </Flex>
      </Card>
    </>
  );
}
