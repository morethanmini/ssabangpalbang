import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  App as AntApp,
  Alert,
  Button,
  Descriptions,
  Divider,
  Drawer,
  Flex,
  Form,
  Input,
  Modal,
  Skeleton,
  Table,
  Tag,
  Typography,
} from 'antd';
import { useState } from 'react';

import { describeApiError, hasErrorCode, isNotFoundError } from '@/api/apiErrors';
import {
  businessKeys,
  changeBusinessStatus,
  deleteBusiness,
  getBusiness,
  getBusinessAudits,
  getBusinessLinks,
  updateBusiness,
  type Business,
  type BusinessAudit,
  type BusinessStatus,
} from '@/api/businesses';
import { BRAND } from '@/brand';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { formatAdminId, formatDateTime, formatOptional } from '@/utils/format';

import { BusinessFormFields } from './BusinessFormFields';
import {
  BUSINESS_AUDIT_ACTION_LABELS,
  BUSINESS_ERROR_COPY,
  BUSINESS_STATUS_COLORS,
  BUSINESS_STATUS_LABELS,
  BUSINESS_TYPE_LABELS,
  NEXT_STATUSES,
  toBusinessDetails,
  toFormValues,
  transitionLabel,
  type BusinessFormValues,
} from './businessModel';

/** 서버가 최신 상태를 알려 준 오류. 상세를 다시 불러와 다음 시도는 새 version 으로 하게 합니다. */
const STALE_CODES = ['BUSINESS_VERSION_CONFLICT', 'BUSINESS_STATUS_TRANSITION_INVALID'];

type Action = { kind: 'status'; to: BusinessStatus } | { kind: 'delete' };

export function BusinessDrawer({ id, onClose }: { id: number | null; onClose: () => void }) {
  return (
    <Drawer open={id !== null} onClose={onClose} title="업체 상세" size={520} destroyOnHidden>
      {id !== null && <BusinessDetail key={id} id={id} onClose={onClose} />}
    </Drawer>
  );
}

