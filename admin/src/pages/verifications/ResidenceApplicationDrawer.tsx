import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import {
  Alert,
  App as AntApp,
  Button,
  Checkbox,
  Descriptions,
  Drawer,
  Flex,
  Form,
  Input,
  Modal,
  Select,
  Skeleton,
  Space,
  Tag,
  Timeline,
  Typography,
} from 'antd';
import { useState } from 'react';

import { describeApiError, hasErrorCode, isForbiddenError } from '@/api/apiErrors';
import { useAuth } from '@/auth/context';
import { QueryErrorResult } from '@/components/QueryErrorResult';
import {
  approveApplication,
  getApplication,
  issueEvidenceViewUrl,
  rejectApplication,
  requestSupplement,
  revealVerifiedName,
  revokeApplication,
  startReview,
  verificationKeys,
} from '@/features/verifications/api';
import {
  DOCUMENT_LABEL,
  END_REASON_LABEL,
  EVENT_ACTION_LABEL,
  initialChecks,
  MATCH_KEYS,
  MATCH_LABEL,
  reasonLabel,
  REJECT_REASON_LABEL,
  rejectChecks,
  residenceActions,
  residenceWarnings,
  STATUS_COLOR,
  STATUS_LABEL,
  SUPPLEMENT_REASON_LABEL,
  supplementReasonsFor,
  VERIFICATION_ERROR_COPY,
} from '@/features/verifications/model';
import {
  REJECT_REASONS,
  SUPPLEMENT_REASONS,
  type EvidenceViewUrl,
  type MatchChecks,
  type ResidenceDetail,
  type SupplementReason,
} from '@/features/verifications/types';
import { EMPTY_LABEL, formatAdminId, formatDateTime } from '@/utils/format';

import { isBlocking, ResidenceBlockedResult } from './ResidenceBlockedResult';
import type { VisitTarget } from './VisitCertificationTab';

type DecisionKind = 'supplement' | 'reject' | 'revoke';

const DECISION_COPY: Record<DecisionKind, { title: string; ok: string; done: string }> = {
  supplement: {
    title: '보완 요청',
    ok: '보완 요청 보내기',
    done: '보완을 요청했어요. 신청자에게 알림이 가요.',
  },
  reject: { title: '반려', ok: '반려하기', done: '반려했어요. 원본·이름은 30일 뒤 파기돼요.' },
  revoke: {
    title: '거주 인증 회수',
    ok: '회수하기',
    done: '회수했어요. 리뷰의 작성 당시 거주 인증 표시도 사라져요.',
  },
};

export function ResidenceApplicationDrawer({
  applicationId,
  onClose,
  onOpenVisit,
}: {
  applicationId: string | null;
  onClose: () => void;
  onOpenVisit: (target: VisitTarget) => void;
}) {
  return (
    <Drawer open={applicationId !== null} onClose={onClose} width={680} title="거주 증빙 심사">
      {/* 닫으면 바로 내려서 화면에 띄운 이름·원본 주소가 남지 않게 합니다. */}
      {applicationId && (
        <ResidenceDetailLoader
          key={applicationId}
          applicationId={applicationId}
          onOpenVisit={onOpenVisit}
        />
      )}
    </Drawer>
  );
}

function ResidenceDetailLoader({
  applicationId,
  onOpenVisit,
}: {
  applicationId: string;
  onOpenVisit: (target: VisitTarget) => void;
}) {
  const query = useQuery({
    queryKey: verificationKeys.residenceDetail(applicationId),
    queryFn: ({ signal }) => getApplication(applicationId, signal),
    retry: false,
  });
  if (query.isLoading) return <Skeleton active paragraph={{ rows: 10 }} />;
  if (query.isError && isBlocking(query.error))
    return <ResidenceBlockedResult error={query.error} />;
  if (query.isError || !query.data)
    return (
      <QueryErrorResult
        error={query.error}
        onRetry={() => void query.refetch()}
        notFoundTitle="신청을 찾을 수 없어요"
      />
    );
  return <ResidenceDetailView detail={query.data} onOpenVisit={onOpenVisit} />;
}

