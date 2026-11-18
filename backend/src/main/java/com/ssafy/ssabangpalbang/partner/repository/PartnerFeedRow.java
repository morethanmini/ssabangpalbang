package com.ssafy.ssabangpalbang.partner.repository;

import java.time.Instant;

/** Scalar projection bypasses cached PartnerProfile/BusinessPartner entities. Never serialize directly. */
public interface PartnerFeedRow extends PartnerReadinessRow {
    Long getId();
    Instant getApprovedAt();
}