function BusinessDetail({ id, onClose }: { id: number; onClose: () => void }) {
  const queryClient = useQueryClient();
  const query = useQuery({ queryKey: businessKeys.detail(id), queryFn: () => getBusiness(id) });
  const audits = useQuery({
    queryKey: businessKeys.audits(id),
    queryFn: () => getBusinessAudits(id),
  });
  const links = useQuery({ queryKey: businessKeys.links(id), queryFn: () => getBusinessLinks(id) });
  const [editing, setEditing] = useState(false);
  const [action, setAction] = useState<Action | null>(null);
  const { message } = AntApp.useApp();

  // 다시 불러오면 열린 폼이 새 값으로 바뀌어 폼 안의 오류 문구가 사라지므로, 안내는 토스트로 합니다.
  const refreshAfterError = (error: unknown): boolean => {
    if (isNotFoundError(error)) {
      message.warning(BUSINESS_ERROR_COPY.BUSINESS_NOT_FOUND);
      void queryClient.invalidateQueries({ queryKey: businessKeys.lists() });
      queryClient.removeQueries({ queryKey: businessKeys.detail(id) });
      onClose();
      return true;
    }
    if (STALE_CODES.some((code) => hasErrorCode(error, code))) {
      message.warning(describeApiError(error, BUSINESS_ERROR_COPY));
      setEditing(false);
      void queryClient.invalidateQueries({ queryKey: businessKeys.all });
      return true;
    }
    return false;
  };

  const applySaved = (saved: Business) => {
    queryClient.setQueryData(businessKeys.detail(id), saved);
    void queryClient.invalidateQueries({ queryKey: businessKeys.lists() });
    void queryClient.invalidateQueries({ queryKey: businessKeys.audits(id) });
  };

  if (query.isLoading) return <Skeleton active paragraph={{ rows: 8 }} />;
  if (query.isError || !query.data)
    return <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />;

  const business = query.data;
  if (editing)
    return (
      <EditForm
        key={business.version}
        business={business}
        onDone={(saved) => {
          applySaved(saved);
          setEditing(false);
        }}
        onCancel={() => setEditing(false)}
        onError={refreshAfterError}
      />
    );

  const { details } = business;
  return (
    <Flex vertical gap={16}>
      <Flex gap={8} align="center" wrap>
        <Typography.Title level={4} style={{ margin: 0 }}>
          {details.businessName}
        </Typography.Title>
        <Tag color={BUSINESS_STATUS_COLORS[business.status]}>
          {BUSINESS_STATUS_LABELS[business.status]}
        </Tag>
        {business.displayEligible ? <Tag color="green">노출 가능</Tag> : <Tag>노출 안 됨</Tag>}
      </Flex>
      <Typography.Text style={{ color: BRAND.muted, fontSize: 13 }}>
        활성 업체만 광고·제휴·매물을 노출할 수 있어요. 광고 자체의 검수는 각 메뉴에서 따로 해요.
      </Typography.Text>

      <Descriptions column={1} size="small" bordered>
        <Descriptions.Item label="유형">
          {BUSINESS_TYPE_LABELS[details.businessType]}
        </Descriptions.Item>
        <Descriptions.Item label="사업자등록번호">
          {formatOptional(details.businessRegistrationNumber, '—')}
        </Descriptions.Item>
        <Descriptions.Item label="담당자">{details.contactName}</Descriptions.Item>
        <Descriptions.Item label="연락처">{details.contactPhone}</Descriptions.Item>
        <Descriptions.Item label="이메일">
          {formatOptional(details.contactEmail, '—')}
        </Descriptions.Item>
        <Descriptions.Item label="등록">
          {formatDateTime(business.createdAt)} · {formatAdminId(business.createdByAdminId)}
        </Descriptions.Item>
        <Descriptions.Item label="최근 수정">
          {formatDateTime(business.updatedAt)} · {formatAdminId(business.updatedByAdminId)}
        </Descriptions.Item>
      </Descriptions>
      {business.legacyActorHistory && (
        <Alert
          type="info"
          showIcon
          title="예전 방식으로 기록된 이력이 있어 등록자가 비어 있을 수 있어요."
        />
      )}

      <Flex gap={8} wrap>
        <Button onClick={() => setEditing(true)}>정보 수정</Button>
        {NEXT_STATUSES[business.status].map((to) => (
          <Button
            key={to}
            type={to === 'ACTIVE' ? 'primary' : 'default'}
            onClick={() => setAction({ kind: 'status', to })}
          >
            {transitionLabel(business.status, to)}
          </Button>
        ))}
        <Button danger onClick={() => setAction({ kind: 'delete' })}>
          삭제
        </Button>
      </Flex>

      <Divider titlePlacement="start">연결된 콘텐츠</Divider>
      {links.isError ? (
        <Alert type="warning" showIcon title="연결 현황을 불러오지 못했어요." />
      ) : (
        <Descriptions column={2} size="small" bordered>
          <Descriptions.Item label="광고">{links.data?.campaigns ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="제휴">{links.data?.partnerProfiles ?? '—'}</Descriptions.Item>
          <Descriptions.Item label="중개사무소">
            {links.data?.brokerOffices ?? '—'}
          </Descriptions.Item>
          <Descriptions.Item label="매물">{links.data?.listings ?? '—'}</Descriptions.Item>
        </Descriptions>
      )}

      <Divider titlePlacement="start">변경 이력</Divider>
      {audits.isError ? (
        <Alert type="warning" showIcon title="변경 이력을 불러오지 못했어요." />
      ) : (
        <AuditTable audits={audits.data?.items} loading={audits.isLoading} />
      )}

      <ReasonModal
        business={business}
        action={action}
        onClose={() => setAction(null)}
        onSaved={(saved) => {
          setAction(null);
          if (saved) applySaved(saved);
          else {
            void queryClient.invalidateQueries({ queryKey: businessKeys.lists() });
            queryClient.removeQueries({ queryKey: businessKeys.detail(id) });
            onClose();
          }
        }}
        onError={refreshAfterError}
      />
    </Flex>
  );
}

function AuditTable({ audits, loading }: { audits?: BusinessAudit[]; loading: boolean }) {
  return (
    <Table<BusinessAudit>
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
            const action = BUSINESS_AUDIT_ACTION_LABELS[a.action] ?? a.action;
            const status =
              a.toStatus && a.fromStatus !== a.toStatus
                ? ` · ${a.fromStatus ? BUSINESS_STATUS_LABELS[a.fromStatus] : '—'} → ${BUSINESS_STATUS_LABELS[a.toStatus]}`
                : '';
            return `${action}${status}`;
          },
        },
        { title: '사유', render: (_, a) => a.reason ?? '—' },
        { title: '관리자', width: 90, render: (_, a) => formatAdminId(a.actorAdminId) },
      ]}
    />
  );
}

