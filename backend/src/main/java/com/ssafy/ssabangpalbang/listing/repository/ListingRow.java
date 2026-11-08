package com.ssafy.ssabangpalbang.listing.repository;

import com.ssafy.ssabangpalbang.listing.domain.ListingStatus;
import com.ssafy.ssabangpalbang.listing.dto.*;
import java.time.Instant;

public interface ListingRow extends ListingContextRow {
    Long getId(); String getSourceReference(); ListingContent getContent(); Long getDetailsRevision();
    ListingStatus getStatus(); ListingApproval getApproval(); Long getVersion(); Instant getDeletedAt();
    ListingLifecycle getLifecycle();
    Long getCreatedByAdminId(); Long getUpdatedByAdminId(); Instant getCreatedAt(); Instant getUpdatedAt();
}
