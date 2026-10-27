import { useQuery } from '@tanstack/react-query';
import { Button, Descriptions, Empty, Flex, Result, Skeleton, Table, Typography } from 'antd';
import { useEffect, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';

import { checkApartmentDuplicate } from '@/api/apartments';
import { exclusionKeys, getExclusions, type ExclusionItem } from '@/api/exclusions';
import { getMatchRules, matchRuleKeys } from '@/api/matchRules';
import {
  getTransactionGapGroups,
  getTransactionGaps,
  transactionGapKeys,
  type TransactionGapGroup,
} from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import {
  LINK_APARTMENT_ID_PARAM,
  buildApartmentRegisterUrl,
  parseLinkApartmentId,
  sanitizeReturnTo,
} from '@/pages/apartments/registerLink';
import { buildLinkListUrl } from '@/pages/transactions/matches/linkFilters';
import { formatActor } from '@/pages/transactions/matches/linkReview';
import { EMPTY_LABEL, formatDateTime, formatNumber } from '@/utils/format';

import { ActiveRulesTable } from './ActiveRulesTable';
import { CandidateComparePanel } from './CandidateComparePanel';
import {
  EXCLUSION_COPY,
  LIST_COPY,
  WORKSPACE_COPY,
  filterUnsupportedDetail,
  summarySourceText,
} from './copy';
import { ExclusionModal, type ExclusionTarget } from './ExclusionModal';
import { exclusionScopeLabel, exclusionsForAptSeq } from './exclusionForm';
import { GapTable } from './GapTable';
import { GroupFindings, type DuplicateState } from './GroupFindings';
import {
  dongText,
  duplicateCheckInput,
  groupStateTags,
  needsDuplicateCheck,
  periodText,
  registerPrefill,
  resolveWorkspaceGroup,
  sourceMissingCount,
  summaryFromGroup,
} from './groupSummary';
import type { LinkScope } from './linkForm';
import { LinkRulePanel, type RulesQueryState } from './LinkRulePanel';
import { LoadFailedAlert, ReasonTags, SectionCard, StateTags } from './parts';
import { RecollectModal } from './RecollectModal';
import { ReprocessResultView } from './ReprocessResultView';
import { SourceRecordsModal } from './SourceRecordsModal';
import { exclusionListUrl, listUrl, workspaceUrl, type UnmatchedParams } from './unmatchedFilters';
import { useMatchRuleApply } from './useMatchRuleApply';
import { WorkspaceHeader } from './WorkspaceHeader';

/** 원문 미보관 판정용 결손 표본 크기(최근 id 순) */
const SOURCE_SAMPLE_SIZE = 100;

/**
 * aptSeq 작업 화면. 요약은 묶음 조회 aptSeq 필터(서버 집계, 0 또는 1행)만 씁니다(2026-10-27 결정 1).
 * 응답 묶음 aptSeq 가 화면 aptSeq 와 다르면(필터를 모르는 서버) 그 묶음을 쓰지 않고 오류로 안내하며,
 * 서버로 보내는 aptSeq(규칙 미리보기·적용, 제외, 224 등록 prefill, 재연결·검수 링크)는 모두 화면 aptSeq 입니다.
 * 224 등록 복귀(linkApartmentId)는 대상으로 미리 고른 뒤 주소에서 지우고(replace), 범위는 URL scope·aptDong 으로 복원합니다.
 */
export function WorkspaceView({ aptSeq, params }: { aptSeq: string; params: UnmatchedParams }) {
  const location = useLocation();
  const navigate = useNavigate();
  // 진입 쿼리는 처음 한 번만 읽습니다(linkApartmentId 를 주소에서 지운 뒤에도 선택 유지).
  const [registeredId] = useState(() => parseLinkApartmentId(location.search));
  const [targetId, setTargetId] = useState<number | null>(registeredId);
  const [searchedId, setSearchedId] = useState<number | null>(null);
  const [scope, setScope] = useState<LinkScope | null>(params.scope);
  const [exclusionTarget, setExclusionTarget] = useState<ExclusionTarget | null>(null);
  const [recollectOpen, setRecollectOpen] = useState(false);
  const [sourceGapKey, setSourceGapKey] = useState<string | null>(null);

  useEffect(() => {
    const search = new URLSearchParams(location.search);
    if (!search.has(LINK_APARTMENT_ID_PARAM)) return;
    search.delete(LINK_APARTMENT_ID_PARAM);
    const next = search.toString();
    navigate({ pathname: location.pathname, search: next ? `?${next}` : '' }, { replace: true });
  }, [location.pathname, location.search, navigate]);

  // 224·227 로 넘길 복귀 주소: 목록 조건 + aptSeq + 지금 범위(linkApartmentId 없음)
  const returnTo = sanitizeReturnTo(workspaceUrl(params.list, aptSeq, scope));

  const groupFilter = { aptSeq, page: 0, size: 1 };
  const groupQuery = useQuery({
    queryKey: transactionGapKeys.groups(groupFilter),
    queryFn: () => getTransactionGapGroups(groupFilter),
  });
  const groupState = resolveWorkspaceGroup(groupQuery.data?.content, aptSeq);
  const group = groupState.kind === 'found' ? groupState.group : null;

  const rulesQuery = useQuery({
    queryKey: matchRuleKeys.list(aptSeq),
    queryFn: () => getMatchRules({ aptSeq }),
  });
  const rules: RulesQueryState = {
    data: rulesQuery.data,
    isError: rulesQuery.isError && !rulesQuery.data,
    isLoading: rulesQuery.isLoading,
    error: rulesQuery.error,
    refetch: () => void rulesQuery.refetch(),
  };

  const sampleFilter = { aptSeq, page: 0, size: SOURCE_SAMPLE_SIZE };
  const sampleQuery = useQuery({
    queryKey: transactionGapKeys.gaps(sampleFilter),
    queryFn: () => getTransactionGaps(sampleFilter),
    enabled: group !== null,
  });

  const needsDuplicate = group !== null && needsDuplicateCheck(group);
  const duplicateInput = group && needsDuplicate ? duplicateCheckInput(group) : null;
  const duplicateQuery = useQuery({
    queryKey: transactionGapKeys.duplicateCheck(
      duplicateInput ?? { name: '', address: '', legalDongCode: '' },
    ),
    queryFn: () => checkApartmentDuplicate(duplicateInput!),
    enabled: duplicateInput !== null,
    retry: false,
  });
  const duplicate: DuplicateState = !needsDuplicate
    ? { status: 'none' }
    : duplicateInput === null
      ? { status: 'uncheckable' }
      : duplicateQuery.data
        ? { status: 'done', result: duplicateQuery.data }
        : duplicateQuery.isError
          ? {
              status: 'error',
              error: duplicateQuery.error,
              retry: () => void duplicateQuery.refetch(),
            }
          : { status: 'loading' };
  const duplicateResult = duplicate.status === 'done' ? duplicate.result : null;

  const applyApi = useMatchRuleApply({
    aptSeq,
    returnTo,
    linkedApartments: group?.linkedApartments ?? null,
  });
  const busy = applyApi.applying;

  const showRemaining = () =>
    document.getElementById('gap-table')?.scrollIntoView({ behavior: 'smooth', block: 'start' });

  const header = (
    <WorkspaceHeader
      aptSeq={aptSeq}
      list={params.list}
      group={group}
      onRecollect={() => setRecollectOpen(true)}
      onExcludeComplex={() => setExclusionTarget({ kind: 'COMPLEX' })}
      actionsDisabled={busy}
    />
  );

  const resultView = (
    <ReprocessResultView
      outcome={applyApi.outcome}
      feedback={applyApi.feedback}
      rules={rulesQuery.data}
      returnTo={returnTo}
      retrying={applyApi.applying}
      onRetry={() => {
        const request = applyApi.outcome?.request;
        if (request) void applyApi.apply(request);
      }}
      onShowRemaining={group ? showRemaining : undefined}
    />
  );

  if (groupQuery.isLoading) {
    return (
      <>
        {header}
        <Skeleton active paragraph={{ rows: 8 }} />
      </>
    );
  }
  if (groupQuery.isError && !groupQuery.data) {
    return (
      <>
        {header}
        <QueryErrorResult error={groupQuery.error} onRetry={() => void groupQuery.refetch()} />
      </>
    );
  }

  if (groupState.kind === 'mismatch') {
    return (
      <>
        {header}
        <Result
          status="error"
          title={WORKSPACE_COPY.filterUnsupported}
          subTitle={filterUnsupportedDetail(aptSeq, groupState.receivedAptSeq)}
          extra={
            <Flex gap={8} justify="center" wrap>
              <Button loading={groupQuery.isFetching} onClick={() => void groupQuery.refetch()}>
                {WORKSPACE_COPY.retry}
              </Button>
              <Link to={listUrl(params.list)}>
                <Button type="primary">{WORKSPACE_COPY.backToList}</Button>
              </Link>
            </Flex>
          }
        />
      </>
    );
  }

  if (!group) {
    return (
      <>
        {header}
        <Flex vertical gap={16}>
          <Result
            status="info"
            title={WORKSPACE_COPY.noGaps}
            extra={
              <Flex gap={8} justify="center" wrap>
                <Link to={buildLinkListUrl({ aptSeq })}>
                  <Button>{WORKSPACE_COPY.linkReview}</Button>
                </Link>
                <Link to={exclusionListUrl({ aptSeq })}>
                  <Button>{LIST_COPY.exclusionsButton}</Button>
                </Link>
                <Link to={listUrl(params.list)}>
                  <Button type="primary">{WORKSPACE_COPY.backToList}</Button>
                </Link>
              </Flex>
            }
          />
          {resultView}
          <ActiveRulesTable rules={rules} returnTo={returnTo} />
          <AptSeqExclusions aptSeq={aptSeq} />
        </Flex>
      </>
    );
  }

  const sampled = sampleQuery.data;
  const sourceMissing = sampled
    ? {
        missing: sourceMissingCount(sampled.content),
        sampled: sampled.content.length,
        total: sampled.totalElements,
      }
    : null;

  return (
    <>
      {header}
      <Flex vertical gap={16}>
        <GroupSummaryCard group={group} />
        <GroupFindings group={group} duplicate={duplicate} sourceMissing={sourceMissing} />
        <CandidateComparePanel
          group={group}
          targetId={targetId}
          onSelectTarget={setTargetId}
          searchedId={searchedId}
          onSearchSelect={(id) => {
            setSearchedId(id);
            if (id !== null) setTargetId(id);
          }}
          registeredId={registeredId}
          duplicateCandidates={
            duplicateResult?.verdict === 'DUPLICATE_SUSPECTED' ? duplicateResult.candidates : []
          }
          kaptLoadFailed={duplicateResult?.verdict === 'KAPT_LOAD_FAILED'}
          onRegister={() =>
            navigate(
              buildApartmentRegisterUrl(registerPrefill(group, aptSeq), returnTo ?? undefined),
            )
          }
          disabled={busy}
        />
        <LinkRulePanel
          aptSeq={aptSeq}
          group={group}
          rules={rules}
          targetId={targetId}
          onTargetChange={setTargetId}
          scope={scope}
          onScopeChange={setScope}
          onApply={applyApi.apply}
          applying={applyApi.applying}
          applyFieldErrors={applyApi.fieldErrors}
          returnTo={returnTo}
        />
        {resultView}
        <ActiveRulesTable rules={rules} returnTo={returnTo} />
        <AptSeqExclusions aptSeq={aptSeq} />
        <GapTable
          aptSeq={aptSeq}
          countsByDong={group.countsByDong}
          onViewSource={setSourceGapKey}
          onExclude={(gap) => setExclusionTarget({ kind: 'TRANSACTION', gap })}
        />
      </Flex>

      <ExclusionModal
        aptSeq={aptSeq}
        target={exclusionTarget}
        group={group}
        returnTo={returnTo}
        onClose={() => setExclusionTarget(null)}
      />
      <RecollectModal open={recollectOpen} group={group} onClose={() => setRecollectOpen(false)} />
      <SourceRecordsModal gapKey={sourceGapKey} onClose={() => setSourceGapKey(null)} />
    </>
  );
}

function GroupSummaryCard({ group }: { group: TransactionGapGroup }) {
  const summary = summaryFromGroup(group);
  return (
    <SectionCard title={WORKSPACE_COPY.summaryTitle}>
      <StateTags tags={groupStateTags(group)} />
      <Descriptions
        bordered
        size="small"
        column={{ xs: 1, md: 2 }}
        items={[
          {
            key: 'count',
            label: '미매칭',
            children: summarySourceText(group.pendingGapCount),
          },
          { key: 'last', label: '최근 관측', children: formatDateTime(group.lastSeenAt) },
          {
            key: 'names',
            label: '단지명 표기',
            children: summary.names.join(' · ') || EMPTY_LABEL,
            span: 'filled',
          },
          {
            key: 'region',
            label: '시군구·법정동',
            children:
              [
                summary.districtName ?? summary.districtCode,
                group.legalDongs.map((dong) => `${dong.name ?? ''} (${dong.code})`).join(' · '),
              ]
                .filter(Boolean)
                .join(' ') || EMPTY_LABEL,
          },
          {
            key: 'road',
            label: '도로명',
            children: group.roadAddresses.join(' · ') || EMPTY_LABEL,
          },
          { key: 'jibun', label: '지번', children: group.jibuns.join(' · ') || EMPTY_LABEL },
          {
            key: 'buildYear',
            label: '건축연도',
            children: group.buildYears.join(' · ') || EMPTY_LABEL,
          },
          { key: 'dong', label: '동별', children: dongText(group.countsByDong) },
          { key: 'period', label: '계약 기간', children: periodText(group.countsByMonth) },
          {
            key: 'reason',
            label: '사유',
            children: <ReasonTags reasons={summary.reasons} />,
            span: 'filled',
          },
          {
            key: 'stored',
            label: '이 aptSeq 저장 거래',
            span: 'filled',
            children:
              group.linkedApartments.length === 0 ? (
                `${formatNumber(group.storedTransactionCount)}건`
              ) : (
                <Flex gap={8} wrap>
                  {group.linkedApartments.map((link) => (
                    <Link key={link.apartmentId} to={`/apartments/${link.apartmentId}`}>
                      {link.name} #{link.apartmentId} · {formatNumber(link.transactionCount)}건
                    </Link>
                  ))}
                </Flex>
              ),
          },
        ]}
      />
    </SectionCard>
  );
}

/** 이 aptSeq 의 살아 있는 제외 규칙(단지 범위 aptSeq 일치, 거래 범위 gapKey 접두). 해제는 제외 목록 화면에서 */
function AptSeqExclusions({ aptSeq }: { aptSeq: string }) {
  const query = useQuery({
    queryKey: exclusionKeys.list(false),
    queryFn: () => getExclusions({ includeDeleted: false }),
  });
  const items = query.data ? exclusionsForAptSeq(query.data, aptSeq) : undefined;
  return (
    <SectionCard
      title={WORKSPACE_COPY.exclusionsTitle}
      extra={<Link to={exclusionListUrl({ aptSeq })}>{EXCLUSION_COPY.listTitle}</Link>}
    >
      <Typography.Text style={{ fontSize: 12, color: BRAND.muted }}>
        {WORKSPACE_COPY.exclusionsNote}
      </Typography.Text>
      {query.isError && !query.data ? (
        <LoadFailedAlert
          title="제외 규칙을 불러오지 못했어요"
          error={query.error}
          onRetry={() => void query.refetch()}
        />
      ) : (
        <Table<ExclusionItem>
          size="small"
          rowKey="id"
          loading={query.isLoading}
          dataSource={items}
          pagination={false}
          locale={{
            emptyText: query.isLoading ? (
              ' '
            ) : (
              <Empty
                image={Empty.PRESENTED_IMAGE_SIMPLE}
                description={WORKSPACE_COPY.exclusionsEmpty}
              />
            ),
          }}
          columns={[
            { title: '규칙', dataIndex: 'id', width: 80, render: (id: number) => `#${id}` },
            { title: '범위', render: (_, item) => exclusionScopeLabel(item) },
            { title: '사유', dataIndex: 'reason' },
            {
              title: '만든 관리자',
              dataIndex: 'createdBy',
              width: 110,
              render: (value: string) => formatActor(value),
            },
            {
              title: '만든 시각',
              dataIndex: 'createdAt',
              width: 150,
              render: (value: string) => formatDateTime(value),
            },
            {
              title: '제외된 결손',
              dataIndex: 'ignoredGaps',
              width: 100,
              align: 'right',
              render: (value: number) => formatNumber(value),
            },
          ]}
        />
      )}
    </SectionCard>
  );
}
