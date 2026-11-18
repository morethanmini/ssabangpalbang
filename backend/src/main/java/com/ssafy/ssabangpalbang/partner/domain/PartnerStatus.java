package com.ssafy.ssabangpalbang.partner.domain;

public enum PartnerStatus {
    DRAFT, PENDING_REVIEW, ACTIVE, NEEDS_CORRECTION, REJECTED, SUSPENDED, EXPIRED;
    public boolean canTransitionTo(PartnerStatus target) {
        if(target==null||target==this)return false;
        if(target==PENDING_REVIEW)return true;
        return (this==ACTIVE||this==PENDING_REVIEW)&&(target==SUSPENDED||target==EXPIRED);
    }
}
