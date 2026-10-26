package com.ssafy.ssabangpalbang.moderation.text;

import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BE-028 대표 유해·정상 샘플. 샘플은 모두 지어낸 문장이며 번호는 형식만 맞춘 가짜다.
 */
class CommunityTextModeratorTest {

    private final CommunityTextModerator moderator = new CommunityTextModerator(new PublicTextPrivacyInspector());

    @ParameterizedTest(name = "[{index}] 차단 {1}: {0}")
    @CsvSource(delimiter = '|', value = {
            "관심 있으면 010-1234-5678로 연락 주세요 | MOBILE_PHONE",
            "문의 공일공 아니고 010 9876 5432 | MOBILE_PHONE",
            "+82 10-1234-5678 카톡 주세요 | MOBILE_PHONE",
            "제 번호 900101-1234567 확인용 | RESIDENT_NUMBER",
            "오픈채팅 open.kakao.com/o/sAbCdEf 들어오세요 | SPAM_LINK",
            "텔레그램 t.me/fastloan 문의 | SPAM_LINK",
            "토토 사이트 추천합니다 가입코드 777 | ILLEGAL",
            "카지노 사이트 첫충 이벤트 | ILLEGAL",
            "조건 만남 원하시는 분 | ILLEGAL",
            "디스코드 discord.gg/abcd 오세요 | SPAM_LINK"
    })
    void 오탐이_적은_유해_글은_저장을_막는다(String text, TextModerationReason expected) {
        TextModerationResult result = moderator.inspect("제목", text);

        assertThat(result.blocked()).isTrue();
        assertThat(result.reasons()).contains(expected);
    }

    @ParameterizedTest(name = "[{index}] 검토 {1}: {0}")
    @CsvSource(delimiter = '|', value = {
            "관리사무소 진짜 씨발 일 안 하네요 | ABUSE",
            "씨 1 발 주차 좀 제대로 해라 | ABUSE",
            "ㅅㅂ 엘베 또 고장 | ABUSE",
            "윗집 미친놈 새벽에 뛰어다님 | ABUSE",
            "관리사무소 02-123-4567로 민원 넣으세요 | PRIVACY_REVIEW",
            "자료는 sample@example.com 으로 보내주세요 | PRIVACY_REVIEW",
            "분양 정보 여기서 확인 https://bit.ly/3abcd | SHORT_LINK",
            "단지에서 마약 판매하는 것 같아 신고했어요 | ILLEGAL_MENTION",
            "온라인 카지노 광고 전단 붙어 있어요 | ILLEGAL_MENTION",
            "출장 안마 24시 | ILLEGAL_MENTION",
            "시 발 진짜 | ABUSE",
            "a.com b.com c.com d.com 비교해 보세요 | LINK_FLOOD"
    })
    void 문맥에_따라_정상일_수_있는_글은_저장하고_검토로_보낸다(String text, TextModerationReason expected) {
        TextModerationResult result = moderator.inspect("제목", text);

        assertThat(result.blocked()).isFalse();
        assertThat(result.needsReview()).isTrue();
        assertThat(result.reasons()).contains(expected);
    }

    @ParameterizedTest(name = "[{index}] 정상: {0}")
    @ValueSource(strings = {
            "지하철 2호선 역까지 도보 7분이에요",
            "전용 84.9㎡ 기준 매매가 12억 5천",
            "시발점이 어디인지 버스 노선 확인해 보세요",
            "단지 앞 마약김밥 맛집 추천",
            "근처에 성매매 업소가 있다는 소문이 있는데 사실인가요?",
            "관리비 고지서는 https://www.apt.go.kr 에서 확인",
            "대표번호 1588-1234로 문의했어요",
            "2020-2026년 시세 흐름 정리",
            "302호실 회의실 예약 방법",
            "토토로 인형 같은 놀이터 조형물이 귀여워요",
            "바카라 샹들리에 인테리어 어떤가요",
            "공사 시 발생하는 소음은 관리사무소에 말씀하세요",
            "누수 시 발생한 피해는 보험 처리",
            "경비 아저씨 바로 오셨어요",
            "복도 불이 꺼져 있어요",
            "보일러가 꺼져서 추워요",
            "재활용 유리병 신고는 어디에",
            "위기가 닥쳐도 버팁시다",
            "101동 1203호 앞 택배 분실",
            "출장 안마의자 수리 업체 추천",
            "사진 photo.jpg IMG_1234.jpg a.png b.png 올렸어요"
    })
    void 정상_글은_통과한다(String text) {
        TextModerationResult result = moderator.inspect("단지 이야기", text);

        assertThat(result.reasons()).isEmpty();
    }

    @Test
    void 여러_칸의_링크를_합쳐_센다() {
        TextModerationResult result = moderator.inspect("a.com b.com", "c.com d.com");

        assertThat(result.reasons()).containsExactly(TextModerationReason.LINK_FLOOD);
    }

    @Test
    void 빈_글과_null은_통과한다() {
        assertThat(moderator.inspect(null, "", "   ").reasons()).isEmpty();
    }
}
