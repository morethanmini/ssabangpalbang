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
  changePartnerStatus,
  deletePartner,
  getPartner,
  getPartnerAudits,
  partnerKeys,
  reviewPartner,
  type Partner,
  type PartnerAudit,
  type PartnerDecision,
  type PartnerReviewChecks,
  type PartnerStatus,
} from '@/api/partners';
import { BRAND } from '@/brand';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { BmPhotoManager } from '@/features/bm/photos/BmPhotoManager';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { REGION_OPTIONS } from '@/pages/bm/ads/campaignModel';
import { formatAdminId, formatDateTime, formatNumber } from '@/utils/format';

import {
  AUDIT_ACTION_LABELS,
  DECISION_LABELS,
  missingForSubmission,
  nextStatuses,
  PARTNER_ERROR_COPY,
  PARTNER_STATUS_COLORS,
  PARTNER_STATUS_LABELS,
  partnerBlockerLabel,
  SERVICE_TYPE_LABELS,
  transitionLabel,
} from './partnerModel';

const STALE_CODES = ['PARTNER_VERSION_CONFLICT', 'PARTNER_STATUS_INVALID'];

type Action = { kind: 'status'; to: PartnerStatus } | { kind: 'delete' } | { kind: 'review' };

const regionName = (code: string) =>
  REGION_OPTIONS.find((option) => option.value === code)?.label ?? code;
const won = (value: number | null) => (value === null ? '—' : `${formatNumber(value)}원`);

export function PartnerDrawer({
  id,
  onClose,
  onEdit,
}: {
  id: number | null;
  onClose: () => void;
  onEdit: (partner: Partner) => void;
}) {
  return (
    <Drawer open={id !== null} onClose={onClose} title="제휴 상세" size={640} destroyOnHidden>
      {id !== null && <PartnerDetail key={id} id={id} onClose={onClose} onEdit={onEdit} />}
    </Drawer>
  );
}

