package com.ssafy.ssabangpalbang.business.domain;

public enum BusinessStatus {
    DRAFT, PENDING_REVIEW, ACTIVE, SUSPENDED, EXPIRED;

    public boolean canTransitionTo(BusinessStatus target) {
        if (target == null) return false;
        return switch (this) {
            case DRAFT, SUSPENDED, EXPIRED -> target == PENDING_REVIEW;
            case PENDING_REVIEW -> target == DRAFT || target == ACTIVE;
            case ACTIVE -> target == SUSPENDED || target == EXPIRED;
        };
    }
}
