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
import { brokerKeys, getBrokerOffice } from '@/api/brokerOffices';
import {
  changeListingStatus,
  deleteListing,
  getListing,
  getListingAudits,
  listingKeys,
  reviewListing,
  type Listing,
  type ListingAudit,
  type ListingChecks,
  type ListingDecision,
  type ListingLifecycleAction,
  type ListingStatus,
} from '@/api/listings';
import { BRAND } from '@/brand';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import { BmPhotoManager } from '@/features/bm/photos/BmPhotoManager';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { formatAdminId, formatDateTime } from '@/utils/format';

import { ListingLifecycleModal } from './ListingLifecycleModal';
import {
  availableLifecycleActions,
  EFFECTIVE_STATE_COLORS,
  EFFECTIVE_STATE_LABELS,
  LIFECYCLE_ACTION_LABELS,
  LIFECYCLE_STATE_LABELS,
  LISTING_AUDIT_LABELS,
  LISTING_DECISION_LABELS,
  LISTING_ERROR_COPY,
  LISTING_STATUS_COLORS,
  LISTING_STATUS_LABELS,
  listingBlockerLabel,
  listingTransitionLabel,
  missingForSubmission,
  nextListingStatuses,
  priceText,
  TRADE_TYPE_LABELS,
} from './listingModel';

const STALE_CODES = ['LISTING_VERSION_CONFLICT', 'LISTING_STATUS_INVALID'];

type Action =
  | { kind: 'status'; to: ListingStatus }
  | { kind: 'delete' }
  | { kind: 'review' }
  | { kind: 'lifecycle'; action: ListingLifecycleAction };

const or = (value: string | number | null | undefined) =>
  value === null || value === undefined || value === '' ? '—' : String(value);

export function ListingDrawer({
  id,
  onClose,
  onEdit,
}: {
  id: number | null;
  onClose: () => void;
  onEdit: (listing: Listing) => void;
}) {
  return (
    <Drawer open={id !== null} onClose={onClose} title="매물 상세" size={640} destroyOnHidden>
      {id !== null && <ListingDetail key={id} id={id} onClose={onClose} onEdit={onEdit} />}
    </Drawer>
  );
}

