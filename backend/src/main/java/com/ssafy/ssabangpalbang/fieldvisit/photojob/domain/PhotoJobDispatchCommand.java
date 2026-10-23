package com.ssafy.ssabangpalbang.fieldvisit.photojob.domain;

/**
 * AI 워커로 보내는 사진 작업 요청 1건이다.
 */
public record PhotoJobDispatchCommand(
        String jobId,
        int attemptNo,
        PhotoJobStage stage,
        Long photoFileId,
        String objectKey,
        String contentType
) {
}
