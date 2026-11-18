package com.ssafy.ssabangpalbang.home.repository;

import java.time.Instant;

public interface HomeEndedVisitRow {

    Long getStudyId();

    String getApartmentName();

    Instant getEndedAt();
}
