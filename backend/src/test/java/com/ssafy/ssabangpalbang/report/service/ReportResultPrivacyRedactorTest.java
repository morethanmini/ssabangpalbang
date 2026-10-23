package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.privacy.PrivacyFindingType;
import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import com.ssafy.ssabangpalbang.report.dto.request.ReportGenerationResultRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ReportResultPrivacyRedactorTest {

    private static final String PHONE = "010-1234-5678";
    private static final String UNIT = "101동 1203호";

    private final ReportResultPrivacyRedactor redactor =
            new ReportResultPrivacyRedactor(new PublicTextPrivacyInspector());

    @Test
    void 모든_공개_텍스트_필드를_가린다() {
        ReportGenerationResultRequest source = result(
                "제목 " + PHONE,
                "요약 " + UNIT,
                "라벨 " + PHONE,
                "특징 " + UNIT,
                "참여자 의견 " + PHONE
        );

        ReportResultPrivacyRedactor.Result result = redactor.redact(source);
        ReportGenerationResultRequest redacted = result.generationResult();

        assertThat(result.redacted()).isTrue();
        assertThat(redacted.title()).isEqualTo("제목 [연락처 비공개]");
        assertThat(redacted.summary()).isEqualTo("요약 [호수 비공개]");
        assertThat(redacted.topPositiveFeatures().get(0).label())
                .isEqualTo("라벨 [연락처 비공개]");
        assertThat(redacted.topPositiveFeatures().get(0).summary())
                .isEqualTo("특징 [호수 비공개]");
        assertThat(redacted.topCautionFeatures().get(0).summary())
                .isEqualTo("특징 [호수 비공개]");
        assertThat(redacted.commonOpinions().get(0).label())
                .isEqualTo("라벨 [연락처 비공개]");
        assertThat(redacted.commonOpinions().get(0).summary())
                .isEqualTo("특징 [호수 비공개]");
        assertThat(redacted.conflictingOpinions().get(0).label())
                .isEqualTo("라벨 [연락처 비공개]");
        assertThat(redacted.conflictingOpinions().get(0).summary())
                .isEqualTo("특징 [호수 비공개]");
        assertThat(redacted.categories().get(0).summary())
                .isEqualTo("특징 [호수 비공개]");
        assertThat(redacted.categories().get(0).participantOpinions().get(0)
                .summary()).isEqualTo("참여자 의견 [연락처 비공개]");
        assertThat(result.findingCounts()).isEqualTo(Map.of(
                PrivacyFindingType.PHONE, 6,
                PrivacyFindingType.UNIT_NUMBER, 6
        ));
    }

    @Test
    void 코드와_집계와_참여자_참조는_바꾸지_않는다() {
        ReportGenerationResultRequest source = result(
                "제목", "요약 " + PHONE, "라벨", "특징", "의견"
        );

        ReportGenerationResultRequest redacted =
                redactor.redact(source).generationResult();

        assertThat(redacted.metrics()).isEqualTo(source.metrics());
        assertThat(redacted.topPositiveFeatures().get(0).participantRefs())
                .containsExactly("P1");
        assertThat(redacted.commonOpinions().get(0).category())
                .isEqualTo("TRANSPORT");
        assertThat(redacted.categories().get(0).category())
                .isEqualTo("TRANSPORT");
        assertThat(redacted.categories().get(0).participantOpinions().get(0)
                .participantLabel()).isEqualTo("참여자 1");
    }

    @Test
    void 개인정보가_없으면_원본과_같다() {
        ReportGenerationResultRequest source = result(
                "교통 리포트",
                "2026-10-22 임장, 84.97㎡ 12억 3,000만 원, 101동 앞 놀이터",
                "교통",
                "2호선 역까지 도보 10분",
                "대표번호 1588-1234"
        );

        ReportResultPrivacyRedactor.Result result = redactor.redact(source);

        assertThat(result.redacted()).isFalse();
        assertThat(result.findingCounts()).isEmpty();
        assertThat(result.generationResult()).isSameAs(source);
    }

    @Test
    void 치환문구가_길어져도_필드_최대_길이를_넘지_않는다() {
        String title = "101호 ".repeat(24).strip();
        String featureLabel = "101호 ".repeat(16).strip();
        ReportGenerationResultRequest source = result(
                title, "요약", featureLabel, "특징", "의견"
        );
        assertThat(title).hasSizeLessThanOrEqualTo(120);
        assertThat(featureLabel).hasSizeLessThanOrEqualTo(80);

        ReportGenerationResultRequest redacted =
                redactor.redact(source).generationResult();

        assertThat(redacted.title()).hasSize(120).endsWith("…")
                .doesNotContain("101");
        assertThat(redacted.topPositiveFeatures().get(0).label())
                .hasSize(80).endsWith("…").doesNotContain("101");
    }

    @Test
    void 이모지가_있어도_조회_검증과_같은_UTF16_길이로_자른다() {
        // 원문 4 + 116 = 120 (UTF-16). 가린 뒤 124가 되고, 자르는 위치가 이모지 중간이다.
        String title = "101호" + "🏠".repeat(58);
        assertThat(title).hasSize(120);

        String redacted = redactor.redact(
                result(title, "요약", "라벨", "특징", "의견")
        ).generationResult().title();

        assertThat(redacted.length()).isLessThanOrEqualTo(120);
        assertThat(redacted).endsWith("…").doesNotContain("101");
        assertThat(Character.isHighSurrogate(
                redacted.charAt(redacted.length() - 2)
        )).isFalse();
        assertThat(redacted.codePoints()
                .filter(codePoint -> Character.getType(codePoint)
                        == Character.SURROGATE)).isEmpty();
    }

    private ReportGenerationResultRequest result(
            String title,
            String summary,
            String label,
            String itemSummary,
            String participantSummary
    ) {
        ReportGenerationResultRequest.Feature feature =
                new ReportGenerationResultRequest.Feature(
                        1, label, itemSummary, 1, List.of("P1")
                );
        return new ReportGenerationResultRequest(
                title,
                summary,
                new ReportGenerationResultRequest.Metrics(1, 1, 100.0, 1),
                List.of(feature),
                List.of(feature),
                List.of(new ReportGenerationResultRequest.CommonOpinion(
                        "TRANSPORT",
                        label,
                        ReportGenerationResultRequest.OpinionType.POSITIVE,
                        itemSummary,
                        2,
                        List.of("P1", "P2")
                )),
                List.of(new ReportGenerationResultRequest.ConflictingOpinion(
                        "TRANSPORT",
                        label,
                        itemSummary,
                        1,
                        1,
                        List.of("P1"),
                        List.of("P2")
                )),
                List.of(new ReportGenerationResultRequest.Category(
                        "TRANSPORT",
                        itemSummary,
                        1,
                        0,
                        true,
                        List.of(new ReportGenerationResultRequest
                                .ParticipantOpinion(
                                "P1",
                                "참여자 1",
                                ReportGenerationResultRequest.OpinionType
                                        .POSITIVE,
                                participantSummary
                        ))
                ))
        );
    }
}
