import { ArrowLeftOutlined, UndoOutlined } from '@ant-design/icons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Empty, Flex, Input, Modal, Result, Switch, Table, Typography } from 'antd';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';

import { apartmentKeys } from '@/api/apartments';
import { hasErrorCode } from '@/api/apiErrors';
import {
  deleteExclusion,
  exclusionKeys,
  getExclusions,
  type ExclusionDeleteResult,
  type ExclusionItem,
} from '@/api/exclusions';
import { BRAND } from '@/brand';
import { PageHeader } from '@/components/PageHeader';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { formatActor } from '@/pages/transactions/matches/linkReview';
import { ToneTag } from '@/pages/transactions/matches/LinkTags';
import { EMPTY_LABEL, formatDateTime, formatNumber } from '@/utils/format';

import {
  EXCLUSION_COPY,
  errorCountCopy,
  releaseConfirmCopy,
  releaseResultCopy,
  releaseTitle,
} from './copy';
import { exclusionScopeLabel, exclusionsForAptSeq, releaseOutcome } from './exclusionForm';
import { REPROCESS_STATUS_LABELS, labelOf } from './labels';
import { describeUnmatchedError } from './unmatchedErrors';
import {
  exclusionListUrl,
  listUrl,
  parseExclusionParams,
  workspaceUrl,
  type ExclusionListState,
} from './unmatchedFilters';

/** 거래 제외 gapKey(dedup_key `aptSeq|…`) 또는 단지 제외 aptSeq → 작업 화면 aptSeq. RAW: 키는 null */
function aptSeqOf(item: ExclusionItem): string | null {
  if (item.scope === 'COMPLEX') return item.aptSeq?.trim() || null;
  const key = item.gapKey ?? '';
  if (key.startsWith('RAW:')) return null;
  const head = key.split('|')[0]?.trim();
  return head && head.length <= 20 ? head : null;
}

/**
 * 제외 규칙 목록·해제(2026-10-27 결정 3-1·3-3). aptSeq 거르기는 화면에서 합니다(API 필터 없음).
 * 해제는 확인 창만 두고 사유를 받지 않습니다(해제 API 에 본문이 없음).
 */
export function ExclusionListPage() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const state = parseExclusionParams(searchParams.toString());
  const [aptSeqInput, setAptSeqInput] = useState(state.aptSeq ?? '');
  const [releasing, setReleasing] = useState<ExclusionItem | null>(null);

  useEffect(() => setAptSeqInput(state.aptSeq ?? ''), [state.aptSeq]);

  const query = useQuery({
    queryKey: exclusionKeys.list(state.includeDeleted),
    queryFn: () => getExclusions({ includeDeleted: state.includeDeleted }),
  });
  const items = query.data
    ? state.aptSeq
      ? exclusionsForAptSeq(query.data, state.aptSeq)
      : query.data
    : undefined;

  const go = (next: ExclusionListState) => {
    const url = exclusionListUrl(next);
    const index = url.indexOf('?');
    setSearchParams(new URLSearchParams(index < 0 ? '' : url.slice(index + 1)));
  };

  return (
    <>
      <PageHeader
        title={EXCLUSION_COPY.listTitle}
        description={EXCLUSION_COPY.listDescription}
        extra={
          <Flex gap={8} style={{ flexShrink: 0 }}>
            {state.aptSeq && (
              <Button onClick={() => navigate(workspaceUrl({}, state.aptSeq as string))}>
                {state.aptSeq} 작업 화면
              </Button>
            )}
            <Button icon={<ArrowLeftOutlined />} onClick={() => navigate(listUrl())}>
              미매칭 목록으로
            </Button>
          </Flex>
        }
      />

      <Flex vertical gap={16}>
        <Flex gap={16} wrap align="center">
          <Input.Search
            style={{ width: 260 }}
            value={aptSeqInput}
            maxLength={20}
            allowClear
            placeholder={EXCLUSION_COPY.aptSeqFilter}
            onChange={(event) => setAptSeqInput(event.target.value)}
            onSearch={(value) => go({ ...state, aptSeq: value.trim() || undefined })}
            enterButton="거르기"
          />
          <Flex gap={8} align="center">
            <Switch
              checked={state.includeDeleted}
              onChange={(checked) => go({ ...state, includeDeleted: checked })}
            />
            <Typography.Text>{EXCLUSION_COPY.includeDeleted}</Typography.Text>
          </Flex>
        </Flex>
        {state.aptSeq && (
          <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
            {EXCLUSION_COPY.rawNote}
          </Typography.Text>
        )}

        {query.isError && !query.data ? (
          <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
        ) : (
          <Table<ExclusionItem>
            size="middle"
            rowKey="id"
            loading={query.isFetching}
            dataSource={items}
            scroll={{ x: 1300 }}
            pagination={{ pageSize: 50, showSizeChanger: false, hideOnSinglePage: true }}
            locale={{
              emptyText: query.isLoading ? ' ' : <Empty description={EXCLUSION_COPY.listEmpty} />,
            }}
            columns={[
              { title: '규칙', dataIndex: 'id', width: 70, render: (id: number) => `#${id}` },
              {
                title: '범위',
                width: 300,
                render: (_, item) => {
                  const seq = aptSeqOf(item);
                  return (
                    <Flex vertical gap={2}>
                      <Typography.Text style={{ wordBreak: 'break-all' }}>
                        {exclusionScopeLabel(item)}
                      </Typography.Text>
                      {seq && <Link to={workspaceUrl({}, seq)}>작업 화면</Link>}
                    </Flex>
                  );
                },
              },
              { title: '사유', dataIndex: 'reason' },
              {
                title: '만든 관리자 · 시각',
                width: 200,
                render: (_, item) => (
                  <>
                    <div>{formatActor(item.createdBy)}</div>
                    <div style={{ fontSize: 12, color: BRAND.muted }}>
                      {formatDateTime(item.createdAt)}
                    </div>
                  </>
                ),
              },
              {
                title: '지금 제외된 결손',
                dataIndex: 'ignoredGaps',
                width: 120,
                align: 'right',
                render: (value: number) => formatNumber(value),
              },
              {
                title: '해제',
                width: 200,
                render: (_, item) =>
                  item.deletedAt ? (
                    <>
                      <ToneTag tone="neutral">해제됨</ToneTag>
                      <div>{formatActor(item.deletedBy)}</div>
                      <div style={{ fontSize: 12, color: BRAND.muted }}>
                        {formatDateTime(item.deletedAt)}
                      </div>
                    </>
                  ) : (
                    EMPTY_LABEL
                  ),
              },
              {
                title: '',
                width: 90,
                fixed: 'right',
                render: (_, item) =>
                  item.deletedAt ? null : (
                    <Button size="small" icon={<UndoOutlined />} onClick={() => setReleasing(item)}>
                      {EXCLUSION_COPY.release}
                    </Button>
                  ),
              },
            ]}
          />
        )}
      </Flex>

      <ReleaseModal item={releasing} onClose={() => setReleasing(null)} />
    </>
  );
}

