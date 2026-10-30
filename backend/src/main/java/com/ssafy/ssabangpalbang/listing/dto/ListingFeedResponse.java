package com.ssafy.ssabangpalbang.listing.dto;

import java.time.Instant;
import java.util.List;

/** Public read payload only; never serialize private management projections here. */
public record ListingFeedResponse(String mode,boolean displayEnabled,Instant asOf,ListingFeedContext context,
        List<PublicListingItem> items,Long nextCursor,boolean hasMore,Policy policy) {
    public ListingFeedResponse {items=List.copyOf(items);}
    public record Policy(Integer maxCount,Long minRepeatMs) {}
}
