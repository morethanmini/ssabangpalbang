import { ReloadOutlined } from '@ant-design/icons';
import { useQuery } from '@tanstack/react-query';
import { Alert, Button, Card, Flex, Select, Table, Tag, Typography } from 'antd';
import { useState } from 'react';

import { QueryErrorResult } from '@/components/QueryErrorResult';
import {
  listApplications,
  RESIDENCE_PAGE_SIZE,
  verificationKeys,
} from '@/features/verifications/api';
import {
  DOCUMENT_LABEL,
  OPEN_STATUSES,
  STATUS_COLOR,
  STATUS_LABEL,
  waitingDays,
} from '@/features/verifications/model';
import {
  RESIDENCE_STATUSES,
  type ResidenceListItem,
  type ResidenceStatus,
} from '@/features/verifications/types';
import { EMPTY_LABEL, formatAdminId, formatDateTime } from '@/utils/format';

import { ResidenceApplicationDrawer } from './ResidenceApplicationDrawer';
import { isBlocking, ResidenceBlockedResult } from './ResidenceBlockedResult';
import type { VisitTarget } from './VisitCertificationTab';

const OPEN = 'OPEN';
const STATUS_OPTIONS = [
  { label: '열린 신청(제출·심사 중·보완)', value: OPEN },
  ...RESIDENCE_STATUSES.map((status) => ({ label: STATUS_LABEL[status], value: status })),
];

/** 응답 목표 영업일 3일(PM-010). 달력 기준 3일을 넘으면 강조만 합니다. */
const WAITING_WARN_DAYS = 3;

export function ResidenceApplicationsTab({
  onOpenVisit,
}: {
  onOpenVisit: (target: VisitTarget) => void;
}) {
  const [status, setStatus] = useState<ResidenceStatus | null>(null);
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<string | null>(null);

  const query = useQuery({
    queryKey: verificationKeys.residenceList(status, page),
    queryFn: ({ signal }) => listApplications(status, page, signal),
    retry: false,
  });

  if (query.isError && isBlocking(query.error))
    return <ResidenceBlockedResult error={query.error} />;

  return (
    <Card size="small">
      <Flex gap={8} wrap align="center" style={{ marginBottom: 12 }}>
        <Select
          style={{ width: 240 }}
          value={status ?? OPEN}
          options={STATUS_OPTIONS}
          onChange={(value) => {
            setStatus(value === OPEN ? null : (value as ResidenceStatus));
            setPage(0);
          }}
        />
        <Button
          icon={<ReloadOutlined />}
          loading={query.isFetching}
          onClick={() => void query.refetch()}
        >
          새로고침
        </Button>
        <Typography.Text type="secondary">
          응답 목표: 제출 후 영업일 3일. 열린 신청은 오래 기다린 순이에요.
        </Typography.Text>
      </Flex>
      {query.isError && (
        <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />
      )}
      {!query.isError && (
        <Table<ResidenceListItem>
          size="small"
          rowKey="applicationId"
          loading={query.isLoading}
          dataSource={query.data?.content ?? []}
          locale={{ emptyText: '심사할 신청이 없어요' }}
          onRow={(row) => ({
            onClick: () => setSelected(row.applicationId),
            style: { cursor: 'pointer' },
          })}
          pagination={{
            current: page + 1,
            pageSize: RESIDENCE_PAGE_SIZE,
            total: query.data?.totalElements ?? 0,
            showSizeChanger: false,
            onChange: (next) => setPage(next - 1),
          }}
          columns={[
            {
              title: '회원',
              render: (_, r) => `${r.nickname ?? '(닉네임 없음)'} · #${r.memberId}`,
            },
            { title: '단지', render: (_, r) => r.apartmentName ?? `아파트 #${r.apartmentId}` },
            { title: '서류', render: (_, r) => DOCUMENT_LABEL[r.documentType] },
            {
              title: '상태',
              render: (_, r) => (
                <Tag color={STATUS_COLOR[r.status]}>
                  {STATUS_LABEL[r.status]}
                  {r.round > 1 ? ` · ${r.round}회차` : ''}
                </Tag>
              ),
            },
            { title: '제출', render: (_, r) => formatDateTime(r.submittedAt) },
            {
              title: '대기',
              render: (_, r) => {
                if (!OPEN_STATUSES.includes(r.status)) return EMPTY_LABEL;
                const days = waitingDays(r.submittedAt);
                if (days === null) return EMPTY_LABEL;
                return (
                  <Typography.Text type={days > WAITING_WARN_DAYS ? 'danger' : undefined}>
                    {days}일
                  </Typography.Text>
                );
              },
            },
            { title: '담당', render: (_, r) => formatAdminId(r.reviewerAdminId) },
          ]}
        />
      )}
      {query.data && query.data.totalElements > 0 && status === null && (
        <Alert
          style={{ marginTop: 12 }}
          type="info"
          showIcon
          title="보완 요청은 신청자가 다시 내야 심사할 수 있어요. 기한(14일)이 지나면 자동으로 취소돼요."
        />
      )}
      <ResidenceApplicationDrawer
        applicationId={selected}
        onClose={() => setSelected(null)}
        onOpenVisit={(target) => {
          setSelected(null);
          onOpenVisit(target);
        }}
      />
    </Card>
  );
}