function ListingDetail({
  id,
  onClose,
  onEdit,
}: {
  id: number;
  onClose: () => void;
  onEdit: (listing: Listing) => void;
}) {
  const queryClient = useQueryClient();
  const { message } = AntApp.useApp();
  const query = useQuery({ queryKey: listingKeys.detail(id), queryFn: () => getListing(id) });
  const officeId = query.data?.officeId;
  const office = useQuery({
    queryKey: brokerKeys.detail(officeId ?? 0),
    queryFn: () => getBrokerOffice(officeId as number),
    enabled: officeId !== undefined,
  });
  const audits = useQuery({
    queryKey: listingKeys.audits(id),
    queryFn: () => getListingAudits(id),
  });
  const [action, setAction] = useState<Action | null>(null);

  const refreshAfterError = (error: unknown): boolean => {
    if (isNotFoundError(error)) {
      message.warning(LISTING_ERROR_COPY.LISTING_NOT_FOUND);
      void queryClient.invalidateQueries({ queryKey: listingKeys.lists() });
      queryClient.removeQueries({ queryKey: listingKeys.detail(id) });
      onClose();
      return true;
    }
    if (STALE_CODES.some((code) => hasErrorCode(error, code))) {
      void queryClient.invalidateQueries({ queryKey: listingKeys.all });
    }
    return false;
  };
  const refreshAfterChange = () => {
    void queryClient.invalidateQueries({ queryKey: listingKeys.all });
  };

  if (query.isLoading) return <Skeleton active paragraph={{ rows: 10 }} />;
  if (query.isError || !query.data)
    return <QueryErrorResult error={query.error} onRetry={() => void query.refetch()} />;

  const listing = query.data;
  const c = listing.details.content;
  const apt = listing.apartment;
  const lc = listing.lifecycle;
  const lifecycleActions = availableLifecycleActions(listing);
  const terminal = lc.state === 'COMPLETED' || lc.state === 'EXPIRED';

  return (
    <Flex vertical gap={16}>
      <Flex gap={8} align="center" wrap>
        <Typography.Title level={4} style={{ margin: 0 }}>
          {c.title}
        </Typography.Title>
        <Tag color={LISTING_STATUS_COLORS[listing.status]}>
          {LISTING_STATUS_LABELS[listing.status]}
        </Tag>
        {listing.effectiveState !== listing.status && (
          <Tag color={EFFECTIVE_STATE_COLORS[listing.effectiveState]}>
            {EFFECTIVE_STATE_LABELS[listing.effectiveState]}
          </Tag>
        )}
        <Tag>상세 {listing.detailsRevision}판</Tag>
      </Flex>

      <Alert
        type={listing.readiness.candidateEligible ? 'success' : 'info'}
        showIcon
        title={
          listing.readiness.candidateEligible ? '노출 후보 준비 완료' : '아직 노출 후보가 아니에요'
        }
        description={
          <Flex vertical gap={4}>
            {listing.readiness.blockers.length > 0 && (
              <span>
                막는 이유: {listing.readiness.blockers.map(listingBlockerLabel).join(', ')}
              </span>
            )}
            <span style={{ color: BRAND.muted }}>
              앱 매물 노출·문의 기능은 아직 꺼져 있어, 준비가 끝나도 사용자에게 보이지 않아요.
            </span>
          </Flex>
        }
      />

      <Descriptions column={1} size="small" bordered>
        <Descriptions.Item label="사무소 / 원본번호">
          {office.data?.details.officeName ?? `사무소 #${listing.officeId}`} /{' '}
          {listing.sourceReference}
        </Descriptions.Item>
        <Descriptions.Item label="단지">
          {apt
            ? `${apt.name}${apt.address ? ` (${apt.address})` : ''}`
            : `단지 #${listing.details.apartmentId}`}
        </Descriptions.Item>
        <Descriptions.Item label="거래·호가">
          {c.tradeType ? TRADE_TYPE_LABELS[c.tradeType] : '—'} · {priceText(c)}
        </Descriptions.Item>
        <Descriptions.Item label="면적·층">
          {c.exclusiveArea !== null ? `${c.exclusiveArea}㎡` : '—'} · {or(c.floorDescription)}
        </Descriptions.Item>
        <Descriptions.Item label="입주·확인일">
          {or(c.moveInDescription)} · 확인 {or(c.confirmedOn)}
        </Descriptions.Item>
        <Descriptions.Item label="운영 상태">
          {LIFECYCLE_STATE_LABELS[lc.state]}
          {lc.confirmationPending && lc.state !== 'NEEDS_CONFIRMATION' ? ' · 재확인 요청 중' : ''}
          {' · '}재확인 기한 {lc.confirmationDueAt ? formatDateTime(lc.confirmationDueAt) : '—'}
          {' · '}만료 {lc.expiresAt ? formatDateTime(lc.expiresAt) : '—'}
          {lc.lastConfirmedAt && ` · 마지막 확인 ${formatDateTime(lc.lastConfirmedAt)}`}
        </Descriptions.Item>
        <Descriptions.Item label="공개 연락처">{or(c.publicContact)}</Descriptions.Item>
        <Descriptions.Item label="원본 근거">{or(c.sourceEvidence)}</Descriptions.Item>
        <Descriptions.Item label="사진 근거">{c.photos.length}개</Descriptions.Item>
        <Descriptions.Item label="광고 표시 정보">
          <Typography.Paragraph style={{ margin: 0, whiteSpace: 'pre-wrap' }}>
            {or(c.advertisingInformation)}
          </Typography.Paragraph>
        </Descriptions.Item>
        <Descriptions.Item label="등록·수정">
          {formatDateTime(listing.createdAt)} {formatAdminId(listing.createdByAdminId)} /{' '}
          {formatDateTime(listing.updatedAt)} {formatAdminId(listing.updatedByAdminId)}
        </Descriptions.Item>
      </Descriptions>

      <Flex gap={8} wrap>
        <Button disabled={terminal} onClick={() => onEdit(listing)}>
          상세 수정
        </Button>
        {listing.status === 'PENDING_REVIEW' && !terminal && (
          <Button type="primary" disabled={!apt} onClick={() => setAction({ kind: 'review' })}>
            검수
          </Button>
        )}
        {(terminal ? [] : nextListingStatuses(listing.status)).map((to) => (
          <Button key={to} onClick={() => setAction({ kind: 'status', to })}>
            {listingTransitionLabel(listing.status, to)}
          </Button>
        ))}
        <Button danger onClick={() => setAction({ kind: 'delete' })}>
          삭제
        </Button>
      </Flex>
      <Flex gap={8} wrap align="center">
        <Typography.Text type="secondary">운영</Typography.Text>
        {lifecycleActions.map((lifecycle) => (
          <Button
            key={lifecycle}
            size="small"
            danger={lifecycle === 'COMPLETE' || lifecycle === 'EXPIRE'}
            onClick={() => setAction({ kind: 'lifecycle', action: lifecycle })}
          >
            {LIFECYCLE_ACTION_LABELS[lifecycle]}
          </Button>
        ))}
      </Flex>

      <Divider titlePlacement="start">사진</Divider>
      <BmPhotoManager
        target={{ resource: 'listings', id: listing.listingId }}
        onApplied={refreshAfterChange}
      />

      <Divider titlePlacement="start">변경·검수 이력</Divider>
      <Table<ListingAudit>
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
              const label = LISTING_AUDIT_LABELS[a.action] ?? a.action;
              const decision = a.review ? ` · ${LISTING_DECISION_LABELS[a.review.decision]}` : '';
              const status =
                a.toStatus && a.fromStatus !== a.toStatus
                  ? ` · ${a.fromStatus ? LISTING_STATUS_LABELS[a.fromStatus] : '—'} → ${LISTING_STATUS_LABELS[a.toStatus]}`
                  : '';
              return `${label}${decision}${status}`;
            },
          },
          { title: '사유', render: (_, a) => a.reason ?? '—' },
          { title: '관리자', width: 90, render: (_, a) => formatAdminId(a.actorAdminId) },
        ]}
      />

      <ReasonModal
        listing={listing}
        officeReady={office.data?.readiness.listingReady ?? false}
        action={action?.kind === 'status' || action?.kind === 'delete' ? action : null}
        onClose={() => setAction(null)}
        onSaved={(deleted) => {
          setAction(null);
          if (deleted) {
            void queryClient.invalidateQueries({ queryKey: listingKeys.lists() });
            queryClient.removeQueries({ queryKey: listingKeys.detail(id) });
            onClose();
          } else refreshAfterChange();
        }}
        onError={refreshAfterError}
      />
      <ListingLifecycleModal
        listing={listing}
        action={action?.kind === 'lifecycle' ? action.action : null}
        onClose={() => setAction(null)}
        onSaved={() => {
          setAction(null);
          refreshAfterChange();
        }}
        onError={refreshAfterError}
      />
      <ReviewModal
        listing={listing}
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

