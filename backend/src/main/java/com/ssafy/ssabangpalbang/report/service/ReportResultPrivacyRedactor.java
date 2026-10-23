package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.privacy.PrivacyFinding;
import com.ssafy.ssabangpalbang.privacy.PrivacyFindingType;
import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import com.ssafy.ssabangpalbang.privacy.RedactionResult;
import com.ssafy.ssabangpalbang.report.dto.request.ReportGenerationResultRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * BE-010 리포트 결과의 공개 텍스트를 저장 전에 가린다.
 * 저장·자동 게시물·상세·RAG가 모두 이 결과를 읽으므로 공개 표면의 단일 게이트다.
 * category 코드와 검증된 참여자 표시명("참여자 N")은 가리지 않는다.
 */
@Component
@RequiredArgsConstructor
public class ReportResultPrivacyRedactor {

    private static final int TITLE_MAX_LENGTH = 120;
    private static final int SUMMARY_MAX_LENGTH = 2000;
    private static final int LABEL_MAX_LENGTH = 80;
    private static final int ITEM_SUMMARY_MAX_LENGTH = 500;
    private static final String TRUNCATION_MARK = "…";

    private final PublicTextPrivacyInspector inspector;

    public Result redact(ReportGenerationResultRequest source) {
        FieldRedactor fields = new FieldRedactor(inspector);
        ReportGenerationResultRequest redacted =
                new ReportGenerationResultRequest(
                        fields.apply(source.title(), TITLE_MAX_LENGTH),
                        fields.apply(source.summary(), SUMMARY_MAX_LENGTH),
                        source.metrics(),
                        map(source.topPositiveFeatures(),
                                feature -> feature(feature, fields)),
                        map(source.topCautionFeatures(),
                                feature -> feature(feature, fields)),
                        map(source.commonOpinions(),
                                opinion -> commonOpinion(opinion, fields)),
                        map(source.conflictingOpinions(),
                                opinion -> conflictingOpinion(opinion, fields)),
                        map(source.categories(),
                                category -> category(category, fields))
                );
        if (fields.counts().isEmpty()) {
            return new Result(source, Map.of());
        }
        return new Result(redacted, fields.counts());
    }

    private ReportGenerationResultRequest.Feature feature(
            ReportGenerationResultRequest.Feature feature,
            FieldRedactor fields
    ) {
        return new ReportGenerationResultRequest.Feature(
                feature.rank(),
                fields.apply(feature.label(), LABEL_MAX_LENGTH),
                fields.apply(feature.summary(), ITEM_SUMMARY_MAX_LENGTH),
                feature.mentionCount(),
                feature.participantRefs()
        );
    }

    private ReportGenerationResultRequest.CommonOpinion commonOpinion(
            ReportGenerationResultRequest.CommonOpinion opinion,
            FieldRedactor fields
    ) {
        return new ReportGenerationResultRequest.CommonOpinion(
                opinion.category(),
                fields.apply(opinion.label(), LABEL_MAX_LENGTH),
                opinion.opinionType(),
                fields.apply(opinion.summary(), ITEM_SUMMARY_MAX_LENGTH),
                opinion.participantCount(),
                opinion.participantRefs()
        );
    }

    private ReportGenerationResultRequest.ConflictingOpinion conflictingOpinion(
            ReportGenerationResultRequest.ConflictingOpinion opinion,
            FieldRedactor fields
    ) {
        return new ReportGenerationResultRequest.ConflictingOpinion(
                opinion.category(),
                fields.apply(opinion.label(), LABEL_MAX_LENGTH),
                fields.apply(opinion.summary(), ITEM_SUMMARY_MAX_LENGTH),
                opinion.positiveParticipantCount(),
                opinion.cautionParticipantCount(),
                opinion.positiveParticipantRefs(),
                opinion.cautionParticipantRefs()
        );
    }

    private ReportGenerationResultRequest.Category category(
            ReportGenerationResultRequest.Category category,
            FieldRedactor fields
    ) {
        return new ReportGenerationResultRequest.Category(
                category.category(),
                fields.apply(category.summary(), ITEM_SUMMARY_MAX_LENGTH),
                category.positiveOpinionCount(),
                category.cautionOpinionCount(),
                category.dataSufficient(),
                map(category.participantOpinions(),
                        opinion -> participantOpinion(opinion, fields))
        );
    }

    private ReportGenerationResultRequest.ParticipantOpinion participantOpinion(
            ReportGenerationResultRequest.ParticipantOpinion opinion,
            FieldRedactor fields
    ) {
        return new ReportGenerationResultRequest.ParticipantOpinion(
                opinion.participantRef(),
                opinion.participantLabel(),
                opinion.opinionType(),
                fields.apply(opinion.summary(), ITEM_SUMMARY_MAX_LENGTH)
        );
    }

    private static <T> List<T> map(List<T> values, Function<T, T> mapper) {
        return values == null ? null : values.stream().map(mapper).toList();
    }

    /**
     * 가린 결과와 유형별 발견 건수다. 원문·일치 문자열은 담지 않는다.
     */
    public record Result(
            ReportGenerationResultRequest generationResult,
            Map<PrivacyFindingType, Integer> findingCounts
    ) {

        public boolean redacted() {
            return !findingCounts.isEmpty();
        }
    }

    private static final class FieldRedactor {

        private final PublicTextPrivacyInspector inspector;
        private final Map<PrivacyFindingType, Integer> counts =
                new EnumMap<>(PrivacyFindingType.class);

        private FieldRedactor(PublicTextPrivacyInspector inspector) {
            this.inspector = inspector;
        }

        private String apply(String text, int maxLength) {
            RedactionResult result = inspector.redact(text);
            if (!result.redacted()) {
                return text;
            }
            for (PrivacyFinding finding : result.findings()) {
                counts.merge(finding.type(), 1, Integer::sum);
            }
            return limit(result.text(), maxLength);
        }

        private Map<PrivacyFindingType, Integer> counts() {
            return Collections.unmodifiableMap(counts);
        }

        // 치환 문구가 짧은 원문(예: 101호)보다 길 수 있어 필드 최대 길이를 지킨다.
        // 조회 시 @Size(UTF-16 길이)로 다시 검증하므로 코드포인트가 아닌 length()로 잰다.
        private static String limit(String text, int maxLength) {
            if (text.length() <= maxLength) {
                return text;
            }
            int end = maxLength - TRUNCATION_MARK.length();
            if (Character.isHighSurrogate(text.charAt(end - 1))) {
                end--;
            }
            return text.substring(0, end) + TRUNCATION_MARK;
        }
    }
}
