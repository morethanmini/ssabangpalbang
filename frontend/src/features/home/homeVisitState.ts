export type HomeVisitState =
  | 'LOADING'
  | 'ERROR'
  | 'SCHEDULED'
  | 'IN_PROGRESS'
  | 'ENDED_TODAY'
  | 'EMPTY';

export interface HomeVisitStateInput {
  isLoading: boolean;
  /** 홈 응답(또는 같은 세션의 이전 응답)이 하나라도 있는가. */
  hasData: boolean;
  /** 홈 응답의 nextVisit.exists. 응답이 없으면 무시한다. */
  exists: boolean;
  hasError: boolean;
  /** 홈 응답의 nextVisit.visitStatus. 이전 서버는 보내지 않으므로 없으면 예정으로 본다. */
  visitStatus?: string | null;
  /** 홈 응답에 오늘 본인이 마친 임장(todayEndedVisit)이 있는가. */
  endedToday?: boolean;
}

/**
 * 홈의 "다음 임장" 영역이 무엇을 보여 줄지 정한다.
 *
 * 응답이 없는 상태(조회 실패·아직 시작 전)를 "예정된 임장이 없다"로 보여 주면 이미 잡힌 임장을
 * 없다고 안내하게 되므로, "없음"은 서버가 실제로 없다고 답했을 때(응답 있음 + exists=false)만 쓴다.
 * 오류가 있어도 이전 응답이 남아 있으면 그 내용을 그대로 유지한다.
 * 다음 임장이 있으면 오늘 마친 임장보다 먼저 보여 준다(앞으로 할 일이 더 중요하다).
 */
export function resolveHomeVisitState(input: HomeVisitStateInput): HomeVisitState {
  if (input.hasData) {
    if (input.exists) {
      return input.visitStatus === 'IN_PROGRESS' ? 'IN_PROGRESS' : 'SCHEDULED';
    }
    return input.endedToday ? 'ENDED_TODAY' : 'EMPTY';
  }
  if (input.hasError) {
    return 'ERROR';
  }
  return 'LOADING';
}

export const HOME_VISIT_COPY = {
  scheduledLabel: '다음 임장까지',
  inProgressLabel: '지금 임장 중이에요',
  endedTitle: '오늘 임장을 마쳤어요',
  emptyTitle: '임장을 준비해 보세요',
  emptySubtitle: '관심 있는 단지의 스터디를 찾거나 직접 만들어 다음 임장을 계획해 보세요.',
  errorTitle: '임장 일정을 불러오지 못했어요',
  errorSubtitle: '네트워크를 확인하고 다시 시도해 주세요.',
  retry: '다시 시도',
} as const;

/** 오늘 마친 임장의 안내 문장. 단지명이 없으면 단지명 없이 말한다. */
export function endedVisitSubtitle(apartmentName: string | null | undefined): string {
  const name = apartmentName?.trim();
  return name
    ? `${name} 임장, 수고하셨어요. 다음 임장도 계획해 보세요.`
    : '수고하셨어요. 다음 임장도 계획해 보세요.';
}