/** 상태 변경·삭제. 검수 요청은 빠진 자료·사무소 확인 여부를 먼저 보여 주고 막습니다. */
function ReasonModal({
  listing,
  officeReady,
  action,
  onClose,
  onSaved,
  onError,
}: {
  listing: Listing;
  officeReady: boolean;
  action: Extract<Action, { kind: 'status' | 'delete' }> | null;
  onClose: () => void;
  onSaved: (deleted: boolean) => void;
  onError: (error: unknown) => boolean;
}) {
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const mutation = useMutation({
    mutationFn: async (next: Extract<Action, { kind: 'status' | 'delete' }>) => {
      if (next.kind === 'delete')
        await deleteListing(listing.listingId, listing.version, reason.trim());
      else await changeListingStatus(listing.listingId, listing.version, next.to, reason.trim());
    },
  });

  const submitting = action?.kind === 'status' && action.to === 'PENDING_REVIEW';
  const missing = submitting
    ? [
        ...missingForSubmission(listing.details.content),
        ...(officeReady ? [] : ['사무소 확인(중개사무소 탭에서 확인됨 상태여야 해요)']),
      ]
    : [];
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
        if (!onError(caught)) setError(describeApiError(caught, LISTING_ERROR_COPY));
      }
    });

  const isDelete = action?.kind === 'delete';
  const name = listing.details.content.title;
  return (
    <Modal
      open={action !== null}
      title={
        !action
          ? ''
          : action.kind === 'delete'
            ? `${name} 삭제`
            : `${listingTransitionLabel(listing.status, action.to)}: ${name}`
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
        {isDelete && (
          <Alert
            type="warning"
            showIcon
            title="삭제하면 목록에서 사라져요."
            description="이력은 보존돼요. 목록의 '삭제 포함'에서 찾아 복구할 수 있고, 복구하면 작성 중(비노출)으로 돌아가요."
          />
        )}
        {action?.kind === 'status' && listing.status === 'ACTIVE' && (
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

const CHECK_LABELS: Record<keyof ListingChecks, string> = {
  source: '원본 매물과 근거가 맞다',
  apartmentMapping: '연결한 단지가 맞다',
  rights: '사진·자료 사용권이 있다',
  pricing: '호가 표시가 원본과 같다',
  requiredInformation: '면적·층·입주 등 필수 정보가 맞다',
  publicContact: '공개 연락처가 사무소 확인을 거쳤다',
};
const NO_CHECKS: ListingChecks = {
  source: false,
  apartmentMapping: false,
  rights: false,
  pricing: false,
  requiredInformation: false,
  publicContact: false,
};

/** 검수: 승인·보완 요청·반려. 승인은 여섯 항목 모두 확인해야 합니다. */
function ReviewModal({
  listing,
  open,
  onClose,
  onSaved,
  onError,
}: {
  listing: Listing;
  open: boolean;
  onClose: () => void;
  onSaved: () => void;
  onError: (error: unknown) => boolean;
}) {
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [decision, setDecision] = useState<ListingDecision>('APPROVE');
  const [checks, setChecks] = useState<ListingChecks>(NO_CHECKS);
  const [evidence, setEvidence] = useState('');
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const mutation = useMutation({
    mutationFn: (evidenceReferences: string[]) =>
      reviewListing(listing, { decision, checks, evidenceReferences, reason: reason.trim() }),
  });

  const evidenceReferences = evidence
    .split('\n')
    .map((line) => line.trim())
    .filter(Boolean);
  const allChecked = Object.values(checks).every(Boolean);
  const missing = decision === 'APPROVE' ? missingForSubmission(listing.details.content) : [];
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
        message.success(`${LISTING_DECISION_LABELS[decision]} 처리했어요.`);
        reset();
        onSaved();
      } catch (caught) {
        if (!onError(caught)) setError(describeApiError(caught, LISTING_ERROR_COPY));
      }
    });

  return (
    <Modal
      open={open}
      title={`검수: ${listing.details.content.title}`}
      okText={LISTING_DECISION_LABELS[decision]}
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
          onChange={(value) => setDecision(value as ListingDecision)}
          options={(Object.keys(LISTING_DECISION_LABELS) as ListingDecision[]).map((value) => ({
            value,
            label: LISTING_DECISION_LABELS[value],
          }))}
        />
        {missing.length > 0 && (
          <Alert
            type="warning"
            showIcon
            title="승인 전에 채워야 할 자료가 있어요."
            description={missing.join(', ')}
          />
        )}
        <Flex vertical gap={4}>
          {(Object.keys(CHECK_LABELS) as (keyof ListingChecks)[]).map((key) => (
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
              승인하려면 여섯 항목을 모두 확인해야 해요.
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
