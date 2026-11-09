package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.fieldvisit.domain.FacilityType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ChatbotPlaceQuestionMatcherTest {

    @Test
    void 시설_말과_근접_표현이_함께_있으면_장소_질문이다() {
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("근처 편의점 있어?"))
                .contains(FacilityType.CONVENIENCE_STORE);
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("지하철역까지 가까워?"))
                .contains(FacilityType.SUBWAY_STATION);
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("주변 병원 알려줘"))
                .contains(FacilityType.HOSPITAL);
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("역까지 얼마나 걸려?"))
                .contains(FacilityType.SUBWAY_STATION);
    }

    @Test
    void 구체적인_시설_말이_일반_말보다_먼저다() {
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("가까운 중학교 어디야?"))
                .contains(FacilityType.MIDDLE_SCHOOL);
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("근처 대형마트 있나요"))
                .contains(FacilityType.MART);
        // 일반 "학교"는 초등학교로 찾는다.
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("근처 학교 있어?"))
                .contains(FacilityType.ELEMENTARY_SCHOOL);
    }

    @Test
    void 근접_표현이_없거나_시설_말이_없으면_장소_질문이_아니다() {
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("학군 분위기 어때?")).isEmpty();
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("관리비 얼마야?")).isEmpty();
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("근처에 뭐 있어?")).isEmpty();
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf(null)).isEmpty();
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("   ")).isEmpty();
    }

    @Test
    void 사진_질문은_사진_카드에_맡기고_장소를_찾지_않는다() {
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("근처 편의점 사진 보여줘")).isEmpty();
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("주변 학교 이미지 있어?")).isEmpty();
    }

    @Test
    void 화면_이름과_학교_여부() {
        assertThat(ChatbotPlaceQuestionMatcher.labelOf(FacilityType.ELEMENTARY_SCHOOL)).isEqualTo("초등학교");
        assertThat(ChatbotPlaceQuestionMatcher.isSchool(FacilityType.HIGH_SCHOOL)).isTrue();
        assertThat(ChatbotPlaceQuestionMatcher.isSchool(FacilityType.DAYCARE)).isFalse();
    }

    @Test
    void 시설_말을_포함한_다른_낱말은_장소_질문이_아니다() {
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("스마트홈 있어?")).isEmpty();
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("은행나무 있어?")).isEmpty();
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("단지에 은행잎 많이 떨어져 있어?")).isEmpty();
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("대학교 근처야?")).isEmpty();
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("동물병원 근처에 있어?")).isEmpty();
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("이 지역까지 얼마나 걸려?")).isEmpty();
    }

    @Test
    void 흔한_합성어와_조사가_붙은_시설_말은_찾는다() {
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("근처 이마트 있어?")).contains(FacilityType.MART);
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("가까운 대학병원 어디야?")).contains(FacilityType.HOSPITAL);
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("은행은 근처에 있어?")).contains(FacilityType.BANK);
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("마트가 가까워?")).contains(FacilityType.MART);
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("주변에 학교가 있나요?")).contains(FacilityType.ELEMENTARY_SCHOOL);
        assertThat(ChatbotPlaceQuestionMatcher.facilityOf("은행나무 말고 근처 은행 있어?")).contains(FacilityType.BANK);
    }
}
