import { HistoryOutlined, RedoOutlined } from '@ant-design/icons';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Alert, Button, Card, Flex, Result, Typography } from 'antd';
import { useState, type ReactNode } from 'react';
import { Link } from 'react-router-dom';

import { hasErrorCode } from '@/api/apiErrors';
import { apartmentKeys } from '@/api/apartments';
import { getRelinkHistory, relinkKeys, retryRelink, type RelinkResult } from '@/api/relinks';
import { SOFT_SHADOW } from '@/brand';
import { useSingleFlight } from '@/hooks/useSingleFlight';

import {
  RELINK_COPY,
  RESULT_COPY,
  releasePendingCopy,
  releaseRemainingCopy,
  skippedNoSourceCopy,
} from './copy';
import { RELINK_OPERATION_LABELS, labelOf } from './labels';
import { RelinkCountsTable } from './RelinkCountsTable';
import {
  canRetry,
  describeRelinkError,
  isOutcomeUnknown,
  relinkStatusTitle,
  resultKind,
  targetInvalidMessage,
} from './relinkErrors';
import { summarizeRelease } from './relinkForm';
import { resultFromHistory } from './relinkHistory';

/**
 * 재시도(POST /relinks/{id}/retry, 본문 없음). 연타는 1번만 보내고 자동 반복하지 않습니다.
 * - 409 RELINK_TARGET_INVALID: 원인 + 새 미리보기 안내, 재시도 숨김
 * - 409 RELINK_HISTORY_NOT_RETRYABLE: "이미 완료된 이력" + 재시도 숨김 + 이력을 다시 불러와 onLatest 로 넘김.
 *   다시 불러오지 못하면 statusUnknown=true(결과 카드가 이전 status 제목을 계속 쓰지 않게).
 * 응답(어떤 status 든)과 오류 뒤 ['admin','apartment'] 캐시를 무효화합니다.
 */
export function useRelinkRetry(
  onResult: (result: RelinkResult) => void,
  options: { onLatest?: (result: RelinkResult) => void } = {},
) {
  const queryClient = useQueryClient();
  const singleFlight = useSingleFlight();
  const [message, setMessage] = useState<string | null>(null);
  const [hidden, setHidden] = useState(false);
  const [statusUnknown, setStatusUnknown] = useState(false);
  const mutation = useMutation({ mutationFn: (historyId: number) => retryRelink(historyId) });

  const retry = (historyId: number) =>
    singleFlight(async () => {
      if (mutation.isPending) return;
      setMessage(null);
      setStatusUnknown(false);
      try {
        const result = await mutation.mutateAsync(historyId);
        onResult(result);
        void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });
      } catch (caught) {
        const targetInvalid = targetInvalidMessage(caught);
        if (targetInvalid) {
          setHidden(true);
          setMessage(targetInvalid);
          void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });
          return;
        }
        if (hasErrorCode(caught, 'RELINK_HISTORY_NOT_RETRYABLE')) {
          setHidden(true);
          setStatusUnknown(true);
          setMessage(describeRelinkError(caught));
          try {
            const latest = await queryClient.fetchQuery({
              queryKey: relinkKeys.detail(historyId),
              queryFn: () => getRelinkHistory(historyId),
              staleTime: 0,
            });
            options.onLatest?.(resultFromHistory(latest));
            setStatusUnknown(false);
          } catch {
            // 최신 상태를 못 받으면 statusUnknown 을 유지합니다(이력 링크로 확인).
          }
          return;
        }
        if (isOutcomeUnknown(caught)) {
          setMessage(RELINK_COPY.outcomeUnknown);
          void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });
          return;
        }
        setMessage(describeRelinkError(caught));
      }
    });

  const reset = () => {
    setMessage(null);
    setHidden(false);
    setStatusUnknown(false);
  };

  return { retry, retrying: mutation.isPending, message, hidden, statusUnknown, reset };
}

/**
 * 실행·재시도 결과. 200 이어도 SUCCEEDED 가 아니면 성공 문구를 쓰지 않습니다.
 * statusUnknown 이면(재시도 409 NOT_RETRYABLE 뒤 최신 상태 미확인) 제목을 상태 미확인으로 바꿉니다.
 */
export function RelinkResultView({
  result,
  aptSeq,
  onRetry,
  retrying,
  retryMessage,
  retryHidden,
  statusUnknown = false,
  returnLink,
}: {
  result: RelinkResult;
  aptSeq: string | null;
  onRetry: () => void;
  retrying: boolean;
  retryMessage: string | null;
  retryHidden: boolean;
  statusUnknown?: boolean;
  returnLink?: ReactNode;
}) {
  const kind = statusUnknown ? 'unknown' : resultKind(result);
  const release =
    result.operation === 'RULE_RELEASE'
      ? summarizeRelease(result.counts, { status: result.status })
      : null;
  const historyLink = (
    <Link key="history" to={`/transactions/matches/relinks/${result.historyId}`}>
      <Button icon={<HistoryOutlined />}>이력 #{result.historyId} 보기</Button>
    </Link>
  );
  const retryButton =
    kind !== 'success' && canRetry(result.status) && !retryHidden ? (
      <Button
        key="retry"
        type="primary"
        icon={<RedoOutlined />}
        loading={retrying}
        disabled={retrying}
        onClick={onRetry}
      >
        {RESULT_COPY.retry}
      </Button>
    ) : null;

  return (
    <Card variant="borderless" style={{ borderRadius: 20, boxShadow: SOFT_SHADOW }}>
      <Result
        status={kind === 'success' ? 'success' : 'warning'}
        title={relinkStatusTitle(result, { statusUnknown })}
        subTitle={`${labelOf(RELINK_OPERATION_LABELS, result.operation)}${result.ruleId !== null ? ` · 규칙 #${result.ruleId}` : ''} · 상태 ${result.status} · 이력 #${result.historyId}`}
        extra={[retryButton, historyLink, returnLink].filter(Boolean)}
      />
      <Flex vertical gap={12}>
        {retryMessage && <Alert type="error" showIcon title={retryMessage} />}
        {kind !== 'success' && (
          <Typography.Text type="secondary">{RESULT_COPY.cumulativeNote}</Typography.Text>
        )}
        <RelinkCountsTable counts={result.counts} />
        {release && !release.settled && release.ruleDetached > 0 && (
          <Alert type="info" showIcon title={releasePendingCopy(release.ruleDetached)} />
        )}
        {release && release.remainingDetached !== null && release.remainingDetached > 0 && (
          <Alert
            type="warning"
            showIcon
            title={releaseRemainingCopy(release.remainingDetached)}
            action={
              aptSeq ? (
                <Link to={`/transactions/unmatched?aptSeq=${encodeURIComponent(aptSeq)}`}>
                  <Button size="small">미매칭 화면에서 보기</Button>
                </Link>
              ) : undefined
            }
          />
        )}
        {result.counts.skippedNoSource > 0 && (
          <Alert type="info" showIcon title={skippedNoSourceCopy(result.counts.skippedNoSource)} />
        )}
      </Flex>
    </Card>
  );
}
