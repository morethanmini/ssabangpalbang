package com.ssafy.ssabangpalbang.partner.dto;

import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import java.math.BigDecimal;
import java.time.*;
import java.util.List;

/** Explicit safe preview projection. Not the private PartnerContent or management response. */
public record PartnerFeedItem(Long partnerId,String id,String category,BusinessType serviceType,String advertiserName,
        String title,String description,String actionLabel,List<String> regionCodes,Instant startsAt,Instant endsAt,
        PriceGuidance priceGuidance,ReviewSummary reviewSummary,boolean quoteGuaranteed,boolean inquiryEnabled) {
    public PartnerFeedItem {regionCodes=List.copyOf(regionCodes);}
    public record PriceGuidance(PartnerContent.PriceMode mode,BigDecimal minWon,BigDecimal maxWon,String basis,LocalDate asOf) {}
    public record ReviewSummary(String status,long count,BigDecimal averageRating) {}
}
