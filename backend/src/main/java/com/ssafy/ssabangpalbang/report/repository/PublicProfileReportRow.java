package com.ssafy.ssabangpalbang.report.repository;

import java.time.Instant;

public interface PublicProfileReportRow {

    Long getReportId();

    String getResultJson();

    /** {@code report.generation_json ->> 'mode'}(LLM / STATIC). 옛 리포트는 null. */
    String getGenerationMode();

    Boolean getFavoritedByMe();

    Long getApartmentId();

    String getApartmentName();

    Long getStudyId();

    String getStudyTitle();

    Long getParticipantCount();

    Instant getCompletedAt();
}
