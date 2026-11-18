import { ArrowLeftOutlined } from '@ant-design/icons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  Button,
  Card,
  Checkbox,
  Descriptions,
  Flex,
  Input,
  Result,
  Skeleton,
  Table,
  Tag,
  Typography,
} from 'antd';
import { useState, type ReactNode } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';

import {
  executeTransfer,
  previewTransfer,
  type TransferPreview,
  type TransferRelinkResult,
  type TransferRelinkStep,
  type TransferRequest,
  type TransferResult,
} from '@/api/apartmentTransfer';
import { apartmentKeys, getApartment, type AdminApartmentDetail } from '@/api/apartments';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { ApartmentSearchSelect } from '@/components/apartment/ApartmentSearchSelect';
import { ApartmentSourceTag } from '@/components/apartment/ApartmentSourceTag';
import { ReferenceCountsTable } from '@/components/apartment/ReferenceCountsTable';
import { TRANSFER_WARNING_LABELS } from '@/components/apartment/referenceTables';
import { ImpactPreviewPanel } from '@/components/ImpactPreviewPanel';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { NotFoundPage } from '@/pages/NotFoundPage';
import { EMPTY_LABEL, formatNumber } from '@/utils/format';

import { parseApartmentId } from './apartmentForm';
import { DETAIL_COPY } from './copy';
import {
  OTHER_MOVED_WARNING,
  RELINK_OPERATION_LABELS,
  TRANSFER_BLOCK_COPY,
  TRANSFER_INCOMPLETE_COPY,
  TRANSFER_REASON_MAX,
  classifyTransferResult,
  describeTransferError,
  relinkScopeLabel,
  requiresOtherMovedAck,
  toTransferRequest,
  transferExecuteBlock,
  transferPreviewKey,
  validateTransferInput,
} from './transferResult';

/** 수동 단지 삭제·이관: 대상(같은 시군구, 자기 제외)·사유 → 미리보기 → 확인 → 실행 → 완료/미완료 분기 */
export function ApartmentTransferPage() {
  const { id: idParam } = useParams();
  const id = parseApartmentId(idParam);
  if (id === null) return <NotFoundPage />;
  return <ApartmentTransfer key={id} id={id} />;
}

interface PreviewState {
  key: string;
  request: TransferRequest;
  result: TransferPreview;
}

interface Outcome {
  manual: AdminApartmentDetail;
  result: TransferResult;
}

