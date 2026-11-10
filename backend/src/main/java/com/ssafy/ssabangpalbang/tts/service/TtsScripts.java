package com.ssafy.ssabangpalbang.tts.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 팔방이가 읽을 문장을 만든다. 서비스가 만든 글(AI 요약, AI 관찰문, 기본·AI 체크리스트 제목)과 숫자만 쓰고
 * 사용자가 쓴 글·녹음 내용·주소는 넣지 않는다. 숫자는 GPU 쪽 한국어 발음 변환(g2pk)에 맡기되,
 * 우리가 만든 개수 문장은 "세 개"처럼 직접 고유어로 적는다.
 */
public final class TtsScripts {

    static final int MAX_LENGTH = 400;
    public static final String NO_SUGGESTION =
            "이 사진에서는 체크리스트와 관련된 부분을 찾지 못했어요. 시설이나 안내문이 잘 보이게 다시 찍어 보세요.";
    public static final String UNREADABLE_PHOTO = "사진이 어둡거나 흐려서 살펴보지 못했어요. 밝은 곳에서 다시 찍어 보세요.";
    static final String WRAP_UP_CLOSING = "임장 리포트를 만들고 있어요. 리포트가 생성될 때까지 잠시만 기다려 주세요.";
    private static final String CLOSING = "체크리스트에서 확인해 보세요.";
    private static final int MAX_TITLES = 3;
    private static final int MAX_REASON_LENGTH = 45;
    private static final String[][] REASON_ENDINGS = {
            {"보입니다", "보여서"}, {"있습니다", "있어서"}, {"보임", "보여서"}, {"있음", "있어서"}};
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

    /** 사진 분석 추천 한 줄. title이 null이면 제목을 못 읽는 항목(사용자가 직접 추가한 항목). */
    public record PhotoLine(String title, String observation) {
    }

    /**
     * 사진 분석 결과. 항목마다 "본 것 → 항목"을 한 문장으로 묶고, 3개 넘는 항목은 개수로 묶는다.
     * 근거는 그 항목을 고를 때 쓴 AI 관찰문에서만 가져오고, 이을 수 없으면 이유 없이 제목만 읽는다.
     */
    public static String photoSuggestions(List<PhotoLine> lines) {
        Map<String, PhotoLine> byTitle = new LinkedHashMap<>();
        int unreadable = 0;
        for (PhotoLine line : lines) {
            String title = normalize(line.title());
            if (title.isEmpty()) {
                unreadable++;
            } else {
                byTitle.putIfAbsent(title, line);
            }
        }
        int total = byTitle.size() + unreadable;
        if (total == 0) {
            return NO_SUGGESTION;
        }
        StringBuilder text = new StringBuilder("사진을 살펴봤어요. ");
        if (byTitle.isEmpty()) {
            return text.append("추천할 체크리스트 항목이 ").append(count(total)).append(" 있어요. ")
                    .append(CLOSING).toString();
        }
        int spoken = 0;
        for (Map.Entry<String, PhotoLine> entry : byTitle.entrySet()) {
            if (spoken == MAX_TITLES) {
                break;
            }
            String reason = reason(entry.getValue().observation());
            if (!reason.isEmpty()) {
                text.append(reason).append(' ');
            }
            text.append("'").append(entry.getKey()).append(spoken == 0 ? "' 항목을 추천해요. " : "' 항목도 추천해요. ");
            spoken++;
        }
        if (total > spoken) {
            text.append("그 밖에 ").append(count(total - spoken)).append(" 항목도 추천해요. ");
        }
        return cut(text.append(CLOSING).toString(), MAX_LENGTH);
    }

    /** "입구에 CCTV가 보입니다." → "입구에 CCTV가 보여서". 한 문장이 아니거나 끝맺음을 못 바꾸면 빈 문자열(지어내지 않는다). */
    static String reason(String observation) {
        String seen = normalize(observation).replaceAll("[.!?]+$", "").strip();
        if (seen.isEmpty() || seen.length() > MAX_REASON_LENGTH || seen.matches(".*[.!?].*")) {
            return "";
        }
        for (String[] ending : REASON_ENDINGS) {
            if (seen.endsWith(ending[0])) {
                return seen.substring(0, seen.length() - ending[0].length()) + ending[1];
            }
        }
        return "";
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
                    ? "어라, 아직 확인하지 않은 항목이 " + count(unchecked) + " 있네요? "
                    : "어라, 아직 " + quoted(readable) + (readable.size() < unchecked ? " 등 " : " ")
                            + "항목은 확인하지 않았네요? ");
        }
        text.append(WRAP_UP_CLOSING);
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
}
