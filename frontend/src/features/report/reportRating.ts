/** MENTOR-02 공개 리포트 별점·TOP10 응답 타입과 화면 문구. */

export interface ReportRating {
  /** 평가가 없으면 null */
  averageScore: number | null;
  ratingCount: number;
  myScore: number | null;
  /** 그 스터디의 스터디장·스터디원·임장 참여자는 false */
  canRate: boolean;
}

export interface ReportRankingItem {
  rank: number;
  publicationId: number;
  reportId: number;
  title: string | null;
  apartmentId: number;
  apartmentName: string;
  districtCode: string | null;
  districtName: string | null;
  visitedOn: string | null;
  publishedAt: string;
  averageScore: number;
  ratingCount: number;
}

export interface ReportRanking {
  cityCode: string | null;
  districtCode: string | null;
  minRatingCount: number;
  /** 기준을 넘는 리포트가 없어 순위를 만들지 않음 */
  insufficient: boolean;
  items: ReportRankingItem[];
}

export const RATING_SCORES = [1, 2, 3, 4, 5] as const;

export function formatScore(score: number | null | undefined): string {
  return typeof score === 'number' && Number.isFinite(score) ? score.toFixed(1) : '-';
}

export function insufficientRankingMessage(minRatingCount: number): string {
  return `아직 충분한 평가가 없어요. 평가 ${minRatingCount}건 이상인 리포트부터 순위에 올라요.`;
}

export function ratingErrorMessage(code: string | undefined): string {
  switch (code) {
    case 'REPORT_PUBLICATION_FORBIDDEN':
      return '함께 임장한 스터디의 리포트는 평가할 수 없어요.';
    case 'REPORT_NOT_FOUND':
      return '공개가 내려간 리포트예요.';
    case 'COMMON_NETWORK_ERROR':
      return '네트워크 연결을 확인해 주세요.';
    default:
      return '별점을 처리하지 못했어요.';
  }
}
