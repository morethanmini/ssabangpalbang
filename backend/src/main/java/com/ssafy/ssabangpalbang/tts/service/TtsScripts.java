package com.ssafy.ssabangpalbang.tts.service;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 팔방이가 읽을 문장을 만든다. 서비스가 만든 글(AI 요약, AI 관찰문, 기본·AI 체크리스트 제목)과 숫자만 쓰고
 * 사용자가 쓴 글·녹음 내용·주소는 넣지 않는다. 숫자는 GPU 쪽 한국어 발음 변환(g2pk)에 맡기되,
 * 우리가 만든 개수 문장은 "세 개"처럼 직접 고유어로 적는다.
 */
public final class TtsScripts {

    static final int MAX_LENGTH = 400;
    static final String NO_SUGGESTION = "이 사진으로 추천할 체크리스트 항목이 없어요.";
    private static final int MAX_TITLES = 3;
    private static final int MAX_OBSERVATION_LENGTH = 120;
    private static final Pattern UNSPEAKABLE = Pattern.compile("[^\\p{IsHangul}\\p{IsLatin}0-9\\s.,!?'\"·()\\-]");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final String[] NATIVE_ONES = {"", "한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉"};
    private static final String[] NATIVE_TENS = {"", "열", "스물", "서른", "마흔", "쉰", "예순", "일흔", "여든", "아흔"};

    private TtsScripts() {
    }

    /** 리포트 요약 듣기: AI가 만든 요약을 문장 경계에서 잘라 읽는다. */
    public static String reportSummary(String summary) {
        return "팔방이가 리포트를 요약해 드릴게요. " + cut(normalize(summary), MAX_LENGTH - 25);
    }

    /**
     * 사진 분석 결과. 추천이 없으면 고정 문장.
     *
     * @param observation 첫 추천의 AI 관찰문(없으면 null)
     * @param titles      읽어도 되는 항목 제목(사용자가 직접 추가한 항목은 호출자가 뺀다)
     * @param count       추천 개수(제목을 못 읽는 항목 포함)
     */
    public static String photoSuggestions(String observation, List<String> titles, int count) {
        if (count <= 0) {
            return NO_SUGGESTION;
        }
        StringBuilder text = new StringBuilder("사진을 살펴봤어요. ");
        String seen = observation == null ? "" : cut(normalize(observation), MAX_OBSERVATION_LENGTH);
        if (!seen.isEmpty()) {
            text.append(endSentence(seen)).append(' ');
        }
        List<String> readable = titles.stream().map(TtsScripts::normalize).filter(t -> !t.isEmpty())
                .distinct().limit(MAX_TITLES).toList();
        if (readable.isEmpty()) {
            text.append("추천할 체크리스트 항목이 ").append(count(count)).append(" 있어요.");
        } else {
            text.append(quoted(readable)).append(readable.size() < count ? " 등 " : " ")
                    .append("항목을 추천해요.");
        }
        return cut(text.toString(), MAX_LENGTH);
    }

    /**
     * 임장 마무리 요약.
     *
     * @param uncheckedTitles 아직 확인하지 않은 항목 중 읽어도 되는 제목(표시 순서)
     */
    public static String visitWrapUp(int total, int checked, int photos, int recordings,
                                     int unchecked, List<String> uncheckedTitles) {
        StringBuilder text = new StringBuilder("오늘 임장 수고 많았어요. ");
        if (total > 0) {
            text.append(checked >= total
                    ? "체크리스트 " + count(total) + "를 모두 확인했어요. "
                    : "체크리스트 " + count(total) + " 중 " + count(checked) + "를 확인했어요. ");
        }
        if (photos > 0 && recordings > 0) {
            text.append("사진 ").append(sheets(photos)).append("과 녹음 ").append(count(recordings))
                    .append("를 남겼어요. ");
        } else if (photos > 0) {
            text.append("사진 ").append(sheets(photos)).append("을 남겼어요. ");
        } else if (recordings > 0) {
            text.append("녹음 ").append(count(recordings)).append("를 남겼어요. ");
        }
        if (unchecked > 0) {
            List<String> readable = uncheckedTitles.stream().map(TtsScripts::normalize)
                    .filter(t -> !t.isEmpty()).limit(MAX_TITLES).toList();
            text.append(readable.isEmpty()
                    ? "아직 확인하지 않은 항목이 " + count(unchecked) + " 있어요. "
                    : "아직 " + quoted(readable) + (readable.size() < unchecked ? " 등 " : " ")
                            + "항목은 확인하지 않았어요. ");
        }
        text.append("리포트가 완성되면 알려 드릴게요.");
        return cut(text.toString().strip(), MAX_LENGTH);
    }

    /** 읽기 어려운 기호를 말로 바꾸거나 지우고 공백을 하나로 줄인다. */
    static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String spoken = text
                .replace("㎡", "제곱미터")
                .replace("m²", "제곱미터")
                .replace("%", "퍼센트")
                .replace("~", " 에서 ")
                .replace("→", ", ")
                .replace("&", " 그리고 ");
        spoken = UNSPEAKABLE.matcher(spoken).replaceAll(" ");
        return SPACES.matcher(spoken).replaceAll(" ").strip();
    }

    /** 최대 길이 안에서 마지막 문장 끝(. ! ?)까지 자른다. 문장 끝이 없으면 그대로 자르고 마침표를 붙인다. */
    static String cut(String text, int maxLength) {
        if (text.length() <= maxLength) {
            return text;
        }
        String head = text.substring(0, maxLength);
        int end = Math.max(head.lastIndexOf('.'), Math.max(head.lastIndexOf('!'), head.lastIndexOf('?')));
        return end > maxLength / 3 ? head.substring(0, end + 1) : head.strip() + ".";
    }

    /** "세 개", "스무 개", 100 이상은 숫자 그대로("120개" → g2pk가 백이십 개로 읽음). */
    static String count(int n) {
        return nativeNumber(n).map(word -> word + " 개").orElse(n + "개");
    }

    static String sheets(int n) {
        return nativeNumber(n).map(word -> word + " 장").orElse(n + "장");
    }

    private static Optional<String> nativeNumber(int n) {
        if (n < 1 || n > 99) {
            return Optional.empty();
        }
        String tens = n == 20 ? "스무" : NATIVE_TENS[n / 10];
        return Optional.of(tens + NATIVE_ONES[n % 10]);
    }

    private static String quoted(List<String> titles) {
        return String.join(", ", titles.stream().map(t -> "'" + t + "'").toList());
    }

    private static String endSentence(String text) {
        char last = text.charAt(text.length() - 1);
        return last == '.' || last == '!' || last == '?' ? text : text + ".";
    }
}
