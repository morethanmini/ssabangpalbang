import { EyeOutlined, SwapOutlined } from '@ant-design/icons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Descriptions, Flex, Form, Skeleton, Typography } from 'antd';
import { useState, type ReactNode } from 'react';
import { Link, useNavigate } from 'react-router-dom';

import { apartmentKeys, getApartment } from '@/api/apartments';
import { INGEST_RUNNING_MESSAGE, hasErrorCode } from '@/api/apiErrors';
import {
  previewMatchRule,
  type MatchRuleItem,
  type MatchRulePreview,
  type MatchRuleRequest,
} from '@/api/matchRules';
import type { TransactionGapGroup } from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { ImpactPreviewPanel } from '@/components/ImpactPreviewPanel';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { buildRelinkUrl } from '@/pages/transactions/matches/relinkLink';
import { formatNumber } from '@/utils/format';

import {
  LINK_COPY,
  WORKSPACE_COPY,
  existingAffectedCopy,
  otherRuleCopy,
  previewCountsText,
  sameRuleCopy,
  untouchedNotice,
} from './copy';
import {
  applyBlock,
  applyGate,
  findScopeRule,
  isZeroComplexPreview,
  matchRulePreviewKey,
  ruleRelinkPrefill,
  scopeAptDong,
  toMatchRuleRequest,
  type LinkScope,
} from './linkForm';
import { LoadFailedAlert, SectionCard } from './parts';
import { ScopeFields, scopeFieldError } from './ScopeFields';
import { describeUnmatchedError, toLinkFieldErrors } from './unmatchedErrors';
import type { ApplyStatus } from './useMatchRuleApply';

interface PreviewState {
  seq: number;
  key: string;
  request: MatchRuleRequest;
  result: MatchRulePreview;
}

export interface RulesQueryState {
  data: MatchRuleItem[] | undefined;
  isError: boolean;
  isLoading: boolean;
  error: unknown;
  refetch: () => void;
}

/**
 * 연결 규칙: 대상(비교 카드·검색·등록 복귀)·범위(명시 선택) → 영향 미리보기 → 확인 → 적용·결손 재처리.
 * 적용 본문은 미리보기와 같은 입력이고, 범위·대상이 바뀌면 적용을 막고 다시 미리보기를 요구합니다.
 * 저장 거래가 걸리면(저장 거래 영향·다른 아파트 규칙) 이 화면에서 바꾸지 않고 227 재연결 화면으로 넘깁니다.
 */
