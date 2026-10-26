import type { SponsoredContent } from './adModel';
import type { PartnerServiceType } from './partnerFeed';

export type PartnerFilter = 'ALL' | PartnerServiceType;

/** Eligibility/hiding are owned by selectSponsoredContent; this only narrows typed service cards. */
export function filterPartnerCards(
  candidates: readonly SponsoredContent[],
  filter: PartnerFilter,
): SponsoredContent[] {
  return candidates.filter(
    (ad) =>
      ad.category === 'SERVICE' &&
      (ad.serviceType === 'MOVING_PARTNER' || ad.serviceType === 'INTERIOR_PARTNER') &&
      (filter === 'ALL' || ad.serviceType === filter),
  );
}
