import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  App as AntApp,
  Alert,
  Button,
  Checkbox,
  Descriptions,
  Divider,
  Drawer,
  Flex,
  Input,
  Modal,
  Segmented,
  Skeleton,
  Table,
  Tag,
  Typography,
} from 'antd';
import { useState } from 'react';

import { describeApiError, hasErrorCode, isNotFoundError } from '@/api/apiErrors';
import { businessKeys, getBusiness } from '@/api/businesses';
import {
  campaignKeys,
  changeCampaignStatus,
  deleteCampaign,
  getCampaign,
  getCampaignAudits,
  reviewCampaign,
  type Campaign,
  type CampaignAudit,
  type CampaignReview,
  type CampaignStatus,
} from '@/api/campaigns';
import { BRAND } from '@/brand';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { BmPhotoManager } from '@/features/bm/photos/BmPhotoManager';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { formatAdminId, formatDateTime, formatNumber } from '@/utils/format';

import {
  blockerLabel,
  CAMPAIGN_AUDIT_ACTION_LABELS,
  CAMPAIGN_DECISION_LABELS,
  CAMPAIGN_ERROR_COPY,
  CAMPAIGN_STATUS_COLORS,
  CAMPAIGN_STATUS_LABELS,
  CAMPAIGN_TYPE_LABELS,
  missingForSubmission,
  NEXT_STATUSES,
  PHASE_LABELS,
  PLACEMENT_LABELS,
  REGION_OPTIONS,
  transitionLabel,
} from './campaignModel';

const STALE_CODES = [
  'CAMPAIGN_VERSION_CONFLICT',
  'CAMPAIGN_REVISION_CONFLICT',
  'CAMPAIGN_STATUS_INVALID',
];

type Action = { kind: 'status'; to: CampaignStatus } | { kind: 'delete' } | { kind: 'review' };

const won = (value: number | null | undefined) =>
  value === null || value === undefined ? '—' : `${formatNumber(value)}원`;
const or = (value: string | number | null | undefined) =>
  value === null || value === undefined || value === '' ? '—' : String(value);

export function CampaignDrawer({
  id,
  onClose,
  onEdit,
}: {
  id: number | null;
  onClose: () => void;
  onEdit: (campaign: Campaign) => void;
}) {
  return (
    <Drawer open={id !== null} onClose={onClose} title="광고 상세" size={640} destroyOnHidden>
      {id !== null && <CampaignDetail key={id} id={id} onClose={onClose} onEdit={onEdit} />}
    </Drawer>
  );
}

