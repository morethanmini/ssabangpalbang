package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FacilityType;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 질문이 "주변 장소" 질문인지 보고 검색할 시설 종류를 고른다(BE-002).
 *
 * <p>시설 말과 근접 표현("근처", "가까워?", "어디" 등)이 함께 있어야 장소 질문으로 본다.
 * "학군 어때?"처럼 시설 말만 있는 질문은 리포트·웹 답변에 맡긴다. 사진 질문은 사진 카드(AI-012)가 맡으므로
 * 장소 검색을 하지 않는다. 한 질문에 시설 하나만 고르며, 더 구체적인 말(초등학교)이 일반 말(학교)보다 먼저다.
 * 일반 "학교"는 초등학교로 검색하고 화면에도 "초등학교"로 표시한다.
 */
public final class ChatbotPlaceQuestionMatcher {

    /** 순서가 우선순위다. 앞의 말이 질문에 있으면 뒤는 보지 않는다. */
    private static final List<Map.Entry<String, FacilityType>> FACILITY_WORDS = List.of(
            Map.entry("초등학교", FacilityType.ELEMENTARY_SCHOOL),
            Map.entry("중학교", FacilityType.MIDDLE_SCHOOL),
            Map.entry("고등학교", FacilityType.HIGH_SCHOOL),
            Map.entry("어린이집", FacilityType.DAYCARE),
            Map.entry("학교", FacilityType.ELEMENTARY_SCHOOL),
            Map.entry("지하철", FacilityType.SUBWAY_STATION),
            Map.entry("전철", FacilityType.SUBWAY_STATION),
            Map.entry("역까지", FacilityType.SUBWAY_STATION),
            Map.entry("대형마트", FacilityType.MART),
            Map.entry("이마트", FacilityType.MART),
            Map.entry("롯데마트", FacilityType.MART),
            Map.entry("홈플러스", FacilityType.MART),
            Map.entry("편의점", FacilityType.CONVENIENCE_STORE),
            Map.entry("마트", FacilityType.MART),
            Map.entry("은행", FacilityType.BANK),
            Map.entry("공영주차장", FacilityType.PARKING_LOT),
            Map.entry("응급실", FacilityType.HOSPITAL),
            Map.entry("대학병원", FacilityType.HOSPITAL),
            Map.entry("종합병원", FacilityType.HOSPITAL),
            Map.entry("병원", FacilityType.HOSPITAL),
            Map.entry("행정복지센터", FacilityType.PUBLIC_OFFICE),
            Map.entry("주민센터", FacilityType.PUBLIC_OFFICE),
            Map.entry("영화관", FacilityType.CULTURAL_FACILITY),
            Map.entry("박물관", FacilityType.CULTURAL_FACILITY),
            Map.entry("미술관", FacilityType.CULTURAL_FACILITY),
            Map.entry("공연장", FacilityType.CULTURAL_FACILITY)
    );

    /**
     * 시설 말이 들어 있지만 시설이 아닌 낱말이다. 판정 전에 질문에서 지운다(예: "스마트홈"의 마트, "은행나무"의 은행).
     */
    private static final List<String> NOT_FACILITY_WORDS = List.of(
            "스마트", "은행나무", "은행잎", "은행알", "은행 열매", "마트료시카", "병원비", "학교폭력"
    );

    /**
     * 짧은 시설 말은 앞 글자가 한글이면 다른 낱말의 일부로 본다(예: 대학교, 동물병원, 국민은행, 지역까지).
     * 흔한 합성어는 위 시설 말 목록에 따로 둔다(이마트·대학병원 등).
     */
    private static final Set<String> BOUNDARY_WORDS = Set.of("학교", "마트", "은행", "병원", "전철", "역까지");

    private static final List<String> NEARBY_WORDS = List.of(
            "근처", "주변", "인근", "가까", "가장 가", "어디", "몇 개", "몇개", "몇 곳", "몇곳",
            "거리", "걸어", "도보", "멀어", "멀리", "멀까", "멀나", "얼마나 걸", "찾아",
            "있어", "있나", "있니", "있을까", "있는지", "있어요", "있나요", "알려"
    );

    /** 사진을 달라는 말이 있으면 사진 카드만 보인다. "보여줘"만으로는 사진 질문으로 보지 않는다. */
    private static final List<String> PHOTO_WORDS = List.of("사진", "이미지", "photo");

    private static final Map<FacilityType, String> LABELS = Map.ofEntries(
            Map.entry(FacilityType.SUBWAY_STATION, "지하철역"),
            Map.entry(FacilityType.ELEMENTARY_SCHOOL, "초등학교"),
            Map.entry(FacilityType.MIDDLE_SCHOOL, "중학교"),
            Map.entry(FacilityType.HIGH_SCHOOL, "고등학교"),
            Map.entry(FacilityType.DAYCARE, "어린이집"),
            Map.entry(FacilityType.MART, "대형마트"),
            Map.entry(FacilityType.CONVENIENCE_STORE, "편의점"),
            Map.entry(FacilityType.BANK, "은행"),
            Map.entry(FacilityType.PARKING_LOT, "공영주차장"),
            Map.entry(FacilityType.HOSPITAL, "병원"),
            Map.entry(FacilityType.CULTURAL_FACILITY, "문화시설"),
            Map.entry(FacilityType.PUBLIC_OFFICE, "공공기관")
    );

    private ChatbotPlaceQuestionMatcher() {
    }

    /** 장소 질문이면 검색할 시설 종류, 아니면 빈 값이다. */
    public static Optional<FacilityType> facilityOf(String question) {
        if (question == null || question.isBlank()) {
            return Optional.empty();
        }
        String lowered = question.toLowerCase(Locale.ROOT);
        if (PHOTO_WORDS.stream().anyMatch(lowered::contains)) {
            return Optional.empty();
        }
        String cleaned = lowered;
        for (String word : NOT_FACILITY_WORDS) {
            cleaned = cleaned.replace(word, " ");
        }
        if (NEARBY_WORDS.stream().noneMatch(cleaned::contains)) {
            return Optional.empty();
        }
        String text = cleaned;
        return FACILITY_WORDS.stream()
                .filter(entry -> containsAsWord(text, entry.getKey()))
                .map(Map.Entry::getValue)
                .findFirst();
    }

    /** 짧은 시설 말은 앞 글자가 한글 음절이 아닌 자리에서만 인정한다. */
    private static boolean containsAsWord(String text, String word) {
        if (!BOUNDARY_WORDS.contains(word)) {
            return text.contains(word);
        }
        int from = 0;
        while (true) {
            int index = text.indexOf(word, from);
            if (index < 0) {
                return false;
            }
            if (index == 0 || !isHangulSyllable(text.charAt(index - 1))) {
                return true;
            }
            from = index + 1;
        }
    }

    private static boolean isHangulSyllable(char value) {
        return value >= '가' && value <= '힣'; // 가~힣
    }

    /** 화면에 보일 시설 이름이다. */
    public static String labelOf(FacilityType facilityType) {
        return LABELS.getOrDefault(facilityType, "주변 장소");
    }

    static boolean isSchool(FacilityType facilityType) {
        return facilityType == FacilityType.ELEMENTARY_SCHOOL
                || facilityType == FacilityType.MIDDLE_SCHOOL
                || facilityType == FacilityType.HIGH_SCHOOL;
    }
}
