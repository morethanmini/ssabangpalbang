import { useQuery } from '@tanstack/react-query';
import { Button, Flex, Result, Skeleton } from 'antd';
import { useEffect, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';

import { checkApartmentDuplicate } from '@/api/apartments';
import { getMatchRules, matchRuleKeys } from '@/api/matchRules';
import { getTransactionGapGroups, transactionGapKeys } from '@/api/transactionGaps';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import {
  LINK_APARTMENT_ID_PARAM,
  buildApartmentRegisterUrl,
  parseLinkApartmentId,
  sanitizeReturnTo,
} from '@/pages/apartments/registerLink';
import { buildLinkListUrl } from '@/pages/transactions/matches/linkFilters';

import { ActiveRulesTable } from './ActiveRulesTable';
import { CandidateComparePanel } from './CandidateComparePanel';
import { LIST_COPY, WORKSPACE_COPY, filterUnsupportedDetail } from './copy';
import {
  duplicateCheckInput,
  needsDuplicateCheck,
  registerPrefill,
  resolveWorkspaceGroup,
} from './groupSummary';
import type { LinkScope } from './linkForm';
import { LinkRulePanel, type RulesQueryState } from './LinkRulePanel';
import { ReprocessResultView } from './ReprocessResultView';
import { exclusionListUrl, listUrl, workspaceUrl, type UnmatchedParams } from './unmatchedFilters';
import { useGapRecommendation } from './useGapRecommendation';
import { useMatchRuleApply } from './useMatchRuleApply';
import { WorkspaceHeader } from './WorkspaceHeader';

/**
 * aptSeq 작업 화면. 요약은 묶음 조회 aptSeq 필터(서버 집계, 0 또는 1행)만 씁니다(2026-10-27 결정 1).
 * 응답 묶음 aptSeq 가 화면 aptSeq 와 다르면(필터를 모르는 서버) 그 묶음을 쓰지 않고 오류로 안내하며,
 * 서버로 보내는 aptSeq(규칙 미리보기·적용, 제외, 224 등록 prefill, 재연결·검수 링크)는 모두 화면 aptSeq 입니다.
 * 224 등록 복귀(linkApartmentId)는 대상으로 미리 고른 뒤 주소에서 지우고(replace), 범위는 URL scope·aptDong 으로 복원합니다.
 * 추천 아파트 표는 거리 추천(useGapRecommendation, 남은 결손 묶음이 있을 때만 조회·자동 지오코딩 1회) + 검색 선택 + 방금 등록입니다.
 */
export function WorkspaceView({ aptSeq, params }: { aptSeq: string; params: UnmatchedParams }) {
  const location = useLocation();
  const navigate = useNavigate();
  // 진입 쿼리는 처음 한 번만 읽습니다(linkApartmentId 를 주소에서 지운 뒤에도 선택 유지).
  const [registeredId] = useState(() => parseLinkApartmentId(location.search));
  const [targetId, setTargetId] = useState<number | null>(registeredId);
  const [searchedId, setSearchedId] = useState<number | null>(null);
  const [scope, setScope] = useState<LinkScope | null>(params.scope);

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
  // 중복 확인은 K-apt 수집 실패 안내에만 씁니다(거리 추천 Q4-B 로 중복 후보는 표 행으로 쓰지 않음). 실패하면 안내 없이 보여 줍니다
  const duplicateResult = duplicateInput !== null ? (duplicateQuery.data ?? null) : null;

  const recommendation = useGapRecommendation(aptSeq, group !== null);

  const applyApi = useMatchRuleApply({
    aptSeq,
    returnTo,
    linkedApartments: group?.linkedApartments ?? null,
  });
  const busy = applyApi.applying;

  const header = <WorkspaceHeader aptSeq={aptSeq} group={group} />;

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
        </Flex>
      </>
    );
  }

  return (
    <>
      {header}
      <Flex vertical gap={16}>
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
          recommendation={recommendation}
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
      </Flex>
    </>
  );
}
