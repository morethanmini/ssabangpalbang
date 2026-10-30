package com.ssafy.ssabangpalbang.listing.dto;

import java.time.Instant;
import java.time.LocalDate;

/** Deliberate allow-list: no administrator, owner, contact or evidence fields. */
public record PublicListingItem(long listingId,long apartmentId,String apartmentName,String title,String officeName,
        String priceType,String tradeType,Price price,String exclusiveArea,String floorDescription,String moveInDescription,
        LocalDate confirmedOn,long revision,String status,boolean businessActive,Instant validUntil) {
    public record Price(String saleWon,String depositWon,String monthlyRentWon) {}
}