export function LinkRulePanel({
  aptSeq,
  group,
  rules,
  targetId,
  onTargetChange,
  scope,
  onScopeChange,
  onApply,
  applying,
  applyFieldErrors,
  returnTo,
}: {
  /** 화면(URL) aptSeq. 미리보기·적용 본문은 이 값을 씁니다(응답 묶음 aptSeq 가 아님) */
  aptSeq: string;
  group: TransactionGapGroup;
  rules: RulesQueryState;
  targetId: number | null;
  onTargetChange: (id: number | null) => void;
  scope: LinkScope | null;
  onScopeChange: (scope: LinkScope | null) => void;
  onApply: (request: MatchRuleRequest) => Promise<ApplyStatus>;
  applying: boolean;
  applyFieldErrors: { aptDong?: string; apartmentId?: string };
  returnTo: string | null;
}) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const singleFlight = useSingleFlight();
  const [preview, setPreview] = useState<PreviewState | null>(null);
  const [previewError, setPreviewError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<{ aptDong?: string; apartmentId?: string }>({});
  const [touched, setTouched] = useState(false);
  const previewMutation = useMutation({
    mutationFn: (body: MatchRuleRequest) => previewMatchRule(body),
  });

  const target = useQuery({
    queryKey: apartmentKeys.detail(targetId ?? 0),
    queryFn: () => getApartment(targetId as number),
    enabled: targetId !== null,
  });

  const built = toMatchRuleRequest(aptSeq, scope, targetId);
  const currentRequest = built.ok ? built.request : null;
  const currentKey = matchRulePreviewKey(currentRequest);
  const rulesReady = !rules.isError && rules.data !== undefined;
  const dong = scopeAptDong(scope);
  const scopeRule =
    rulesReady && dong !== null ? findScopeRule(rules.data ?? [], aptSeq, dong) : null;
  const busy = previewMutation.isPending || applying;
  const locked = applying;

  const gate = applyGate({
    preview: preview?.result ?? null,
    request: preview?.request ?? null,
    previewKey: preview?.key ?? null,
    currentKey,
    acknowledged: true, // 확인 체크는 ImpactPreviewPanel 이 받습니다
  });

  const dongError = scopeFieldError(
    scope,
    fieldErrors.aptDong ?? applyFieldErrors.aptDong,
    touched,
  );
  const targetError = fieldErrors.apartmentId ?? applyFieldErrors.apartmentId ?? null;

  const changeScope = (next: LinkScope | null) => {
    onScopeChange(next);
    setFieldErrors({});
    setTouched(true);
  };

  const runPreview = () =>
    singleFlight(async () => {
      setTouched(true);
      if (busy || !currentRequest || !currentKey) return;
      const request = currentRequest;
      const key = currentKey;
      setPreviewError(null);
      setFieldErrors({});
      try {
        const result = await previewMutation.mutateAsync(request);
        setPreview((current) => ({ seq: (current?.seq ?? 0) + 1, key, request, result }));
      } catch (caught) {
        setPreview(null);
        if (hasErrorCode(caught, 'APARTMENT_NOT_FOUND')) {
          // 대상이 병합·이관으로 사라짐 → 대상 해제
          onTargetChange(null);
          void queryClient.invalidateQueries({
            queryKey: apartmentKeys.detail(request.apartmentId),
          });
        }
        const fields = toLinkFieldErrors(caught);
        if (Object.keys(fields).length > 0) {
          setFieldErrors(fields);
          return;
        }
        setPreviewError(describeUnmatchedError(caught));
      }
    });

  const runApply = async () => {
    if (!preview || gate !== 'READY') return;
    // 미리보기와 같은 입력(키 일치 확인됨). 미리보기 결과 값은 싣지 않습니다.
    const status = await onApply(preview.request);
    if (status === 'applied' || status === 'unknown' || status === 'failed') setPreview(null);
  };

  const relinkButton = (prefill: Parameters<typeof buildRelinkUrl>[0], label: string) => (
    <Button
      size="small"
      icon={<SwapOutlined />}
      onClick={() =>
        navigate(buildRelinkUrl(prefill, { from: 'unmatched', returnTo: returnTo ?? undefined }))
      }
    >
      {label}
    </Button>
  );

  return (
    <SectionCard title={LINK_COPY.title}>
      <Typography.Text style={{ color: BRAND.muted }}>{LINK_COPY.description}</Typography.Text>

      {rules.isError ? (
        <LoadFailedAlert
          title={WORKSPACE_COPY.rulesError}
          error={rules.error}
          onRetry={rules.refetch}
        />
      ) : !rulesReady ? (
        <Skeleton active paragraph={{ rows: 2 }} />
      ) : (
        <>
          <Form.Item
            label={LINK_COPY.targetLabel}
            required
            validateStatus={targetError ? 'error' : undefined}
            help={targetError ?? undefined}
            style={{ marginBottom: 0 }}
          >
            {targetId === null ? (
              <Typography.Text style={{ color: BRAND.muted }}>
                {LINK_COPY.targetRequired}
              </Typography.Text>
            ) : (
              <Flex align="center" gap={8} wrap>
                <Link to={`/apartments/${targetId}`}>
                  #{targetId} {target.data?.name ?? ''}
                </Link>
                {target.data?.address && (
                  <Typography.Text style={{ color: BRAND.muted }}>
                    {target.data.address}
                  </Typography.Text>
                )}
                <Button
                  size="small"
                  type="link"
                  disabled={locked}
                  onClick={() => onTargetChange(null)}
                >
                  대상 해제
                </Button>
              </Flex>
            )}
          </Form.Item>

          <ScopeFields
            scope={scope}
            onChange={changeScope}
            countsByDong={group.countsByDong}
            disabled={locked}
            dongError={dongError}
          />

          {scopeRule && targetId !== null && scopeRule.apartmentId === targetId && (
            <Alert type="info" showIcon title={sameRuleCopy(scopeRule.id)} />
          )}
          {scopeRule && targetId !== null && scopeRule.apartmentId !== targetId && (
            <Alert
              type="warning"
              showIcon
              title={otherRuleCopy(scopeRule.id, scopeRule.apartmentId)}
              description={untouchedNotice(null)}
              action={relinkButton(
                ruleRelinkPrefill(scopeRule, 'RULE_UPDATE', targetId),
                LINK_COPY.toRelinkUpdate,
              )}
            />
          )}

          {previewError && <Alert type="error" showIcon title={previewError} />}

          <Flex align="center" gap={12} wrap>
            <Button
              icon={<EyeOutlined />}
              loading={previewMutation.isPending}
              disabled={busy || !built.ok}
              onClick={() => void runPreview()}
            >
              {preview ? LINK_COPY.rePreview : LINK_COPY.preview}
            </Button>
            {!built.ok && (
              <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
                {built.field === 'scope'
                  ? LINK_COPY.scopeRequired
                  : built.field === 'aptDong'
                    ? LINK_COPY.dongRequired
                    : LINK_COPY.targetRequired}
              </Typography.Text>
            )}
          </Flex>

          {applying && <Alert type="info" showIcon title={LINK_COPY.applying} />}

          {preview && (
            <ImpactPreviewPanel
              key={preview.seq}
              title={LINK_COPY.previewTitle}
              acknowledgeLabel={LINK_COPY.acknowledge}
              confirmLabel={LINK_COPY.apply}
              onConfirm={() => void runApply()}
              confirming={applying}
              disabled={gate !== 'READY' || previewMutation.isPending}
              danger={false}
            >
              <PreviewBody preview={preview} stale={gate === 'STALE'} relinkButton={relinkButton} />
            </ImpactPreviewPanel>
          )}
        </>
      )}
    </SectionCard>
  );
}

