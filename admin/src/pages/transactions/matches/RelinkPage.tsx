import { ArrowLeftOutlined, HistoryOutlined } from '@ant-design/icons';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Card, Flex, Form, Input, Typography } from 'antd';
import { useEffect, useState, type ReactNode } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';

import { apartmentKeys } from '@/api/apartments';
import { getMatchRules, matchRuleKeys } from '@/api/matchRules';
import {
  executeRelink,
  previewRelink,
  type RelinkPreview,
  type RelinkRequest,
  type RelinkResult,
  type RelinkTargetType,
} from '@/api/relinks';
import { getTransactionLinks, transactionLinkKeys } from '@/api/transactionLinks';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { ImpactPreviewPanel } from '@/components/ImpactPreviewPanel';
import { PageHeader } from '@/components/PageHeader';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import {
  LINK_APARTMENT_ID_PARAM,
  buildApartmentRegisterUrl,
  classifyReturnTo,
  parseLinkApartmentId,
} from '@/pages/apartments/registerLink';

import { RELINK_COPY, previewTitle, ruleConflictCopy } from './copy';
import { LINK_LIST_PATH } from './linkFilters';
import { RelinkPreviewView } from './RelinkPreviewView';
import { RelinkResultView, useRelinkRetry } from './RelinkResultView';
import { RelinkCurrentState, RelinkScopeFields } from './RelinkScopeFields';
import { RelinkTargetFields, type RulesState } from './RelinkTargetFields';
import {
  describeRelinkError,
  getRuleConflict,
  isOutcomeUnknown,
  isRelinkBlockedError,
  needsRuleReload,
  RELINK_INGEST_RUNNING_MESSAGE,
  toRelinkFieldErrors,
} from './relinkErrors';
import {
  APT_SEQ_MAX,
  EMPTY_RELINK_FORM,
  EXECUTE_BLOCK_COPY,
  RELINK_REASON_MAX,
  applyConflictSuggestion,
  availableTargetTypes,
  executeBlock,
  fetchedTableState,
  findScopeRule,
  isPrefilledScope,
  isRuleTarget,
  relinkFormBlock,
  relinkPreviewKey,
  scopeAptDong,
  showTypeMismatch,
  toRelinkRequest,
  type RelinkFormField,
  type RelinkFormState,
} from './relinkForm';
import { buildRelinkUrl, parseRelinkParams, type RelinkPrefill } from './relinkLink';

const LINKS_OF_APT_SEQ = 100;

interface PreviewState {
  seq: number;
  key: string;
  request: RelinkRequest;
  result: RelinkPreview;
}

type Outcome =
  { kind: 'result'; result: RelinkResult; aptSeq: string } | { kind: 'unknown'; aptSeq: string };

type FieldErrors = Partial<Record<RelinkFormField, string>>;

function initialForm(prefill: RelinkPrefill, linkApartmentId: number | null): RelinkFormState {
  return {
    ...EMPTY_RELINK_FORM,
    aptSeq: prefill.aptSeq ?? '',
    scope: prefill.scope ?? null,
    type: prefill.type ?? null,
    apartmentId: linkApartmentId ?? prefill.apartmentId ?? null,
    ruleId: prefill.ruleId ?? null,
  };
}

const RETURN_LINK_LABELS = {
  UNMATCHED: '미매칭 화면으로 돌아가기',
  LINK_REVIEW: '검수 화면으로 돌아가기',
  OTHER: '이전 화면으로 돌아가기',
} as const;

/**
 * 재연결: 범위(명시 선택) → 목표(규칙 유무로 좁힘)·대상·기간(재판정만)·사유 → 미리보기 → 확인 → 실행 → 결과·재시도.
 * 실행 본문은 미리보기와 같은 입력(사유는 지금 값)이고, 실행 응답을 받으면 같은 미리보기로 다시 실행할 수 없습니다.
 */
