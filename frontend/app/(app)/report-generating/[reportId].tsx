import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useEffect, useState } from 'react';

import { canShowReportRetry, reportFailureAction } from '@/features/aiGeneration/aiGeneration';
import { GenerationSpinnerScreen } from '@/features/generation/GenerationSpinnerScreen';
import { palbangiPaths } from '@/features/palbangi/palbangiSpeechModel';
import { usePalbangiSpeech } from '@/features/palbangi/usePalbangiSpeech';
import { homeSummaryQueryRoot } from '@/features/home/useHomeSummary';
import {
  getReportStatus,
  reportStatusQueryKey,
  ReportStatusApiError,
} from '@/features/report/api/reportStatus';
import { requestReportRetry, ReportRetryApiError } from '@/features/report/api/reportRetry';

/** 리포트가 끝난 뒤 마무리 안내를 기다리는 최대 시간. 안내는 30초 안쪽이다. */
const WRAP_UP_WAIT_LIMIT_MS = 30_000;

const FALLBACK_STAGE_MESSAGES: Record<string, string> = {
  RECORD_COLLECTION: '임장 기록을 수집하는 중…',
  STT_VALIDATION: '음성 기록을 확인하는 중…',
  NORMALIZATION: '참여자별 기록을 정리하는 중…',
  REPORT_GENERATION: '임장 의견을 분석하는 중…',
  EVIDENCE_MAPPING: '분석 결과와 근거를 연결하는 중…',
  RESULT_SAVING: '완성된 리포트를 저장하는 중…',
  COMPLETED: '리포트가 완성됐어요!',
};

export default function ReportGeneratingScreen() {
  const { reportId: rawReportId, wrapUp } = useLocalSearchParams<{
    reportId: string;
    wrapUp?: string;
  }>();
  const reportId = Number(rawReportId);
  const isValidReportId = Number.isSafeInteger(reportId) && reportId >= 1;
  const router = useRouter();
  const queryClient = useQueryClient();
  // AI-019: 임장을 마치고 리포트를 만드는 동안 팔방이가 오늘 기록을 짧게 정리해 읽어 줍니다.
  const wrapUpVoice = usePalbangiSpeech(
    isValidReportId ? palbangiPaths.visitWrapUp(reportId) : null,
    { enabled: wrapUp === '1', autoPlay: true },
  );
  // 리포트가 음성보다 먼저 끝나도 마무리 안내를 다 듣고 넘어간다(준비는 최대 10초, 재생 중이면 끝날 때까지).
  const voiceBusy = wrapUpVoice.holding || wrapUpVoice.playback.owner !== null;
  const [voiceWaitOver, setVoiceWaitOver] = useState(false);

  const statusQuery = useQuery({
    queryKey: reportStatusQueryKey(reportId),
    enabled: isValidReportId,
    queryFn: () => getReportStatus(reportId),
    refetchInterval: (query) => {
      const status = query.state.data?.status;
      return status === 'DONE' || status === 'FAILED' ? false : 1_500;
    },
    retry: 2,
  });

  const reportReady = statusQuery.data?.status === 'DONE' && statusQuery.data.detailAvailable;

  // 재생이 멈추지 않는 경우에도 화면에 갇히지 않게 상한을 둔다.
  useEffect(() => {
    if (!reportReady) return;
    const timer = setTimeout(() => setVoiceWaitOver(true), WRAP_UP_WAIT_LIMIT_MS);
    return () => clearTimeout(timer);
  }, [reportReady]);

  useEffect(() => {
    if (reportReady && (!voiceBusy || voiceWaitOver)) {
      void queryClient.invalidateQueries({ queryKey: homeSummaryQueryRoot });
      router.replace(`/report/${reportId}`);
    }
  }, [queryClient, reportId, reportReady, router, voiceBusy, voiceWaitOver]);

  // AI-014 P11-D1: 재시도 가능한 실패면 스터디장이 다시 만들 수 있다(횟수 상한 없음, 서버가 기록).
  const retryMutation = useMutation({
    mutationFn: () => requestReportRetry(reportId),
    onSuccess: () => queryClient.invalidateQueries({ queryKey: reportStatusQueryKey(reportId) }),
  });

  const status = statusQuery.data;
  const canRetry = canShowReportRetry(status);
  const retryErrorMessage = retryMutation.isError
    ? retryMutation.error instanceof ReportRetryApiError
      ? retryMutation.error.message
      : '리포트를 다시 만들지 못했어요. 잠시 후 다시 시도해 주세요.'
    : null;
  const failedMessage =
    status?.status === 'FAILED'
      ? (status.failReason ?? '리포트를 생성하지 못했어요.')
      : !isValidReportId
        ? '올바른 리포트 번호가 아니에요.'
        : statusQuery.isError
          ? statusQuery.error instanceof ReportStatusApiError
            ? statusQuery.error.message
            : '리포트 생성 상태를 확인하지 못했어요.'
          : null;
  const isGenerationFailure = status?.status === 'FAILED' || !isValidReportId;
  const stageMessage = status
    ? status.progressMessage || FALLBACK_STAGE_MESSAGES[status.progressStage]
    : null;

  // 요청 중에도 "리포트 다시 만들기"를 유지하고 비활성화한다(돌아가기로 바뀌지 않게).
  const action = reportFailureAction({
    canRetry,
    isRetrying: retryMutation.isPending,
    isGenerationFailure,
  });

  return (
    <GenerationSpinnerScreen
      actionDisabled={action.disabled}
      actionLabel={action.label}
      errorMessage={retryErrorMessage ?? failedMessage}
      message={stageMessage}
      onAction={
        failedMessage
          ? action.kind === 'retry'
            ? () => retryMutation.mutate()
            : action.kind === 'back'
              ? () => router.back()
              : () => void statusQuery.refetch()
          : undefined
      }
      onBack={() => router.back()}
      progress={status?.progressRate ?? 0}
      variant="report"
    />
  );
}
