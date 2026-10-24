package com.ssafy.ssabangpalbang.advertising.dto.response;

import java.time.Instant;
import java.util.List;

public record CampaignFeedResponse(String mode, boolean displayEnabled, Instant asOf, List<CampaignFeedItem> items,
                                   Long nextCursor, boolean hasMore, Policy policy) {
    public CampaignFeedResponse { items=List.copyOf(items); }
    /** Nulls are intentionally unresolved product policies, not suggested defaults. */
    public record Policy(Integer maxCount, Long minRepeatMs, Integer listGap) {}
}
