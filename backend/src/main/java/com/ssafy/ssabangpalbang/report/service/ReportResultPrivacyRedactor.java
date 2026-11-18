package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.privacy.PrivacyFinding;
import com.ssafy.ssabangpalbang.privacy.PrivacyFindingType;
import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import com.ssafy.ssabangpalbang.privacy.PublicTextResidualRiskDetector;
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
 * BE-010 리포트 결과의 공개 텍스트를 저장 전에 가리고 다시 검증한다.
 * 저장·자동 게시물·상세·RAG가 모두 이 결과를 읽으므로 공개 표면의 단일 게이트다.
 * 가린 뒤에도 검사기가 다시 찾거나 잔여 위험이 남으면 그 필드를 고정 보류 문구로 바꾼다.
 * 원문으로 되돌리는 fallback은 없다.
 * category 코드와 검증된 참여자 표시명("참여자 N")은 가리지 않는다.
 */
@Component
@RequiredArgsConstructor
public class ReportResultPrivacyRedactor {

    /** 재검증에 실패한 필드를 대신하는 고정 문구다. 모든 필드 최대 길이보다 짧다. */
    public static final String HELD_TEXT =
            PublicTextResidualRiskDetector.HELD_PLACEHOLDER;

    private static final int TITLE_MAX_LENGTH = 120;
    private static final int SUMMARY_MAX_LENGTH = 2000;
    private static final int LABEL_MAX_LENGTH = 80;
    private static final int ITEM_SUMMARY_MAX_LENGTH = 500;
    private static final String TRUNCATION_MARK = "…";

    private final PublicTextPrivacyInspector inspector;
    private final PublicTextResidualRiskDetector residualRiskDetector;

    public Result redact(ReportGenerationResultRequest source) {
        FieldRedactor fields = new FieldRedactor(inspector, residualRiskDetector);
        ReportGenerationResultRequest redacted = transform(source, fields);
        if (fields.counts().isEmpty() && fields.heldFieldCount() == 0) {
            return new Result(source, Map.of(), 0);
        }
        return new Result(redacted, fields.counts(), fields.heldFieldCount());
    }

    /**
     * 가림 처리 자체를 믿을 수 없을 때(예외) 모든 공개 텍스트 필드를 보류 문구로 바꾼다.
     * 검사기를 거치지 않으므로 같은 예외가 다시 나지 않는다.
     */
    public static Result holdAll(ReportGenerationResultRequest source) {
        HoldingFields fields = new HoldingFields();
        ReportGenerationResultRequest held = transform(source, fields);
        return new Result(held, Map.of(), fields.heldFieldCount);
    }

    private static ReportGenerationResultRequest transform(
            ReportGenerationResultRequest source,
            FieldTransformer fields
    ) {
        return new ReportGenerationResultRequest(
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
    }

    private static ReportGenerationResultRequest.Feature feature(
            ReportGenerationResultRequest.Feature feature,
            FieldTransformer fields
    ) {
        return new ReportGenerationResultRequest.Feature(
                feature.rank(),
                fields.apply(feature.label(), LABEL_MAX_LENGTH),
                fields.apply(feature.summary(), ITEM_SUMMARY_MAX_LENGTH),
                feature.mentionCount(),
                feature.participantRefs()
        );
    }

    private static ReportGenerationResultRequest.CommonOpinion commonOpinion(
            ReportGenerationResultRequest.CommonOpinion opinion,
            FieldTransformer fields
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

    private static ReportGenerationResultRequest.ConflictingOpinion conflictingOpinion(
            ReportGenerationResultRequest.ConflictingOpinion opinion,
            FieldTransformer fields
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

    private static ReportGenerationResultRequest.Category category(
            ReportGenerationResultRequest.Category category,
            FieldTransformer fields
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

    private static ReportGenerationResultRequest.ParticipantOpinion participantOpinion(
            ReportGenerationResultRequest.ParticipantOpinion opinion,
            FieldTransformer fields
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
     * 가린 결과, 유형별 발견 건수, 공개 보류한 필드 수다. 원문·일치 문자열은 담지 않는다.
     */
    public record Result(
            ReportGenerationResultRequest generationResult,
            Map<PrivacyFindingType, Integer> findingCounts,
            int heldFieldCount
    ) {

        public boolean redacted() {
            return !findingCounts.isEmpty();
        }

        /** 하나 이상의 필드가 보류 문구로 바뀌었으면 자동 게시·RAG 색인을 생략한다. */
        public boolean held() {
            return heldFieldCount > 0;
        }
    }

    private interface FieldTransformer {

        String apply(String text, int maxLength);
    }

    private static final class FieldRedactor implements FieldTransformer {

        private final PublicTextPrivacyInspector inspector;
        private final PublicTextResidualRiskDetector residualRiskDetector;
        private final Map<PrivacyFindingType, Integer> counts =
                new EnumMap<>(PrivacyFindingType.class);
        private int heldFieldCount;

        private FieldRedactor(
                PublicTextPrivacyInspector inspector,
                PublicTextResidualRiskDetector residualRiskDetector
        ) {
            this.inspector = inspector;
            this.residualRiskDetector = residualRiskDetector;
        }

        @Override
        public String apply(String text, int maxLength) {
            RedactionResult result = inspector.redact(text);
            String candidate = text;
            if (result.redacted()) {
                for (PrivacyFinding finding : result.findings()) {
                    counts.merge(finding.type(), 1, Integer::sum);
                }
                candidate = limit(result.text(), maxLength);
            }
            if (unsafe(candidate, result.redacted())) {
                heldFieldCount++;
                return HELD_TEXT;
            }
            return candidate;
        }

        // 가린 결과를 검사기로 다시 보고, 가림 규칙이 놓친 잔여 위험도 확인한다.
        private boolean unsafe(String candidate, boolean redacted) {
            if (candidate == null) {
                return false;
            }
            return (redacted && !inspector.inspect(candidate).isEmpty())
                    || residualRiskDetector.hasRisk(candidate);
        }

        private Map<PrivacyFindingType, Integer> counts() {
            return Collections.unmodifiableMap(counts);
        }

        private int heldFieldCount() {
            return heldFieldCount;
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

    private static final class HoldingFields implements FieldTransformer {

        private int heldFieldCount;

        @Override
        public String apply(String text, int maxLength) {
            if (text == null) {
                return null;
            }
            heldFieldCount++;
            return HELD_TEXT;
        }
    }
}
