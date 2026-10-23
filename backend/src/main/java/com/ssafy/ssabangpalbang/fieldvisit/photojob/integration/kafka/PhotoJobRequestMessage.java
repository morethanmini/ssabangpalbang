package com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobDispatchCommand;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;

/**
 * field-visit.photo-job.request.v1 메시지. Kafka key는 jobId다.
 */
public record PhotoJobRequestMessage(
        int schemaVersion,
        String jobId,
        int attemptNo,
        PhotoJobStage stage,
        Long photoFileId,
        String objectKey,
        String contentType
) {

    public static final int CURRENT_SCHEMA_VERSION = 1;

    public static PhotoJobRequestMessage from(PhotoJobDispatchCommand command) {
        return new PhotoJobRequestMessage(
                CURRENT_SCHEMA_VERSION,
                command.jobId(),
                command.attemptNo(),
                command.stage(),
                command.photoFileId(),
                command.objectKey(),
                command.contentType()
        );
    }
}
