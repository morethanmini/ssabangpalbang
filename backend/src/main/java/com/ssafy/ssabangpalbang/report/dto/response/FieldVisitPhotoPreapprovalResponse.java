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
        @Schema(description = "이 임장에서 내가 찍은 사진의 최신 비식별 사본과 승인 상태. READY일 때만 확인용 URL이 있습니다.")
        List<ReportPublicationPreviewResponse.MyPhoto> photos
) {
}
