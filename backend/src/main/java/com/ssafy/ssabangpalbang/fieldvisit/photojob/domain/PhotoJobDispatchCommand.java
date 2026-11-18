package com.ssafy.ssabangpalbang.fieldvisit.photojob.domain;

/**
 * AI 워커로 보내는 사진 작업 요청 1건이다.
 *
 * <p>{@code draftPayload}는 분석 단계 요청의 추가 필드 JSON(draftId·photoVersion·관찰문·후보 항목)이다. 품질 점검은 null.</p>
 */
public record PhotoJobDispatchCommand(
        String jobId,
        int attemptNo,
        PhotoJobStage stage,
        Long photoFileId,
        String objectKey,
        String contentType,
        String draftPayload
) {

    public PhotoJobDispatchCommand(
            String jobId,
            int attemptNo,
            PhotoJobStage stage,
            Long photoFileId,
            String objectKey,
            String contentType
    ) {
        this(jobId, attemptNo, stage, photoFileId, objectKey, contentType, null);
    }
}
