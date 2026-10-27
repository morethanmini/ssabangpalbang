import { Flex, Progress, Table, Typography } from 'antd';
import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';

import type { TransactionGapGroup } from '@/api/transactionGaps';
import { BRAND } from '@/brand';
import { findSeoulDistrictName } from '@/constants/seoulDistricts';
import { WarningTags } from '@/pages/transactions/matches/LinkTags';
import { EMPTY_LABEL, formatDateTime, formatNumber } from '@/utils/format';

import { nameWithMore } from './copy';
import { dongText, groupStateTags, periodText, reasonCounts } from './groupSummary';
import { ReasonTags, StateTags } from './parts';
import { groupRank, workspaceUrl, type UnmatchedListState } from './unmatchedFilters';

function SubText({ children }: { children: ReactNode }) {
  return <div style={{ fontSize: 12, color: BRAND.muted }}>{children}</div>;
}

/** 후보 경고 코드(중복 제거, 서버 순서). 합계를 내지 않습니다 */
function warningCodes(group: TransactionGapGroup): string[] {
  return [...new Set(group.candidateWarnings.flatMap((candidate) => candidate.warnings))];
}

/**
 * 묶음 표. 서버 순서(미매칭 건수↓, aptSeq↑) 그대로 보여 주고 화면이 다시 정렬하지 않습니다(열 정렬 없음).
 * 순위는 페이지를 이어서 매기고, 건수 막대는 이 페이지 첫 행(가장 많은 묶음) 대비입니다.
 */
export function GroupTable({
  items,
  loading,
  total,
  page,
  pageSize,
  onPageChange,
  emptyText,
  list,
}: {
  items: TransactionGapGroup[] | undefined;
  loading: boolean;
  total: number;
  page: number;
  pageSize: number;
  onPageChange: (page: number) => void;
  emptyText: ReactNode;
  /** "처리하기" 주소에 넣을 목록 조건 */
  list: UnmatchedListState;
}) {
  const max = Math.max(1, ...(items ?? []).map((group) => group.pendingGapCount));
  return (
    <Table<TransactionGapGroup>
      size="middle"
      rowKey="aptSeq"
      loading={loading}
      dataSource={items}
      locale={{ emptyText }}
      scroll={{ x: 1500 }}
      columns={[
        {
          title: '순위',
          width: 64,
          render: (_, __, index) => `#${groupRank(page, pageSize, index)}`,
        },
        {
          title: 'aptSeq / 단지명 표기',
          width: 200,
          render: (_, group) => (
            <>
              <Typography.Text copyable={{ text: group.aptSeq }}>{group.aptSeq}</Typography.Text>
              <div>{nameWithMore(group.aptNames)}</div>
            </>
          ),
        },
        {
          title: '시군구·법정동 / 도로명',
          width: 200,
          render: (_, group) => (
            <>
              <div>
                {[
                  findSeoulDistrictName(group.sigunguCodes[0]) ?? group.sigunguCodes[0],
                  group.legalDongs[0]?.name,
                ]
                  .filter(Boolean)
                  .join(' ') || EMPTY_LABEL}
              </div>
              <SubText>{nameWithMore(group.roadAddresses)}</SubText>
            </>
          ),
        },
        {
          title: '미매칭',
          width: 120,
          render: (_, group) => (
            <Flex vertical gap={2}>
              <Typography.Text strong>{formatNumber(group.pendingGapCount)}건</Typography.Text>
              <Progress
                percent={(group.pendingGapCount / max) * 100}
                showInfo={false}
                size="small"
                strokeColor={BRAND.primary}
              />
            </Flex>
          ),
        },
        {
          title: '동',
          width: 170,
          render: (_, group) => dongText(group.countsByDong, 4),
        },
        {
          title: '기간',
          width: 150,
          render: (_, group) => periodText(group.countsByMonth),
        },
        {
          title: '사유',
          width: 200,
          render: (_, group) => <ReasonTags reasons={reasonCounts(group.countsByReason)} />,
        },
        {
          title: '후보 · 확인 필요',
          width: 170,
          render: (_, group) => (
            <Flex vertical gap={4}>
              <SubText>후보 {formatNumber(group.candidateApartmentIds.length)}개</SubText>
              <WarningTags warnings={warningCodes(group)} />
            </Flex>
          ),
        },
        {
          title: '상태',
          width: 220,
          render: (_, group) => <StateTags tags={groupStateTags(group)} />,
        },
        {
          title: '최근 관측',
          width: 140,
          render: (_, group) => formatDateTime(group.lastSeenAt),
        },
        {
          title: '',
          width: 90,
          fixed: 'right',
          render: (_, group) => <Link to={workspaceUrl(list, group.aptSeq)}>처리하기</Link>,
        },
      ]}
      pagination={{
        current: page,
        pageSize,
        total,
        showSizeChanger: false,
        showTotal: (count) => `총 ${formatNumber(count)}묶음`,
        onChange: onPageChange,
      }}
    />
  );
}
