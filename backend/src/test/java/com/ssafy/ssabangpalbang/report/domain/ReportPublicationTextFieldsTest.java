package com.ssafy.ssabangpalbang.report.domain;

import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import com.ssafy.ssabangpalbang.privacy.PublicTextResidualRiskDetector;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.Category;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.CommonOpinion;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.ConflictingOpinion;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.Feature;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.Metrics;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.ParticipantOpinion;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.Text;
import com.ssafy.ssabangpalbang.report.dto.request.ReportGenerationResultRequest.OpinionType;
import com.ssafy.ssabangpalbang.report.dto.response.ReportPublicationPreviewResponse;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ReportPublicationTextFieldsTest {

    private static final Text TEXT = new Text(
            "제목",
            "요약",
            new Metrics(2, 1, 50.0, 3),
            List.of(new Feature(1, "장점", "장점 설명", 1)),
            List.of(new Feature(1, "주의", "주의 설명", 2)),
            List.of(new CommonOpinion("NOISE", "공통", OpinionType.POSITIVE, "공통 설명", 2)),
            List.of(new ConflictingOpinion("PARKING", "엇갈림", "엇갈림 설명", 1, 1)),
            List.of(new Category("NOISE", "분류 요약", 1, 0, true, List.of(
                    new ParticipantOpinion("참여자 1", OpinionType.POSITIVE, "의견 0"),
                    new ParticipantOpinion("참여자 2", OpinionType.CAUTION, "의견 1"))))
    );

    @Test
    void 자유_문장을_freeTexts와_같은_순서로_키와_함께_나열한다() {
        List<ReportPublicationTextFields.Field> fields = ReportPublicationTextFields.list(TEXT);

        assertThat(fields).extracting(ReportPublicationTextFields.Field::value).containsExactlyElementsOf(TEXT.freeTexts());
        assertThat(fields).extracting(ReportPublicationTextFields.Field::key).containsExactly(
                "title", "summary",
                "topPositiveFeatures.0.label", "topPositiveFeatures.0.summary",
                "topCautionFeatures.0.label", "topCautionFeatures.0.summary",
                "commonOpinions.0.label", "commonOpinions.0.summary",
                "conflictingOpinions.0.label", "conflictingOpinions.0.summary",
                "categories.0.summary",
                "categories.0.participantOpinions.0.summary",
                "categories.0.participantOpinions.1.summary");
        assertThat(fields).extracting(ReportPublicationTextFields.Field::maxLength)
                .startsWith(120, 2000, 80, 500);
    }

    @Test
    void 지정한_필드만_바꾸고_코드_집계_참여자_표시는_그대로_둔다() {
        Text applied = ReportPublicationTextFields.apply(TEXT, Map.of(
                "summary", "새 요약",
                "conflictingOpinions.0.label", "새 라벨",
                "categories.0.participantOpinions.1.summary", ReportPublicationTextFields.HIDDEN_TEXT));

        assertThat(applied.title()).isEqualTo("제목");
        assertThat(applied.summary()).isEqualTo("새 요약");
        assertThat(applied.metrics()).isEqualTo(TEXT.metrics());
        assertThat(applied.conflictingOpinions().get(0).label()).isEqualTo("새 라벨");
        assertThat(applied.conflictingOpinions().get(0).summary()).isEqualTo("엇갈림 설명");
        assertThat(applied.categories().get(0).participantOpinions().get(0)).isEqualTo(
                TEXT.categories().get(0).participantOpinions().get(0));
        ParticipantOpinion hidden = applied.categories().get(0).participantOpinions().get(1);
        assertThat(hidden.summary()).isEqualTo(ReportPublicationTextFields.HIDDEN_TEXT);
        assertThat(hidden.participantLabel()).isEqualTo("참여자 2");
        assertThat(hidden.opinionType()).isEqualTo(OpinionType.CAUTION);
        assertThat(ReportPublicationTextFields.apply(TEXT, Map.of())).isSameAs(TEXT);
    }

    @Test
    void 가림_문구는_개인정보_검사에_걸리지_않는다() {
        assertThat(new PublicTextPrivacyInspector().inspect(ReportPublicationTextFields.HIDDEN_TEXT)).isEmpty();
        assertThat(new PublicTextResidualRiskDetector().hasRisk(ReportPublicationTextFields.HIDDEN_TEXT)).isFalse();
        assertThat(ReportPublicationTextFields.HIDDEN_TEXT).isNotEqualTo(PublicTextResidualRiskDetector.HELD_PLACEHOLDER);
    }

    @Test
    void 미리보기_위험_항목에는_문장_원문이나_해시가_없고_가림만_있다() {
        assertThat(java.util.Arrays.stream(ReportPublicationPreviewResponse.TextRisk.class.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName))
                .containsExactly("fieldKey", "reasons");
        assertThat(ReportPublicationTextOverride.Action.values())
                .containsExactly(ReportPublicationTextOverride.Action.HIDE);
        assertThat(new ReportPublicationTextOverride("summary", ReportPublicationTextOverride.Action.HIDE, "x")
                .resolvedText()).isEqualTo("[비공개 처리됨]");
    }

    @Test
    void 해시는_같은_문장에_같고_다른_문장에_다르다() {
        assertThat(ReportPublicationTextFields.sha256("요약")).hasSize(64)
                .isEqualTo(ReportPublicationTextFields.sha256("요약"))
                .isNotEqualTo(ReportPublicationTextFields.sha256("요약 "));
        assertThat(ReportPublicationTextFields.sha256(null)).isEqualTo(ReportPublicationTextFields.sha256(""));
    }
}
