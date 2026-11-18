import { useMutation, useQueryClient } from '@tanstack/react-query';
import { useState } from 'react';

import { apartmentKeys } from '@/api/apartments';
import {
  INGEST_RUNNING_MESSAGE,
  getErrorData,
  hasErrorCode,
  isIngestRunningError,
} from '@/api/apiErrors';
import { applyMatchRule, type MatchRuleApplyResult, type MatchRuleRequest } from '@/api/matchRules';
import type { TransactionGapGroup } from '@/api/transactionGaps';
import { useSingleFlight } from '@/hooks/useSingleFlight';
import { isOutcomeUnknown } from '@/pages/transactions/matches/relinkErrors';

import { linkedSnapshot, scopeOfDong } from './linkForm';
import { describeUnmatchedError, relinkUrlFromError, toLinkFieldErrors } from './unmatchedErrors';

type LinkedApartments = TransactionGapGroup['linkedApartments'];

/** linkedApartments: 적용 직전 이 aptSeq 저장 거래(전부 해결돼 묶음이 사라져도 "바뀌지 않은 저장 거래" 안내용) */
export type ApplyOutcome =
  | {
      kind: 'result';
      request: MatchRuleRequest;
      result: MatchRuleApplyResult;
      linkedApartments: LinkedApartments;
    }
  | { kind: 'unknown'; request: MatchRuleRequest; linkedApartments: LinkedApartments };

export interface ApplyFeedback {
  type: 'warning' | 'error';
  message: string;
  /** 227 재연결 화면으로 넘길 주소(409 저장 거래·규칙 충돌) */
  relinkUrl: string | null;
  /** 넘기기 전 "이 화면에서는 저장 거래 N건을 바꾸지 않았어요"의 N(모르면 null) */
  untouchedCount: number | null;
}

/** 'applied' 응답 받음, 'unknown' 결과 불명, 'blocked' 실행 중(입력·미리보기 유지), 'failed' 그 밖 실패, 'ignored' 중복 클릭 */
export type ApplyStatus = 'applied' | 'unknown' | 'blocked' | 'failed' | 'ignored';

/**
 * 규칙 적용·"다시 처리"(같은 본문 재적용 → 서버가 created=false + 재처리). 연타는 useSingleFlight 로 1회만.
 * 성공·일부·409 충돌·결과 불명 뒤 ['admin','apartment'] 를 한 번 무효화해 묶음·결손·규칙·제외·227·224 캐시를 함께 갱신합니다.
 * 실행 중 409·네트워크 오류·5xx 는 자동 재요청하지 않습니다.
 */
export function useMatchRuleApply({
  aptSeq,
  returnTo,
  linkedApartments,
}: {
  /** 화면(URL) aptSeq */
  aptSeq: string;
  returnTo: string | null;
  /** 지금 묶음의 저장 거래(묶음이 없으면 null) */
  linkedApartments: LinkedApartments | null;
}) {
  const queryClient = useQueryClient();
  const singleFlight = useSingleFlight();
  const mutation = useMutation({ mutationFn: (body: MatchRuleRequest) => applyMatchRule(body) });
  const [outcome, setOutcome] = useState<ApplyOutcome | null>(null);
  const [feedback, setFeedback] = useState<ApplyFeedback | null>(null);
  const [fieldErrors, setFieldErrors] = useState<ReturnType<typeof toLinkFieldErrors>>({});

  const refresh = () => void queryClient.invalidateQueries({ queryKey: apartmentKeys.all });

  const apply = async (request: MatchRuleRequest): Promise<ApplyStatus> => {
    let status: ApplyStatus = 'ignored';
    const linked = linkedSnapshot(linkedApartments, outcome);
    await singleFlight(async () => {
      if (mutation.isPending) return;
      setFeedback(null);
      setFieldErrors({});
      try {
        const result = await mutation.mutateAsync(request);
        setOutcome({ kind: 'result', request, result, linkedApartments: linked });
        status = 'applied';
        refresh();
      } catch (caught) {
        if (isIngestRunningError(caught)) {
          setFeedback({
            type: 'warning',
            message: INGEST_RUNNING_MESSAGE,
            relinkUrl: null,
            untouchedCount: null,
          });
          status = 'blocked';
          return;
        }
        if (isOutcomeUnknown(caught)) {
          setOutcome({ kind: 'unknown', request, linkedApartments: linked });
          status = 'unknown';
          refresh();
          return;
        }
        const relinkUrl = relinkUrlFromError(
          caught,
          { aptSeq, scope: scopeOfDong(request.aptDong) },
          returnTo,
        );
        const existing = getErrorData<{ existingTransactionsAffected?: unknown }>(
          caught,
          'MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED',
        )?.existingTransactionsAffected;
        if (
          relinkUrl ||
          hasErrorCode(caught, 'MATCH_RULE_NOTHING_TO_COVER') ||
          hasErrorCode(caught, 'APARTMENT_NOT_FOUND')
        )
          refresh();
        const message = describeUnmatchedError(caught);
        status = 'failed';
        setFieldErrors(toLinkFieldErrors(caught));
        if (message === null) return; // 세션 만료: client 가 안내
        setFeedback({
          type: 'error',
          message,
          relinkUrl,
          untouchedCount: typeof existing === 'number' ? existing : null,
        });
      }
    });
    return status;
  };

  return {
    apply,
    applying: mutation.isPending,
    outcome,
    feedback,
    fieldErrors,
    clearFieldErrors: () => setFieldErrors({}),
  };
}
