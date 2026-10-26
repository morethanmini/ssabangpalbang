package com.ssafy.ssabangpalbang.partner.repository;
import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.partner.domain.PartnerStatus;
import com.ssafy.ssabangpalbang.partner.dto.PartnerContent;
import java.time.Instant;

/** Scalar projection deliberately bypasses managed entity state for the current eligibility check. */
public interface PartnerReadinessRow {
    PartnerStatus getStatus(); Instant getDeletedAt(); Long getApprovedBusinessVersion(); BusinessType getServiceType(); PartnerContent getContent();
    Long getBusinessVersion(); BusinessType getBusinessType(); BusinessStatus getBusinessStatus(); Instant getBusinessDeletedAt(); String getBusinessName();
}
