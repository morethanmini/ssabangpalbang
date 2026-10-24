package com.ssafy.ssabangpalbang.advertising.domain;

public enum CampaignStatus {
    DRAFT, PENDING_REVIEW, APPROVED, SUSPENDED, EXPIRED;

    public boolean canTransitionTo(CampaignStatus target) {
        if (target == null) return false;
        return switch (this) {
            case DRAFT, SUSPENDED, EXPIRED -> target == PENDING_REVIEW;
            case PENDING_REVIEW -> target == DRAFT;
            case APPROVED -> target == SUSPENDED || target == EXPIRED;
        };
    }
}