function ResidenceDetailView({
  detail,
  onOpenVisit,
}: {
  detail: ResidenceDetail;
  onOpenVisit: (target: VisitTarget) => void;
}) {
  const { session } = useAuth();
  const { message, modal } = AntApp.useApp();
  const queryClient = useQueryClient();
  const app = detail.application;
  const [checks, setChecks] = useState<MatchChecks>(() => initialChecks(detail));
  const [decision, setDecision] = useState<DecisionKind | null>(null);
  const [evidence, setEvidence] = useState<EvidenceViewUrl | null>(null);
  const actions = residenceActions(detail, checks, session?.adminId ?? null);

  const refresh = () => {
    void queryClient.invalidateQueries({
      queryKey: verificationKeys.residenceDetail(app.applicationId),
    });
    void queryClient.invalidateQueries({ queryKey: verificationKeys.residenceLists() });
  };

  const change = useMutation({
    mutationFn: (vars: { run: () => Promise<ResidenceDetail>; done: string }) => vars.run(),
    onSuccess: (next, vars) => {
      queryClient.setQueryData(verificationKeys.residenceDetail(app.applicationId), next);
      void queryClient.invalidateQueries({ queryKey: verificationKeys.residenceLists() });
      setDecision(null);
      message.success(vars.done);
    },
    onError: (error) => {
      const text = describeApiError(error, VERIFICATION_ERROR_COPY);
      if (text) message.error(text);
      if (hasErrorCode(error, 'RESIDENCE_APPLICATION_STATE_CONFLICT')) refresh();
    },
  });

  // 이름·원본 주소는 서랍을 닫으면 바로 버린다(gcTime 0: 화면에서 내려가는 즉시 mutation 캐시에서도 지움).
  const name = useMutation({
    mutationFn: () => revealVerifiedName(detail.identityVerificationRequestId as string),
    gcTime: 0,
    onError: (error) => {
      // 서버(BE-074)는 지정 심사자가 아니면 전용 코드 없이 공용 403(COMMON_FORBIDDEN)을 내므로 403은 모두 지정 심사자 안내로 본다.
      const text = isForbiddenError(error)
        ? VERIFICATION_ERROR_COPY.RESIDENCE_EVIDENCE_REVIEWER_REQUIRED
        : describeApiError(error, VERIFICATION_ERROR_COPY);
      if (text) message.error(text);
    },
  });

  const viewUrl = useMutation({
    mutationFn: issueEvidenceViewUrl,
    gcTime: 0,
    onSuccess: setEvidence,
    onError: (error) => {
      const text = describeApiError(error, VERIFICATION_ERROR_COPY);
      if (text) message.error(text);
      if (hasErrorCode(error, 'RESIDENCE_EVIDENCE_NOT_FOUND')) refresh();
    },
  });

  const approve = () =>
    modal.confirm({
      title: '거주 인증을 승인할까요?',
      content:
        '승인하면 1년 동안 이 단지 거주 인증 배지가 붙고, 회원의 다른 단지 인증은 교체돼요. 원본·확인된 이름은 30일 뒤 파기돼요.',
      okText: '승인',
      cancelText: '취소',
      onOk: () =>
        change
          .mutateAsync({
            run: () => approveApplication(app.applicationId, checks),
            done: '승인했어요. 신청자에게 알림이 가요.',
          })
          // 실패 안내는 onError 가 한다. 확인 창은 닫고 처리되지 않은 rejection 을 남기지 않는다.
          .catch(() => undefined),
    });

  const warnings = residenceWarnings(detail);

  return (
    <Flex vertical gap={16}>
      <Flex gap={8} align="center" wrap>
        <Typography.Title level={4} style={{ margin: 0 }}>
          {app.apartmentName ?? `아파트 #${app.apartmentId}`}
        </Typography.Title>
        <Tag color={STATUS_COLOR[app.status]}>{STATUS_LABEL[app.status]}</Tag>
        <Tag>{app.round}회차</Tag>
      </Flex>

      {warnings.map((warning) => (
        <Alert key={warning} type="warning" showIcon title={warning} />
      ))}

      <Descriptions size="small" column={1} bordered>
        <Descriptions.Item label="회원">
          {detail.nickname ?? '(닉네임 없음)'} · #{detail.memberId}
          {!detail.memberActive && <Tag style={{ marginLeft: 8 }}>탈퇴 유예</Tag>}
        </Descriptions.Item>
        <Descriptions.Item label="단지 주소">
          {detail.apartmentAddress ?? EMPTY_LABEL}
        </Descriptions.Item>
        <Descriptions.Item label="서류">{DOCUMENT_LABEL[app.documentType]}</Descriptions.Item>
        <Descriptions.Item label="확인된 이름">
          {!detail.identityVerificationRequestId || !detail.identityLinked ? (
            '본인확인 연결 없음'
          ) : name.data ? (
            <Typography.Text strong>{name.data}</Typography.Text>
          ) : (
            <Space>
              <Button size="small" loading={name.isPending} onClick={() => name.mutate()}>
                이름 보기
              </Button>
              <Typography.Text type="secondary">열 때마다 열람 기록이 남아요</Typography.Text>
            </Space>
          )}
        </Descriptions.Item>
        <Descriptions.Item label="제출·결정">
          {formatDateTime(app.submittedAt)} / {formatDateTime(app.decidedAt)}
        </Descriptions.Item>
        <Descriptions.Item label="담당 심사자">
          {formatAdminId(detail.reviewerAdminId)}
        </Descriptions.Item>
        {app.reasonCode && (
          <Descriptions.Item label="사유">
            {reasonLabel(app.reasonCode)}
            {app.reasonMessage ? ` · ${app.reasonMessage}` : ''}
          </Descriptions.Item>
        )}
        {app.supplementDueAt && (
          <Descriptions.Item label="보완 기한">
            {formatDateTime(app.supplementDueAt)}
          </Descriptions.Item>
        )}
        {app.approvedAt && (
          <Descriptions.Item label="배지 기간">
            {formatDateTime(app.approvedAt)} ~ {formatDateTime(app.endedAt ?? app.validUntil)}
            {app.endReason ? ` (${END_REASON_LABEL[app.endReason]})` : ''}
          </Descriptions.Item>
        )}
      </Descriptions>

      <div>
        <Typography.Title level={5}>증빙 원본</Typography.Title>
        <Flex gap={8} wrap>
          {detail.files.length === 0 && (
            <Typography.Text type="secondary">파일 없음</Typography.Text>
          )}
          {detail.files.map((file) => (
            <Button
              key={file.fileId}
              disabled={!file.viewable}
              loading={viewUrl.isPending && viewUrl.variables === file.fileId}
              onClick={() => viewUrl.mutate(file.fileId)}
            >
              {file.round}회차 #{file.fileId} {file.viewable ? '원본 열기' : '(파기됨)'}
            </Button>
          ))}
        </Flex>
      </div>

      <div>
        <Typography.Title level={5}>대조(PM-010, 하나라도 없으면 승인하지 않아요)</Typography.Title>
        <Flex vertical gap={4}>
          {MATCH_KEYS.map((key) => (
            <Checkbox
              key={key}
              checked={checks[key]}
              disabled={!actions.decide}
              onChange={(event) => setChecks({ ...checks, [key]: event.target.checked })}
            >
              {MATCH_LABEL[key]}
            </Checkbox>
          ))}
        </Flex>
      </div>

      <Flex gap={8} wrap>
        {actions.startReview && (
          <Button
            loading={change.isPending}
            onClick={() =>
              change.mutate({
                run: () => startReview(app.applicationId),
                done: '이 신청을 내가 맡았어요.',
              })
            }
          >
            {actions.startReview === 'start' ? '심사 시작' : '내가 맡기'}
          </Button>
        )}
        <Button
          type="primary"
          disabled={!actions.approve}
          loading={change.isPending}
          onClick={approve}
        >
          승인
        </Button>
        <Button disabled={!actions.decide} onClick={() => setDecision('supplement')}>
          보완 요청
        </Button>
        <Button danger disabled={!actions.decide} onClick={() => setDecision('reject')}>
          반려
        </Button>
        {actions.revoke && (
          <Button danger onClick={() => setDecision('revoke')}>
            회수
          </Button>
        )}
        <Button
          type="link"
          onClick={() => onOpenVisit({ memberId: detail.memberId, apartmentId: app.apartmentId })}
        >
          이 회원·단지 임장 인증 보기
        </Button>
      </Flex>
      {actions.decide && actions.approveBlockedReason && (
        <Typography.Text type="secondary">{actions.approveBlockedReason}</Typography.Text>
      )}

      <div>
        <Typography.Title level={5}>처리 이력</Typography.Title>
        <Timeline
          items={detail.events.map((event) => ({
            children: (
              <>
                <Typography.Text strong>
                  {EVENT_ACTION_LABEL[event.action] ?? event.action}
                </Typography.Text>{' '}
                <Typography.Text type="secondary">
                  {formatDateTime(event.createdAt)} ·{' '}
                  {event.adminId ? formatAdminId(event.adminId) : '신청자·자동'}
                  {event.reasonCode ? ` · ${reasonLabel(event.reasonCode)}` : ''}
                </Typography.Text>
              </>
            ),
          }))}
        />
      </div>

      {decision && (
        <DecisionModal
          kind={decision}
          supplementReasons={supplementReasonsFor(detail)}
          pending={change.isPending}
          onCancel={() => setDecision(null)}
          onSubmit={(reasonCode, text) => {
            const note = text?.trim() || undefined;
            const id = app.applicationId;
            const run =
              decision === 'supplement'
                ? () =>
                    requestSupplement(id, {
                      reasonCode: reasonCode as (typeof SUPPLEMENT_REASONS)[number],
                      message: note,
                    })
                : decision === 'reject'
                  ? () =>
                      rejectApplication(id, {
                        reasonCode: reasonCode as (typeof REJECT_REASONS)[number],
                        message: note,
                        ...rejectChecks(detail, checks),
                      })
                  : () =>
                      revokeApplication(id, {
                        reasonCode: reasonCode as (typeof REJECT_REASONS)[number],
                        message: note,
                      });
            change.mutate({ run, done: DECISION_COPY[decision].done });
          }}
        />
      )}

      <Modal
        open={evidence !== null}
        onCancel={() => setEvidence(null)}
        footer={null}
        width={720}
        title={evidence ? `증빙 원본 #${evidence.fileId}` : ''}
        destroyOnHidden
      >
        {evidence && (
          <Flex vertical gap={8}>
            <Alert
              type="info"
              showIcon
              title={`열람 기록이 남았어요. 이 주소는 ${formatDateTime(evidence.expiresAt)}까지만 열려요. 저장·공유하지 마세요.`}
            />
            <img
              src={evidence.viewUrl}
              alt={`증빙 원본 ${evidence.fileId}`}
              referrerPolicy="no-referrer"
              draggable={false}
              onContextMenu={(event) => event.preventDefault()}
              onError={() =>
                message.warning('원본을 불러오지 못했어요. 주소가 만료됐으면 다시 열어 주세요.')
              }
              style={{ maxWidth: '100%', borderRadius: 8 }}
            />
          </Flex>
        )}
      </Modal>
    </Flex>
  );
}

