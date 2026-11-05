import { useMutation } from '@tanstack/react-query';
import { App as AntApp, Alert, DatePicker, Flex, Input, Modal, Typography } from 'antd';
import dayjs, { type Dayjs } from 'dayjs';
import { useState } from 'react';

import { describeApiError } from '@/api/apiErrors';
import {
  runListingLifecycle,
  type Listing,
  type ListingLifecycleAction,
  type ListingLifecycleCommand,
} from '@/api/listings';
import { useSingleFlight } from '@/hooks/useSingleFlight';

import {
  EVIDENCE_REFERENCE_PATTERN,
  LIFECYCLE_ACTION_LABELS,
  LISTING_ERROR_COPY,
  lifecycleNeedsEvidence,
} from './listingModel';

const NOTICE: Partial<Record<ListingLifecycleAction, string>> = {
  SET_DEADLINES:
    '기한을 바꾸면 승인이 풀리고 작성 중으로 돌아가요. 기한이 되는 순간부터 앱에서 안 보여요.',
  REQUEST_CONFIRMATION:
    '요청하는 즉시 앱에서 안 보이고, 재확인 완료 전까지 검수 요청·승인이 막혀요.',
  RECONFIRM:
    '확인일이 바뀌어 승인이 풀리고 작성 중으로 돌아가요. 다시 노출하려면 재검수가 필요해요.',
  COMPLETE: '즉시 앱에서 안 보여요. 복구 전에는 다른 작업을 할 수 없어요.',
  EXPIRE: '즉시 앱에서 안 보여요. 복구 전에는 다른 작업을 할 수 없어요.',
  RESTORE:
    '작성 중(비노출)으로 돌아가요. 승인 상태로 바로 돌아가지 않으니 재검수가 필요해요. 지난 기한은 재확인으로 새로 정해야 해요.',
};

const pastDay = (day: Dayjs) => day.isBefore(dayjs(), 'day');
const futureDay = (day: Dayjs) => day.isAfter(dayjs(), 'day');

/** 매물 운영 명령(BE-052) 입력. 행동마다 서버가 받는 필드만 보여 주고 보냅니다. */
export function ListingLifecycleModal({
  listing,
  action,
  onClose,
  onSaved,
  onError,
}: {
  listing: Pick<Listing, 'listingId' | 'version' | 'details'>;
  action: ListingLifecycleAction | null;
  onClose: () => void;
  onSaved: (saved: Listing) => void;
  onError: (error: unknown) => boolean;
}) {
  const { message } = AntApp.useApp();
  const singleFlight = useSingleFlight();
  const [due, setDue] = useState<Dayjs | null>(null);
  const [expires, setExpires] = useState<Dayjs | null>(null);
  const [confirmedOn, setConfirmedOn] = useState<Dayjs | null>(null);
  const [evidence, setEvidence] = useState('');
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string | null>(null);
  const mutation = useMutation({
    mutationFn: (command: ListingLifecycleCommand) =>
      runListingLifecycle(listing.listingId, listing.version, command),
  });

  const showDue =
    action === 'SET_DEADLINES' || action === 'REQUEST_CONFIRMATION' || action === 'RECONFIRM';
  const showExpires = action === 'SET_DEADLINES' || action === 'RECONFIRM';
  const needsEvidence = action !== null && lifecycleNeedsEvidence(action);
  const now = dayjs();
  const futureOk = (value: Dayjs | null) => value === null || value.isAfter(now);
  const evidenceOk = !needsEvidence || EVIDENCE_REFERENCE_PATTERN.test(evidence.trim());
  const ready =
    action !== null &&
    reason.trim() !== '' &&
    evidenceOk &&
    futureOk(due) &&
    futureOk(expires) &&
    (action !== 'SET_DEADLINES' || due !== null || expires !== null) &&
    (action !== 'REQUEST_CONFIRMATION' || due !== null) &&
    (action !== 'RECONFIRM' || confirmedOn !== null);

  const reset = () => {
    setDue(null);
    setExpires(null);
    setConfirmedOn(null);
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
      if (!ready || action === null) return;
      setError(null);
      const command: ListingLifecycleCommand = { action, reason: reason.trim() };
      if (showDue && due) command.confirmationDueAt = due.toISOString();
      if (showExpires && expires) command.expiresAt = expires.toISOString();
      if (action === 'RECONFIRM' && confirmedOn)
        command.confirmedOn = confirmedOn.format('YYYY-MM-DD');
      if (needsEvidence) command.evidenceReference = evidence.trim();
      try {
        const saved = await mutation.mutateAsync(command);
        message.success(`${LIFECYCLE_ACTION_LABELS[action]} 처리했어요.`);
        reset();
        onSaved(saved);
      } catch (caught) {
        if (!onError(caught)) setError(describeApiError(caught, LISTING_ERROR_COPY));
      }
    });

  const label = action ? LIFECYCLE_ACTION_LABELS[action] : '';
  return (
    <Modal
      open={action !== null}
      title={`${label}: ${listing.details.content.title}`}
      okText={label}
      okButtonProps={{ disabled: !ready, danger: action === 'COMPLETE' || action === 'EXPIRE' }}
      cancelText="취소"
      confirmLoading={mutation.isPending}
      onOk={() => void confirm()}
      onCancel={close}
      mask={{ closable: false }}
      destroyOnHidden
    >
      <Flex vertical gap={12}>
        {action && NOTICE[action] && <Alert type="warning" showIcon title={NOTICE[action]} />}
        {action === 'RECONFIRM' && (
          <Flex vertical gap={4}>
            <Typography.Text>확인일 (오늘 이전, 지금 확인일 이후)</Typography.Text>
            <DatePicker value={confirmedOn} onChange={setConfirmedOn} disabledDate={futureDay} />
          </Flex>
        )}
        {showDue && (
          <Flex vertical gap={4}>
            <Typography.Text>
              재확인 기한{action === 'REQUEST_CONFIRMATION' ? '' : ' (선택)'}
            </Typography.Text>
            <DatePicker showTime value={due} onChange={setDue} disabledDate={pastDay} />
          </Flex>
        )}
        {showExpires && (
          <Flex vertical gap={4}>
            <Typography.Text>매물 만료 시각 (선택)</Typography.Text>
            <DatePicker showTime value={expires} onChange={setExpires} disabledDate={pastDay} />
          </Flex>
        )}
        {action === 'SET_DEADLINES' && (
          <Typography.Text type="secondary" style={{ fontSize: 12 }}>
            둘 중 하나 이상 정해 주세요. 비운 기한은 지금 값을 유지해요.
          </Typography.Text>
        )}
        {(!futureOk(due) || !futureOk(expires)) && (
          <Alert type="error" showIcon title="기한은 지금보다 뒤여야 해요." />
        )}
        {needsEvidence && (
          <Input
            value={evidence}
            onChange={(event) => setEvidence(event.target.value)}
            maxLength={100}
            status={evidence.trim() && !evidenceOk ? 'error' : undefined}
            placeholder="증빙 참조 (예: operator-source-20261104). 영문·숫자·._:- 만, 링크·개인정보 금지"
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
