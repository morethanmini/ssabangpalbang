import type { MemberReviewSummary } from './api/myPage';

type Source = { data?: MemberReviewSummary; isSuccess: boolean; dataUpdatedAt: number };

/** An absent summary or a failed refresh is not evidence of zero reviews. */
export function confirmedReviewSummary(reviews: Source, profile: Source) {
  const valid = (source: Source) => source.isSuccess && source.data &&
    Number.isSafeInteger(source.data.reviewCount) && source.data.reviewCount >= 0;
  if (valid(reviews) && (!valid(profile) || reviews.dataUpdatedAt >= profile.dataUpdatedAt)) {
    return reviews.data;
  }
  return valid(profile) ? profile.data : undefined;
}
