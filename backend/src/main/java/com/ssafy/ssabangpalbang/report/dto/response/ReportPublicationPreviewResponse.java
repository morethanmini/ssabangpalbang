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
        @Schema(description = "BE-010 개인정보 확인이 필요하거나 AI 출력 금칙어(HARMFUL, AI-014)가 있는 문장 필드의 키와 사유. "
                + "문장 원문은 넣지 않는다. 걸린 필드(문장 단위 필드)만 공개를 보류하고 스터디장이 가림으로 해소한다")
        List<TextRisk> textRisks,
        @Schema(description = "BE-010 지금 적용 중인 스터디장 가림의 필드 키(공개본 필드 순서). "
                + "원본 문장이 바뀌어 적용되지 않는 가림은 넣지 않는다. 되돌리기 대상이다") List<String> hiddenTextFieldKeys,
        int includedPhotoCount,
        List<ReportPublicationContent.ExcludedPhoto> excludedPhotos,
        @Schema(description = "내가 찍은 사진과 최신 비식별 사본. previewUrl은 READY 사본만") List<MyPhoto> myPhotos
) {

    public enum Blocker {
        REPORT_NOT_READY,
        CONSENT_MISSING,
        TEXT_RISK
    }

    /**
     * reasons: HELD(1단계 보류 문구), PHONE·EMAIL·RESIDENT_NUMBER·UNIT_NUMBER(가리지 않은 형식),
     * RESIDUAL(잔여 위험), HARMFUL(AI 출력 금칙어: 메신저 초대 링크·불법 홍보 등 BE-028 즉시 차단 사유, AI-014),
     * CHECK_FAILED(검사 실패).
     */
    public record TextRisk(String fieldKey, List<String> reasons) {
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
