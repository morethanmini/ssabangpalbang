import { RedoOutlined, SwapOutlined } from '@ant-design/icons';
import { Alert, Button, Descriptions, Flex, Typography } from 'antd';
import type { ReactNode } from 'react';
import { Link, useNavigate } from 'react-router-dom';

import type { MatchRuleItem } from '@/api/matchRules';
import { BRAND } from '@/brand';
import { buildRelinkUrl } from '@/pages/transactions/matches/relinkLink';
import { formatNumber } from '@/utils/format';

import {
  RESULT_COPY,
  errorCountCopy,
  failedTitle,
  partialTitle,
  skippedSourceCopy,
  skippedTitle,
  successTitle,
  untouchedLinkCopy,
  untouchedNotice,
} from './copy';
import { hasSameRule, reprocessOutcome, scopeOfDong, untouchedStoredLinks } from './linkForm';
import { SectionCard } from './parts';
import type { ApplyFeedback, ApplyOutcome } from './useMatchRuleApply';

const TYPE_BY_OUTCOME = {
  success: 'success',
  partial: 'warning',
  failed: 'error',
  skipped: 'info',
} as const;

/** 적용 오류 안내(실행 중·409 충돌 → 재연결 넘김) */
export function ApplyFeedbackAlert({ feedback }: { feedback: ApplyFeedback }) {
  const navigate = useNavigate();
  if (!feedback.message) return null;
  return (
    <Alert
      type={feedback.type}
      showIcon
      title={feedback.message}
      description={feedback.relinkUrl ? untouchedNotice(feedback.untouchedCount) : undefined}
      action={
        feedback.relinkUrl ? (
          <Button
            size="small"
            icon={<SwapOutlined />}
            onClick={() => navigate(feedback.relinkUrl as string)}
          >
            재연결 화면으로
          </Button>
        ) : undefined
      }
    />
  );
}

/**
 * 적용 결과. reprocess 로 성공/일부/실패/건너뜀을 나누고 성공이 아니면 성공 문구를 쓰지 않고 "다시 처리"를 줍니다.
 * 결과 불명(네트워크·5xx)이면 다시 불러온 규칙 표에 같은 범위·같은 대상 규칙이 보일 때만 "다시 처리"를 안내합니다.
 */
export function ReprocessResultView({
  outcome,
  feedback,
  rules,
  returnTo,
  onRetry,
  retrying,
  onShowRemaining,
}: {
  outcome: ApplyOutcome | null;
  feedback: ApplyFeedback | null;
  rules: MatchRuleItem[] | undefined;
  returnTo: string | null;
  onRetry: () => void;
  retrying: boolean;
  onShowRemaining?: () => void;
}) {
  if (!outcome && !feedback) return null;
  const retryButton = (
    <Button icon={<RedoOutlined />} loading={retrying} disabled={retrying} onClick={onRetry}>
      {RESULT_COPY.retry}
    </Button>
  );

  return (
    <SectionCard title={RESULT_COPY.title}>
      {feedback && <ApplyFeedbackAlert feedback={feedback} />}
      {outcome?.kind === 'unknown' && (
        <Alert
          type="warning"
          showIcon
          title={RESULT_COPY.unknown}
          description={
            hasSameRule(rules, outcome.request)
              ? RESULT_COPY.unknownRuleFound
              : RESULT_COPY.unknownRuleMissing
          }
          action={hasSameRule(rules, outcome.request) ? retryButton : undefined}
        />
      )}
      {outcome?.kind === 'result' && (
        <ResultBody
          outcome={outcome}
          returnTo={returnTo}
          retryButton={retryButton}
          onShowRemaining={onShowRemaining}
        />
      )}
    </SectionCard>
  );
}

function ResultBody({
  outcome,
  returnTo,
  retryButton,
  onShowRemaining,
}: {
  outcome: Extract<ApplyOutcome, { kind: 'result' }>;
  returnTo: string | null;
  retryButton: ReactNode;
  onShowRemaining?: () => void;
}) {
  const { result, request } = outcome;
  const r = result.reprocess;
  const kind = reprocessOutcome(result);
  const title =
    kind === 'success'
      ? successTitle(result.ruleId, result.created, r.resolved, r.excluded)
      : kind === 'partial'
        ? partialTitle(r.resolved, r.stillFailed)
        : kind === 'failed'
          ? failedTitle(result.ruleId, r.failedWithError)
          : skippedTitle(result.ruleId, result.created);
  // 적용 직전 스냅샷(전부 해결돼 묶음이 사라져도 안내가 남음). 대상 아닌 아파트 저장 거래는 적용으로 바뀌지 않습니다.
  const untouched = untouchedStoredLinks(outcome.linkedApartments, request.apartmentId);

  return (
    <Flex vertical gap={12}>
      <Alert
        type={TYPE_BY_OUTCOME[kind]}
        showIcon
        title={title}
        description={
          <Flex vertical gap={2}>
            {r.skipped > 0 && <span>{skippedSourceCopy(r.skipped)}</span>}
            {r.failedWithError > 0 && kind !== 'failed' && (
              <span>{errorCountCopy(r.failedWithError)}</span>
            )}
          </Flex>
        }
      />
      <Descriptions
        bordered
        size="small"
        column={{ xs: 2, md: 3, xl: 6 }}
        items={(
          ['targeted', 'resolved', 'stillFailed', 'skipped', 'failedWithError', 'excluded'] as const
        ).map((key) => ({
          key,
          label: RESULT_COPY.labels[key],
          children: formatNumber(r[key]),
        }))}
      />
      {kind !== 'success' && (
        <Flex gap={8} wrap align="center">
          {retryButton}
          {r.stillFailed > 0 && onShowRemaining && (
            <Button type="link" onClick={onShowRemaining}>
              {RESULT_COPY.showRemaining}
            </Button>
          )}
        </Flex>
      )}
      {untouched.map((link) => (
        <Typography.Text key={link.apartmentId} style={{ color: BRAND.warning }}>
          {untouchedLinkCopy(link.apartmentId, link.transactionCount)}{' '}
          <Link
            to={buildRelinkUrl(
              {
                aptSeq: request.aptSeq,
                scope: scopeOfDong(request.aptDong),
                apartmentId: request.apartmentId,
              },
              { from: 'unmatched', returnTo: returnTo ?? undefined },
            )}
          >
            재연결 화면으로
          </Link>
        </Typography.Text>
      ))}
    </Flex>
  );
}
