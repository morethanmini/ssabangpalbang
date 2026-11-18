import { ArrowLeftOutlined, DeleteOutlined, PlusOutlined } from '@ant-design/icons';
import { useMutation, useQueries, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Card,
  Descriptions,
  Empty,
  Flex,
  Result,
  Select,
  Table,
  Typography,
} from 'antd';
import { useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';

import {
  executeMerge,
  getMergeCandidates,
  previewMerge,
  type MergeCandidate,
  type MergePreview,
  type MergeRequest,
  type MergeResult,
} from '@/api/apartmentMerge';
import { apartmentKeys, getApartment, type AdminApartmentDetail } from '@/api/apartments';
import { describeQueryError } from '@/api/apiErrors';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { ApartmentSearchSelect } from '@/components/apartment/ApartmentSearchSelect';
import { ApartmentSourceTag } from '@/components/apartment/ApartmentSourceTag';
import { ReferenceCountsTable } from '@/components/apartment/ReferenceCountsTable';
import { MERGE_WARNING_LABELS } from '@/components/apartment/referenceTables';
import { ImpactPreviewPanel } from '@/components/ImpactPreviewPanel';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { SEOUL_DISTRICTS } from '@/constants/seoulDistricts';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { EMPTY_LABEL, formatNumber } from '@/utils/format';

import { parseApartmentId } from './apartmentForm';
import {
  MAX_ABSORBED,
  canExecuteMerge,
  describeMergeError,
  mergePreviewKey,
  shouldClearPreviewAfterExecuteError,
  suggestFromCandidate,
  toMergeRequest,
  validateMergeSelection,
} from './mergeForm';

interface PreviewState {
  key: string;
  request: MergeRequest;
  result: MergePreview;
}

/**
 * 분할 단지 병합(K-apt 단지끼리). 대표 1개 + 흡수 1~5개 → 미리보기 → "되돌릴 수 없음" 확인 → 실행.
 * 실행 본문은 미리보기한 입력 그대로이고, 미리보기 뒤 입력이 바뀌면 실행이 꺼집니다.
 * 수동 단지는 흡수할 수 없어 삭제·이관 화면으로 안내합니다.
 */
export function ApartmentMergePage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const singleFlight = useSingleFlight();
  const [searchParams] = useSearchParams();

  const [districtCode, setDistrictCode] = useState<string | null>(null);
  const [representativeId, setRepresentativeId] = useState<number | null>(
    parseApartmentId(searchParams.get('representativeId') ?? undefined),
  );
  const [absorbedIds, setAbsorbedIds] = useState<(number | null)[]>([null]);
  const [preview, setPreview] = useState<PreviewState | null>(null);
  const [result, setResult] = useState<MergeResult | null>(null);
  const [error, setError] = useState<ReturnType<typeof describeMergeError>>(null);

  const candidates = useQuery({
    queryKey: apartmentKeys.mergeCandidates(districtCode),
    queryFn: () => getMergeCandidates(districtCode),
    enabled: districtCode !== null,
  });

  const selectedIds = [representativeId, ...absorbedIds].filter(
    (id): id is number => typeof id === 'number',
  );
  const selectedDetails = useQueries({
    queries: selectedIds.map((id) => ({
      queryKey: apartmentKeys.detail(id),
      queryFn: () => getApartment(id),
      enabled: !result,
    })),
  });

  const selectionError = validateMergeSelection(representativeId, absorbedIds);
  const currentRequest =
    representativeId && !selectionError ? toMergeRequest(representativeId, absorbedIds) : null;
  const currentKey = mergePreviewKey(currentRequest);

  const previewMutation = useMutation({ mutationFn: previewMerge });
  const executeMutation = useMutation({ mutationFn: executeMerge });

  const runPreview = () =>
    singleFlight(async () => {
      if (previewMutation.isPending || !currentRequest || !currentKey) return;
      setError(null);
      try {
        const data = await previewMutation.mutateAsync(currentRequest);
        setPreview({ key: currentKey, request: currentRequest, result: data });
      } catch (caught) {
        setPreview(null);
        setError(describeMergeError(caught));
      }
    });

  const runExecute = () =>
    singleFlight(async () => {
      if (
        executeMutation.isPending ||
        !preview ||
        !canExecuteMerge({ previewedKey: preview.key, currentKey })
      )
        return;
      setError(null);
      try {
        // 미리보기 결과 값은 싣지 않고, 미리보기한 입력 그대로만 보냅니다.
        const data = await executeMutation.mutateAsync(preview.request);
        preview.request.absorbedIds.forEach((id) => {
          queryClient.removeQueries({ queryKey: apartmentKeys.detail(id) });
          queryClient.removeQueries({ queryKey: apartmentKeys.mergeHistory(id) });
        });
        void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });
        setResult(data);
      } catch (caught) {
        if (shouldClearPreviewAfterExecuteError(caught)) setPreview(null);
        setError(describeMergeError(caught));
      }
    });

  const applyCandidate = (candidate: MergeCandidate) => {
    const suggestion = suggestFromCandidate(candidate);
    setRepresentativeId(suggestion.representativeId);
    setAbsorbedIds(suggestion.absorbedIds.length > 0 ? suggestion.absorbedIds : [null]);
    setPreview(null);
    setError(null);
  };

  const reset = () => {
    setResult(null);
    setPreview(null);
    setRepresentativeId(null);
    setAbsorbedIds([null]);
    setError(null);
  };

  const header = (
    <PageHeader
      title="분할 단지 병합"
      description="같은 단지가 K-apt에 여러 단지코드로 나뉘어 있을 때 하나로 합쳐요. 흡수된 단지의 참조는 대표 단지로 옮겨지고, 흡수된 단지는 지워져요."
      extra={
        <Button icon={<ArrowLeftOutlined />} onClick={() => navigate('/apartments')}>
          목록으로
        </Button>
      }
    />
  );

  if (result) {
    return (
      <>
        {header}
        <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
          <Result
            status="success"
            title={`병합했어요 (이력 #${result.mergeHistoryId})`}
            subTitle={`대표 #${result.representativeId}로 ${preview?.request.absorbedIds.map((id) => `#${id}`).join(', ') ?? ''}을(를) 합쳤어요.`}
            extra={[
              <Link key="rep" to={`/apartments/${result.representativeId}`}>
                <Button type="primary">대표 단지 상세</Button>
              </Link>,
              <Button key="again" onClick={reset}>
                다른 단지 병합
              </Button>,
            ]}
          />
          <ReferenceCountsTable moves={result.moves} deletions={result.deletions} />
        </Card>
      </>
    );
  }

  const stale = preview !== null && preview.key !== currentKey;

  return (
    <Flex vertical gap={16}>
      {header}

      <Card
        title="1. 병합 후보 찾기(선택)"
        variant="borderless"
        style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
      >
        <Flex vertical gap={12}>
          <Flex gap={12} align="center" wrap>
            <Select
              style={{ width: 200 }}
              placeholder="시군구 선택"
              allowClear
              showSearch={{ optionFilterProp: 'label' }}
              value={districtCode ?? undefined}
              options={SEOUL_DISTRICTS.map((district) => ({
                value: district.code,
                label: district.name,
              }))}
              onChange={(value?: string) => setDistrictCode(value ?? null)}
            />
            <Typography.Text style={{ color: BRAND.muted }}>
              같은 실거래 aptSeq가 여러 아파트에 나뉘어 붙은 묶음을 보여 줘요.
            </Typography.Text>
          </Flex>
          {districtCode !== null &&
            (candidates.isError ? (
              <QueryErrorResult
                error={candidates.error}
                onRetry={() => void candidates.refetch()}
              />
            ) : (
              <Table<MergeCandidate>
                size="small"
                rowKey="aptSeq"
                loading={candidates.isFetching}
                dataSource={candidates.data}
                pagination={{ pageSize: 10, hideOnSinglePage: true }}
                locale={{
                  emptyText: candidates.isLoading ? (
                    ' '
                  ) : (
                    <Empty description="병합 후보가 없어요" />
                  ),
                }}
                columns={[
                  { title: 'aptSeq', dataIndex: 'aptSeq', width: 140 },
                  {
                    title: '아파트(거래 수)',
                    dataIndex: 'apartments',
                    render: (apartments: MergeCandidate['apartments']) => (
                      <Flex vertical gap={2}>
                        {apartments.map((apartment) => (
                          <span key={apartment.id}>
                            <Link
                              to={`/apartments/${apartment.id}`}
                              target="_blank"
                              rel="noreferrer"
                            >
                              #{apartment.id}
                            </Link>{' '}
                            {apartment.name} ({formatNumber(apartment.transactionCount)}건)
                          </span>
                        ))}
                      </Flex>
                    ),
                  },
                  {
                    title: '',
                    width: 170,
                    render: (_, candidate) => (
                      <Button size="small" onClick={() => applyCandidate(candidate)}>
                        이 묶음으로 병합 준비
                      </Button>
                    ),
                  },
                ]}
              />
            ))}
        </Flex>
      </Card>

      <Card
        title="2. 대표·흡수 아파트 고르기"
        variant="borderless"
        style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
      >
        <Flex vertical gap={12}>
          <Typography.Text strong>대표 아파트(남는 단지, K-apt)</Typography.Text>
          <ApartmentSearchSelect
            source="KAPT"
            value={representativeId}
            excludeIds={absorbedIds.filter((id): id is number => typeof id === 'number')}
            onChange={(id) => setRepresentativeId(id)}
            placeholder="K-apt 단지 검색"
          />
          <Typography.Text strong>
            흡수할 아파트(지워지는 단지, K-apt, 1~{MAX_ABSORBED}개)
          </Typography.Text>
          {absorbedIds.map((id, index) => (
            <Flex key={index} gap={8} align="center">
              <div style={{ flex: 1 }}>
                <ApartmentSearchSelect
                  source="KAPT"
                  value={id}
                  excludeIds={[
                    representativeId,
                    ...absorbedIds.filter((_, other) => other !== index),
                  ].filter((value): value is number => typeof value === 'number')}
                  onChange={(next) =>
                    setAbsorbedIds((previous) =>
                      previous.map((value, other) => (other === index ? next : value)),
                    )
                  }
                  placeholder="K-apt 단지 검색"
                />
              </div>
              <Button
                icon={<DeleteOutlined />}
                disabled={absorbedIds.length === 1}
                onClick={() =>
                  setAbsorbedIds((previous) => previous.filter((_, other) => other !== index))
                }
                aria-label="흡수 대상 빼기"
              />
            </Flex>
          ))}
          <Button
            icon={<PlusOutlined />}
            disabled={absorbedIds.length >= MAX_ABSORBED}
            onClick={() => setAbsorbedIds((previous) => [...previous, null])}
            style={{ alignSelf: 'flex-start' }}
          >
            흡수 대상 추가
          </Button>
          <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
            수동 등록 단지는 병합으로 흡수할 수 없어요. 수동 단지 상세의 “삭제·이관”을 이용해
            주세요.
          </Typography.Text>

          {selectedIds.length > 0 && (
            <SelectedTable
              representativeId={representativeId}
              details={selectedDetails.map((query, index) => ({
                id: selectedIds[index],
                data: query.data,
                error: query.error,
              }))}
            />
          )}

          <Flex gap={12} align="center">
            <Button
              type="primary"
              onClick={() => void runPreview()}
              loading={previewMutation.isPending}
              disabled={Boolean(selectionError)}
            >
              미리보기
            </Button>
            {selectionError && (
              <Typography.Text style={{ color: BRAND.muted }}>{selectionError}</Typography.Text>
            )}
          </Flex>
        </Flex>
      </Card>

      {error && (
        <Alert
          type="error"
          showIcon
          title={error.message}
          description={
            error.manualApartmentIds.length > 0 ? (
              <Flex gap={8} wrap>
                {error.manualApartmentIds.map((id) => (
                  <Link key={id} to={`/apartments/${id}/transfer`}>
                    #{id} 삭제·이관 화면으로
                  </Link>
                ))}
              </Flex>
            ) : undefined
          }
        />
      )}

      {preview && (
        <ImpactPreviewPanel
          key={preview.key}
          title="3. 미리보기 결과 확인"
          warnings={preview.result.warnings}
          warningLabels={MERGE_WARNING_LABELS}
          acknowledgeLabel="되돌릴 수 없는 작업임을 확인했어요(흡수된 단지는 지워져요)"
          confirmLabel="병합 실행"
          onConfirm={() => void runExecute()}
          confirming={executeMutation.isPending}
          disabled={stale}
          disabledReason="입력이 바뀌었어요. 다시 미리보기해 주세요."
        >
          <Descriptions
            size="small"
            bordered
            column={{ xs: 1, md: 2 }}
            items={[
              { key: 'rep', label: '대표', children: `#${preview.request.representativeId}` },
              {
                key: 'absorbed',
                label: '흡수',
                children: preview.request.absorbedIds.map((id) => `#${id}`).join(', '),
              },
              {
                key: 'household',
                label: '병합 후 세대수',
                children: formatNumber(preview.result.mergedHouseholdCount),
              },
              {
                key: 'parking',
                label: '병합 후 주차 대수',
                children: formatNumber(preview.result.mergedParkingSpaceCount),
              },
            ]}
          />
          <ReferenceCountsTable moves={preview.result.moves} deletions={preview.result.deletions} />
        </ImpactPreviewPanel>
      )}
    </Flex>
  );
}

