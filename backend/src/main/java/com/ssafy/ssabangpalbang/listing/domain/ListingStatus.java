package com.ssafy.ssabangpalbang.listing.domain;
public enum ListingStatus {
    DRAFT, PENDING_REVIEW, ACTIVE, NEEDS_CORRECTION, REJECTED, SUSPENDED;
    public boolean canTransitionTo(ListingStatus target) {
        return target!=null&&target!=this&&(target==PENDING_REVIEW||target==SUSPENDED&&(this==PENDING_REVIEW||this==ACTIVE));
    }
}