function ApartmentTransfer({ id }: { id: number }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const singleFlight = useSingleFlight();
  const [outcome, setOutcome] = useState<Outcome | null>(null);
  const [targetId, setTargetId] = useState<number | null>(null);
  const [reason, setReason] = useState('');
  const [preview, setPreview] = useState<PreviewState | null>(null);
  const [otherMovedAck, setOtherMovedAck] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const succeeded = outcome !== null && classifyTransferResult(outcome.result) === 'SUCCEEDED';
  const query = useQuery({
    queryKey: apartmentKeys.detail(id),
    queryFn: () => getApartment(id),
    enabled: !succeeded,
  });
  const previewMutation = useMutation({
    mutationFn: (request: TransferRequest) => previewTransfer(id, request),
  });
  const executeMutation = useMutation({
    mutationFn: (request: TransferRequest) => executeTransfer(id, request),
  });

  const back = (
    <Button
      icon={<ArrowLeftOutlined />}
      onClick={() => navigate(succeeded ? '/apartments' : `/apartments/${id}`)}
    >
      {succeeded ? '목록으로' : '상세로'}
    </Button>
  );
  const title = '수동 단지 삭제·이관';

  if (outcome) {
    return (
      <>
        <PageHeader
          title={title}
          description={`#${outcome.manual.id} ${outcome.manual.name}`}
          extra={back}
        />
        <OutcomeView
          outcome={outcome}
          onRepreview={() => {
            const request = preview?.request;
            setOutcome(null);
            setPreview(null);
            setOtherMovedAck(false);
            if (request) void runPreview(request);
          }}
        />
      </>
    );
  }

  if (query.isLoading) {
    return (
      <>
        <PageHeader title={title} extra={back} />
        <Skeleton active />
      </>
    );
  }
  if (query.isError || !query.data) {
    return (
      <>
        <PageHeader title={title} extra={back} />
        <QueryErrorResult
          error={query.error}
          onRetry={() => void query.refetch()}
          notFoundTitle={DETAIL_COPY.notFoundTitle}
          notFoundDescription={DETAIL_COPY.notFoundDescription}
          notFoundExtra={
            <Link to="/apartments">
              <Button type="primary">목록으로</Button>
            </Link>
          }
        />
      </>
    );
  }

  const manual = query.data;
  if (manual.source !== 'MANUAL') {
    return (
      <>
        <PageHeader title={title} extra={back} />
        <Result
          status="info"
          title="K-apt 단지는 삭제·이관할 수 없어요"
          subTitle="K-apt 단지끼리 나뉜 경우는 분할 단지 병합으로 정리해 주세요."
          extra={
            <Link to={`/apartments/merge?representativeId=${id}`}>
              <Button type="primary">분할 단지 병합</Button>
            </Link>
          }
        />
      </>
    );
  }

  const inputError = validateTransferInput(id, targetId, reason);
  const currentRequest = !inputError && targetId ? toTransferRequest(targetId, reason) : null;
  const currentKey = transferPreviewKey(currentRequest);
  const block = transferExecuteBlock({
    preview: preview?.result ?? null,
    previewedKey: preview?.key ?? null,
    currentKey,
    otherMovedAcknowledged: otherMovedAck,
  });

  async function runPreview(request: TransferRequest) {
    await singleFlight(async () => {
      if (previewMutation.isPending) return;
      setError(null);
      try {
        const result = await previewMutation.mutateAsync(request);
        setPreview({ key: transferPreviewKey(request)!, request, result });
        setOtherMovedAck(false);
      } catch (caught) {
        setPreview(null);
        setError(describeTransferError(caught));
      }
    });
  }

  const runExecute = () =>
    singleFlight(async () => {
      if (executeMutation.isPending || !preview || block !== null) return;
      setError(null);
      try {
        // 미리보기한 입력 그대로만 보냅니다(서버가 다시 계산).
        const result = await executeMutation.mutateAsync(preview.request);
        if (classifyTransferResult(result) === 'SUCCEEDED') {
          queryClient.removeQueries({ queryKey: apartmentKeys.detail(id) });
          queryClient.removeQueries({ queryKey: apartmentKeys.mergeHistory(id) });
        }
        void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });
        setOutcome({ manual, result });
      } catch (caught) {
        setError(describeTransferError(caught));
      }
    });

  return (
    <Flex vertical gap={16}>
      <PageHeader
        title={title}
        description="수동 단지에 붙은 거래·참조를 같은 시군구의 다른 아파트로 옮기고, 모두 옮겨지면 수동 단지를 지워요."
        extra={back}
      />
      <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
        <Descriptions
          title="이관할 수동 단지"
          size="small"
          bordered
          column={{ xs: 1, md: 2 }}
          items={[
            {
              key: 'name',
              label: '단지',
              children: (
                <Flex align="center" gap={6}>
                  <Link to={`/apartments/${id}`}>
                    #{id} {manual.name}
                  </Link>
                  <ApartmentSourceTag source={manual.source} />
                </Flex>
              ),
            },
            { key: 'code', label: '단지코드', children: manual.complexCode },
            { key: 'address', label: '주소', children: manual.address ?? EMPTY_LABEL },
            {
              key: 'district',
              label: '시군구',
              children: `${manual.districtName ?? EMPTY_LABEL} (${manual.districtCode ?? '?'})`,
            },
          ]}
        />
      </Card>

      <Card
        title="1. 대상·사유"
        variant="borderless"
        style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
      >
        <Flex vertical gap={12}>
          <Typography.Text strong>이관 대상 아파트(같은 시군구)</Typography.Text>
          <ApartmentSearchSelect
            value={targetId}
            districtCode={manual.districtCode}
            excludeIds={[id]}
            onChange={(next) => setTargetId(next)}
            placeholder={`${manual.districtName ?? '같은 시군구'} 아파트 검색`}
          />
          <Typography.Text strong>이관 사유</Typography.Text>
          <Input.TextArea
            value={reason}
            onChange={(event) => setReason(event.target.value)}
            maxLength={TRANSFER_REASON_MAX}
            showCount
            rows={3}
            placeholder="예: K-apt에 등재된 같은 단지(#2107)로 정리합니다."
          />
          <Flex gap={12} align="center">
            <Button
              type="primary"
              loading={previewMutation.isPending}
              disabled={!currentRequest}
              onClick={() => currentRequest && void runPreview(currentRequest)}
            >
              미리보기
            </Button>
            {inputError && (
              <Typography.Text style={{ color: BRAND.muted }}>{inputError}</Typography.Text>
            )}
          </Flex>
        </Flex>
      </Card>

      {error && <Alert type="error" showIcon title={error} />}

      {preview && (
        <ImpactPreviewPanel
          key={preview.key}
          title="2. 미리보기 결과 확인"
          warnings={preview.result.warnings}
          warningLabels={TRANSFER_WARNING_LABELS}
          emphasize={[OTHER_MOVED_WARNING]}
          acknowledgeLabel="되돌릴 수 없는 작업임을 확인했어요(모두 옮겨지면 수동 단지가 지워져요)"
          confirmLabel="삭제·이관 실행"
          onConfirm={() => void runExecute()}
          confirming={executeMutation.isPending}
          disabled={block !== null}
          disabledReason={block ? TRANSFER_BLOCK_COPY[block] : undefined}
        >
          <PreviewBody preview={preview.result} />
          {preview.result.ingestRunning && (
            <Alert type="warning" showIcon title={TRANSFER_BLOCK_COPY.INGEST_RUNNING} />
          )}
          {requiresOtherMovedAck(preview.result) && (
            <Checkbox
              checked={otherMovedAck}
              onChange={(event) => setOtherMovedAck(event.target.checked)}
            >
              <Typography.Text strong style={{ color: BRAND.error }}>
                다른 아파트에 붙어 있던 거래도 대상 아파트로 옮겨지는 것을 확인했어요
              </Typography.Text>
            </Checkbox>
          )}
        </ImpactPreviewPanel>
      )}
    </Flex>
  );
}