function CampaignDetail({
  id,
  onClose,
  onEdit,
}: {
  id: number;
  onClose: () => void;
  onEdit: (campaign: Campaign) => void;
}) {
  const queryClient = useQueryClient();
  const { message } = AntApp.useApp();
  const query = useQuery({ queryKey: campaignKeys.detail(id), queryFn: () => getCampaign(id) });
  const businessId = query.data?.businessId;
  const business = useQuery({
    queryKey: businessKeys.detail(businessId ?? 0),
    queryFn: () => getBusiness(businessId as number),
    enabled: businessId !== undefined,
  });
  const audits = useQuery({
    queryKey: campaignKeys.audits(id),
    queryFn: () => getCampaignAudits(id),
  });
  const [action, setAction] = useState<Action | null>(null);

  /** 다시 불러오기·닫기로 처리해 안내했으면 true */
  const refreshAfterError = (error: unknown): boolean => {
    if (isNotFoundError(error)) {
      message.warning(CAMPAIGN_ERROR_COPY.CAMPAIGN_NOT_FOUND);
      void queryClient.invalidateQueries({ queryKey: campaignKeys.lists() });
      queryClient.removeQueries({ queryKey: campaignKeys.detail(id) });
      onClose();
      return true;
    }
    if (STALE_CODES.some((code) => hasErrorCode(error, code))) {
      void queryClient.invalidateQueries({ queryKey: campaignKeys.all });
    }
    return false;
  };

  const refreshAfterChange = () => {
    void queryClient.invalidateQueries({ queryKey: campaignKeys.all });
  };

  if (query.isLoading) return <Skeleton active paragraph={{ rows: 10 }} />;
  if (query.isError || !query.data)
    return <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />;

  const campaign = query.data;
  const d = campaign.details;
  const { eligibility } = campaign;
  const blockers = eligibility.blockers.filter((code) => code !== 'EXTERNAL_DISPLAY_DISABLED');
  const regionName = REGION_OPTIONS.find((option) => option.value === d.regionCode)?.label;

  return (
    <Flex vertical gap={16}>
      <Flex gap={8} align="center" wrap>
        <Typography.Title level={4} style={{ margin: 0 }}>
          {d.title ?? d.siteName ?? `광고 #${campaign.campaignId}`}
        </Typography.Title>
        <Tag color={CAMPAIGN_STATUS_COLORS[campaign.status]}>
          {CAMPAIGN_STATUS_LABELS[campaign.status]}
        </Tag>
        <Tag>소재 {campaign.revision}판</Tag>
      </Flex>

      <Alert
        type={eligibility.contentEligible ? 'success' : 'info'}
        showIcon
        title={`노출 준비: ${PHASE_LABELS[eligibility.phase] ?? eligibility.phase}`}
        description={
          <Flex vertical gap={4}>
            {blockers.length > 0 && <span>막는 이유: {blockers.map(blockerLabel).join(', ')}</span>}
            <span style={{ color: BRAND.muted }}>
              앱 광고 노출 기능은 아직 꺼져 있어, 준비가 끝나도 사용자에게 보이지 않아요.
            </span>
          </Flex>
        }
      />

      <Descriptions column={1} size="small" bordered>
        <Descriptions.Item label="광고주">
          {business.data?.details.businessName ?? `업체 #${campaign.businessId}`}
        </Descriptions.Item>
        <Descriptions.Item label="유형·노출 위치">
          {d.type ? CAMPAIGN_TYPE_LABELS[d.type] : '—'} ·{' '}
          {d.placements.length ? d.placements.map((p) => PLACEMENT_LABELS[p]).join(', ') : '—'}
        </Descriptions.Item>
        <Descriptions.Item label="현장">
          {or(d.siteName)} / {or(d.address)} / {regionName ?? '—'}
        </Descriptions.Item>
        <Descriptions.Item label="광고 기간">
          {formatDateTime(d.startsAt)} ~ {formatDateTime(d.endsAt)}
        </Descriptions.Item>
        <Descriptions.Item label="공식 링크">{or(d.landingUrl)}</Descriptions.Item>
        <Descriptions.Item label="공개 상담처">{or(d.publicContact)}</Descriptions.Item>
        <Descriptions.Item label="공급">
          전체 {or(d.supply?.totalUnits)} · 잔여 {or(d.supply?.availableUnits)} · 기준일{' '}
          {or(d.supply?.asOf)} · 출처 {or(d.supply?.source)}
        </Descriptions.Item>
        <Descriptions.Item label="가격">
          {won(d.price?.minWon)} ~ {won(d.price?.maxWon)} ({or(d.price?.basis)}) · 기준일{' '}
          {or(d.price?.asOf)} · 출처 {or(d.price?.source)}
        </Descriptions.Item>
        <Descriptions.Item label="소재 근거">
          {or(d.material?.reference)} / 사용권 {or(d.material?.rightsEvidence)}
        </Descriptions.Item>
        <Descriptions.Item label="계약">
          {or(d.contract?.reference)} {or(d.contract?.version)} ·{' '}
          {formatDateTime(d.contract?.startsAt)} ~ {formatDateTime(d.contract?.endsAt)}
        </Descriptions.Item>
        <Descriptions.Item label="예산">{won(d.budgetWon)}</Descriptions.Item>
        <Descriptions.Item label="등록·수정">
          {formatDateTime(campaign.createdAt)} {formatAdminId(campaign.createdByAdminId)} /{' '}
          {formatDateTime(campaign.updatedAt)} {formatAdminId(campaign.updatedByAdminId)}
        </Descriptions.Item>
      </Descriptions>

      <Flex gap={8} wrap>
        <Button onClick={() => onEdit(campaign)}>소재 수정</Button>
        {campaign.status === 'PENDING_REVIEW' && (
          <Button type="primary" onClick={() => setAction({ kind: 'review' })}>
            검수
          </Button>
        )}
        {NEXT_STATUSES[campaign.status].map((to) => (
          <Button key={to} onClick={() => setAction({ kind: 'status', to })}>
            {transitionLabel(campaign.status, to)}
          </Button>
        ))}
        <Button danger onClick={() => setAction({ kind: 'delete' })}>
          삭제
        </Button>
      </Flex>

      <Divider titlePlacement="start">사진</Divider>
      <BmPhotoManager
        target={{ resource: 'presale-campaigns', id: campaign.campaignId }}
        onApplied={refreshAfterChange}
      />

      <Divider titlePlacement="start">변경·검수 이력</Divider>
      {audits.isError ? (
        <Alert type="warning" showIcon title="변경 이력을 불러오지 못했어요." />
      ) : (
        <AuditTable audits={audits.data?.items} loading={audits.isLoading} />
      )}

      <ReasonModal
        campaign={campaign}
        action={action?.kind === 'review' ? null : action}
        onClose={() => setAction(null)}
        onSaved={(deleted) => {
          setAction(null);
          if (deleted) {
            void queryClient.invalidateQueries({ queryKey: campaignKeys.lists() });
            queryClient.removeQueries({ queryKey: campaignKeys.detail(id) });
            onClose();
          } else refreshAfterChange();
        }}
        onError={refreshAfterError}
      />
      <ReviewModal
        campaign={campaign}
        open={action?.kind === 'review'}
        onClose={() => setAction(null)}
        onSaved={() => {
          setAction(null);
          refreshAfterChange();
        }}
        onError={refreshAfterError}
      />
    </Flex>
  );
}