function PartnerDetail({
  id,
  onClose,
  onEdit,
}: {
  id: number;
  onClose: () => void;
  onEdit: (partner: Partner) => void;
}) {
  const queryClient = useQueryClient();
  const { message } = AntApp.useApp();
  const query = useQuery({ queryKey: partnerKeys.detail(id), queryFn: () => getPartner(id) });
  const businessId = query.data?.businessId;
  const business = useQuery({
    queryKey: businessKeys.detail(businessId ?? 0),
    queryFn: () => getBusiness(businessId as number),
    enabled: businessId !== undefined,
  });
  const audits = useQuery({
    queryKey: partnerKeys.audits(id),
    queryFn: () => getPartnerAudits(id),
  });
  const [action, setAction] = useState<Action | null>(null);

  const refreshAfterError = (error: unknown): boolean => {
    if (isNotFoundError(error)) {
      message.warning(PARTNER_ERROR_COPY.PARTNER_NOT_FOUND);
      void queryClient.invalidateQueries({ queryKey: partnerKeys.lists() });
      queryClient.removeQueries({ queryKey: partnerKeys.detail(id) });
      onClose();
      return true;
    }
    if (STALE_CODES.some((code) => hasErrorCode(error, code))) {
      void queryClient.invalidateQueries({ queryKey: partnerKeys.all });
      void queryClient.invalidateQueries({ queryKey: businessKeys.all });
    }
    return false;
  };
  const refreshAfterChange = () => {
    void queryClient.invalidateQueries({ queryKey: partnerKeys.all });
  };

  if (query.isLoading) return <Skeleton active paragraph={{ rows: 10 }} />;
  if (query.isError || !query.data)
    return <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />;

  const partner = query.data;
  const d = partner.details;
  const c = d.content;
  const p = c.priceGuidance;

  return (
    <Flex vertical gap={16}>
      <Flex gap={8} align="center" wrap>
        <Typography.Title level={4} style={{ margin: 0 }}>
          {c.displayName}
        </Typography.Title>
        <Tag color={PARTNER_STATUS_COLORS[partner.status]}>
          {PARTNER_STATUS_LABELS[partner.status]}
        </Tag>
        <Tag>{SERVICE_TYPE_LABELS[d.serviceType]}</Tag>
      </Flex>

      <Alert
        type={partner.readiness.candidateEligible ? 'success' : 'info'}
        showIcon
        title={
          partner.readiness.candidateEligible ? '노출 후보 준비 완료' : '아직 노출 후보가 아니에요'
        }
        description={
          <Flex vertical gap={4}>
            {partner.readiness.blockers.length > 0 && (
              <span>
                막는 이유: {partner.readiness.blockers.map(partnerBlockerLabel).join(', ')}
              </span>
            )}
            <span style={{ color: BRAND.muted }}>
              앱 제휴 노출·문의 기능은 아직 꺼져 있어, 준비가 끝나도 사용자에게 보이지 않아요.
            </span>
          </Flex>
        }
      />

      <Descriptions column={1} size="small" bordered>
        <Descriptions.Item label="업체">
          {business.data?.details.businessName ?? `업체 #${partner.businessId}`}
        </Descriptions.Item>
        <Descriptions.Item label="서비스 지역">
          {d.serviceRegionCodes.map(regionName).join(', ')}
        </Descriptions.Item>
        <Descriptions.Item label="소개">
          <Typography.Paragraph style={{ margin: 0, whiteSpace: 'pre-wrap' }}>
            {c.introduction}
          </Typography.Paragraph>
        </Descriptions.Item>
        <Descriptions.Item label="공개 상담처">{c.publicContact}</Descriptions.Item>
        <Descriptions.Item label="가격 안내">
          {p.mode === 'UNKNOWN'
            ? '안내 안 함'
            : `${p.mode === 'FROM' ? `${won(p.minWon)}부터` : `${won(p.minWon)} ~ ${won(p.maxWon)}`} · ${p.basis ?? ''} · 기준일 ${p.asOf}`}
        </Descriptions.Item>
        <Descriptions.Item label="사례">
          {c.workCases.length ? c.workCases.map((w) => w.title).join(', ') : '—'}
        </Descriptions.Item>
        <Descriptions.Item label="계약">
          {c.contract
            ? `${c.contract.reference ?? '—'} ${c.contract.version ?? ''} · ${formatDateTime(c.contract.startsAt)} ~ ${formatDateTime(c.contract.endsAt)}`
            : '—'}
        </Descriptions.Item>
        <Descriptions.Item label="등록·수정">
          {formatDateTime(partner.createdAt)} {formatAdminId(partner.createdByAdminId)} /{' '}
          {formatDateTime(partner.updatedAt)} {formatAdminId(partner.updatedByAdminId)}
        </Descriptions.Item>
      </Descriptions>

      <Flex gap={8} wrap>
        <Button onClick={() => onEdit(partner)}>내용 수정</Button>
        {partner.status === 'PENDING_REVIEW' && (
          <Button
            type="primary"
            disabled={!business.data}
            onClick={() => setAction({ kind: 'review' })}
          >
            검수
          </Button>
        )}
        {nextStatuses(partner.status).map((to) => (
          <Button key={to} onClick={() => setAction({ kind: 'status', to })}>
            {transitionLabel(partner.status, to)}
          </Button>
        ))}
        <Button danger onClick={() => setAction({ kind: 'delete' })}>
          삭제
        </Button>
      </Flex>

      <Divider titlePlacement="start">사진(선택)</Divider>
      <BmPhotoManager
        target={{ resource: 'partners', id: partner.partnerId }}
        onApplied={refreshAfterChange}
      />

      <Divider titlePlacement="start">변경·검수 이력</Divider>
      <AuditTable audits={audits.data?.items} loading={audits.isLoading} />

      <ReasonModal
        partner={partner}
        action={action?.kind === 'review' ? null : action}
        onClose={() => setAction(null)}
        onSaved={(deleted) => {
          setAction(null);
          if (deleted) {
            void queryClient.invalidateQueries({ queryKey: partnerKeys.lists() });
            queryClient.removeQueries({ queryKey: partnerKeys.detail(id) });
            onClose();
          } else refreshAfterChange();
        }}
        onError={refreshAfterError}
      />
      {business.data && (
        <ReviewModal
          partner={partner}
          businessVersion={business.data.version}
          open={action?.kind === 'review'}
          onClose={() => setAction(null)}
          onSaved={() => {
            setAction(null);
            refreshAfterChange();
          }}
          onError={refreshAfterError}
        />
      )}
    </Flex>
  );
}

function AuditTable({ audits, loading }: { audits?: PartnerAudit[]; loading: boolean }) {
  return (
    <Table<PartnerAudit>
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
            const action = AUDIT_ACTION_LABELS[a.action] ?? a.action;
            const decision = a.review ? ` · ${DECISION_LABELS[a.review.decision]}` : '';
            const status =
              a.toStatus && a.fromStatus !== a.toStatus
                ? ` · ${a.fromStatus ? PARTNER_STATUS_LABELS[a.fromStatus] : '—'} → ${PARTNER_STATUS_LABELS[a.toStatus]}`
                : '';
            return `${action}${decision}${status}`;
          },
        },
        { title: '사유', render: (_, a) => a.reason ?? '—' },
        { title: '관리자', width: 90, render: (_, a) => formatAdminId(a.actorAdminId) },
      ]}
    />
  );
}

