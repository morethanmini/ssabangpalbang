import type {
  CumulativeReport,
  CumulativeReportCategory,
  CumulativeReportEntry,
} from '@/features/apartment/api/apartmentDetail';

/** AI-011 같은 단지 누적 리포트를 리포트 목록 위 요약 카드용으로 줄인다. */

export type CumulativeHighlightEntry = {
  key: string;
  reportId: number;
  dateLabel: string;
  countLabel: string;
  summary: string | null;
};

export type CumulativeHighlight = {
  category: string;
  badge: string | null;
  note: string;
  entries: CumulativeHighlightEntry[];
};

export type CumulativeHighlights = {
  title: string;
  periodLabel: string;
  /** 아직 반영되지 않은 리포트 안내(BE-014). 없으면 null */
  refreshingNotice: string | null;
  items: CumulativeHighlight[];
};

const MAX_CATEGORIES = 4;
const MAX_ENTRIES = 3;

/** 'YYYY-MM-DD' → 'YYYY.MM.DD' */
export function formatVisitDate(visitedOn: string): string {
  return /^\d{4}-\d{2}-\d{2}$/.test(visitedOn) ? visitedOn.replaceAll('-', '.') : visitedOn;
}

function badgeOf(category: CumulativeReportCategory): string | null {
  if (category.recentChange === 'IMPROVED') return '최근 나아짐';
  if (category.recentChange === 'WORSENED') return '최근 주의';
  if (category.signals.includes('CONFLICTING')) return '의견 갈림';
  if (category.signals.includes('REPEATED_CAUTION')) return '반복 주의';
  if (category.signals.includes('NEW_IN_LATEST')) return '새 관찰';
  if (category.signals.includes('REPEATED_POSITIVE')) return '반복 장점';
  return null;
}

/**
 * 최근 방문 {@link MAX_ENTRIES}개를 보여 주되, 의견이 갈린 분야는 좋다는 의견과 주의 의견 방문이 하나씩은 보이게 한다.
 */
export function pickEntries(category: CumulativeReportCategory): CumulativeReportEntry[] {
  if (!category.signals.includes('CONFLICTING')) return category.entries.slice(0, MAX_ENTRIES);
  const must = [
    category.entries.find((entry) => entry.positiveOpinionCount > 0),
    category.entries.find((entry) => entry.cautionOpinionCount > 0),
  ].filter((entry): entry is CumulativeReportEntry => entry !== undefined);
  const rest = category.entries.filter((entry) => !must.includes(entry));
  const picked = new Set([...must, ...rest.slice(0, Math.max(0, MAX_ENTRIES - must.length))]);
  // 서버가 준 최근 방문순을 그대로 지킨다.
  return category.entries.filter((entry) => picked.has(entry));
}

function countLabelOf(entry: CumulativeReportEntry): string {
  const parts: string[] = [];
  if (entry.positiveOpinionCount > 0) parts.push(`좋음 ${entry.positiveOpinionCount}`);
  if (entry.cautionOpinionCount > 0) parts.push(`주의 ${entry.cautionOpinionCount}`);
  return parts.length > 0 ? parts.join(' · ') : '의견 없음';
}

/**
 * 방문이 2번 이상이고 안내 문구가 있는 분야가 있을 때만 카드를 만든다. 분야 순서는 서버 순서(주의가 필요한 분야 먼저)를 따른다.
 */
export function buildCumulativeHighlights(report: CumulativeReport | undefined | null): CumulativeHighlights | null {
  if (!report || report.visitCount < 2 || !report.firstVisitedOn || !report.lastVisitedOn) {
    return null;
  }
  const items = report.categories
    .filter((category) => category.note !== null && category.note.length > 0)
    .slice(0, MAX_CATEGORIES)
    .map((category) => ({
      category: category.category,
      badge: badgeOf(category),
      note: category.note as string,
      entries: pickEntries(category).map((entry) => ({
        key: `${category.category}-${entry.reportId}`,
        reportId: entry.reportId,
        dateLabel: formatVisitDate(entry.visitedOn),
        countLabel: countLabelOf(entry),
        summary: entry.summary,
      })),
    }));
  if (items.length === 0) {
    return null;
  }
  return {
    title: `방문 ${report.visitCount}번 누적 요약`,
    periodLabel: `${formatVisitDate(report.firstVisitedOn)} ~ ${formatVisitDate(report.lastVisitedOn)}`,
    refreshingNotice:
      (report.refreshingSourceCount ?? 0) > 0
        ? `만들고 있는 리포트 ${report.refreshingSourceCount}개는 완료되면 반영돼요.`
        : null,
    items,
  };
}
