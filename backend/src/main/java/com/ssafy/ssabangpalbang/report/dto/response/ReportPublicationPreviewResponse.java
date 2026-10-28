package com.ssafy.ssabangpalbang.report.dto.response;

import com.ssafy.ssabangpalbang.media.domain.FileDerivativeStatus;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

@Schema(description = "BE-011 공개 전 점검. 저장하지 않고 지금 공개하면 어떻게 구성되는지 계산한다")
public record ReportPublicationPreviewResponse(
        Long reportId,
        @Schema(description = "살아 있는 공개본 ID. 없으면 null") Long publicationId,
        boolean publishable,
        List<Blocker> blockers,
        Consent consent,
        @Schema(description = "개인정보 확인이 필요한 문장 수") int textRiskCount,
        int includedPhotoCount,
        List<ReportPublicationContent.ExcludedPhoto> excludedPhotos,
        @Schema(description = "내가 찍은 사진과 최신 비식별 사본. previewUrl은 READY 사본만") List<MyPhoto> myPhotos
) {

    public enum Blocker {
        REPORT_NOT_READY,
        CONSENT_MISSING,
        TEXT_RISK
    }

    public record Consent(
            @Schema(description = "동의가 필요한 기록 작성자 수") int requiredCount,
            int consentedCount,
            @Schema(description = "내가 기록 작성자라 동의가 필요한지") boolean requiredOfMe,
            boolean consentedByMe
    ) {
    }

    public record MyPhoto(
            Long fieldRecordId,
            String category,
            Long derivativeId,
            FileDerivativeStatus derivativeStatus,
            boolean approved,
            String previewUrl,
            Instant previewExpiresAt
    ) {
    }
}
