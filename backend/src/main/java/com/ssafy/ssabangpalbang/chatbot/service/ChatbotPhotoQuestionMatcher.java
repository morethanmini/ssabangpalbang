package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotPublicPhotoRepository.ServablePhoto;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 질문이 사진을 달라는 질문인지 보고, 그 단지의 공개 사진 중 질문 범주에 맞는 것을 고른다.
 * 범주는 임장 체크리스트 분류(예: "주차", "단지환경", 예전 이름 "주차환경")라서, 질문 말을 두 단계로 잇는다.
 * 먼저 범주 이름에 그 시설 말이 직접 들어 있는 사진(예: "놀이터")을 찾고, 없으면 그 시설이 속하는 체크리스트 분류
 * (예: 놀이터 → "단지환경")의 사진을 찾는다. 둘 다 없으면 다른 범주 사진으로 대체하지 않는다.
 * 범주를 특정할 수 없는 사진 질문("사진 보여줘")은 최근 사진을 보여 준다. 사진 질문이 아니면 아무것도 고르지 않는다.
 * 답변이 근거로 인용한 리포트의 사진을 앞에 둔다.
 */
final class ChatbotPhotoQuestionMatcher {

    private static final List<String> PHOTO_WORDS = List.of("사진", "이미지", "보여", "모습", "photo");

    /** 질문에 나오는 말 → 범주 이름에 그대로 들어 있을 수 있는 말(자유 범주·세부 분류용). */
    private static final Map<String, List<String>> SPECIFIC = new LinkedHashMap<>();
    /** 질문에 나오는 말 → 그 시설이 속하는 임장 체크리스트 분류(예전 이름 포함). */
    private static final Map<String, List<String>> CHECKLIST = new LinkedHashMap<>();

    static {
        topic(List.of("주차장", "주차", "지하주차장"), List.of("주차"), List.of("주차", "주차환경"));
        topic(List.of("놀이터"), List.of("놀이"), List.of("단지환경"));
        topic(List.of("엘리베이터", "승강기"), List.of("승강기", "엘리베이터"), List.of("단지환경"));
        topic(List.of("조경", "녹지", "산책로", "정원"), List.of("조경", "녹지"), List.of("단지환경"));
        topic(List.of("커뮤니티", "헬스장", "독서실"), List.of("커뮤니티", "공용"), List.of("단지환경"));
        topic(List.of("분리수거", "쓰레기"), List.of("분리수거", "쓰레기"), List.of("단지환경"));
        topic(List.of("외관", "동간"), List.of("외관", "동간"), List.of("단지환경"));
        topic(List.of("경비실", "경비", "보안", "치안", "cctv", "가로등"), List.of("경비", "보안"), List.of("안전"));
        topic(List.of("소음", "층간", "시끄"), List.of("소음"), List.of("소음", "소음환경"));
        topic(List.of("채광", "일조", "햇빛", "햇볕"), List.of("채광", "일조"), List.of("채광"));
        topic(List.of("조망", "전망"), List.of("조망", "전망"), List.of("조망", "채광"));
        topic(List.of("교통", "지하철", "버스", "정류장"), List.of("교통"), List.of("교통"));
        topic(List.of("학교", "학군", "초등학교", "학원"), List.of("학교", "학군"), List.of("학군", "교육환경"));
        topic(List.of("상가", "편의점", "대형마트", "상권", "생활편의"), List.of("상가", "상권"),
                List.of("생활편의", "상권·생활편의", "생활환경"));
        topic(List.of("보행", "인도", "횡단보도", "언덕", "경사"), List.of("보행"), List.of("보행", "보행환경"));
        topic(List.of("주변환경"), List.of("주변환경"), List.of("주변환경"));
    }

    private ChatbotPhotoQuestionMatcher() {
    }

    private static void topic(List<String> questionWords, List<String> specific, List<String> checklist) {
        for (String word : questionWords) {
            SPECIFIC.computeIfAbsent(word, key -> new ArrayList<>()).addAll(specific);
            CHECKLIST.computeIfAbsent(word, key -> new ArrayList<>()).addAll(checklist);
        }
    }

    static boolean isPhotoQuestion(String question) {
        if (question == null) {
            return false;
        }
        String lowered = question.toLowerCase();
        return PHOTO_WORDS.stream().anyMatch(lowered::contains);
    }

    static List<ServablePhoto> select(String question, List<ServablePhoto> candidates, int maxCount) {
        return select(question, candidates, maxCount, List.of());
    }

    /**
     * candidates는 최근 순이어야 한다. 같은 사본은 한 번만 고른다.
     * citedReportIds(답변 근거로 인용한 리포트)의 사진을 앞에 두고, 그 안에서는 최근 순을 지킨다.
     */
    static List<ServablePhoto> select(
            String question,
            List<ServablePhoto> candidates,
            int maxCount,
            Collection<Long> citedReportIds
    ) {
        if (!isPhotoQuestion(question) || candidates.isEmpty()) {
            return List.of();
        }
        String lowered = question.toLowerCase();
        Set<String> specific = wanted(lowered, SPECIFIC);
        Set<String> checklist = wanted(lowered, CHECKLIST);
        List<ServablePhoto> pool = candidates.stream().distinct().toList();

        List<ServablePhoto> matched = pool.stream()
                .filter(photo -> photo.category() != null)
                .filter(photo -> specific.stream().anyMatch(photo.category()::contains)
                        || question.contains(photo.category()))
                .toList();
        if (matched.isEmpty() && !checklist.isEmpty()) {
            matched = pool.stream()
                    .filter(photo -> photo.category() != null)
                    .filter(photo -> checklist.contains(photo.category().strip()))
                    .toList();
        }
        if (matched.isEmpty() && (!specific.isEmpty() || !checklist.isEmpty())) {
            // 주차장 사진을 물었는데 주차장 사진이 없으면 다른 범주 사진으로 대체하지 않는다.
            return List.of();
        }
        List<ServablePhoto> chosen = matched.isEmpty() ? pool : matched;
        Set<Long> cited = citedReportIds == null ? Set.of() : Set.copyOf(citedReportIds.stream()
                .filter(Objects::nonNull)
                .toList());
        // Set.copyOf의 contains(null)은 예외를 던지므로 reportId가 없는 사진은 인용되지 않은 것으로 본다.
        return chosen.stream()
                .sorted(Comparator.comparing(photo ->
                        photo.reportId() == null || !cited.contains(photo.reportId())))
                .limit(maxCount)
                .toList();
    }

    private static Set<String> wanted(String loweredQuestion, Map<String, List<String>> table) {
        Set<String> words = new LinkedHashSet<>();
        table.forEach((key, values) -> {
            if (loweredQuestion.contains(key)) {
                words.addAll(values);
            }
        });
        return words;
    }
}
