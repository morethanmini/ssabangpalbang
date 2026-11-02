package com.ssafy.ssabangpalbang.home.repository;

import java.time.Instant;

public interface HomeNextVisitRow {

    Instant getStartAt();

    String getMeetingPlace();

    Long getStudyId();

    Integer getCapacity();

    Long getCurrentMemberCount();

    String getApartmentName();

    String getApartmentAddress();

    String getDistrictName();

    Double getLatitude();

    Double getLongitude();

    /** 이 스터디의 임장 세션 상태. 아직 시작 전이면 null, 진행 중이면 IN_PROGRESS. */
    String getFieldSessionStatus();
}