const RELEASE_RESULT_STATUS = { already: 'info', success: 'success', warning: 'warning' } as const;

/** 해제 확인 창(사유 입력 없음) → DELETE → 결과(되돌림·원문으로 다시 만듦·재처리) */
function ReleaseModal({ item, onClose }: { item: ExclusionItem | null; onClose: () => void }) {
  const queryClient = useQueryClient();
  const singleFlight = useSingleFlight();
  const [result, setResult] = useState<ExclusionDeleteResult | null>(null);
  const [error, setError] = useState<string | null>(null);
  const mutation = useMutation({ mutationFn: (id: number) => deleteExclusion(id) });

  const close = () => {
    if (mutation.isPending) return;
    setResult(null);
    setError(null);
    onClose();
  };

  const confirm = () =>
    singleFlight(async () => {
      if (!item || mutation.isPending) return;
      setError(null);
      try {
        const deleted = await mutation.mutateAsync(item.id);
        setResult(deleted);
        void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });
      } catch (caught) {
        if (hasErrorCode(caught, 'EXCLUSION_NOT_FOUND'))
          void queryClient.invalidateQueries({ queryKey: exclusionKeys.all });
        setError(describeUnmatchedError(caught));
      }
    });

  return (
    <Modal
      open={item !== null}
      title={EXCLUSION_COPY.releaseTitle}
      onCancel={close}
      destroyOnHidden
      mask={{ closable: !mutation.isPending }}
      footer={
        result ? (
          <Button type="primary" onClick={close}>
            닫기
          </Button>
        ) : (
          <Flex justify="flex-end" gap={8}>
            <Button disabled={mutation.isPending} onClick={close}>
              취소
            </Button>
            <Button
              type="primary"
              loading={mutation.isPending}
              disabled={mutation.isPending}
              onClick={() => void confirm()}
            >
              {EXCLUSION_COPY.release}
            </Button>
          </Flex>
        )
      }
    >
      {item && !result && (
        <Flex vertical gap={12}>
          <Typography.Text>
            #{item.id} · {exclusionScopeLabel(item)}
          </Typography.Text>
          <Typography.Text style={{ color: BRAND.label }}>
            {releaseConfirmCopy(item.ignoredGaps)}
          </Typography.Text>
          {error && <Alert type="error" showIcon title={error} />}
        </Flex>
      )}
      {result && (
        <Result
          status={RELEASE_RESULT_STATUS[releaseOutcome(result)]}
          title={
            result.status === 'ALREADY_DELETED'
              ? EXCLUSION_COPY.releaseAlready
              : releaseTitle(result.exclusionId, result.reprocess)
          }
          subTitle={
            result.status === 'ALREADY_DELETED'
              ? undefined
              : `${releaseResultCopy({
                  reopenedGaps: result.reopenedGaps,
                  recreatedFromSource: result.recreatedFromSource,
                  targeted: result.reprocess.targeted,
                  resolved: result.reprocess.resolved,
                  stillFailed: result.reprocess.stillFailed,
                })} · 재처리 ${labelOf(REPROCESS_STATUS_LABELS, result.reprocess.status)}${
                  // 제목이 오류 건수를 이미 말하는 경우(FAILED·여전히 실패 0)는 빼고 덧붙입니다
                  result.reprocess.failedWithError > 0 &&
                  result.reprocess.status !== 'FAILED' &&
                  result.reprocess.stillFailed > 0
                    ? ` · ${errorCountCopy(result.reprocess.failedWithError)}`
                    : ''
                }`
          }
        />
      )}
    </Modal>
  );
}
