package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.chatbot.repository.ChatbotPublicPhotoRepository.ServablePhoto;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 질문이 사진을 달라는 질문인지 보고, 그 단지의 공개 사진 중 질문 범주에 맞는 것을 고른다.
 * 범주는 임장 체크리스트의 자유 문자열(예: "주차")이라, 카테고리가 질문에 들어 있거나 아래 동의어로 이어질 때만 맞다고 본다.
 * 범주를 특정할 수 없는 사진 질문("사진 보여줘")은 최근 사진을 보여 준다. 사진 질문이 아니면 아무것도 고르지 않는다.
 */
final class ChatbotPhotoQuestionMatcher {

    private static final List<String> PHOTO_WORDS = List.of("사진", "이미지", "보여", "모습", "photo");

    /** 질문에 나오는 말 → 카테고리에 들어 있을 수 있는 말. */
    private static final Map<String, List<String>> SYNONYMS = Map.of(
            "주차장", List.of("주차"),
            "주차", List.of("주차"),
            "놀이터", List.of("놀이"),
            "엘리베이터", List.of("승강기", "엘리베이터"),
            "승강기", List.of("승강기", "엘리베이터"),
            "소음", List.of("소음"),
            "조경", List.of("조경", "녹지"),
            "경비실", List.of("경비", "보안"),
            "분리수거", List.of("분리수거", "쓰레기"),
            "커뮤니티", List.of("커뮤니티", "공용")
    );

    private ChatbotPhotoQuestionMatcher() {
    }

    static boolean isPhotoQuestion(String question) {
        if (question == null) {
            return false;
        }
        String lowered = question.toLowerCase();
        return PHOTO_WORDS.stream().anyMatch(lowered::contains);
    }

    /** candidates는 최근 순이어야 한다. 같은 사본은 한 번만 고른다. */
    static List<ServablePhoto> select(String question, List<ServablePhoto> candidates, int maxCount) {
        if (!isPhotoQuestion(question) || candidates.isEmpty()) {
            return List.of();
        }
        Set<String> wanted = wantedCategoryWords(question);
        List<ServablePhoto> matched = candidates.stream()
                .filter(photo -> photo.category() != null)
                .filter(photo -> wanted.stream().anyMatch(photo.category()::contains)
                        || question.contains(photo.category()))
                .distinct()
                .limit(maxCount)
                .toList();
        if (!matched.isEmpty()) {
            return matched;
        }
        if (!wanted.isEmpty()) {
            // 주차장 사진을 물었는데 주차장 사진이 없으면 다른 범주 사진으로 대체하지 않는다.
            return List.of();
        }
        return candidates.stream().distinct().limit(maxCount).toList();
    }

    private static Set<String> wantedCategoryWords(String question) {
        Set<String> words = new LinkedHashSet<>();
        SYNONYMS.forEach((key, values) -> {
            if (question.contains(key)) {
                words.addAll(values);
            }
        });
        return words;
    }
}
