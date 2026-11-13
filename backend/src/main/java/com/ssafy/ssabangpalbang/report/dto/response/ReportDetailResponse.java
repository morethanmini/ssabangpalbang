package com.ssafy.ssabangpalbang.report.dto.response;

import com.ssafy.ssabangpalbang.report.domain.ReportSummarySource;
import com.ssafy.ssabangpalbang.aiexecution.dto.AiGenerationResponse;
import com.ssafy.ssabangpalbang.report.domain.ReportStatus;
import com.ssafy.ssabangpalbang.report.dto.request.ReportGenerationResultRequest;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.OffsetDateTime;
import java.util.List;

public record ReportDetailResponse(
        Long reportId,
        ReportStatus status,
        String progressStage,
        String title,
        String summary,
        ReportApartmentSummary apartment,
        ReportStudySummary study,
        DetailMetrics metrics,
        List<DetailFeature> topPositiveFeatures,
        List<DetailFeature> topCautionFeatures,
        List<DetailCommonOpinion> commonOpinions,
        List<DetailConflictingOpinion> conflictingOpinions,
        List<DetailCategory> categories,
        ViewerPermissions viewer,
        boolean favoritedByMe,
        long favoriteCount,
        Long postId,
        OffsetDateTime completedAt,
        OffsetDateTime updatedAt,
        @Schema(description = "살아 있는 공개본(BE-011)의 비식별 사진. 참여자 전원 동의·사진 작성자 승인·"
                + "스터디장 공개를 마친 리포트만 있고, 없거나 철회됐으면 null. 비참여자에게도 같은 값을 준다",
                nullable = true)
        DetailPublication publication,
        @Schema(description = "AI 생성 표시 상태(AI-014). 실행 기록과 리포트 상태가 맞지 않거나 기록이 없으면 "
                + "state=UNKNOWN. 리포트 생성 실패 뒤 재시도 노출 조건은 팀 합의 전이라 이 값만으로 버튼을 만들지 않는다")
        AiGenerationResponse aiGeneration,
        @Schema(description = "요약을 쓴 주체(AI-014). 생성 방식 기록(generation_json.mode) 기준이라 실행 기록이 없는 "
                + "옛 리포트도 판정한다. AI / STATIC(의견이 없어 AI 없이 만든 고정 요약, 화면은 원문 대신 안내) / UNKNOWN",
                nullable = true)
        ReportSummarySource summarySource
) {

    /** 요약 주체 없이 만드는 생성자(테스트·호환용). summarySource는 null이다. */
    public ReportDetailResponse(
            Long reportId, ReportStatus status, String progressStage, String title,
            String summary, ReportApartmentSummary apartment, ReportStudySummary study,
            DetailMetrics metrics, List<DetailFeature> topPositiveFeatures,
            List<DetailFeature> topCautionFeatures, List<DetailCommonOpinion> commonOpinions,
            List<DetailConflictingOpinion> conflictingOpinions, List<DetailCategory> categories,
            ViewerPermissions viewer, boolean favoritedByMe, long favoriteCount, Long postId,
            OffsetDateTime completedAt, OffsetDateTime updatedAt, DetailPublication publication,
            AiGenerationResponse aiGeneration
    ) {
        this(reportId, status, progressStage, title, summary, apartment, study, metrics,
                topPositiveFeatures, topCautionFeatures, commonOpinions, conflictingOpinions,
                categories, viewer, favoritedByMe, favoriteCount, postId, completedAt, updatedAt,
                publication, aiGeneration, null);
    }

    /** AI 표시 상태 없이 만드는 기존 생성자(테스트·호환용). aiGeneration은 null이다. */
    public ReportDetailResponse(
            Long reportId, ReportStatus status, String progressStage, String title,
            String summary, ReportApartmentSummary apartment, ReportStudySummary study,
            DetailMetrics metrics, List<DetailFeature> topPositiveFeatures,
            List<DetailFeature> topCautionFeatures, List<DetailCommonOpinion> commonOpinions,
            List<DetailConflictingOpinion> conflictingOpinions, List<DetailCategory> categories,
            ViewerPermissions viewer, boolean favoritedByMe, long favoriteCount, Long postId,
            OffsetDateTime completedAt, OffsetDateTime updatedAt, DetailPublication publication
    ) {
        this(reportId, status, progressStage, title, summary, apartment, study, metrics,
                topPositiveFeatures, topCautionFeatures, commonOpinions, conflictingOpinions,
                categories, viewer, favoritedByMe, favoriteCount, postId, completedAt, updatedAt,
                publication, null, null);
    }

    @Schema(name = "ReportDetailPublication")
    public record DetailPublication(
            @Schema(description = "공개본 ID. GET /api/v1/report-publications/{publicationId}로 전체 공개본을 연다")
            Long publicationId,
            @Schema(description = "작성자가 승인한 비식별 사본만. 원본 사진·작성자 정보는 없다. URL은 expiresAt까지 유효")
            List<ReportPublicationResponse.PhotoView> photos
    ) {
    }

    @Schema(name = "ReportDetailApartmentSummary")
    public record ReportApartmentSummary(
            Long apartmentId,
            String name,
            String address,
            Integer householdCount,
            String completionYearMonth,
            Integer parkingSpaceCount
    ) {
    }

    @Schema(name = "ReportDetailStudySummary")
    public record ReportStudySummary(
            Long studyId,
            String title,
            String goal,
            OffsetDateTime visitedAt,
            int participantCount
    ) {
    }

    @Schema(name = "ReportDetailMetrics")
    public record DetailMetrics(
            int totalChecklistItemCount,
            int completedChecklistItemCount,
            double averageCompletionRate,
            int fieldRecordCount,
            long evidenceCount,
            boolean hasAiEvidence
    ) {
    }

    @Schema(name = "ReportDetailFeature")
    public record DetailFeature(
            int rank,
            String label,
            String summary,
            int mentionCount,
            double mentionRate,
            List<Long> sourceIds
    ) {
    }

    @Schema(name = "ReportDetailCommonOpinion")
    public record DetailCommonOpinion(
            String category,
            String label,
            ReportGenerationResultRequest.OpinionType opinionType,
            String summary,
            int participantCount,
            double participantRate,
            List<Long> sourceIds
    ) {
    }

    @Schema(name = "ReportDetailConflictingOpinion")
    public record DetailConflictingOpinion(
            String category,
            String label,
            String summary,
            int positiveParticipantCount,
            double positiveParticipantRate,
            int cautionParticipantCount,
            double cautionParticipantRate,
            List<Long> sourceIds
    ) {
    }

    @Schema(name = "ReportDetailCategory")
    public record DetailCategory(
            String category,
            String summary,
            int checklistItemCount,
            int positiveOpinionCount,
            double positiveOpinionRate,
            int cautionOpinionCount,
            double cautionOpinionRate,
            int unrecordedOpinionCount,
            double unrecordedOpinionRate,
            boolean dataSufficient,
            List<DetailParticipantOpinion> participantOpinions
    ) {
    }

    @Schema(name = "ReportDetailParticipantOpinion")
    public record DetailParticipantOpinion(
            String participantLabel,
            ReportGenerationResultRequest.OpinionType opinionType,
            String summary,
            List<Long> sourceIds
    ) {
    }

    @Schema(name = "ReportDetailViewerPermissions")
    public record ViewerPermissions(
            boolean isParticipant,
            boolean canViewEvidenceList,
            boolean canViewEvidenceOriginal,
            boolean canFavorite
    ) {
    }
}
