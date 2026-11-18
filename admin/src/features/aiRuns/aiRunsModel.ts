import type { RunItem, Summary } from './types';

/** 미측정·미기록 값의 공통 표기. 0이나 추정값을 만들지 않는다. */
export const NOT_MEASURED = '미측정';
export const UNKNOWN = 'unknown';

export const FEATURE_LABEL: Record<string, string> = { REPORT: '리포트', CHECKLIST: '체크리스트' };
export const STATUS_LABEL: Record<string, string> = {
  PENDING: '대기',
  IN_PROGRESS: '진행',
  SUCCEEDED: '성공',
  FAILED: '실패',
};
export const RECORD_STATE_LABEL: Record<string, string> = {
  COMPLETE: '종료',
  IN_PROGRESS: '진행 중',
  INCOMPLETE: '결과 알 수 없음',
};
export const FALLBACK_LABEL: Record<string, string> = {
  NONE: '폴백 없음',
  CATALOG: '카탈로그 기본값',
  HARDCODED: '고정 기본값',
  DETERMINISTIC: '규칙 기반 대체',
  // 요약 전용 키: 기존 결과를 재사용해 생성 단계가 없는 실행. 폴백이 아니다.
  REUSED: '해당 없음(재사용)',
  UNKNOWN: UNKNOWN,
};

/**
 * 재사용 종류(캐시 사례). 원래 결과가 어떻게 만들어졌는지는 이 실행에 없어서
 * AI 생성 여부를 단정하지 않는다(서버 AiGenerationDisplay의 REUSED와 같은 기준).
 */
export const REUSE_LABEL: Record<string, string> = {
  EXISTING_RESULT: '기존 결과 재사용',
  CONCURRENT_RESULT: '동시 생성 결과 재사용',
};

export function label(map: Record<string, string>, value: string | null | undefined): string {
  if (value == null) return UNKNOWN;
  return map[value] ?? value;
}

/** 폴백 단계 표기. 기존 결과를 재사용한 실행은 생성 단계가 없어 unknown 대신 재사용으로 적는다. */
export function fallbackText(run: Pick<RunItem, 'fallbackTier' | 'reuseType'>): string {
  if (run.fallbackTier == null && run.reuseType != null) return FALLBACK_LABEL.REUSED;
  return label(FALLBACK_LABEL, run.fallbackTier);
}

/**
 * 결과 출처. 기록된 필드만으로 정한다.
 * INCOMPLETE·진행 중이면 결과를 알 수 없고, 채택·폴백 기록이 없으면 unknown이다.
 * 재사용(캐시) 실행은 폴백·채택 값과 상관없이 재사용으로 보인다.
 */
export function resultSource(run: RunItem): string {
  if (run.recordState !== 'COMPLETE') return '결과 알 수 없음';
  if (run.status === 'FAILED') return '최종 실패';
  if (run.reuseType != null) return REUSE_LABEL[run.reuseType] ?? UNKNOWN;
  if (run.resultAdopted == null || run.fallbackTier == null) return UNKNOWN;
  if (run.resultAdopted && run.fallbackTier === 'NONE') return 'AI';
  if (run.resultAdopted) return '일부 AI+기본';
  if (run.aiCalled === false) return '기본만(AI 미호출)';
  if (run.aiCalled === true) return '기본만(AI 호출 후 폴백)';
  return UNKNOWN;
}

export function formatMs(value: number | null): string {
  if (value == null) return NOT_MEASURED;
  return value < 1000 ? `${Math.round(value)}ms` : `${(value / 1000).toFixed(1)}초`;
}

export function formatNumber(value: number | null): string {
  return value == null ? NOT_MEASURED : value.toLocaleString('ko-KR');
}

/** 비율(%) 표기. 분모가 0이면 계산하지 않는다. */
export function ratio(part: number, total: number): string {
  if (total <= 0) return '-';
  return `${((part / total) * 100).toFixed(1)}%`;
}

/** 실패·폴백 비율에 쓰는 건수: 실패 실행, 폴백(NONE·REUSED·UNKNOWN 제외) 실행. */
export function failureCount(summary: Summary): number {
  return summary.byStatus.FAILED ?? 0;
}
export function fallbackCount(summary: Summary): number {
  return Object.entries(summary.byFallbackTier)
    .filter(([tier]) => tier !== 'NONE' && tier !== 'REUSED' && tier !== 'UNKNOWN')
    .reduce((sum, [, n]) => sum + n, 0);
}

export interface Period {
  from: string;
  to: string;
}

/**
 * 비교 기간: 같은 길이의 바로 앞 기간. from·to는 양끝 포함이라
 * 직전 기간의 끝은 이번 기간 시작 1ms 전이다.
 */
export function previousPeriod(period: Period): Period {
  const from = Date.parse(period.from);
  const to = Date.parse(period.to);
  if (!Number.isFinite(from) || !Number.isFinite(to) || to < from) {
    throw new Error('기간이 올바르지 않습니다.');
  }
  const length = to - from;
  const prevTo = from - 1;
  return { from: new Date(prevTo - length).toISOString(), to: new Date(prevTo).toISOString() };
}

/** 오늘 끝(현재 시각)까지 최근 N일 기간. */
export function lastDays(days: number, now: Date = new Date()): Period {
  const to = now.getTime();
  return {
    from: new Date(to - days * 24 * 60 * 60 * 1000).toISOString(),
    to: new Date(to).toISOString(),
  };
}

/** 이번 기간 대비 변화(퍼센트포인트 아님, 건수 차). 비교 기간에 데이터가 없으면 '비교 불가'. */
export function delta(current: number, previous: number | null): string {
  if (previous == null) return '비교 불가';
  const diff = current - previous;
  if (diff === 0) return '변화 없음';
  return diff > 0 ? `+${diff}` : `${diff}`;
}

/** 이벤트 detailJson은 그대로 펼치지 않고 길이를 제한한다(비밀값은 API에 없지만 화면 과노출 방지). */
export function shortDetail(detailJson: string | null, max = 160): string {
  if (!detailJson) return '';
  return detailJson.length > max ? `${detailJson.slice(0, max)}…` : detailJson;
}