function PreviewBody({ preview }: { preview: TransferPreview }) {
  return (
    <Flex vertical gap={12}>
      <Descriptions
        size="small"
        bordered
        column={{ xs: 1, md: 3 }}
        items={[
          {
            key: 'target',
            label: '대상',
            children: (
              <Link
                to={`/apartments/${preview.targetApartmentId}`}
                target="_blank"
                rel="noreferrer"
              >
                #{preview.targetApartmentId}
              </Link>
            ),
          },
          {
            key: 'count',
            label: '옮길 거래',
            children: `${formatNumber(preview.transactionCount)}건`,
          },
          {
            key: 'noSeq',
            label: 'aptSeq 없는 거래',
            children: `${formatNumber(preview.transactionsWithoutAptSeq)}건`,
          },
        ]}
      />
      {preview.transactionsByAptSeq.length > 0 && (
        <Table
          size="small"
          rowKey="aptSeq"
          pagination={false}
          title={() => 'aptSeq별 거래 수'}
          dataSource={preview.transactionsByAptSeq}
          columns={[
            { title: 'aptSeq', dataIndex: 'aptSeq' },
            {
              title: '거래 수',
              dataIndex: 'count',
              align: 'right',
              render: (value: number) => formatNumber(value),
            },
          ]}
        />
      )}
      <RelinkStepTable steps={preview.relinks} />
      <ReferenceCountsTable moves={preview.moves} deletions={preview.deletions} />
    </Flex>
  );
}

function RelinkStepTable({ steps }: { steps: TransferRelinkStep[] }) {
  return (
    <Table<TransferRelinkStep>
      size="small"
      rowKey={(step) => `${step.aptSeq}|${step.aptDong}`}
      pagination={false}
      title={() => '매칭 규칙·재연결 단계'}
      locale={{ emptyText: '재연결할 단계가 없어요' }}
      dataSource={steps}
      scroll={{ x: 900 }}
      columns={[
        { title: 'aptSeq', dataIndex: 'aptSeq' },
        { title: '범위', dataIndex: 'aptDong', render: (value: string) => relinkScopeLabel(value) },
        {
          title: '작업',
          dataIndex: 'operation',
          render: (value: TransferRelinkStep['operation']) => (
            <Tag>{RELINK_OPERATION_LABELS[value] ?? value}</Tag>
          ),
        },
        {
          title: '규칙 id',
          dataIndex: 'ruleId',
          render: (value: number | null) => (value === null ? '새 규칙' : `#${value}`),
        },
        { title: '대상 거래', dataIndex: 'targetTransactions', align: 'right' },
        {
          title: '변경',
          dataIndex: 'changes',
          render: (changes: TransferRelinkStep['changes']) =>
            changes.length === 0
              ? EMPTY_LABEL
              : changes.map((change) => (
                  <div key={`${change.fromApartmentId}-${change.toApartmentId}`}>
                    #{change.fromApartmentId} → #{change.toApartmentId} {formatNumber(change.count)}
                    건
                  </div>
                )),
        },
        { title: '그대로', dataIndex: 'unchangedCount', align: 'right' },
        { title: '떼어냄', dataIndex: 'detachCount', align: 'right' },
        { title: '복구 가능', dataIndex: 'pendingRecoverable', align: 'right' },
        { title: '원문 없음', dataIndex: 'skippedNoSource', align: 'right' },
      ]}
    />
  );
}

