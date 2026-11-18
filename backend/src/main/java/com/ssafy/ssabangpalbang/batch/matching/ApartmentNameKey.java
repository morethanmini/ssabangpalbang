package com.ssafy.ssabangpalbang.batch.matching;

import java.util.regex.Pattern;

/**
 * 단지명 비교용 정규화 키. 이전 실측 스크립트({@code probe-matching-addr.ps1}의 {@code Get-NameKey}) 규칙을
 * 순서 그대로 옮겼다. 규칙을 바꾸면 매칭 결과가 달라지므로 {@link ApartmentMatcher#MATCHER_VERSION}을 올린다.
 */
public final class ApartmentNameKey {

    private static final Pattern DONG_RANGE = Pattern.compile("\\d+\\s*동\\s*[~\\-,][^)]*동");
    private static final Pattern PARENTHESES = Pattern.compile("\\([^)]*\\)");
    private static final Pattern FULL_WIDTH_PARENTHESES = Pattern.compile("（[^）]*）");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern PUNCTUATION = Pattern.compile("[·,．.\\-_/]");
    private static final Pattern APARTMENT_SUFFIX = Pattern.compile("아파트$");
    private static final Pattern ORDINAL_PREFIX = Pattern.compile("제(\\d)");
    private static final Pattern ORDINAL_CHA = Pattern.compile("(\\d)\\s*차");
    private static final Pattern ORDINAL_DANJI = Pattern.compile("(\\d)\\s*단지");
    private static final Pattern DANJI_SUFFIX = Pattern.compile("단지$");
    private static final Pattern DONG_SUFFIX = Pattern.compile("동$");

    private ApartmentNameKey() {
    }

    /**
     * @param name     아파트 {@code name} 또는 실거래 {@code aptNm}
     * @param dongName 아파트 {@code dong_name} 또는 실거래 {@code umdNm}. 단지명 앞의 동 이름 접두를 떼는 데만 쓴다.
     * @return 정규화 키. 이름이 없으면 빈 문자열
     */
    public static String of(String name, String dongName) {
        if (name == null) {
            return "";
        }
        String key = name.trim();
        key = DONG_RANGE.matcher(key).replaceAll("");
        key = PARENTHESES.matcher(key).replaceAll("");
        key = FULL_WIDTH_PARENTHESES.matcher(key).replaceAll("");
        key = WHITESPACE.matcher(key).replaceAll("");
        key = PUNCTUATION.matcher(key).replaceAll("");
        key = APARTMENT_SUFFIX.matcher(key).replaceAll("");
        key = ORDINAL_PREFIX.matcher(key).replaceAll("$1");
        key = ORDINAL_CHA.matcher(key).replaceAll("$1");
        key = ORDINAL_DANJI.matcher(key).replaceAll("$1");
        key = DANJI_SUFFIX.matcher(key).replaceAll("");
        return stripDongPrefix(key, dongName);
    }

    // 예: 동 이름 "역삼동"이면 "역삼개나리" → "개나리". 접두와 같기만 하면(더 길지 않으면) 그대로 둔다.
    private static String stripDongPrefix(String key, String dongName) {
        if (dongName == null) {
            return key;
        }
        String stem = DONG_SUFFIX.matcher(dongName.trim()).replaceAll("");
        if (stem.isEmpty() || !key.startsWith(stem) || key.length() <= stem.length()) {
            return key;
        }
        return key.substring(stem.length());
    }
}
