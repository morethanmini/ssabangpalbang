package com.ssafy.ssabangpalbang.advertising.dto.response;

import java.time.Instant;
import java.util.List;

public record CampaignFeedResponse(String mode, boolean displayEnabled, Instant asOf, List<CampaignFeedItem> items,
                                   Long nextCursor, boolean hasMore, Policy policy) {
    public CampaignFeedResponse { items=List.copyOf(items); }
    /** DISABLED/preview uses null; LIVE uses the separately approved placement policy. */
    public record Policy(Integer maxCount, Long minRepeatMs, Integer listGap) {}
}
