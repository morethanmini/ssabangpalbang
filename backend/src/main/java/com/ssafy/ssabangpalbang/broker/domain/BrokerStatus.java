package com.ssafy.ssabangpalbang.broker.domain;

public enum BrokerStatus {
    DRAFT, PENDING_REVIEW, VERIFIED, NEEDS_CORRECTION, REJECTED, SUSPENDED, EXPIRED;

    public boolean canTransitionTo(BrokerStatus target) {
        if (target == null || target == this) return false;
        if (target == PENDING_REVIEW) return this != PENDING_REVIEW;
        return (this == VERIFIED || this == PENDING_REVIEW) && (target == SUSPENDED || target == EXPIRED);
    }
}
