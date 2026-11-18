package com.ssafy.ssabangpalbang.listing.dto;

/** Screen context only. Never contains a user ID, favorite history or device GPS. */
public record ListingFeedContext(String placement,Long apartmentId,Bounds bounds,Filters filters) {
    public record Bounds(double west,double south,double east,double north) {}
    public record Filters(String tradeType,String minSaleWon,String maxSaleWon,String minDepositWon,String maxDepositWon,
            String minMonthlyRentWon,String maxMonthlyRentWon,String minAreaM2,String maxAreaM2) {}
}
