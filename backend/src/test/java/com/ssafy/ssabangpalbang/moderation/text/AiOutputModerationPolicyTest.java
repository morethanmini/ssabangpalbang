package com.ssafy.ssabangpalbang.moderation.text;

import com.ssafy.ssabangpalbang.privacy.PublicTextPrivacyInspector;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AI-014 AC2(P11-D3): AI 출력에는 BE-028이 즉시 차단하는 사유 중 개인정보가 아닌 것만 적용한다.
 */
class AiOutputModerationPolicyTest {

    private final AiOutputModerationPolicy policy =
            new AiOutputModerationPolicy(new CommunityTextModerator(new PublicTextPrivacyInspector()));

    @Test
    void 적용_사유는_BE028_즉시_차단_사유_중_개인정보가_아닌_것뿐이다() {
        assertThat(AiOutputModerationPolicy.AI_OUTPUT_REASONS)
                .containsExactlyInAnyOrder(TextModerationReason.SPAM_LINK, TextModerationReason.ILLEGAL);
    }

    @Test
    void 개인정보와_검토용_사유는_적용하지_않는다() {
        assertThat(AiOutputModerationPolicy.AI_OUTPUT_REASONS).doesNotContainAnyElementsOf(EnumSet.of(
                TextModerationReason.RESIDENT_NUMBER,
                TextModerationReason.MOBILE_PHONE,
                TextModerationReason.ABUSE,
                TextModerationReason.ILLEGAL_MENTION,
                TextModerationReason.PRIVACY_REVIEW,
                TextModerationReason.SHORT_LINK,
                TextModerationReason.LINK_FLOOD
        ));
    }

    @Test
    void 메신저_초대_링크와_불법_홍보는_걸리고_공개_연락처와_단축_주소는_걸리지_않는다() {
        assertThat(policy.harmfulReasons("자세한 건 https://open.kakao.com/o/abc 방에서"))
                .containsExactly(TextModerationReason.SPAM_LINK);
        assertThat(policy.isHarmful("토토사이트 추천합니다")).isTrue();
        assertThat(policy.isHarmful("관리사무소 010-1234-5678로 문의")).isFalse();
        assertThat(policy.isHarmful("공지 https://bit.ly/abc 참고")).isFalse();
        assertThat(policy.isHarmful("주차가 편하고 조용합니다")).isFalse();
        assertThat(policy.isHarmful(null)).isFalse();
        assertThat(policy.isHarmful(" ")).isFalse();
    }
}