function setText(setter: (value: string) => void) {
  return (event: { target: { value: string } }) => setter(event.target.value);
}

/** 상태 변경·삭제. 검수 요청은 빠진 자료가 있으면 먼저 보여 주고 막습니다. */
function AuditTable({ audits, loading }: { audits?: CampaignAudit[]; loading: boolean }) {
  return (
    <Table<CampaignAudit>
      size="small"
      rowKey="auditId"
      loading={loading}
      dataSource={audits}
      pagination={false}
      columns={[
        { title: '시각', width: 140, render: (_, a) => formatDateTime(a.createdAt) },
        {
          title: '내용',
          render: (_, a) => {
            const action = CAMPAIGN_AUDIT_ACTION_LABELS[a.action] ?? a.action;
            const decision = a.decision ? ` · ${CAMPAIGN_DECISION_LABELS[a.decision]}` : '';
            const status =
              a.fromStatus && a.fromStatus !== a.toStatus
                ? ` · ${CAMPAIGN_STATUS_LABELS[a.fromStatus]} → ${CAMPAIGN_STATUS_LABELS[a.toStatus]}`
                : '';
            return `${action}${decision}${status}`;
          },
        },
        { title: '사유', render: (_, a) => a.reason },
        { title: '관리자', width: 90, render: (_, a) => formatAdminId(a.actorAdminId) },
      ]}
    />
  );
}

function ReasonModal({
  campaign,
  action,
  onClose,
  onSaved,
  onError,
}: {
  campaign: Campaign;
  action: Exclude<Action, { kind: 'review' }> | null;
  onClose: () => void;
  onSaved: (deleted: boolean) => void;
  onError: (error: unknown) => boolean;
}) {
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const mutation = useMutation({
    mutationFn: async (next: Exclude<Action, { kind: 'review' }>) => {
      if (next.kind === 'delete')
        await deleteCampaign(campaign.campaignId, campaign.version, reason.trim());
      else
        await changeCampaignStatus(campaign.campaignId, campaign.version, next.to, reason.trim());
    },
  });

  const submitting = action?.kind === 'status' && action.to === 'PENDING_REVIEW';
  const missing = submitting ? missingForSubmission(campaign.details) : [];
  const blocked = missing.length > 0;

  const reset = () => {
    setReason('');
    setError(null);
  };
  const close = () => {
    if (mutation.isPending) return;
    reset();
    onClose();
  };
  const confirm = () =>
    singleFlight(async () => {
      if (!action || !reason.trim() || blocked) return;
      setError(null);
      try {
        await mutation.mutateAsync(action);
        message.success(action.kind === 'delete' ? '삭제했어요.' : '상태를 바꿨어요.');
        reset();
        onSaved(action.kind === 'delete');
      } catch (caught) {
        if (!onError(caught)) setError(describeApiError(caught, CAMPAIGN_ERROR_COPY));
      }
    });

  const isDelete = action?.kind === 'delete';
  const name =
    campaign.details.title ?? campaign.details.siteName ?? `광고 #${campaign.campaignId}`;
  return (
    <Modal
      open={action !== null}
      title={
        !action
          ? ''
          : action.kind === 'delete'
            ? `${name} 삭제`
            : `${transitionLabel(campaign.status, action.to)}: ${name}`
      }
      okText={isDelete ? '삭제' : '변경'}
      okButtonProps={{ danger: isDelete, disabled: !reason.trim() || blocked }}
      cancelText="취소"
      confirmLoading={mutation.isPending}
      onOk={() => void confirm()}
      onCancel={close}
      mask={{ closable: false }}
      destroyOnHidden
    >
      <Flex vertical gap={12}>
        {blocked && (
          <Alert
            type="warning"
            showIcon
            title="검수 요청 전에 채워야 할 자료가 있어요."
            description={missing.join(', ')}
          />
        )}
        {submitting && !blocked && (
          <Alert type="info" showIcon title="광고주 업체가 활성 상태여야 검수 요청이 돼요." />
        )}
        {isDelete && (
          <Alert
            type="warning"
            showIcon
            title="삭제하면 목록에서 사라지고 되돌릴 수 없어요."
            description="소재·검수·변경 이력은 보존돼요."
          />
        )}
        {action?.kind === 'status' && campaign.status === 'APPROVED' && (
          <Alert type="warning" showIcon title="다시 노출하려면 재검수를 거쳐야 해요." />
        )}
        <Input.TextArea
          value={reason}
          onChange={setText(setReason)}
          maxLength={500}
          showCount
          rows={3}
          placeholder="사유(감사 이력에 남아요)"
        />
        {error && <Alert type="error" showIcon title={error} />}
      </Flex>
    </Modal>
  );
}