export function RelinkPage() {
  const location = useLocation();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const singleFlight = useSingleFlight();

  // 진입 쿼리는 처음 한 번만 읽습니다(linkApartmentId 를 주소에서 지운 뒤에도 입력 유지).
  const [entry] = useState(() => parseRelinkParams(location.search));
  const [form, setForm] = useState<RelinkFormState>(() =>
    initialForm(entry.prefill, parseLinkApartmentId(location.search)),
  );
  const [aptSeqInput, setAptSeqInput] = useState(form.aptSeq);
  const [preview, setPreview] = useState<PreviewState | null>(null);
  const [executed, setExecuted] = useState(false);
  const [outcome, setOutcome] = useState<Outcome | null>(null);
  const [topError, setTopError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<FieldErrors>({});
  const [conflict, setConflict] = useState<ReturnType<typeof getRuleConflict>>(null);

  // 224 등록 복귀(linkApartmentId)는 대상으로 미리 고른 뒤 주소에서 지웁니다(replace).
  useEffect(() => {
    const params = new URLSearchParams(location.search);
    if (!params.has(LINK_APARTMENT_ID_PARAM)) return;
    params.delete(LINK_APARTMENT_ID_PARAM);
    const search = params.toString();
    navigate(
      { pathname: location.pathname, search: search ? `?${search}` : '' },
      { replace: true },
    );
  }, [location.pathname, location.search, navigate]);

  const aptSeq = form.aptSeq.trim();
  const aptSeqValid = aptSeq.length > 0 && aptSeq.length <= APT_SEQ_MAX;
  const linksFilter = { aptSeq, page: 0, size: LINKS_OF_APT_SEQ };
  const links = useQuery({
    queryKey: transactionLinkKeys.list(linksFilter),
    queryFn: () => getTransactionLinks(linksFilter),
    enabled: aptSeqValid,
  });
  const rules = useQuery({
    queryKey: matchRuleKeys.list(aptSeq),
    queryFn: () => getMatchRules({ aptSeq }),
    enabled: aptSeqValid,
  });

  const previewMutation = useMutation({ mutationFn: (body: RelinkRequest) => previewRelink(body) });
  const executeMutation = useMutation({ mutationFn: (body: RelinkRequest) => executeRelink(body) });
  const showResult = (result: RelinkResult) => {
    setOutcome((current) => ({ kind: 'result', result, aptSeq: current?.aptSeq ?? aptSeq }));
  };
  // 409 NOT_RETRYABLE 뒤에는 다시 받은 이력 상태로 결과 카드를 바꿉니다(이전 PARTIAL 제목이 남지 않게).
  const retry = useRelinkRetry(showResult, { onLatest: showResult });

  const dong = scopeAptDong(form.scope);
  const rulesReady = rules.isSuccess;
  const scopeRule = rules.data && dong !== null ? findScopeRule(rules.data, aptSeq, dong) : null;
  const available = availableTargetTypes(scopeRule);
  // 실행 뒤 규칙 목록이 다시 조회되면 실행 결과로 규칙 상태가 바뀌므로 경고하지 않습니다(새 미리보기 전까지).
  const typeMismatch = showTypeMismatch({ rulesReady, type: form.type, available, executed });
  const ruleOptions = { scopeRule, rulesReady };
  const block = relinkFormBlock(form, ruleOptions);
  const currentRequest = toRelinkRequest(form, ruleOptions);
  const currentKey = relinkPreviewKey(currentRequest);
  const execBlock = executeBlock({
    preview: preview?.result ?? null,
    previewKey: preview?.key ?? null,
    currentKey,
    executed,
  });
  const busy = previewMutation.isPending || executeMutation.isPending;
  const rulesState: RulesState = !aptSeqValid
    ? 'idle'
    : rules.isError
      ? 'error'
      : rules.isSuccess
        ? 'ready'
        : 'loading';

  const sampleLink =
    links.data?.content.find(
      (link) => link.sourceSample !== null && link.aptDong === (dong ?? ''),
    ) ??
    links.data?.content.find((link) => link.sourceSample !== null) ??
    links.data?.content[0] ??
    null;
  const quickPickIds = [
    ...new Set(
      (links.data?.content ?? []).flatMap((link) => [link.apartment.id, ...link.roadCandidateIds]),
    ),
  ];

  const prefillForUrl: RelinkPrefill = {
    aptSeq: aptSeq || undefined,
    scope: form.scope ?? undefined,
    type: form.type ?? undefined,
    apartmentId: form.apartmentId ?? undefined,
    ruleId: scopeRule?.id ?? form.ruleId ?? undefined,
  };
  const currentRelinkUrl = buildRelinkUrl(prefillForUrl, {
    from: entry.from ?? undefined,
    returnTo: entry.returnTo ?? undefined,
  });
  const sample = sampleLink?.sourceSample ?? null;
  const registerUrl = buildApartmentRegisterUrl(
    sample
      ? {
          name: sample.aptNm ?? undefined,
          address: sample.roadAddress ?? undefined,
          legalDongCode: sample.legalDongCode ?? undefined,
          dongName: sample.umdNm ?? undefined,
          aptSeq: aptSeq || undefined,
        }
      : { aptSeq: aptSeq || undefined },
    currentRelinkUrl,
  );

  const returnLink: ReactNode = entry.returnTo ? (
    <Link key="return" to={entry.returnTo}>
      <Button icon={<ArrowLeftOutlined />}>
        {RETURN_LINK_LABELS[classifyReturnTo(entry.returnTo)]}
      </Button>
    </Link>
  ) : null;
  const historyUrl = aptSeq
    ? `/transactions/matches/relinks?aptSeq=${encodeURIComponent(aptSeq)}`
    : '/transactions/matches/relinks';

  const patchForm = (patch: Partial<RelinkFormState>) => {
    setForm((current) => ({ ...current, ...patch }));
    setFieldErrors({});
    setConflict(null);
  };

  const commitAptSeq = (value: string) => {
    const next = value.trim();
    if (next === form.aptSeq.trim()) return;
    // aptSeq 가 바뀌면 범위·목표·대상·기간을 처음부터 고릅니다(사유는 유지).
    setForm((current) => ({ ...EMPTY_RELINK_FORM, aptSeq: next, reason: current.reason }));
    setFieldErrors({});
    setConflict(null);
    setTopError(null);
  };

  const handleRequestError = (caught: unknown, request: RelinkRequest) => {
    const fields = toRelinkFieldErrors(caught, {
      periodVisible: request.target.type === 'REMATCH',
    });
    if (needsRuleReload(caught))
      void queryClient.invalidateQueries({ queryKey: matchRuleKeys.list(aptSeq) });
    const ruleConflict = getRuleConflict(caught);
    if (ruleConflict) {
      setConflict(ruleConflict);
      return;
    }
    if (fields.length > 0) {
      setFieldErrors(Object.fromEntries(fields.map((field) => [field.name, field.errors[0]])));
      return;
    }
    setTopError(describeRelinkError(caught));
  };

  const runPreview = () =>
    singleFlight(async () => {
      if (busy || !currentRequest || !currentKey) return;
      const request = currentRequest;
      const key = currentKey;
      setTopError(null);
      setFieldErrors({});
      setConflict(null);
      try {
        const result = await previewMutation.mutateAsync(request);
        setPreview((current) => ({ seq: (current?.seq ?? 0) + 1, key, request, result }));
        setExecuted(false);
        setOutcome(null);
        retry.reset();
      } catch (caught) {
        setPreview(null);
        handleRequestError(caught, request);
      }
    });

  const runExecute = () =>
    singleFlight(async () => {
      if (busy || execBlock !== null || !currentRequest) return;
      // 미리보기와 같은 입력(키 일치 확인됨) + 지금 사유. 미리보기 결과 값은 싣지 않습니다.
      const request = currentRequest;
      setTopError(null);
      setFieldErrors({});
      setConflict(null);
      try {
        const result = await executeMutation.mutateAsync(request);
        setExecuted(true);
        setOutcome({ kind: 'result', result, aptSeq: request.aptSeq });
        retry.reset();
        void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });
      } catch (caught) {
        if (isRelinkBlockedError(caught)) {
          // 서버가 실행하지 않음 → 입력·미리보기 유지, 다시 누르면 재요청
          setTopError(RELINK_INGEST_RUNNING_MESSAGE);
          return;
        }
        if (isOutcomeUnknown(caught)) {
          // 서버에서 실행됐을 수 있음 → 자동 재요청 없이 이력 확인 안내, 새 미리보기 전까지 실행 막음
          setExecuted(true);
          setOutcome({ kind: 'unknown', aptSeq: request.aptSeq });
          void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });
          return;
        }
        handleRequestError(caught, request);
      }
    });

  const applyConflict = () => {
    if (!conflict) return;
    const next = applyConflictSuggestion(form, conflict.relinkRequest);
    if (!next) return;
    setForm(next);
    setAptSeqInput(next.aptSeq);
    setConflict(null);
    setPreview(null);
    void queryClient.invalidateQueries({ queryKey: matchRuleKeys.list(next.aptSeq.trim()) });
  };

  const contextAlert =
    entry.from === 'unmatched' ? (
      <Alert type="info" showIcon title={RELINK_COPY.fromUnmatched} action={returnLink} />
    ) : entry.from === 'review' ? (
      <Alert type="info" showIcon title={RELINK_COPY.fromReview} action={returnLink} />
    ) : entry.from === 'history' ? (
      <Alert type="info" showIcon title={RELINK_COPY.fromHistory} action={returnLink} />
    ) : returnLink ? (
      <Flex>{returnLink}</Flex>
    ) : null;

  const ruleIdReplaced =
    entry.prefill.ruleId !== undefined &&
    scopeRule !== null &&
    form.ruleId === entry.prefill.ruleId &&
    scopeRule.id !== entry.prefill.ruleId &&
    (form.type === 'RULE_UPDATE' || form.type === 'RULE_RELEASE');

  const cardStyle = { borderRadius: 20, boxShadow: SOFT_SHADOW };
  const fieldError = (name: RelinkFormField) => fieldErrors[name];

  return (
    <Flex vertical gap={16}>
      <PageHeader
        title={RELINK_COPY.title}
        description={RELINK_COPY.description}
        extra={
          <Flex gap={8} style={{ flexShrink: 0 }}>
            <Button icon={<ArrowLeftOutlined />} onClick={() => navigate(LINK_LIST_PATH)}>
              검수 목록
            </Button>
            <Button icon={<HistoryOutlined />} onClick={() => navigate(historyUrl)}>
              재연결 이력
            </Button>
          </Flex>
        }
      />
      {contextAlert}

      <Card title="1. aptSeq·현재 상태" variant="borderless" style={cardStyle}>
        <Flex vertical gap={12}>
          <Form.Item
            label="aptSeq"
            required
            validateStatus={fieldError('aptSeq') ? 'error' : undefined}
            help={fieldError('aptSeq')}
            style={{ marginBottom: 0, maxWidth: 360 }}
          >
            <Input.Search
              value={aptSeqInput}
              maxLength={APT_SEQ_MAX}
              disabled={busy}
              placeholder="예: 11680-4220"
              enterButton="불러오기"
              onChange={(event) => setAptSeqInput(event.target.value)}
              onSearch={commitAptSeq}
            />
          </Form.Item>
          {aptSeqValid && (
            <RelinkCurrentState
              links={links.data?.content}
              linksState={fetchedTableState({
                isLoading: links.isLoading,
                isError: links.isError,
                hasData: links.data !== undefined,
              })}
              linksError={links.error}
              onRetryLinks={() => void links.refetch()}
              rules={rules.data}
              rulesState={fetchedTableState({
                isLoading: rules.isLoading,
                isError: rules.isError,
                hasData: rules.data !== undefined,
              })}
              rulesError={rules.error}
              onRetryRules={() => void rules.refetch()}
            />
          )}
        </Flex>
      </Card>

      {aptSeqValid && (
        <Card title="2. 범위" variant="borderless" style={cardStyle}>
          <RelinkScopeFields
            aptSeq={aptSeq}
            scope={form.scope}
            onChange={(scope) =>
              // 범위가 바뀌면 목표 선택지가 달라질 수 있어 목표를 다시 고르게 합니다(대상 아파트는 유지).
              patchForm({ scope, type: null, ruleId: null, fromYm: '', toYm: '' })
            }
            links={links.data?.content}
            rules={rules.data}
            disabled={busy}
            fromUnmatched={
              entry.from === 'unmatched' &&
              isPrefilledScope(entry.prefill, { aptSeq, scope: form.scope })
            }
            aptDongError={fieldError('aptDong') ?? null}
          />
        </Card>
      )}

      {aptSeqValid && (
        <Card title="3. 목표" variant="borderless" style={cardStyle}>
          <Flex vertical gap={8}>
            {ruleIdReplaced && scopeRule && entry.prefill.ruleId !== undefined && (
              <Alert
                type="info"
                showIcon
                title={RELINK_COPY.ruleIdReplaced(entry.prefill.ruleId, scopeRule.id)}
              />
            )}
            <RelinkTargetFields
              available={available}
              rulesState={rulesState}
              rulesError={rules.error}
              onRetryRules={() => void rules.refetch()}
              scopeChosen={form.scope !== null}
              type={form.type}
              typeMismatch={typeMismatch}
              onTypeChange={(type: RelinkTargetType) =>
                patchForm({
                  type,
                  ruleId: scopeRule?.id ?? null,
                  // 규칙 작업으로 바꾸면 기간 칸이 사라지고 값도 버립니다(D2).
                  ...(isRuleTarget(type) ? { fromYm: '', toYm: '' } : {}),
                })
              }
              scopeRule={scopeRule}
              apartmentId={form.apartmentId}
              onApartmentChange={(apartmentId) => patchForm({ apartmentId })}
              quickPickIds={quickPickIds}
              sampleLink={sampleLink}
              registerUrl={registerUrl}
              fromYm={form.fromYm}
              toYm={form.toYm}
              onPeriodChange={(period) => patchForm(period)}
              disabled={busy}
              fieldErrors={{
                targetType: fieldError('targetType'),
                apartmentId: fieldError('apartmentId'),
                fromYm: fieldError('fromYm'),
                toYm: fieldError('toYm'),
              }}
            />
          </Flex>
        </Card>
      )}

      {aptSeqValid && (
        <Card title="4. 사유·미리보기" variant="borderless" style={cardStyle}>
          <Flex vertical gap={12}>
            <Form.Item
              label="사유"
              required
              validateStatus={fieldError('reason') ? 'error' : undefined}
              help={fieldError('reason')}
              style={{ marginBottom: 0 }}
            >
              <Input.TextArea
                value={form.reason}
                disabled={busy}
                maxLength={RELINK_REASON_MAX}
                showCount
                rows={3}
                placeholder="예: 원문 도로명·준공연도로 보아 개포주공7단지 거래라 옮깁니다."
                onChange={(event) => {
                  const reason = event.target.value;
                  setForm((current) => ({ ...current, reason }));
                  setFieldErrors((current) => ({ ...current, reason: undefined }));
                }}
              />
            </Form.Item>
            <Flex gap={12} align="center" wrap>
              <Button
                type="primary"
                loading={previewMutation.isPending}
                disabled={currentRequest === null || busy}
                onClick={() => void runPreview()}
              >
                {preview ? '다시 미리보기' : '미리보기'}
              </Button>
              {block && (
                <Typography.Text style={{ color: BRAND.muted }}>{block.message}</Typography.Text>
              )}
            </Flex>
          </Flex>
        </Card>
      )}

      {conflict && (
        <Alert
          type="warning"
          showIcon
          title={ruleConflictCopy(conflict.ruleId, conflict.apartmentId)}
          action={
            applyConflictSuggestion(form, conflict.relinkRequest) ? (
              <Button size="small" type="primary" onClick={applyConflict}>
                {RELINK_COPY.applyConflict}
              </Button>
            ) : undefined
          }
        />
      )}
      {topError && <Alert type="error" showIcon title={topError} />}

      {preview && (
        <ImpactPreviewPanel
          key={preview.seq}
          title={previewTitle(preview.request.aptSeq, preview.request.aptDong)}
          acknowledgeLabel={RELINK_COPY.acknowledge}
          confirmLabel={RELINK_COPY.confirm}
          onConfirm={() => void runExecute()}
          confirming={executeMutation.isPending}
          disabled={execBlock !== null}
          disabledReason={execBlock ? EXECUTE_BLOCK_COPY[execBlock] : undefined}
        >
          <RelinkPreviewView preview={preview.result} />
        </ImpactPreviewPanel>
      )}

      {outcome?.kind === 'unknown' && (
        <Alert
          type="warning"
          showIcon
          title={RELINK_COPY.outcomeUnknown}
          action={
            <Link to={`/transactions/matches/relinks?aptSeq=${encodeURIComponent(outcome.aptSeq)}`}>
              <Button size="small" icon={<HistoryOutlined />}>
                이력 확인
              </Button>
            </Link>
          }
        />
      )}
      {outcome?.kind === 'result' && (
        <RelinkResultView
          result={outcome.result}
          aptSeq={outcome.aptSeq}
          onRetry={() => void retry.retry(outcome.result.historyId)}
          retrying={retry.retrying}
          retryMessage={retry.message}
          retryHidden={retry.hidden}
          statusUnknown={retry.statusUnknown}
          returnLink={returnLink}
        />
      )}
    </Flex>
  );
}
