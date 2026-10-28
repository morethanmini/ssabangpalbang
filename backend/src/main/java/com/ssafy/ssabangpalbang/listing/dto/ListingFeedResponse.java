package com.ssafy.ssabangpalbang.listing.dto;

import java.time.Instant;
import java.util.List;

/** No public listing DTO exists yet: this contract deliberately cannot carry private listing rows. */
public record ListingFeedResponse(String mode,boolean displayEnabled,Instant asOf,ListingFeedContext context,
        List<Void> items,Long nextCursor,boolean hasMore,Policy policy) {
    public ListingFeedResponse {items=List.copyOf(items);}
    public record Policy(Integer maxCount,Long minRepeatMs) {}
}
