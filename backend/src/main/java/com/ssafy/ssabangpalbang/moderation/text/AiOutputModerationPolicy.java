package com.ssafy.ssabangpalbang.moderation.text;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * AI가 만든 문장(리포트 공개본·챗봇 답변)에 BE-028 커뮤니티 금칙어 규칙을 적용한다(AI-014 AC2, 정책 P11-D3).
 *
 * <p>판정 규칙은 {@link CommunityTextModerator}를 그대로 쓰고, 커뮤니티 글의 차단·검토 구분 대신
 * AI 출력에 맞는 사유만 고른다. 오픈채팅·도박·욕설처럼 AI가 내보내면 안 되는 표현만 걸고,
 * 링크·이메일·대표번호처럼 공지 안내에도 쓰이는 검토용 사유는 걸지 않는다.
 * 기존 {@link CommunityTextModerationService}와 그 호출부의 동작은 바꾸지 않는다.</p>
 *
 * <p>결과에는 사유 코드만 담고 원문 조각은 담지 않는다. 호출부도 원문을 로그에 남기지 않는다.</p>
 */
@Component
@RequiredArgsConstructor
public class AiOutputModerationPolicy {

    /** AI 출력에서 거르는 사유. */
    static final Set<TextModerationReason> AI_OUTPUT_REASONS = EnumSet.of(
            TextModerationReason.RESIDENT_NUMBER,
            TextModerationReason.MOBILE_PHONE,
            TextModerationReason.SPAM_LINK,
            TextModerationReason.ILLEGAL,
            TextModerationReason.ABUSE,
            TextModerationReason.ILLEGAL_MENTION
    );

    private final CommunityTextModerator moderator;

    /** 걸린 사유(정렬). 빈 목록이면 통과다. 비었거나 null인 문장은 통과다. */
    public List<TextModerationReason> harmfulReasons(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return moderator.inspect(text).reasons().stream()
                .filter(AI_OUTPUT_REASONS::contains)
                .sorted(Comparator.comparingInt(Enum::ordinal))
                .toList();
    }

    public boolean isHarmful(String text) {
        return !harmfulReasons(text).isEmpty();
    }
}
