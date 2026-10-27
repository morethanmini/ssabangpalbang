import {
  ArrowLeftOutlined,
  CheckSquareOutlined,
  CloudDownloadOutlined,
  StopOutlined,
} from '@ant-design/icons';
import { Button, Flex } from 'antd';
import { useNavigate } from 'react-router-dom';

import type { TransactionGapGroup } from '@/api/transactionGaps';
import { PageHeader } from '@/components/PageHeader';
import { buildLinkListUrl } from '@/pages/transactions/matches/linkFilters';

import { LIST_COPY, WORKSPACE_COPY, nameWithMore } from './copy';
import { summaryFromGroup } from './groupSummary';
import { exclusionListUrl, listUrl, type UnmatchedListState } from './unmatchedFilters';

/** 작업 화면 머리: aptSeq·대표 단지명·지역 + 목록으로·제외 목록·검수 화면·원문 재수집·단지 제외 */
export function WorkspaceHeader({
  aptSeq,
  list,
  group,
  onRecollect,
  onExcludeComplex,
  actionsDisabled,
}: {
  aptSeq: string;
  list: UnmatchedListState;
  group: TransactionGapGroup | null;
  onRecollect: () => void;
  onExcludeComplex: () => void;
  actionsDisabled: boolean;
}) {
  const navigate = useNavigate();
  const summary = group ? summaryFromGroup(group) : null;
  const description = summary
    ? [
        nameWithMore(summary.names),
        [summary.districtName, summary.legalDong?.name].filter(Boolean).join(' '),
        summary.roadAddress,
      ]
        .filter(Boolean)
        .join(' · ')
    : undefined;

  return (
    <PageHeader
      title={`미매칭 · ${aptSeq}`}
      description={description}
      extra={
        <Flex gap={8} wrap justify="flex-end" style={{ flexShrink: 0, maxWidth: 640 }}>
          <Button icon={<ArrowLeftOutlined />} onClick={() => navigate(listUrl(list))}>
            {WORKSPACE_COPY.backToList}
          </Button>
          <Button icon={<StopOutlined />} onClick={() => navigate(exclusionListUrl({ aptSeq }))}>
            {LIST_COPY.exclusionsButton}
          </Button>
          <Button
            icon={<CheckSquareOutlined />}
            onClick={() => navigate(buildLinkListUrl({ aptSeq }))}
          >
            {WORKSPACE_COPY.linkReview}
          </Button>
          {group && (
            <>
              <Button
                icon={<CloudDownloadOutlined />}
                disabled={actionsDisabled}
                onClick={onRecollect}
              >
                {WORKSPACE_COPY.recollect}
              </Button>
              <Button danger disabled={actionsDisabled} onClick={onExcludeComplex}>
                {WORKSPACE_COPY.excludeComplex}
              </Button>
            </>
          )}
        </Flex>
      }
    />
  );
}
