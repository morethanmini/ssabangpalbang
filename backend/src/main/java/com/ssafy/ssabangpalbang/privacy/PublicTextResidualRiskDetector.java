package com.ssafy.ssabangpalbang.privacy;

import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * BE-010 이미 가린 공개 텍스트에 남은 개인정보 위험을 찾는다.
 * {@link PublicTextPrivacyInspector}가 가리지 못하는 변형(전각 숫자, 한글 숫자열,
 * 영문 동호, 세대 번호, 형식이 깨진 이메일, 긴 숫자열)을 잡아 공개를 보류하게 한다.
 * 단지명·단지 주소·동 번호·날짜·면적·가격·대표번호·연도 구간·운영시간은 위험으로 보지 않는다.
 * 일치 문자열은 돌려주지 않는다.
 */
@Component
public class PublicTextResidualRiskDetector {

    /** 재검증에 실패해 공개를 보류한 필드를 대신하는 고정 문구다. */
    public static final String HELD_PLACEHOLDER = "[개인정보 확인 필요로 비공개]";

    // 가림 치환 문구는 위험이 아니다. 앞뒤 숫자가 이어 붙지 않도록 공백으로 바꾼 뒤 검사한다.
    private static final List<String> PLACEHOLDERS = Stream.concat(
            Arrays.stream(PrivacyFindingType.values())
                    .map(PrivacyFindingType::replacement),
            Stream.of(HELD_PLACEHOLDER)
    ).toList();

    private static final String KOREAN_DIGIT = "[공영일이삼사오육칠팔구]";
    private static final String KOREAN_DIGIT_GROUP_SEPARATOR = "[ \\-–—.]";

    // 존재 여부만 보면 되므로 반복 횟수를 고정한다. 열린 반복({6,})은 긴 입력에서
    // 재귀가 깊어져 StackOverflowError를 낸다.
    private static final List<Rule> RULES = List.of(
            new Rule(ResidualRiskType.FULL_WIDTH_DIGIT, Pattern.compile("[０-９]")),
            new Rule(
                    ResidualRiskType.KOREAN_DIGIT_SEQUENCE,
                    Pattern.compile(KOREAN_DIGIT + "(?:[\\-–—.]?"
                            + KOREAN_DIGIT + "){6}")
            ),
            // 공일공 일이삼사 오육칠팔처럼 공백으로 끊은 전화번호 묶음.
            // 일반 문장의 한 글자 단어(이, 사, 오)와 섞이지 않게 묶음 길이를 고정한다.
            new Rule(
                    ResidualRiskType.KOREAN_DIGIT_SEQUENCE,
                    Pattern.compile("(?<![가-힣])" + KOREAN_DIGIT + "{2,3}"
                            + KOREAN_DIGIT_GROUP_SEPARATOR + KOREAN_DIGIT + "{3,4}"
                            + KOREAN_DIGIT_GROUP_SEPARATOR + KOREAN_DIGIT + "{4}"
                            + "(?![가-힣])")
            ),
            // B-1203호, b 902호처럼 영문 동 표기, 에이-1203호처럼 한글 동 표기와
            // 하이픈으로 붙은 호수. 하이픈 뒤 호수는 가림 규칙이 잡지 않는다.
            new Rule(
                    ResidualRiskType.LATIN_UNIT_NUMBER,
                    Pattern.compile("(?:[A-Za-z] ?"
                            + PublicTextPrivacyInspector.DASH
                            + "?|[가-힣] ?" + PublicTextPrivacyInspector.DASH
                            + ") ?\\d{3,4} ?호(?!"
                            + PublicTextPrivacyInspector.HO_SUFFIX_EXCLUSION
                            + ")")
            ),
            new Rule(
                    ResidualRiskType.DASHED_HOUSEHOLD,
                    Pattern.compile("(?<![\\d.\\-–—])(\\d{3,4} ?"
                            + PublicTextPrivacyInspector.DASH + " ?"
                            + PublicTextPrivacyInspector.ROUND_QUANTITY_GUARD
                            + "\\d{3,4}) ?(?:세대|가구)"),
                    matcher -> PublicTextPrivacyInspector.isNotDashedUnit(
                            matcher.group(1)
                    )
            ),
            new Rule(
                    ResidualRiskType.EMAIL_LIKE,
                    Pattern.compile("[\\p{L}\\p{N}._%+\\-]+\\s?[@＠]\\s?"
                            + "[\\p{L}\\p{N}\\-]+")
            ),
            new Rule(
                    ResidualRiskType.LONG_DIGIT_SEQUENCE,
                    Pattern.compile("\\d{7,}")
            )
    );

    public Set<ResidualRiskType> detect(String text) {
        if (text == null || text.isEmpty()) {
            return Set.of();
        }
        String target = neutralizePlaceholders(text);
        Set<ResidualRiskType> risks = EnumSet.noneOf(ResidualRiskType.class);
        for (Rule rule : RULES) {
            Matcher matcher = rule.pattern().matcher(target);
            while (matcher.find()) {
                if (!rule.excluded().test(matcher)) {
                    risks.add(rule.type());
                    break;
                }
            }
        }
        return Collections.unmodifiableSet(risks);
    }

    public boolean hasRisk(String text) {
        return !detect(text).isEmpty();
    }

    private static String neutralizePlaceholders(String text) {
        String neutralized = text;
        for (String placeholder : PLACEHOLDERS) {
            neutralized = neutralized.replace(placeholder, " ");
        }
        return neutralized;
    }

    /** 가린 뒤에도 남을 수 있는 개인정보 위험 유형이다. */
    public enum ResidualRiskType {
        /** 전각 숫자(０-９). 가림 규칙은 ASCII 숫자만 본다. */
        FULL_WIDTH_DIGIT,
        /** 공·영·일·이·…·구로 쓴 7자 이상 숫자열이나 공백으로 끊은 번호 묶음. */
        KOREAN_DIGIT_SEQUENCE,
        /** B-1203호처럼 영문 동 표기, 에이-1203호처럼 한글 동 표기와 붙은 호수. */
        LATIN_UNIT_NUMBER,
        /** 101-1203 세대·가구처럼 세대·가구가 붙은 동-호 조합(가림 규칙의 방어선). */
        DASHED_HOUSEHOLD,
        /** 가린 뒤에도 남은 @가 들어간 이메일형 토큰. */
        EMAIL_LIKE,
        /** 구분자 없이 7자리 이상 이어진 숫자. */
        LONG_DIGIT_SEQUENCE
    }

    private record Rule(
            ResidualRiskType type,
            Pattern pattern,
            Predicate<Matcher> excluded
    ) {

        private Rule(ResidualRiskType type, Pattern pattern) {
            this(type, pattern, matcher -> false);
        }
    }
}
