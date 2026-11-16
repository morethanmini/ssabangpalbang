package com.ssafy.ssabangpalbang.report.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 진행 중인 임장에서 리포트가 만들어지기 전에 보는 내 사진과 공개 승인 상태.
 * photos 항목은 리포트 공개 전 점검의 myPhotos와 같은 모양이다.
 */
public record FieldVisitPhotoPreapprovalResponse(
        @Schema(description = "진행 중인 임장 세션 ID")
        Long sessionId,
        @Schema(description = "스터디장에게만 이 임장의 사진과 최신 비식별 사본(스터디원은 빈 목록). READY일 때만 확인용 URL이 있습니다.")
        List<ReportPublicationPreviewResponse.MyPhoto> photos,
        @Schema(description = "S15P31F104-289 스터디장이 정한 사진 공개 여부")
        boolean photosPublic,
        @Schema(description = "S15P31F104-289 내가 내 기록 공개에 미리 동의했는지. 리포트가 만들어지면 동의로 옮겨진다")
        boolean publicationConsented
) {
}
