import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  App as AntApp,
  Alert,
  Button,
  Checkbox,
  Col,
  Descriptions,
  Divider,
  Drawer,
  Flex,
  Input,
  Modal,
  Row,
  Segmented,
  Skeleton,
  Table,
  Tag,
  Typography,
} from 'antd';
import { useState } from 'react';

import { describeApiError, hasErrorCode, isNotFoundError } from '@/api/apiErrors';
import {
  brokerKeys,
  changeBrokerStatus,
  deleteBrokerOffice,
  getBrokerAudits,
  getBrokerOffice,
  reviewBrokerOffice,
  type BrokerAudit,
  type BrokerChecks,
  type BrokerDecision,
  type BrokerOffice,
  type BrokerStatus,
} from '@/api/brokerOffices';
import { businessKeys, getBusiness } from '@/api/businesses';
import { BRAND } from '@/brand';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { REGION_OPTIONS, seoulInputToInstant } from '@/pages/bm/ads/campaignModel';
import { formatAdminId, formatDateTime } from '@/utils/format';

import {
  AUDIT_ACTION_LABELS,
  BROKER_DECISION_LABELS,
  BROKER_ERROR_COPY,
  BROKER_STATUS_COLORS,
  BROKER_STATUS_LABELS,
  brokerBlockerLabel,
  brokerReviewProblems,
  brokerTransitionLabel,
  nextBrokerStatuses,
  nowSeoulInput,
} from './brokerModel';

const STALE_CODES = ['BROKER_VERSION_CONFLICT', 'BROKER_STATUS_INVALID'];

type Action = { kind: 'status'; to: BrokerStatus } | { kind: 'delete' } | { kind: 'review' };

const regionName = (code: string) =>
  REGION_OPTIONS.find((option) => option.value === code)?.label ?? code;

export function BrokerDrawer({
  id,
  onClose,
  onEdit,
}: {
  id: number | null;
  onClose: () => void;
  onEdit: (office: BrokerOffice) => void;
}) {
  return (
    <Drawer open={id !== null} onClose={onClose} title="중개사무소 상세" size={620} destroyOnHidden>
      {id !== null && <BrokerDetail key={id} id={id} onClose={onClose} onEdit={onEdit} />}
    </Drawer>
  );
}

