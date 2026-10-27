import { SwapOutlined } from '@ant-design/icons';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Flex, Form, Input, Modal, Result, Typography } from 'antd';
import { useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';

import { apartmentKeys } from '@/api/apartments';
import { hasErrorCode } from '@/api/apiErrors';
import {
  createExclusion,
  type ExclusionCreateRequest,
  type ExclusionCreateResult,
} from '@/api/exclusions';
import type { TransactionGap, TransactionGapGroup } from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { ImpactPreviewPanel } from '@/components/ImpactPreviewPanel';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { buildLinkListUrl } from '@/pages/transactions/matches/linkFilters';
import { EMPTY_LABEL } from '@/utils/format';

import {
  EXCLUSION_COPY,
  complexExclusionConfirm,
  exclusionCreatedCopy,
  exclusionExistsCopy,
  untouchedNotice,
} from './copy';
import {
  EXCLUSION_REASON_MAX,
  exclusionReasonError,
  exclusionTargetCount,
  toExclusionRequest,
} from './exclusionForm';
import { dealDateText, payloadText } from './gapPayload';
import { scopeLabel } from './labels';
import type { LinkScope } from './linkForm';
import { ScopeFields, scopeFieldError } from './ScopeFields';
import {
  describeUnmatchedError,
  exclusionExistingCount,
  relinkUrlFromError,
  toExclusionFieldErrors,
} from './unmatchedErrors';
import { exclusionListUrl } from './unmatchedFilters';

export type ExclusionTarget = { kind: 'TRANSACTION'; gap: TransactionGap } | { kind: 'COMPLEX' };

/**
 * 개별 거래 제외·단지/동 제외 확인창. 범위는 미선택으로 시작하고 사유는 필수(1~500자)입니다.
 * 409 저장 거래 있음: 거래 제외는 검수 화면 링크, 단지 제외는 227 재연결(범위만, 목표는 관리자가 고름).
 */
export function ExclusionModal({
  aptSeq,
  target,
  group,
  returnTo,
  onClose,
}: {
  /** 화면(URL) aptSeq. 단지 제외 본문·재연결·링크는 이 값을 씁니다(응답 묶음 aptSeq 가 아님) */
  aptSeq: string;
  target: ExclusionTarget | null;
  group: TransactionGapGroup;
  returnTo: string | null;
  onClose: () => void;
}) {
  return (
    <Modal
      open={target !== null}
      title={
        target?.kind === 'TRANSACTION'
          ? EXCLUSION_COPY.transactionTitle
          : EXCLUSION_COPY.complexTitle
      }
      onCancel={onClose}
      footer={null}
      width={640}
      destroyOnHidden
    >
      {target && (
        <ExclusionForm
          aptSeq={aptSeq}
          target={target}
          group={group}
          returnTo={returnTo}
          onClose={onClose}
        />
      )}
    </Modal>
  );
}

function ExclusionForm({
  aptSeq,
  target,
  group,
  returnTo,
  onClose,
}: {
  aptSeq: string;
  target: ExclusionTarget;
  group: TransactionGapGroup;
  returnTo: string | null;
  onClose: () => void;
}) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const singleFlight = useSingleFlight();
  const [scope, setScope] = useState<LinkScope | null>(null);
  const [reason, setReason] = useState('');
  const [touched, setTouched] = useState(false);
  const [scopeTouched, setScopeTouched] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<{ reason?: string; aptDong?: string }>({});
  const [relinkUrl, setRelinkUrl] = useState<string | null>(null);
  const [existingCount, setExistingCount] = useState<number | null>(null);
  const [transactionExisting, setTransactionExisting] = useState(false);
  const [result, setResult] = useState<ExclusionCreateResult | null>(null);
  const mutation = useMutation({
    mutationFn: (body: ExclusionCreateRequest) => createExclusion(body),
  });

  const input =
    target.kind === 'TRANSACTION'
      ? { kind: 'TRANSACTION' as const, gapId: target.gap.id, reason }
      : { kind: 'COMPLEX' as const, aptSeq, scope, reason };
  const built = toExclusionRequest(input);
  const reasonError =
    fieldErrors.reason ??
    (touched
      ? exclusionReasonError(reason) === 'required'
        ? EXCLUSION_COPY.reasonRequired
        : exclusionReasonError(reason) === 'tooLong'
          ? EXCLUSION_COPY.reasonTooLong
          : null
      : null);
  const count = target.kind === 'COMPLEX' ? exclusionTargetCount(group, scope) : null;

  const submit = () =>
    singleFlight(async () => {
      setTouched(true);
      if (mutation.isPending || !built.ok) return;
      setError(null);
      setFieldErrors({});
      setRelinkUrl(null);
      setTransactionExisting(false);
      try {
        const created = await mutation.mutateAsync(built.request);
        setResult(created);
        void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });
      } catch (caught) {
        if (hasErrorCode(caught, 'INGEST_GAP_NOT_FOUND'))
          void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });
        if (hasErrorCode(caught, 'EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED')) {
          void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });
          if (target.kind === 'TRANSACTION') {
            setTransactionExisting(true);
            setError(EXCLUSION_COPY.transactionExisting);
            return;
          }
          setExistingCount(exclusionExistingCount(caught));
          setRelinkUrl(relinkUrlFromError(caught, { aptSeq, scope }, returnTo));
        }
        const fields = toExclusionFieldErrors(caught);
        if (Object.keys(fields).length > 0) {
          setFieldErrors(fields);
          return;
        }
        // 실행 중 409 는 224 문구("아무것도 바뀌지 않았어요"), 입력 유지·자동 재시도 없음
        setError(describeUnmatchedError(caught));
      }
    });

  if (result) {
    return (
      <Result
        status={result.created ? 'success' : 'info'}
        title={
          result.created
            ? exclusionCreatedCopy(result.exclusionId, result.ignoredGaps)
            : exclusionExistsCopy(result.exclusionId, target.kind === 'TRANSACTION')
        }
        extra={
          <Flex gap={8} justify="center">
            <Link to={exclusionListUrl({ aptSeq })}>
              <Button>{EXCLUSION_COPY.listTitle}</Button>
            </Link>
            <Button type="primary" onClick={onClose}>
              닫기
            </Button>
          </Flex>
        }
      />
    );
  }

  const gap = target.kind === 'TRANSACTION' ? target.gap : null;
  return (
    <Flex vertical gap={16}>
      {gap && (
        <Typography.Text>
          결손 #{gap.id} · {dealDateText(gap.payload) ?? EMPTY_LABEL} ·{' '}
          {payloadText(gap.payload, 'aptDong') ?? '동 없음'} ·{' '}
          {payloadText(gap.payload, 'floor') ?? EMPTY_LABEL}층 ·{' '}
          {payloadText(gap.payload, 'excluUseAr') ?? EMPTY_LABEL}㎡ ·{' '}
          {payloadText(gap.payload, 'dealAmount') ?? EMPTY_LABEL}
        </Typography.Text>
      )}
      {target.kind === 'COMPLEX' && (
        <ScopeFields
          label="제외 범위"
          scope={scope}
          onChange={(next) => {
            setScope(next);
            setScopeTouched(true);
            setFieldErrors({});
          }}
          countsByDong={group.countsByDong}
          disabled={mutation.isPending}
          dongError={scopeFieldError(scope, fieldErrors.aptDong, touched || scopeTouched)}
        />
      )}
      <Form.Item
        label={EXCLUSION_COPY.reasonLabel}
        required
        validateStatus={reasonError ? 'error' : undefined}
        help={reasonError ?? undefined}
        style={{ marginBottom: 0 }}
      >
        <Input.TextArea
          value={reason}
          maxLength={EXCLUSION_REASON_MAX}
          showCount
          rows={2}
          disabled={mutation.isPending}
          placeholder={EXCLUSION_COPY.reasonPlaceholder}
          onChange={(event) => {
            setReason(event.target.value);
            setFieldErrors((current) => ({ ...current, reason: undefined }));
          }}
          onBlur={() => setTouched(true)}
        />
      </Form.Item>

      {error && (
        <Alert
          type="error"
          showIcon
          title={error}
          description={relinkUrl ? untouchedNotice(existingCount) : undefined}
          action={
            relinkUrl ? (
              <Button size="small" icon={<SwapOutlined />} onClick={() => navigate(relinkUrl)}>
                재연결 화면으로
              </Button>
            ) : transactionExisting ? (
              <Link to={buildLinkListUrl({ aptSeq })}>검수 화면</Link>
            ) : undefined
          }
        />
      )}

      <ImpactPreviewPanel
        title="제외 확인"
        acknowledgeLabel={EXCLUSION_COPY.acknowledge}
        confirmLabel={EXCLUSION_COPY.confirm}
        onConfirm={() => void submit()}
        confirming={mutation.isPending}
        disabled={!built.ok}
        disabledReason={
          !built.ok && built.field === 'scope'
            ? EXCLUSION_COPY.scopeRequired
            : !built.ok && built.field === 'reason'
              ? EXCLUSION_COPY.reasonRequired
              : undefined
        }
      >
        <Typography.Text style={{ color: BRAND.label }}>
          {target.kind === 'COMPLEX'
            ? scope !== null && count !== null
              ? complexExclusionConfirm(
                  scope.kind === 'COMPLEX' ? scopeLabel('') : scopeLabel(scope.aptDong),
                  count,
                )
              : EXCLUSION_COPY.common
            : EXCLUSION_COPY.common}
        </Typography.Text>
      </ImpactPreviewPanel>
    </Flex>
  );
}