/** 상태 변경·삭제. 검수 요청은 계약 자료가 빠졌으면 먼저 보여 주고 막습니다. */
function ReasonModal({
  partner,
  action,
  onClose,
  onSaved,
  onError,
}: {
  partner: Partner;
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
        await deletePartner(partner.partnerId, partner.version, reason.trim());
      else await changePartnerStatus(partner.partnerId, partner.version, next.to, reason.trim());
    },
  });

  const submitting = action?.kind === 'status' && action.to === 'PENDING_REVIEW';
  const missing = submitting ? missingForSubmission(partner.details) : [];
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
        if (!onError(caught)) setError(describeApiError(caught, PARTNER_ERROR_COPY));
      }
    });

  const isDelete = action?.kind === 'delete';
  const name = partner.details.content.displayName;
  return (
    <Modal
      open={action !== null}
      title={
        !action
          ? ''
          : action.kind === 'delete'
            ? `${name} 삭제`
            : `${transitionLabel(partner.status, action.to)}: ${name}`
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
            title="검수 요청 전에 채워야 할 계약 자료가 있어요."
            description={missing.join(', ')}
          />
        )}
        {submitting && !blocked && (
          <Alert type="info" showIcon title="업체가 활성 상태여야 검수 요청이 돼요." />
        )}
        {isDelete && (
          <Alert
            type="warning"
            showIcon
            title="삭제하면 목록에서 사라지고 되돌릴 수 없어요."
            description="변경·검수 이력은 보존돼요. 업체당 제휴는 하나라서, 삭제하면 이 업체로 제휴를 다시 등록할 수 없어요."
          />
        )}
        {action?.kind === 'status' && partner.status === 'ACTIVE' && (
          <Alert type="warning" showIcon title="다시 노출 후보가 되려면 재검수를 거쳐야 해요." />
        )}
        <Input.TextArea
          value={reason}
          onChange={(event) => setReason(event.target.value)}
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

const CHECK_LABELS: Record<keyof PartnerReviewChecks, string> = {
  contract: '계약 참조·버전·기간이 맞다',
  rights: '사례·사진 사용권이 있다',
  contact: '공개 상담처가 업체 확인을 거쳤다',
  priceGuidance: '가격 안내가 과장 없이 근거와 맞다',
};
const NO_CHECKS: PartnerReviewChecks = {
  contract: false,
  rights: false,
  contact: false,
  priceGuidance: false,
};

/** 검수: 승인·보완 요청·반려. 승인은 네 항목을 모두 확인해야 합니다. */
function ReviewModal({
  partner,
  businessVersion,
  open,
  onClose,
  onSaved,
  onError,
}: {
  partner: Partner;
  businessVersion: number;
  open: boolean;
  onClose: () => void;
  onSaved: () => void;
  onError: (error: unknown) => boolean;
}) {
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [decision, setDecision] = useState<PartnerDecision>('APPROVE');
  const [checks, setChecks] = useState<PartnerReviewChecks>(NO_CHECKS);
  const [evidence, setEvidence] = useState('');
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const mutation = useMutation({
    mutationFn: (evidenceReferences: string[]) =>
      reviewPartner(partner.partnerId, partner.version, businessVersion, {
        decision,
        checks,
        evidenceReferences,
        reason: reason.trim(),
      }),
  });

  const evidenceReferences = evidence
    .split('\n')
    .map((line) => line.trim())
    .filter(Boolean);
  const allChecked = Object.values(checks).every(Boolean);
  const missing = decision === 'APPROVE' ? missingForSubmission(partner.details) : [];
  const ready =
    reason.trim() !== '' &&
    evidenceReferences.length >= 1 &&
    evidenceReferences.length <= 20 &&
    evidenceReferences.every((line) => line.length <= 500) &&
    (decision !== 'APPROVE' || (allChecked && missing.length === 0));

  const reset = () => {
    setDecision('APPROVE');
    setChecks(NO_CHECKS);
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
        await mutation.mutateAsync(evidenceReferences);
        message.success(`${DECISION_LABELS[decision]} 처리했어요.`);
        reset();
        onSaved();
      } catch (caught) {
        if (!onError(caught)) setError(describeApiError(caught, PARTNER_ERROR_COPY));
      }
    });

  return (
    <Modal
      open={open}
      title={`검수: ${partner.details.content.displayName}`}
      okText={DECISION_LABELS[decision]}
      okButtonProps={{ disabled: !ready, danger: decision === 'REJECT' }}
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
          onChange={(value) => setDecision(value as PartnerDecision)}
          options={(Object.keys(DECISION_LABELS) as PartnerDecision[]).map((value) => ({
            value,
            label: DECISION_LABELS[value],
          }))}
        />
        {missing.length > 0 && (
          <Alert
            type="warning"
            showIcon
            title="승인 전에 채워야 할 계약 자료가 있어요."
            description={missing.join(', ')}
          />
        )}
        <Flex vertical gap={4}>
          {(Object.keys(CHECK_LABELS) as (keyof PartnerReviewChecks)[]).map((key) => (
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
          onChange={(event) => setEvidence(event.target.value)}
          rows={3}
          placeholder="검수 근거 참조(한 줄에 하나, 1~20개). 비밀 링크·개인정보는 넣지 마세요."
        />
        <Input.TextArea
          value={reason}
          onChange={(event) => setReason(event.target.value)}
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
