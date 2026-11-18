package com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka;

import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobDispatchCommand;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;

/**
 * field-visit.photo-job.request.v1 품질 점검 메시지(schemaVersion 1). Kafka key는 jobId다.
 * 분석 단계(schemaVersion 2)는 {@link KafkaPhotoJobDispatchAdapter}가 따로 만든다.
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

    /** BE-076 분석 단계(OBSERVATION·ITEM_SUGGESTION) 요청·결과 버전. 품질 점검은 1 그대로다. */
    public static final int DRAFT_ANALYSIS_SCHEMA_VERSION = 2;

    /** BE-076 항목 추천에 전체 목록 후보(catalogCandidates)를 함께 보낼 때. */
    public static final int CATALOG_SUGGESTION_SCHEMA_VERSION = 3;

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
