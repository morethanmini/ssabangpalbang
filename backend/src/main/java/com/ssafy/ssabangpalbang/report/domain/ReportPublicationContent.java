package com.ssafy.ssabangpalbang.report.domain;

import com.ssafy.ssabangpalbang.report.dto.request.ReportGenerationResultRequest;
import com.ssafy.ssabangpalbang.report.dto.request.ReportGenerationResultRequest.OpinionType;

import java.util.List;
import java.util.stream.Stream;

/**
 * BE-011 공개본 스냅샷(report_publication.content_json). 공개해도 되는 필드만 골라 담는다.
 * 원본 result_json을 그대로 복사하지 않으므로 참여자 참조(P1…)·근거 기록 ID·메모·STT·원본 사진은 들어오지 않는다.
 * 사진은 작성자가 승인한 비식별 사본 ID만, 빠진 사진은 사유별 건수만 남긴다.
 */
public record ReportPublicationContent(
        Text text,
        List<Photo> photos,
        List<ExcludedPhoto> excludedPhotos
) {

    public enum ExclusionReason {
        /** 비식별 사본이 아직 없거나 처리 중 */
        MASKING_PENDING,
        /** 자동 비식별 결과를 사람이 확인해야 함(FE-004) */
        MASKING_REVIEW_REQUIRED,
        MASKING_FAILED,
        /** 사진 작성자가 최신 사본을 승인하지 않음 */
        NOT_APPROVED,
        /** 공개 뒤 사본이 내려가거나 재처리됨 */
        UNAVAILABLE
    }

    public record Text(
            String title,
            String summary,
            Metrics metrics,
            List<Feature> topPositiveFeatures,
            List<Feature> topCautionFeatures,
            List<CommonOpinion> commonOpinions,
            List<ConflictingOpinion> conflictingOpinions,
            List<Category> categories
    ) {

        public static Text from(ReportGenerationResultRequest result) {
            ReportGenerationResultRequest.Metrics m = result.metrics();
            return new Text(
                    result.title(),
                    result.summary(),
                    new Metrics(
                            m.totalChecklistItemCount(),
                            m.completedChecklistItemCount(),
                            m.averageCompletionRate(),
                            m.fieldRecordCount()
                    ),
                    features(result.topPositiveFeatures()),
                    features(result.topCautionFeatures()),
                    result.commonOpinions().stream()
                            .map(o -> new CommonOpinion(
                                    o.category(), o.label(), o.opinionType(), o.summary(), o.participantCount()))
                            .toList(),
                    result.conflictingOpinions().stream()
                            .map(o -> new ConflictingOpinion(
                                    o.category(), o.label(), o.summary(),
                                    o.positiveParticipantCount(), o.cautionParticipantCount()))
                            .toList(),
                    result.categories().stream()
                            .map(c -> new Category(
                                    c.category(), c.summary(), c.positiveOpinionCount(), c.cautionOpinionCount(),
                                    c.dataSufficient(),
                                    c.participantOpinions().stream()
                                            .map(o -> new ParticipantOpinion(
                                                    o.participantLabel(), o.opinionType(), o.summary()))
                                            .toList()))
                            .toList()
            );
        }

        private static List<Feature> features(List<ReportGenerationResultRequest.Feature> features) {
            return features.stream()
                    .map(f -> new Feature(f.rank(), f.label(), f.summary(), f.mentionCount()))
                    .toList();
        }

        /** 개인정보 점검 대상인 자유 문장. category 코드와 검증된 "참여자 N" 표시는 뺀다. */
        public List<String> freeTexts() {
            return Stream.of(
                    Stream.of(title, summary),
                    topPositiveFeatures.stream().flatMap(f -> Stream.of(f.label(), f.summary())),
                    topCautionFeatures.stream().flatMap(f -> Stream.of(f.label(), f.summary())),
                    commonOpinions.stream().flatMap(o -> Stream.of(o.label(), o.summary())),
                    conflictingOpinions.stream().flatMap(o -> Stream.of(o.label(), o.summary())),
                    categories.stream().flatMap(c -> Stream.concat(
                            Stream.of(c.summary()),
                            c.participantOpinions().stream().map(ParticipantOpinion::summary)))
            ).flatMap(s -> s).toList();
        }
    }

    public record Metrics(
            Integer totalChecklistItemCount,
            Integer completedChecklistItemCount,
            Double averageCompletionRate,
            Integer fieldRecordCount
    ) {
    }

    public record Feature(Integer rank, String label, String summary, Integer mentionCount) {
    }

    public record CommonOpinion(
            String category,
            String label,
            OpinionType opinionType,
            String summary,
            Integer participantCount
    ) {
    }

    public record ConflictingOpinion(
            String category,
            String label,
            String summary,
            Integer positiveParticipantCount,
            Integer cautionParticipantCount
    ) {
    }

    public record Category(
            String category,
            String summary,
            Integer positiveOpinionCount,
            Integer cautionOpinionCount,
            Boolean dataSufficient,
            List<ParticipantOpinion> participantOpinions
    ) {
    }

    public record ParticipantOpinion(String participantLabel, OpinionType opinionType, String summary) {
    }

    /** derivativeId는 file_derivative.id(승인된 비식별 사본 버전)다. */
    public record Photo(Long derivativeId, String category) {
    }

    public record ExcludedPhoto(ExclusionReason reason, int count) {
    }
}