function PreviewBody({
  preview,
  stale,
  relinkButton,
}: {
  preview: PreviewState;
  stale: boolean;
  relinkButton: (prefill: Parameters<typeof buildRelinkUrl>[0], label: string) => ReactNode;
}) {
  const { result, request } = preview;
  const block = applyBlock(result, request);
  return (
    <Flex vertical gap={12}>
      <Typography.Text>
        {request.aptSeq} · {request.aptDong ? `${request.aptDong}동` : LINK_COPY.scopeComplex} → #
        {request.apartmentId}
      </Typography.Text>
      <Descriptions
        bordered
        size="small"
        column={{ xs: 1, md: 3 }}
        items={[
          {
            key: 'covered',
            label: '다시 연결을 시도할 결손',
            children: `${formatNumber(result.pendingGapsCovered)}건`,
          },
          {
            key: 'notCovered',
            label: '덮이지 않는 결손',
            children: `${formatNumber(result.pendingGapsNotCovered)}건`,
          },
          {
            key: 'existing',
            label: '다른 아파트로 저장된 거래',
            children: `${formatNumber(result.existingTransactionsAffected)}건`,
          },
        ]}
      />
      <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
        {previewCountsText(
          result.pendingGapsCovered,
          result.pendingGapsNotCovered,
          result.existingTransactionsAffected,
        )}
      </Typography.Text>
      {stale && <Alert type="warning" showIcon title={LINK_COPY.previewStale} />}
      {result.splitComplexWarning && (
        <Alert
          type="warning"
          showIcon
          title={LINK_COPY.splitWarning}
          action={<Link to="/apartments/merge">{LINK_COPY.mergeLink}</Link>}
        />
      )}
      {block?.kind === 'RELINK' && block.reason === 'EXISTING_TRANSACTIONS' && (
        <Alert
          type="error"
          showIcon
          title={existingAffectedCopy(result.existingTransactionsAffected)}
          description={untouchedNotice(result.existingTransactionsAffected)}
          action={relinkButton(block.prefill, LINK_COPY.toRelink)}
        />
      )}
      {block?.kind === 'RELINK' && block.reason === 'OTHER_RULE' && result.activeRule && (
        <Alert
          type="error"
          showIcon
          title={otherRuleCopy(result.activeRule.ruleId, result.activeRule.apartmentId)}
          description={untouchedNotice(null)}
          action={relinkButton(block.prefill, LINK_COPY.toRelinkUpdate)}
        />
      )}
      {block?.kind === 'NOTHING_TO_COVER' && (
        <Alert type="error" showIcon title={LINK_COPY.nothingToCover} />
      )}
      {block?.kind === 'INGEST_RUNNING' && (
        <Alert type="warning" showIcon title={INGEST_RUNNING_MESSAGE} />
      )}
      {block === null && result.activeRule && (
        <Alert type="info" showIcon title={sameRuleCopy(result.activeRule.ruleId)} />
      )}
      {block === null && isZeroComplexPreview(result, request) && (
        <Alert type="warning" showIcon title={LINK_COPY.zeroComplex} />
      )}
    </Flex>
  );
}
