package com.ssafy.ssabangpalbang.report.repository;

import java.time.Instant;

public interface MemberReportRow {

    Long getReportId();

    String getResultJson();

    /** {@code report.generation_json ->> 'mode'}(LLM / STATIC). 옛 리포트는 null. */
    String getGenerationMode();

    String getStatus();

    Boolean getFavoritedByMe();

    Long getApartmentId();

    String getApartmentName();

    Long getStudyId();

    String getStudyTitle();

    Instant getVisitedAt();

    Long getParticipantCount();

    Boolean getCanViewEvidence();

    Instant getCompletedAt();
}
