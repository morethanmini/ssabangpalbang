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
    static final String WRAP_UP_CLOSING = "지금 리포트를 만들고 있으니 잠시만 기다려 주세요!";
    /** AI 없이 만든 리포트(고정 요약)의 듣기 문장. 고정 요약 원문(기술 문구)은 읽지 않고 화면 안내와 같은 말을 한다. */
    public static final String NO_REPORT_SUMMARY =
            "아직 의견이 충분하지 않아 요약은 제공하지 않았어요. 체크리스트 기록은 리포트에서 확인해 보세요.";
    private static final String CLOSING = "체크리스트에서 확인해 보세요.";
    private static final int MAX_TITLES = 3;
    private static final int MAX_BRIEF_LABELS = 2;
    private static final int MAX_LABEL_LENGTH = 30;
    private static final int MAX_REASON_LENGTH = 45;
    private static final String[][] REASON_ENDINGS = {
            {"보입니다", "보여서"}, {"있습니다", "있어서"}, {"보임", "보여서"}, {"있음", "있어서"}};
    private static final Pattern UNSPEAKABLE = Pattern.compile("[^\\p{IsHangul}\\p{IsLatin}0-9\\s.,!?'\"·()\\-]");
    private static final Pattern SPACES = Pattern.compile("\\s+");
    private static final String[] NATIVE_ONES = {"", "한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉"};
    private static final String[] NATIVE_TENS = {"", "열", "스물", "서른", "마흔", "쉰", "예순", "일흔", "여든", "아흔"};

    private TtsScripts() {
    }

    /** 리포트 요약 듣기(옛 방식): AI가 만든 요약을 문장 경계에서 잘라 읽는다. 브리핑할 항목이 없을 때 쓴다. */
    public static String reportSummary(String summary) {
        return "리포트를 요약해 드릴게요. " + cut(normalize(summary), MAX_LENGTH - 25);
    }

    /**
     * 리포트 요약 듣기: 화면 요약을 그대로 읽지 않고 좋은 점·주의할 점 이름만 골라 짧게 브리핑한다.
     * 이름은 AI가 만든 항목 이름(label)이다. 둘 다 없으면 요약을 읽는다.
     */
    public static String reportBriefing(String apartmentName, List<String> positives, List<String> cautions,
                                        String summary) {
        return reportBriefing(apartmentName, positives, cautions, summary, false);
    }

    /**
     * @param staticSummary 요약이 AI 없이 만든 고정 요약이면 true. 이때 브리핑할 항목이 없으면 요약 원문 대신
     *                      {@link #NO_REPORT_SUMMARY}를 읽는다.
     */
    public static String reportBriefing(String apartmentName, List<String> positives, List<String> cautions,
                                        String summary, boolean staticSummary) {
        List<String> good = briefLabels(positives);
        List<String> careful = briefLabels(cautions);
        if (good.isEmpty() && careful.isEmpty()) {
            return staticSummary ? NO_REPORT_SUMMARY : reportSummary(summary);
        }
        String name = normalize(apartmentName);
        StringBuilder text = new StringBuilder(name.isEmpty() || name.length() > MAX_LABEL_LENGTH
                ? "이번 임장 리포트를 들려 드릴게요. "
                : name + " 임장 리포트를 들려 드릴게요. ");
        if (!good.isEmpty() && !careful.isEmpty()) {
            text.append("좋은 점은 ").append(withJosa(listed(good), "이고", "고"))
                    .append(", 주의할 점은 ").append(withJosa(listed(careful), "이에요", "예요")).append(". ");
        } else if (!good.isEmpty()) {
            text.append("좋은 점은 ").append(withJosa(listed(good), "이에요", "예요")).append(". ");
        } else {
            text.append("주의할 점은 ").append(withJosa(listed(careful), "이에요", "예요")).append(". ");
        }
        return text.append("자세한 내용은 리포트에서 확인해 보세요.").toString();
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
     * 임장 마무리 요약(리포트를 만드는 동안 읽는다). 짧은 문장이 반복되지 않게 이어서 말한다.
     * 임장이 끝난 뒤라 확인하지 않은 항목은 말하지 않고, 0인 개수는 빼고 읽는다.
     */
    public static String visitWrapUp(int total, int checked, int photos, int recordings) {
        String checklist = total > 0 && checked >= total
                ? "체크리스트 " + count(total) + "를 모두 확인"
                : total > 0 && checked > 0 ? "체크리스트 " + count(total) + " 중 " + count(checked) + "를 확인" : null;
        String records = photos > 0 && recordings > 0
                ? "사진 " + sheets(photos) + "과 녹음 " + count(recordings)
                : photos > 0 ? "사진 " + sheets(photos) : recordings > 0 ? "녹음 " + count(recordings) : null;
        StringBuilder text = new StringBuilder("오늘의 임장을 성공적으로 마쳤어요! ");
        if (checklist != null && records != null) {
            text.append(checklist).append("하고, ").append(records).append("도 남겼네요. ");
        } else if (checklist != null) {
            text.append(checklist).append("했어요. ");
        } else if (records != null) {
            text.append(withJosa(records, "을", "를")).append(" 남겼어요. ");
        }
        return text.append(WRAP_UP_CLOSING).toString();
    }

    private static List<String> briefLabels(List<String> labels) {
        return labels == null ? List.of() : labels.stream().map(TtsScripts::normalize)
                .filter(label -> !label.isEmpty() && label.length() <= MAX_LABEL_LENGTH)
                .distinct().limit(MAX_BRIEF_LABELS).toList();
    }

    /** "A", "A와 B" */
    private static String listed(List<String> labels) {
        return labels.size() == 1 ? labels.get(0) : withJosa(labels.get(0), "과", "와") + " " + labels.get(1);
    }

    /** 받침에 맞춰 조사·어미를 붙인다(이에요/예요, 과/와, 을/를). */
    private static String withJosa(String word, String afterBatchim, String afterVowel) {
        return word + (hasBatchim(word) ? afterBatchim : afterVowel);
    }

    /** 마지막 글자에 받침이 있는지. 한글이 아니면 숫자만 읽는 소리로 보고, 나머지는 받침 없음으로 둔다. */
    static boolean hasBatchim(String word) {
        if (word.isEmpty()) {
            return false;
        }
        char last = word.charAt(word.length() - 1);
        if (last >= '가' && last <= '힣') {
            return (last - 0xAC00) % 28 != 0;
        }
        return "013678".indexOf(last) >= 0;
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

}