const CHECK_LABELS: Record<keyof CampaignReview['checks'], string> = {
  contract: '계약 참조·버전·기간이 맞다',
  rights: '소재·사진 사용권이 있다',
  source: '공급·가격 출처와 기준일이 맞다',
  claims: '광고 문구에 과장·허위가 없다',
};

/** 현재 소재 판(revision)을 검수합니다. 승인은 네 항목을 모두 확인해야 합니다. */
function ReviewModal({
  campaign,
  open,
  onClose,
  onSaved,
  onError,
}: {
  campaign: Campaign;
  open: boolean;
  onClose: () => void;
  onSaved: () => void;
  onError: (error: unknown) => boolean;
}) {
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [decision, setDecision] = useState<CampaignReview['decision']>('APPROVE');
  const [checks, setChecks] = useState<CampaignReview['checks']>({
    contract: false,
    rights: false,
    source: false,
    claims: false,
  });
  const [evidence, setEvidence] = useState('');
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const mutation = useMutation({
    mutationFn: (review: CampaignReview) =>
      reviewCampaign(campaign.campaignId, campaign.version, campaign.revision, review),
  });

  const evidenceReferences = evidence
    .split('\n')
    .map((line) => line.trim())
    .filter(Boolean);
  const allChecked = Object.values(checks).every(Boolean);
  const ready =
    reason.trim() !== '' &&
    evidenceReferences.length >= 1 &&
    evidenceReferences.length <= 20 &&
    evidenceReferences.every((line) => line.length <= 500) &&
    (decision === 'REQUEST_CHANGES' || allChecked);

  const reset = () => {
    setDecision('APPROVE');
    setChecks({ contract: false, rights: false, source: false, claims: false });
    setEvidence('');
    setReason('');
    setError(null);
  };
  const close = () => {
    if (mutation.isPending) return;
    reset();
    onClose();
  };
  const confirm = () =>
    singleFlight(async () => {
      if (!ready) return;
      setError(null);
      try {
        await mutation.mutateAsync({ decision, checks, evidenceReferences, reason: reason.trim() });
        message.success(decision === 'APPROVE' ? '승인했어요.' : '보완을 요청했어요.');
        reset();
        onSaved();
      } catch (caught) {
        if (!onError(caught)) setError(describeApiError(caught, CAMPAIGN_ERROR_COPY));
      }
    });

  return (
    <Modal
      open={open}
      title={`검수: 소재 ${campaign.revision}판`}
      okText={decision === 'APPROVE' ? '승인' : '보완 요청'}
      okButtonProps={{ disabled: !ready }}
      cancelText="취소"
      confirmLoading={mutation.isPending}
      onOk={() => void confirm()}
      onCancel={close}
      mask={{ closable: false }}
      destroyOnHidden
    >
      <Flex vertical gap={12}>
        <Segmented
          value={decision}
          onChange={(value) => setDecision(value as CampaignReview['decision'])}
          options={[
            { value: 'APPROVE', label: '승인' },
            { value: 'REQUEST_CHANGES', label: '보완 요청' },
          ]}
        />
        <Flex vertical gap={4}>
          {(Object.keys(CHECK_LABELS) as (keyof CampaignReview['checks'])[]).map((key) => (
            <Checkbox
              key={key}
              checked={checks[key]}
              onChange={(event) => setChecks({ ...checks, [key]: event.target.checked })}
            >
              {CHECK_LABELS[key]}
            </Checkbox>
          ))}
          {decision === 'APPROVE' && !allChecked && (
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              승인하려면 네 항목을 모두 확인해야 해요.
            </Typography.Text>
          )}
        </Flex>
        <Input.TextArea
          value={evidence}
          onChange={setText(setEvidence)}
          rows={3}
          placeholder="검수 근거 참조(한 줄에 하나, 1~20개). 비밀 링크·개인정보는 넣지 마세요."
        />
        <Input.TextArea
          value={reason}
          onChange={setText(setReason)}
          maxLength={500}
          showCount
          rows={2}
          placeholder="검수 사유(감사 이력에 남아요)"
        />
        {error && <Alert type="error" showIcon title={error} />}
      </Flex>
    </Modal>
  );
}
