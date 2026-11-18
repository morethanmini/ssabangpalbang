package com.ssafy.ssabangpalbang.chat.config;

import com.ssafy.ssabangpalbang.chat.event.ChatMessageBroadcastListener;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.stomp.StompHeaders;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link StompFrameLeakAssertions}가 실제 누출은 잡고, 무작위 message-id의 우연한 숫자에는 실패하지 않는지 고정한다.
 */
class StompFrameLeakAssertionsTest {

    private static final Set<Long> HIDDEN = Set.of(20L);

    /** Jenkins #224에서 실제로 받은 헤더. 내부 헤더는 없고 message-id에만 "20"이 우연히 들어 있다. */
    private static StompHeaders jenkins224Headers() {
        StompHeaders headers = new StompHeaders();
        headers.add("destination", "/sub/studies/7/chat");
        headers.add("content-type", "application/json");
        headers.add("subscription", "0");
        headers.add("message-id", "73174636-1e0b-4bf5-9111-d8c993020158-25");
        headers.add("content-length", "244");
        return headers;
    }

    @Test
    void Jenkins_224의_실제_헤더는_누출이_아니다() {
        assertThat(StompFrameLeakAssertions.leaks(jenkins224Headers(), HIDDEN)).isEmpty();
    }

    @Test
    void 내부_헤더가_프레임에_남으면_실패한다() {
        StompHeaders headers = jenkins224Headers();
        headers.add(ChatMessageBroadcastListener.HIDDEN_FROM_MEMBER_IDS_HEADER, "[20]");

        assertThat(StompFrameLeakAssertions.leaks(headers, HIDDEN))
                .singleElement()
                .asString()
                .contains(ChatMessageBroadcastListener.HIDDEN_FROM_MEMBER_IDS_HEADER);
    }

    @Test
    void 다른_이름의_헤더로_새도_실패한다() {
        StompHeaders headers = jenkins224Headers();
        headers.add("x-hidden", "20");

        assertThat(StompFrameLeakAssertions.leaks(headers, HIDDEN))
                .singleElement()
                .asString()
                .contains("unexpected header x-hidden");
    }

    @Test
    void 허용된_헤더_값에_숨긴_회원_id가_독립된_숫자로_있으면_실패한다() {
        StompHeaders headers = jenkins224Headers();
        headers.set("destination", "/sub/studies/7/chat?hidden=20");

        assertThat(StompFrameLeakAssertions.leaks(headers, HIDDEN))
                .singleElement()
                .asString()
                .contains("destination");
    }

    @Test
    void message_id가_집합_표기를_담으면_실패한다() {
        StompHeaders headers = jenkins224Headers();
        headers.set("message-id", "abc-1,[20]");

        assertThat(StompFrameLeakAssertions.leaks(headers, HIDDEN))
                .singleElement()
                .asString()
                .contains("message-id not in broker format");
    }

    @Test
    void 숫자의_일부로만_들어간_값은_오탐하지_않는다() {
        StompHeaders headers = jenkins224Headers();
        headers.set("content-length", "120");
        headers.add("subscription", "200");

        assertThat(StompFrameLeakAssertions.leaks(headers, HIDDEN)).isEmpty();
    }
}
