package com.ssafy.ssabangpalbang.listing.repository;

import com.ssafy.ssabangpalbang.business.domain.*;
import com.ssafy.ssabangpalbang.broker.domain.BrokerStatus;
import com.ssafy.ssabangpalbang.broker.dto.*;
import java.time.Instant;

/** Scalar DB values, deliberately not managed entities: current eligibility must bypass the JPA first-level cache. */
public interface ListingContextRow {
    Long getBusinessId(); Long getBusinessVersion(); BusinessType getBusinessType(); BusinessStatus getBusinessStatus();
    String getBusinessName(); Instant getBusinessDeletedAt();
    Long getOfficeId(); Long getOfficeVersion(); BrokerStatus getOfficeStatus(); Instant getOfficeDeletedAt();
    BrokerDetails getOfficeDetails(); BrokerRequests.Review getOfficeVerification(); Long getConfirmedBusinessVersion();
    Long getApartmentId(); String getComplexCode(); String getApartmentName(); String getApartmentAddress(); String getDistrictCode();
}
