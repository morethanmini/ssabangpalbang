package com.ssafy.ssabangpalbang.privacy;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * BE-010 공개 텍스트의 연락처·호수·이메일·주민등록번호 형식을 찾아 가린다.
 * 단지명·단지 주소·동 번호만 있는 안내는 개인 주거정보가 아니므로 유지한다.
 * 개인 성명은 오탐이 커서 이번 규칙에서 탐지하지 않는다.
 */
@Component
public class PublicTextPrivacyInspector {

    // LLM 출력에 흔한 en/em dash·물결·밑줄·슬래시·쉼표와 앞뒤 공백까지 구분자로 본다.
    private static final String SEPARATOR = " {0,2}[\\-–—.~_/,]? {0,2}";
    static final String DASH = "[\\-–—]";
    // 동-호 조합 구분자: 하이픈류(앞뒤 공백 허용), 슬래시, 밑줄.
    private static final String UNIT_SEPARATOR = "(?: {0,2}" + DASH + " {0,2}|/|_)";
    // 숫자 뒤에 오면 가격·면적·기간 같은 수량이나 다른 동 번호이므로 호수로 보지 않는다.
    // 세대·가구는 여기서 빼고 동 번호와 함께 오면 특정 세대로 본다(101동 1203세대).
    private static final String MEASURE_WORD =
            "(?:만|억|원|천|년|월|일|평|개|명|건|위|분|초|시|층|대"
                    + "|번|회|차|곳|동|미터|제곱|%|㎡|m|km)";
    // 호수는 끝 두 자리가 00이 아니다. 호 없이 쓴 1200 같은 끝자리 00 숫자는 수량으로 본다
    // (15동 1200세대, 101-1200).
    static final String ROUND_QUANTITY_GUARD = "(?!\\d{1,2}00(?!\\d))";
    static final String HO_SUFFIX_EXCLUSION = "[선기실점차텔]";

    private static final Pattern RESIDENT_NUMBER = Pattern.compile(
            "(?<!\\d)\\d{2}(?:0[1-9]|1[0-2])(?:0[1-9]|[12]\\d|3[01])"
                    + " {0,2}" + DASH + "? {0,2}[1-8]\\d{6}(?!\\d)"
    );
    // 도메인 부분을 그룹 반복 대신 문자 클래스로 써서 긴 입력에서도 재귀가 깊어지지 않게 한다.
    private static final Pattern EMAIL = Pattern.compile(
            "[A-Za-z0-9._%+\\-]+@[A-Za-z0-9\\-]+[A-Za-z0-9.\\-]*"
                    + "\\.[A-Za-z]{2,}"
    );
    // 국가번호 82는 + 없이 써도 잡는다(82-10-1234-5678).
    private static final Pattern PHONE = Pattern.compile(
            "(?:(?<![\\d+])\\(?(?:01[016-9]|02|0[3-6][1-5]|070|050\\d)\\)?"
                    + "|(?:\\+|(?<![\\d+]))82" + SEPARATOR
                    + "\\(?0?(?:1[016-9]|2|[3-6][1-5]|70)\\)?)"
                    + SEPARATOR + "\\d{3,4}" + SEPARATOR + "\\d{4}(?!\\d)"
    );
    private static final Pattern DONG_HO = Pattern.compile(
            "(?<![가-힣\\d])\\d{1,4} ?동 ?[\\-–—/_]? ?(?:제 ?)?(?:\\d{1,4} ?호(?!"
                    + HO_SUFFIX_EXCLUSION + ")"
                    + "|" + ROUND_QUANTITY_GUARD
                    + "\\d{3,4}(?!\\d|[.,]\\d| ?" + MEASURE_WORD + "))"
    );
    private static final Pattern DASHED_UNIT = Pattern.compile(
            "(?<![\\d.\\-–—/_])\\d{3,4}" + UNIT_SEPARATOR
                    + ROUND_QUANTITY_GUARD
                    + "\\d{3,4}(?![\\d\\-–—/_]|[.,]\\d| ?"
                    + MEASURE_WORD + ")"
    );
    private static final Pattern HO = Pattern.compile(
            "(?<![\\d\\-–—제])\\d{3,4} ?호(?!" + HO_SUFFIX_EXCLUSION + ")"
    );
    // 1588-1234 같은 대표번호, 2020-2026 같은 연도 구간,
    // 0900-1800 같은 앞자리 0 운영시간은 호수가 아니다(동 번호는 0으로 시작하지 않는다).
    private static final Pattern NOT_DASHED_UNIT = Pattern.compile(
            "1[5-9]\\d{2}" + UNIT_SEPARATOR + "\\d{4}"
                    + "|(?:19|20)\\d{2}" + UNIT_SEPARATOR + "(?:19|20)\\d{2}"
                    + "|0\\d{3}" + UNIT_SEPARATOR + "\\d{4}"
    );

    // 앞선 규칙이 차지한 구간은 뒤 규칙이 다시 잡지 않는다.
    private static final List<Rule> RULES = List.of(
            new Rule(PrivacyFindingType.RESIDENT_NUMBER, RESIDENT_NUMBER),
            new Rule(PrivacyFindingType.EMAIL, EMAIL),
            new Rule(PrivacyFindingType.PHONE, PHONE),
            new Rule(PrivacyFindingType.UNIT_NUMBER, DONG_HO),
            new Rule(
                    PrivacyFindingType.UNIT_NUMBER,
                    DASHED_UNIT,
                    PublicTextPrivacyInspector::isNotDashedUnit
            ),
            new Rule(PrivacyFindingType.UNIT_NUMBER, HO)
    );

    public List<PrivacyFinding> inspect(String text) {
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        List<PrivacyFinding> findings = new ArrayList<>();
        for (Rule rule : RULES) {
            Matcher matcher = rule.pattern().matcher(text);
            while (matcher.find()) {
                if (rule.excluded().test(matcher.group())
                        || overlaps(findings, matcher.start(), matcher.end())) {
                    continue;
                }
                findings.add(new PrivacyFinding(
                        rule.type(),
                        matcher.start(),
                        matcher.end()
                ));
            }
        }
        findings.sort(Comparator.comparingInt(PrivacyFinding::start));
        return List.copyOf(findings);
    }

    public RedactionResult redact(String text) {
        List<PrivacyFinding> findings = inspect(text);
        if (findings.isEmpty()) {
            return new RedactionResult(text, findings);
        }
        StringBuilder redacted = new StringBuilder(text.length());
        int cursor = 0;
        for (PrivacyFinding finding : findings) {
            redacted.append(text, cursor, finding.start())
                    .append(finding.type().replacement());
            cursor = finding.end();
        }
        redacted.append(text, cursor, text.length());
        return new RedactionResult(redacted.toString(), findings);
    }

    /** 하이픈 숫자 조합이 대표번호·연도 구간·운영시간처럼 호수가 아닌 형식인지 본다. */
    static boolean isNotDashedUnit(String match) {
        return NOT_DASHED_UNIT.matcher(match).matches();
    }

    private boolean overlaps(List<PrivacyFinding> findings, int start, int end) {
        return findings.stream().anyMatch(finding ->
                start < finding.end() && finding.start() < end
        );
    }

    private record Rule(
            PrivacyFindingType type,
            Pattern pattern,
            Predicate<String> excluded
    ) {

        private Rule(PrivacyFindingType type, Pattern pattern) {
            this(type, pattern, match -> false);
        }
    }
}
