package com.ssafy.ssabangpalbang.fieldvisit.photojob.service;

import java.time.Duration;

public final class PhotoJobPropertiesFixture {

    private PhotoJobPropertiesFixture() {
    }

    public static PhotoJobProperties enabled(int dispatchMaxAttempts) {
        return properties(true, dispatchMaxAttempts, 3);
    }

    static PhotoJobProperties properties(
            boolean enabled,
            int dispatchMaxAttempts,
            int maxUserRetries
    ) {
        return new PhotoJobProperties(
                enabled,
                "field-visit.photo-job.request.v1",
                "field-visit.photo-job.result.v1",
                "field-visit.photo-job.result.dlt.v1",
                "photo-job-test",
                Duration.ofSeconds(10),
                Duration.ofSeconds(1),
                2,
                Duration.ofSeconds(1),
                50,
                dispatchMaxAttempts,
                Duration.ofSeconds(1),
                Duration.ofMinutes(1),
                Duration.ofSeconds(30),
                Duration.ofMinutes(5),
                Duration.ofMinutes(5),
                maxUserRetries
        );
    }
}
