import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Alert, App as AntApp, Button, Card, Flex, Form, Input, Radio, Typography } from 'antd';
import { useState } from 'react';

import { describeApiError, getValidationError, hasErrorCode } from '@/api/apiErrors';
import {
  saveLinkReview,
  transactionLinkKeys,
  type LinkReviewRequest,
  type StorableReviewStatus,
  type TransactionLinkItem,
} from '@/api/transactionLinks';
import { BRAND, SOFT_SHADOW } from '@/brand';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { formatDateTime } from '@/utils/format';

import { REVIEW_COPY } from './copy';
import {
  REVIEW_NOTE_MAX,
  formatActor,
  reviewActions,
  reviewNoteError,
  toLinkReviewRequest,
} from './linkReview';
import { ReviewStatusTag } from './LinkTags';
import { RELINK_ERROR_OVERRIDES } from './relinkErrors';

/**
 * 검수 패널: 완료(메모 선택)·보류(메모 필수)·취소(메모 선택). STALE 은 저장 선택지가 아니라 서버 표시입니다.
 * 저장 뒤 목록·상세를 다시 불러와 서버 값만 보여 줍니다(낙관적 갱신 없음).
 */
export function LinkReviewPanel({ link }: { link: TransactionLinkItem }) {
  const { message } = AntApp.useApp();
  const queryClient = useQueryClient();
  const singleFlight = useSingleFlight();
  const [action, setAction] = useState<StorableReviewStatus | null>(null);
  const [note, setNote] = useState('');
  const [noteError, setNoteError] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const mutation = useMutation({ mutationFn: (body: LinkReviewRequest) => saveLinkReview(body) });

  const blocked = reviewNoteError(action, note);
  // 보류를 고르면 메모가 빌 때 바로 칸 오류를 보여 줍니다.
  const showNoteError = noteError ?? (action !== null && blocked !== null ? blocked : null);

  const save = () =>
    singleFlight(async () => {
      if (mutation.isPending || action === null || blocked !== null) return;
      setError(null);
      setNoteError(null);
      try {
        await mutation.mutateAsync(toLinkReviewRequest(link, action, note));
        message.success(REVIEW_COPY.saved);
        setAction(null);
        setNote('');
        await queryClient.invalidateQueries({ queryKey: transactionLinkKeys.all });
      } catch (caught) {
        if (hasErrorCode(caught, 'TRANSACTION_LINK_NOT_FOUND')) {
          // 목록을 다시 불러오면 이 패널이 "연결 없음" 화면으로 바뀌므로 토스트로도 남깁니다.
          message.warning(REVIEW_COPY.notFound);
          setError(REVIEW_COPY.notFound);
          void queryClient.invalidateQueries({ queryKey: transactionLinkKeys.all });
          return;
        }
        const validation = getValidationError(caught);
        if (validation?.field === 'note') {
          setNoteError(validation.reason);
          return;
        }
        setError(validation?.reason ?? describeApiError(caught, RELINK_ERROR_OVERRIDES));
      }
    });

  const stale = link.reviewStatus === 'STALE';

  return (
    <Card
      title={REVIEW_COPY.title}
      variant="borderless"
      style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}
      styles={{ body: { display: 'flex', flexDirection: 'column', gap: 12 } }}
    >
      <Flex align="center" gap={8} wrap>
        <Typography.Text strong>지금 상태</Typography.Text>
        <ReviewStatusTag status={link.reviewStatus} />
        {link.reviewedBy && !stale && (
          <Typography.Text style={{ color: BRAND.muted }}>
            {formatActor(link.reviewedBy)} · {formatDateTime(link.reviewedAt)}
          </Typography.Text>
        )}
      </Flex>
      {stale && (
        <Alert
          type="warning"
          showIcon
          title={`${REVIEW_COPY.staleTitle} — ${REVIEW_COPY.staleDescription}`}
          description={`${REVIEW_COPY.previousReview}: ${formatActor(link.reviewedBy)} · ${formatDateTime(link.reviewedAt)}${link.reviewNote ? ` · 메모 "${link.reviewNote}"` : ''}`}
        />
      )}
      {!stale && link.reviewNote && (
        <Typography.Text style={{ color: BRAND.label }}>메모: {link.reviewNote}</Typography.Text>
      )}

      <Form layout="vertical" style={{ maxWidth: 720 }} onFinish={() => void save()}>
        <Form.Item label="저장할 상태" style={{ marginBottom: 12 }}>
          <Radio.Group
            value={action}
            disabled={mutation.isPending}
            onChange={(event) => {
              setAction(event.target.value as StorableReviewStatus);
              setNoteError(null);
            }}
            optionType="button"
            buttonStyle="solid"
            options={reviewActions(link.reviewStatus).map((status) => ({
              value: status,
              label: REVIEW_COPY.actionLabels[status],
            }))}
          />
        </Form.Item>
        <Form.Item
          label={action === 'ON_HOLD' ? '보류 사유' : '메모'}
          required={action === 'ON_HOLD'}
          validateStatus={showNoteError ? 'error' : undefined}
          help={showNoteError ?? undefined}
          style={{ marginBottom: 12 }}
        >
          <Input.TextArea
            value={note}
            disabled={mutation.isPending}
            onChange={(event) => {
              setNote(event.target.value);
              setNoteError(null);
            }}
            maxLength={REVIEW_NOTE_MAX}
            showCount
            rows={2}
            placeholder={
              action === 'ON_HOLD' ? REVIEW_COPY.notePlaceholderHold : REVIEW_COPY.notePlaceholder
            }
          />
        </Form.Item>
        {error && <Alert type="error" showIcon title={error} style={{ marginBottom: 12 }} />}
        <Flex align="center" gap={12}>
          <Button
            type="primary"
            htmlType="submit"
            loading={mutation.isPending}
            disabled={blocked !== null || mutation.isPending}
          >
            저장
          </Button>
          {action === null && (
            <Typography.Text style={{ color: BRAND.muted }}>
              {REVIEW_COPY.chooseAction}
            </Typography.Text>
          )}
        </Flex>
      </Form>
    </Card>
  );
}
