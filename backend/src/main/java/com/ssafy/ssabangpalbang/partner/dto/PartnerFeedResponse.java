package com.ssafy.ssabangpalbang.partner.dto;

import java.time.Instant;
import java.util.List;

public record PartnerFeedResponse(String mode,boolean displayEnabled,Instant asOf,Long apartmentId,String districtCode,
        List<PartnerFeedItem> items,Long nextCursor,boolean hasMore,Policy policy) {
    public PartnerFeedResponse {items=List.copyOf(items);}
    public record Policy(Integer maxCount,Long minRepeatMs) {}
}