function DecisionModal({
  kind,
  supplementReasons,
  pending,
  onCancel,
  onSubmit,
}: {
  kind: DecisionKind;
  supplementReasons: readonly SupplementReason[];
  pending: boolean;
  onCancel: () => void;
  onSubmit: (reasonCode: string, message: string | undefined) => void;
}) {
  const [form] = Form.useForm<{ reasonCode: string; message?: string }>();
  const copy = DECISION_COPY[kind];
  const options: { value: string; label: string }[] =
    kind === 'supplement'
      ? supplementReasons.map((value) => ({ value, label: SUPPLEMENT_REASON_LABEL[value] }))
      : REJECT_REASONS.map((value) => ({ value, label: REJECT_REASON_LABEL[value] }));
  return (
    <Modal
      open
      title={copy.title}
      okText={copy.ok}
      cancelText="취소"
      okButtonProps={{ danger: kind !== 'supplement', loading: pending }}
      onCancel={onCancel}
      onOk={() =>
        void form.validateFields().then((values) => onSubmit(values.reasonCode, values.message))
      }
    >
      <Form form={form} layout="vertical">
        <Form.Item
          name="reasonCode"
          label="사유"
          rules={[{ required: true, message: '사유를 골라 주세요' }]}
        >
          <Select options={options} placeholder="사유 선택" />
        </Form.Item>
        <Form.Item
          name="message"
          label="신청자에게 보낼 설명(선택, 개인정보 금지)"
          rules={[{ max: 200, message: '200자까지 쓸 수 있어요' }]}
        >
          <Input.TextArea rows={3} maxLength={200} showCount />
        </Form.Item>
        {kind === 'reject' && (
          <Typography.Text type="secondary">대조 체크 상태도 같이 저장돼요.</Typography.Text>
        )}
        {kind === 'revoke' && (
          <Typography.Text type="secondary">
            부정 의심일 때만 회수해요. 이사·만료와 달리 리뷰의 작성 당시 표시까지 없어져요.
          </Typography.Text>
        )}
      </Form>
    </Modal>
  );
}
