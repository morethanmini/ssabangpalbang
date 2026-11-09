package com.ssafy.ssabangpalbang.report.domain;

import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.Category;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.CommonOpinion;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.ConflictingOpinion;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.Feature;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.ParticipantOpinion;
import com.ssafy.ssabangpalbang.report.domain.ReportPublicationContent.Text;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * BE-010 2단계: 공개본 텍스트({@link Text#freeTexts()}와 같은 자유 문장)를 키로 나열하고,
 * 스터디장이 가리거나 고친 문장을 적용한 새 {@link Text}를 만든다. 원본은 바꾸지 않는다.
 *
 * <p>키 형식: {@code title}, {@code summary}, {@code topPositiveFeatures.0.label},
 * {@code commonOpinions.1.summary}, {@code categories.2.participantOpinions.0.summary} 등.
 * 최대 길이는 1단계 가림({@code ReportResultPrivacyRedactor})과 같다.
 */
public final class ReportPublicationTextFields {

    /** 스터디장이 가린 문장 대신 공개본에 들어가는 고정 문구. 숫자가 없어 개인정보 검사에 걸리지 않는다. */
    public static final String HIDDEN_TEXT = "[비공개 처리됨]";

    static final int TITLE_MAX_LENGTH = 120;
    static final int SUMMARY_MAX_LENGTH = 2000;
    static final int LABEL_MAX_LENGTH = 80;
    static final int ITEM_SUMMARY_MAX_LENGTH = 500;

    private ReportPublicationTextFields() {
    }

    public record Field(String key, String value, int maxLength) {
    }

    /** {@link Text#freeTexts()}와 같은 문장을 같은 순서로 키와 함께 돌려준다. */
    public static List<Field> list(Text text) {
        List<Field> fields = new ArrayList<>();
        fields.add(new Field("title", text.title(), TITLE_MAX_LENGTH));
        fields.add(new Field("summary", text.summary(), SUMMARY_MAX_LENGTH));
        addFeatures(fields, "topPositiveFeatures", text.topPositiveFeatures());
        addFeatures(fields, "topCautionFeatures", text.topCautionFeatures());
        for (int i = 0; i < text.commonOpinions().size(); i++) {
            CommonOpinion o = text.commonOpinions().get(i);
            fields.add(new Field("commonOpinions." + i + ".label", o.label(), LABEL_MAX_LENGTH));
            fields.add(new Field("commonOpinions." + i + ".summary", o.summary(), ITEM_SUMMARY_MAX_LENGTH));
        }
        for (int i = 0; i < text.conflictingOpinions().size(); i++) {
            ConflictingOpinion o = text.conflictingOpinions().get(i);
            fields.add(new Field("conflictingOpinions." + i + ".label", o.label(), LABEL_MAX_LENGTH));
            fields.add(new Field("conflictingOpinions." + i + ".summary", o.summary(), ITEM_SUMMARY_MAX_LENGTH));
        }
        for (int i = 0; i < text.categories().size(); i++) {
            Category c = text.categories().get(i);
            fields.add(new Field("categories." + i + ".summary", c.summary(), ITEM_SUMMARY_MAX_LENGTH));
            for (int j = 0; j < c.participantOpinions().size(); j++) {
                fields.add(new Field(
                        "categories." + i + ".participantOpinions." + j + ".summary",
                        c.participantOpinions().get(j).summary(),
                        ITEM_SUMMARY_MAX_LENGTH
                ));
            }
        }
        return fields;
    }

    private static void addFeatures(List<Field> fields, String prefix, List<Feature> features) {
        for (int i = 0; i < features.size(); i++) {
            Feature f = features.get(i);
            fields.add(new Field(prefix + "." + i + ".label", f.label(), LABEL_MAX_LENGTH));
            fields.add(new Field(prefix + "." + i + ".summary", f.summary(), ITEM_SUMMARY_MAX_LENGTH));
        }
    }

    /** 키별 새 문장을 적용한 새 Text. 맵에 없는 필드는 그대로 둔다. */
    public static Text apply(Text text, Map<String, String> replacements) {
        if (replacements.isEmpty()) {
            return text;
        }
        return new Text(
                replace(replacements, "title", text.title()),
                replace(replacements, "summary", text.summary()),
                text.metrics(),
                features(replacements, "topPositiveFeatures", text.topPositiveFeatures()),
                features(replacements, "topCautionFeatures", text.topCautionFeatures()),
                indexed(text.commonOpinions(), (i, o) -> new CommonOpinion(
                        o.category(),
                        replace(replacements, "commonOpinions." + i + ".label", o.label()),
                        o.opinionType(),
                        replace(replacements, "commonOpinions." + i + ".summary", o.summary()),
                        o.participantCount())),
                indexed(text.conflictingOpinions(), (i, o) -> new ConflictingOpinion(
                        o.category(),
                        replace(replacements, "conflictingOpinions." + i + ".label", o.label()),
                        replace(replacements, "conflictingOpinions." + i + ".summary", o.summary()),
                        o.positiveParticipantCount(),
                        o.cautionParticipantCount())),
                indexed(text.categories(), (i, c) -> new Category(
                        c.category(),
                        replace(replacements, "categories." + i + ".summary", c.summary()),
                        c.positiveOpinionCount(),
                        c.cautionOpinionCount(),
                        c.dataSufficient(),
                        indexed(c.participantOpinions(), (j, o) -> new ParticipantOpinion(
                                o.participantLabel(),
                                o.opinionType(),
                                replace(replacements,
                                        "categories." + i + ".participantOpinions." + j + ".summary",
                                        o.summary())))))
        );
    }

    private static List<Feature> features(Map<String, String> replacements, String prefix, List<Feature> features) {
        return indexed(features, (i, f) -> new Feature(
                f.rank(),
                replace(replacements, prefix + "." + i + ".label", f.label()),
                replace(replacements, prefix + "." + i + ".summary", f.summary()),
                f.mentionCount()));
    }

    private static String replace(Map<String, String> replacements, String key, String original) {
        return replacements.getOrDefault(key, original);
    }

    private interface IndexedMapper<T> {
        T map(int index, T value);
    }

    private static <T> List<T> indexed(List<T> values, IndexedMapper<T> mapper) {
        List<T> result = new ArrayList<>(values.size());
        for (int i = 0; i < values.size(); i++) {
            result.add(mapper.map(i, values.get(i)));
        }
        return List.copyOf(result);
    }

    /** 원본 문장 대조용 SHA-256(hex). null은 빈 문자열로 본다. */
    public static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