function BrokerDetail({
  id,
  onClose,
  onEdit,
}: {
  id: number;
  onClose: () => void;
  onEdit: (office: BrokerOffice) => void;
}) {
  const queryClient = useQueryClient();
  const { message } = AntApp.useApp();
  const query = useQuery({ queryKey: brokerKeys.detail(id), queryFn: () => getBrokerOffice(id) });
  const businessId = query.data?.businessId;
  const business = useQuery({
    queryKey: businessKeys.detail(businessId ?? 0),
    queryFn: () => getBusiness(businessId as number),
    enabled: businessId !== undefined,
  });
  const audits = useQuery({ queryKey: brokerKeys.audits(id), queryFn: () => getBrokerAudits(id) });
  const [action, setAction] = useState<Action | null>(null);

  const refreshAfterError = (error: unknown): boolean => {
    if (isNotFoundError(error)) {
      message.warning(BROKER_ERROR_COPY.BROKER_NOT_FOUND);
      void queryClient.invalidateQueries({ queryKey: brokerKeys.lists() });
      queryClient.removeQueries({ queryKey: brokerKeys.detail(id) });
      onClose();
      return true;
    }
    if (STALE_CODES.some((code) => hasErrorCode(error, code))) {
      void queryClient.invalidateQueries({ queryKey: brokerKeys.all });
      void queryClient.invalidateQueries({ queryKey: businessKeys.all });
    }
    return false;
  };
  const refreshAfterChange = () => {
    void queryClient.invalidateQueries({ queryKey: brokerKeys.all });
  };

  if (query.isLoading) return <Skeleton active paragraph={{ rows: 10 }} />;
  if (query.isError || !query.data)
    return <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />;

  const office = query.data;
  const d = office.details;
  const v = office.verification;

  return (
    <Flex vertical gap={16}>
      <Flex gap={8} align="center" wrap>
        <Typography.Title level={4} style={{ margin: 0 }}>
          {d.officeName}
        </Typography.Title>
        <Tag color={BROKER_STATUS_COLORS[office.status]}>{BROKER_STATUS_LABELS[office.status]}</Tag>
      </Flex>

      <Alert
        type={office.readiness.listingReady ? 'success' : 'info'}
        showIcon
        title={
          office.readiness.listingReady ? '매물 검수 가능' : '아직 매물을 승인할 수 없는 사무소예요'
        }
        description={
          <Flex vertical gap={4}>
            {office.readiness.blockers.length > 0 && (
              <span>막는 이유: {office.readiness.blockers.map(brokerBlockerLabel).join(', ')}</span>
            )}
            <span style={{ color: BRAND.muted }}>
              앱 중개사 노출 기능은 아직 꺼져 있어, 확인이 끝나도 사용자에게 보이지 않아요.
            </span>
          </Flex>
        }
      />

      <Descriptions column={1} size="small" bordered>
        <Descriptions.Item label="업체">
          {business.data?.details.businessName ?? `업체 #${office.businessId}`}
        </Descriptions.Item>
        <Descriptions.Item label="주소">{d.address}</Descriptions.Item>
        <Descriptions.Item label="등록번호">{d.registrationNumber}</Descriptions.Item>
        <Descriptions.Item label="대표">{d.representativeName}</Descriptions.Item>
        <Descriptions.Item label="담당자">
          {d.contactName} · {d.contactPhone}
        </Descriptions.Item>
        <Descriptions.Item label="영업 지역">
          {d.serviceRegionCodes.map(regionName).join(', ')}
        </Descriptions.Item>
        {v && (
          <Descriptions.Item label="최근 확인">
            {BROKER_DECISION_LABELS[v.decision]} · {v.method} · {formatDateTime(v.checkedAt)}
            {v.validUntil ? ` (유효 ${formatDateTime(v.validUntil)}까지)` : ''}
          </Descriptions.Item>
        )}
        <Descriptions.Item label="등록·수정">
          {formatDateTime(office.createdAt)} {formatAdminId(office.createdByAdminId)} /{' '}
          {formatDateTime(office.updatedAt)} {formatAdminId(office.updatedByAdminId)}
        </Descriptions.Item>
      </Descriptions>

      <Flex gap={8} wrap>
        <Button onClick={() => onEdit(office)}>정보 수정</Button>
        {office.status === 'PENDING_REVIEW' && (
          <Button
            type="primary"
            disabled={!business.data}
            onClick={() => setAction({ kind: 'review' })}
          >
            확인 심사
          </Button>
        )}
        {nextBrokerStatuses(office.status).map((to) => (
          <Button key={to} onClick={() => setAction({ kind: 'status', to })}>
            {brokerTransitionLabel(office.status, to)}
          </Button>
        ))}
        <Button danger onClick={() => setAction({ kind: 'delete' })}>
          삭제
        </Button>
      </Flex>

      <Divider titlePlacement="start">변경·확인 이력</Divider>
      <Table<BrokerAudit>
        size="small"
        rowKey="auditId"
        loading={audits.isLoading}
        dataSource={audits.data?.items}
        pagination={false}
        columns={[
          { title: '시각', width: 140, render: (_, a) => formatDateTime(a.createdAt) },
          {
            title: '내용',
            render: (_, a) => {
              const label = AUDIT_ACTION_LABELS[a.action] ?? a.action;
              const decision = a.review ? ` · ${BROKER_DECISION_LABELS[a.review.decision]}` : '';
              const status =
                a.toStatus && a.fromStatus !== a.toStatus
                  ? ` · ${a.fromStatus ? BROKER_STATUS_LABELS[a.fromStatus] : '—'} → ${BROKER_STATUS_LABELS[a.toStatus]}`
                  : '';
              return `${label}${decision}${status}`;
            },
          },
          { title: '사유', render: (_, a) => a.reason ?? '—' },
          { title: '관리자', width: 90, render: (_, a) => formatAdminId(a.actorAdminId) },
        ]}
      />

      <ReasonModal
        office={office}
        action={action?.kind === 'review' ? null : action}
        onClose={() => setAction(null)}
        onSaved={(deleted) => {
          setAction(null);
          if (deleted) {
            void queryClient.invalidateQueries({ queryKey: brokerKeys.lists() });
            queryClient.removeQueries({ queryKey: brokerKeys.detail(id) });
            onClose();
          } else refreshAfterChange();
        }}
        onError={refreshAfterError}
      />
      {business.data && (
        <ReviewModal
          office={office}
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

function ReasonModal({
  office,
  action,
  onClose,
  onSaved,
  onError,
}: {
  office: BrokerOffice;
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
        await deleteBrokerOffice(office.officeId, office.version, reason.trim());
      else await changeBrokerStatus(office.officeId, office.version, next.to, reason.trim());
    },
  });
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
      if (!action || !reason.trim()) return;
      setError(null);
      try {
        await mutation.mutateAsync(action);
        message.success(action.kind === 'delete' ? '삭제했어요.' : '상태를 바꿨어요.');
        reset();
        onSaved(action.kind === 'delete');
      } catch (caught) {
        if (!onError(caught)) setError(describeApiError(caught, BROKER_ERROR_COPY));
      }
    });

  const isDelete = action?.kind === 'delete';
  const name = office.details.officeName;
  return (
    <Modal
      open={action !== null}
      title={
        !action
          ? ''
          : action.kind === 'delete'
            ? `${name} 삭제`
            : `${brokerTransitionLabel(office.status, action.to)}: ${name}`
      }
      okText={isDelete ? '삭제' : '변경'}
      okButtonProps={{ danger: isDelete, disabled: !reason.trim() }}
      cancelText="취소"
      confirmLoading={mutation.isPending}
      onOk={() => void confirm()}
      onCancel={close}
      mask={{ closable: false }}
      destroyOnHidden
    >
      <Flex vertical gap={12}>
        {action?.kind === 'status' && action.to === 'PENDING_REVIEW' && (
          <Alert type="info" showIcon title="업체가 활성 상태여야 확인 요청이 돼요." />
        )}
        {(isDelete || (action?.kind === 'status' && office.status === 'VERIFIED')) && (
          <Alert
            type="warning"
            showIcon
            title={
              isDelete
                ? '삭제하면 목록에서 사라지고 되돌릴 수 없어요.'
                : '바꾸는 즉시 이 사무소의 매물이 노출 후보에서 빠져요.'
            }
            description={
              isDelete
                ? '이 사무소 매물도 노출 후보에서 빠져요. 이력은 보존되고, 업체당 사무소는 하나라 같은 업체로 다시 등록할 수 없어요.'
                : '다시 쓰려면 재확인을 거쳐야 해요.'
            }
          />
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

const CHECK_LABELS: Record<keyof BrokerChecks, string> = {
  registration: '중개사무소 등록번호가 맞다',
  officeIdentity: '사무소 이름·주소가 등록 정보와 같다',
  representative: '대표 공인중개사가 맞다',
  operatingStatus: '지금 영업 중이다(휴·폐업 아님)',
};
const NO_CHECKS: BrokerChecks = {
  registration: false,
  officeIdentity: false,
  representative: false,
  operatingStatus: false,
};

/** 확인 심사: 확인·보완 요청·반려. 확인은 네 항목 모두 체크, 확인 방법·시각·근거가 필요합니다. */
function ReviewModal({
  office,
  businessVersion,
  open,
  onClose,
  onSaved,
  onError,
}: {
  office: BrokerOffice;
  businessVersion: number;
  open: boolean;
  onClose: () => void;
  onSaved: () => void;
  onError: (error: unknown) => boolean;
}) {
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [decision, setDecision] = useState<BrokerDecision>('CONFIRM');
  const [checks, setChecks] = useState<BrokerChecks>(NO_CHECKS);
  const [method, setMethod] = useState('');
  const [checkedAt, setCheckedAt] = useState(() => nowSeoulInput());
  const [validUntil, setValidUntil] = useState('');
  const [evidence, setEvidence] = useState('');
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const mutation = useMutation({
    mutationFn: (evidenceReferences: string[]) =>
      reviewBrokerOffice(office.officeId, office.version, businessVersion, {
        decision,
        method: method.trim(),
        evidenceReferences,
        checkedAt: seoulInputToInstant(checkedAt) as string,
        validUntil: seoulInputToInstant(validUntil || undefined),
        checks,
        reason: reason.trim(),
      }),
  });

  const evidenceReferences = evidence
    .split('\n')
    .map((line) => line.trim())
    .filter(Boolean);
  const allChecked = Object.values(checks).every(Boolean);
  const problems = brokerReviewProblems({ checkedAt, validUntil: validUntil || undefined });
  const ready =
    method.trim() !== '' &&
    reason.trim() !== '' &&
    problems.length === 0 &&
    evidenceReferences.length >= 1 &&
    evidenceReferences.length <= 20 &&
    evidenceReferences.every((line) => line.length <= 500) &&
    (decision !== 'CONFIRM' || allChecked);

  const reset = () => {
    setDecision('CONFIRM');
    setChecks(NO_CHECKS);
    setMethod('');
    setCheckedAt(nowSeoulInput());
    setValidUntil('');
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
        message.success(`${BROKER_DECISION_LABELS[decision]} 처리했어요.`);
        reset();
        onSaved();
      } catch (caught) {
        if (!onError(caught)) setError(describeApiError(caught, BROKER_ERROR_COPY));
      }
    });

  return (
    <Modal
      open={open}
      title={`확인 심사: ${office.details.officeName}`}
      okText={BROKER_DECISION_LABELS[decision]}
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
          onChange={(value) => setDecision(value as BrokerDecision)}
          options={(Object.keys(BROKER_DECISION_LABELS) as BrokerDecision[]).map((value) => ({
            value,
            label: BROKER_DECISION_LABELS[value],
          }))}
        />
        <Flex vertical gap={4}>
          {(Object.keys(CHECK_LABELS) as (keyof BrokerChecks)[]).map((key) => (
            <Checkbox
              key={key}
              checked={checks[key]}
              onChange={(event) => setChecks({ ...checks, [key]: event.target.checked })}
            >
              {CHECK_LABELS[key]}
            </Checkbox>
          ))}
          {decision === 'CONFIRM' && !allChecked && (
            <Typography.Text type="secondary" style={{ fontSize: 12 }}>
              확인하려면 네 항목을 모두 체크해야 해요.
            </Typography.Text>
          )}
        </Flex>
        <Input
          value={method}
          onChange={(event) => setMethod(event.target.value)}
          maxLength={200}
          placeholder="확인 방법(예: 국가공간정보포털 중개업 조회)"
        />
        <Row gutter={12}>
          <Col span={12}>
            <Typography.Text style={{ fontSize: 12 }}>확인한 시각(서울)</Typography.Text>
            <Input
              type="datetime-local"
              value={checkedAt}
              onChange={(event) => setCheckedAt(event.target.value)}
            />
          </Col>
          <Col span={12}>
            <Typography.Text style={{ fontSize: 12 }}>유효 기한(선택)</Typography.Text>
            <Input
              type="datetime-local"
              value={validUntil}
              onChange={(event) => setValidUntil(event.target.value)}
            />
          </Col>
        </Row>
        {problems.length > 0 && <Alert type="warning" showIcon title={problems.join(' ')} />}
        <Input.TextArea
          value={evidence}
          onChange={(event) => setEvidence(event.target.value)}
          rows={3}
          placeholder="확인 근거 참조(한 줄에 하나, 1~20개). 비밀 링크·개인정보는 넣지 마세요."
        />
        <Input.TextArea
          value={reason}
          onChange={(event) => setReason(event.target.value)}
          maxLength={500}
          showCount
          rows={2}
          placeholder="사유(감사 이력에 남아요)"
        />
        {error && <Alert type="error" showIcon title={error} />}
      </Flex>
    </Modal>
  );
}
