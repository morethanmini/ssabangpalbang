package com.ssafy.ssabangpalbang.report.dto.response;

import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@Schema(description = "BE-011 리포트 공개본. 작성자 계정·원본 메모·STT·원본 사진·근거 기록 ID는 없다")
public record ReportPublicationResponse(
        @Schema(description = "공개 버전 ID(원본 리포트 ID와 다름)") Long publicationId,
        Long reportId,
        int version,
        Long apartmentId,
        String apartmentName,
        @Schema(description = "임장 날짜(KST)") LocalDate visitedOn,
        OffsetDateTime publishedAt,
        ReportPublicationContent.Text content,
        @Schema(description = "승인된 비식별 사본. URL은 expiresAt까지 유효") List<PhotoView> photos,
        @Schema(description = "공개본에서 빠진 사진의 사유별 건수") List<ReportPublicationContent.ExcludedPhoto> excludedPhotos
) {

    public record PhotoView(Long photoId, String category, String url, Instant expiresAt) {
    }
}