function OutcomeView({ outcome, onRepreview }: { outcome: Outcome; onRepreview: () => void }) {
  const { result, manual } = outcome;
  const succeeded = classifyTransferResult(result) === 'SUCCEEDED';
  const extra: ReactNode[] = succeeded
    ? [
        <Link key="target" to={`/apartments/${result.targetApartmentId}`}>
          <Button type="primary">대상 단지 #{result.targetApartmentId} 상세</Button>
        </Link>,
      ]
    : [
        <Button key="again" type="primary" onClick={onRepreview}>
          이관 다시 미리보기
        </Button>,
        <Link key="manual" to={`/apartments/${manual.id}`}>
          <Button>수동 단지 상세</Button>
        </Link>,
        <Link key="matches" to="/transactions/matches">
          <Button>매칭 검수·재연결 화면</Button>
        </Link>,
      ];
  return (
    <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
      <Result
        status={succeeded ? 'success' : 'warning'}
        title={
          succeeded
            ? `이관했어요${result.transferHistoryId !== null ? ` (이력 #${result.transferHistoryId})` : ''}. 수동 단지 #${manual.id}를 지웠어요`
            : TRANSFER_INCOMPLETE_COPY.title
        }
        subTitle={
          succeeded
            ? `거래·참조를 #${result.targetApartmentId}로 옮겼어요.`
            : `${TRANSFER_INCOMPLETE_COPY.description} (상태 ${result.status}${result.transferHistoryId !== null ? `, 이관 이력 #${result.transferHistoryId}` : ''})`
        }
        extra={extra}
      />
      <Flex vertical gap={12}>
        <Table<TransferRelinkResult>
          size="small"
          rowKey={(step) => `${step.aptSeq}|${step.aptDong}|${step.relinkHistoryId}`}
          pagination={false}
          title={() => '재연결 단계별 결과'}
          locale={{ emptyText: '재연결 단계가 없었어요' }}
          dataSource={result.relinks}
          scroll={{ x: 800 }}
          columns={[
            { title: 'aptSeq', dataIndex: 'aptSeq' },
            {
              title: '범위',
              dataIndex: 'aptDong',
              render: (value: string) => relinkScopeLabel(value),
            },
            {
              title: '작업',
              dataIndex: 'operation',
              render: (value: TransferRelinkResult['operation']) =>
                RELINK_OPERATION_LABELS[value] ?? value,
            },
            {
              title: '재연결 이력 id',
              dataIndex: 'relinkHistoryId',
              render: (value: number) => (
                <Link to={`/transactions/matches/relinks/${value}`}>#{value}</Link>
              ),
            },
            {
              title: '상태',
              dataIndex: 'status',
              render: (value: string) => (
                <Tag
                  style={
                    value === 'SUCCEEDED'
                      ? undefined
                      : { color: BRAND.warning, background: BRAND.warningBackground }
                  }
                >
                  {value}
                </Tag>
              ),
            },
            { title: '재연결', render: (_, step) => formatNumber(step.counts.relinked) },
            { title: '그대로', render: (_, step) => formatNumber(step.counts.unchanged) },
            { title: '떼어냄', render: (_, step) => formatNumber(step.counts.detached) },
          ]}
        />
        {succeeded && <ReferenceCountsTable moves={result.moves} deletions={result.deletions} />}
      </Flex>
    </Card>
  );
}