function EditForm({
  business,
  onDone,
  onCancel,
  onError,
}: {
  business: Business;
  onDone: (saved: Business) => void;
  onCancel: () => void;
  /** 다시 불러오기·닫기로 처리해 안내했으면 true */
  onError: (error: unknown) => boolean;
}) {
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [form] = Form.useForm<BusinessFormValues>();
  const [error, setError] = useState<string | null>(null);
  const mutation = useMutation({
    mutationFn: (values: BusinessFormValues) =>
      updateBusiness(business.businessId, business.version, toBusinessDetails(values)),
  });

  const save = () =>
    singleFlight(async () => {
      setError(null);
      let values: BusinessFormValues;
      try {
        values = await form.validateFields();
      } catch {
        return;
      }
      try {
        const saved = await mutation.mutateAsync(values);
        message.success('저장했어요. 상태는 그대로예요.');
        onDone(saved);
      } catch (caught) {
        if (!onError(caught)) setError(describeApiError(caught, BUSINESS_ERROR_COPY));
      }
    });

  return (
    <Flex vertical gap={12}>
      <Form
        form={form}
        layout="vertical"
        initialValues={toFormValues(business.details)}
        disabled={mutation.isPending}
      >
        <BusinessFormFields />
      </Form>
      {error && <Alert type="error" showIcon title={error} />}
      <Flex justify="flex-end" gap={8}>
        <Button onClick={onCancel} disabled={mutation.isPending}>
          취소
        </Button>
        <Button type="primary" loading={mutation.isPending} onClick={() => void save()}>
          저장
        </Button>
      </Flex>
    </Flex>
  );
}

/** 상태 변경·삭제 확인. 둘 다 사유가 필요하고 감사 이력에 남습니다. */
function ReasonModal({
  business,
  action,
  onClose,
  onSaved,
  onError,
}: {
  business: Business;
  action: Action | null;
  onClose: () => void;
  /** 삭제면 null */
  onSaved: (saved: Business | null) => void;
  /** 다시 불러오기·닫기로 처리해 안내했으면 true */
  onError: (error: unknown) => boolean;
}) {
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const mutation = useMutation({
    mutationFn: async (next: Action): Promise<Business | null> => {
      const trimmed = reason.trim();
      if (next.kind === 'delete') {
        await deleteBusiness(business.businessId, business.version, trimmed);
        return null;
      }
      return changeBusinessStatus(business.businessId, business.version, next.to, trimmed);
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
        const saved = await mutation.mutateAsync(action);
        message.success(action.kind === 'delete' ? '삭제했어요.' : '상태를 바꿨어요.');
        reset();
        onSaved(saved);
      } catch (caught) {
        if (!onError(caught)) setError(describeApiError(caught, BUSINESS_ERROR_COPY));
      }
    });

  const isDelete = action?.kind === 'delete';
  const title = !action
    ? ''
    : action.kind === 'delete'
      ? `${business.details.businessName} 삭제`
      : `${transitionLabel(business.status, action.to)}: ${business.details.businessName}`;

  return (
    <Modal
      open={action !== null}
      title={title}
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
        {action && <ImpactNote business={business} action={action} />}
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

function ImpactNote({ business, action }: { business: Business; action: Action }) {
  if (action.kind === 'delete')
    return (
      <Alert
        type="warning"
        showIcon
        title="삭제하면 목록에서 사라지고 되돌릴 수 없어요."
        description="이 업체의 광고·제휴·매물은 더 이상 노출되지 않아요. 등록·변경 이력은 보존돼요."
      />
    );
  if (business.status === 'ACTIVE')
    return (
      <Alert
        type="warning"
        showIcon
        title="바꾸는 즉시 이 업체의 광고·제휴·매물이 노출되지 않아요."
        description="다시 활성화하려면 재검토를 거쳐야 해요."
      />
    );
  if (action.to === 'ACTIVE')
    return (
      <Alert
        type="info"
        showIcon
        title="업체가 노출 가능해져요."
        description="광고·제휴·매물은 각각 검수·게시가 끝나야 사용자에게 보여요."
      />
    );
  return null;
}