function SelectedTable({
  representativeId,
  details,
}: {
  representativeId: number | null;
  details: { id: number; data: AdminApartmentDetail | undefined; error: unknown }[];
}) {
  return (
    <Table
      size="small"
      rowKey="id"
      pagination={false}
      dataSource={details}
      columns={[
        {
          title: '역할',
          width: 70,
          render: (_, row) => (row.id === representativeId ? '대표' : '흡수'),
        },
        {
          title: '아파트',
          render: (_, row) =>
            row.data ? (
              <Flex align="center" gap={6}>
                <Link to={`/apartments/${row.id}`} target="_blank" rel="noreferrer">
                  #{row.id} {row.data.name}
                </Link>
                <ApartmentSourceTag source={row.data.source} />
              </Flex>
            ) : row.error ? (
              <Typography.Text style={{ color: BRAND.error }}>
                #{row.id}{' '}
                {describeQueryError(row.error, { APARTMENT_NOT_FOUND: '찾을 수 없는 단지' })}
              </Typography.Text>
            ) : (
              `#${row.id}`
            ),
        },
        { title: '단지코드', render: (_, row) => row.data?.complexCode ?? EMPTY_LABEL },
        { title: '시군구', render: (_, row) => row.data?.districtName ?? EMPTY_LABEL },
        {
          title: '세대수',
          render: (_, row) => (row.data ? formatNumber(row.data.householdCount) : EMPTY_LABEL),
        },
        {
          title: '주차',
          render: (_, row) => (row.data ? formatNumber(row.data.parkingSpaceCount) : EMPTY_LABEL),
        },
      ]}
    />
  );
}
