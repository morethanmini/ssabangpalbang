package com.ssafy.ssabangpalbang.chat.config;

import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.chat.dto.ChatImageResponse;
import com.ssafy.ssabangpalbang.chat.dto.ChatMessageBroadcastResponse;
import com.ssafy.ssabangpalbang.chat.dto.ChatSenderResponse;
import com.ssafy.ssabangpalbang.chat.event.ChatMessageBroadcastEvent;
import com.ssafy.ssabangpalbang.chat.event.ChatMessageBroadcastListener;
import com.ssafy.ssabangpalbang.chat.port.StudyMembershipPort;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * BE-035 실시간 차단 정책을 실제 WebSocket·STOMP·simple broker 경로로 검증한다.
 *
 * <p>이미 연결·구독한 세션에 대해 "발신자를 차단한 회원" 세션만 TEXT·IMAGE 프레임을 받지 않고,
 * 다른 구독자와 SYSTEM 메시지는 그대로 전달되며, 해제 직후·토큰 재발급 후 재접속에도 같은 정책이
 * 적용되는지 본다. 차단 관계 서버 내부 헤더가 클라이언트 프레임에 남지 않는지도 확인한다.
 * 발신자를 차단한 회원 id 계산(member_block 조회)은 Writer·RestService 테스트와 PostgreSQL 테스트가 맡는다.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Sql(statements = {
        "DROP TABLE IF EXISTS member",
        "CREATE TABLE member ("
                + "id BIGINT PRIMARY KEY, "
                + "email VARCHAR(255) NOT NULL, "
                + "password_hash VARCHAR(255), "
                + "nickname VARCHAR(50) NOT NULL, "
                + "profile_image_url VARCHAR(500), "
                + "selected_character_id VARCHAR(20) NOT NULL, "
                + "age_group VARCHAR(20), "
                + "age_group_public_agreed BOOLEAN NOT NULL, "
                + "service_notification_agreed BOOLEAN NOT NULL, "
                + "ad_notification_agreed BOOLEAN NOT NULL, "
                + "status VARCHAR(20) NOT NULL, "
                + "deleted_at TIMESTAMP WITH TIME ZONE, "
                + "created_at TIMESTAMP WITH TIME ZONE NOT NULL, "
                + "updated_at TIMESTAMP WITH TIME ZONE NOT NULL"
                + ")"
})
@Sql(
        statements = "DROP TABLE IF EXISTS member",
        executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD
)
class ChatBlockedSenderRealtimeFilterTest {

    private static final long TIMEOUT_MILLIS = 5_000;
    private static final long QUIET_MILLIS = 300;
    private static final Long STUDY_ID = 7L;
    private static final String TOPIC = "/sub/studies/7/chat";
    private static final Long SENDER_ID = 10L;
    private static final Long BLOCKER_ID = 20L;
    private static final Long OTHER_ID = 30L;

    private static final AtomicLong MESSAGE_IDS = new AtomicLong(1_000);

    @LocalServerPort
    private int port;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private ChatMessageBroadcastListener broadcastListener;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    @MockitoBean
    private StudyMembershipPort studyMembershipPort;

    private WebSocketStompClient stompClient;
    private ThreadPoolTaskScheduler taskScheduler;
    private final List<StompSession> sessions = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(studyMembershipPort.isStudyMember(any(), any())).thenReturn(true);
        insertActiveMember(SENDER_ID);
        insertActiveMember(BLOCKER_ID);
        insertActiveMember(OTHER_ID);

        taskScheduler = new ThreadPoolTaskScheduler();
        taskScheduler.afterPropertiesSet();
        stompClient = new WebSocketStompClient(new StandardWebSocketClient());
        stompClient.setTaskScheduler(taskScheduler);
    }

    @AfterEach
    void tearDown() {
        for (StompSession session : sessions) {
            if (session.isConnected()) {
                session.disconnect();
            }
        }
        stompClient.stop();
        taskScheduler.shutdown();
    }

    @Test
    void 차단한_회원의_이미_연결된_세션은_차단_대상의_TEXT와_IMAGE를_받지_않고_다른_구독자는_받는다() throws Exception {
        Inbox blocker = connectAndSubscribe(BLOCKER_ID);
        Inbox other = connectAndSubscribe(OTHER_ID);

        long textId = broadcast(text(SENDER_ID), Set.of(BLOCKER_ID));
        long imageId = broadcast(image(SENDER_ID), Set.of(BLOCKER_ID));
        long marker = broadcast(system(), Set.of());

        other.await(textId);
        other.await(imageId);
        blocker.await(marker);
        Thread.sleep(QUIET_MILLIS);

        assertThat(blocker.has(textId)).isFalse();
        assertThat(blocker.has(imageId)).isFalse();
        assertThat(other.frame(imageId).body()).contains("https://media.example.com/chat/1");
    }

    @Test
    void 전달된_프레임에는_차단_관계_내부_헤더가_남지_않는다() throws Exception {
        Inbox other = connectAndSubscribe(OTHER_ID);

        long textId = broadcast(text(SENDER_ID), Set.of(BLOCKER_ID));

        Frame frame = other.await(textId);
        assertThat(frame.headers().keySet())
                .doesNotContain(ChatMessageBroadcastListener.HIDDEN_FROM_MEMBER_IDS_HEADER);
        // 헤더 전체 문자열 검사는 무작위 message-id의 우연한 숫자로 실패했다(Jenkins #224).
        // 이름 허용 목록·값별 독립 숫자·message-id 형식으로 나눠 실제 누출만 잡는다.
        assertThat(StompFrameLeakAssertions.leaks(frame.headers(), Set.of(BLOCKER_ID))).isEmpty();
        assertThat(frame.body()).doesNotContain(ChatMessageBroadcastListener.HIDDEN_FROM_MEMBER_IDS_HEADER);
    }

    /**
     * 음성 대조: 내부 헤더를 Map으로 넘기면 SimpMessagingTemplate이 native 헤더로 바꿔 STOMP 프레임에 싣고,
     * 인터셉터(최상위 헤더만 읽음)도 지우지 못한다. 위 테스트의 판정이 이런 실제 누출 프레임을 반드시 잡는지 확인한다.
     */
    @Test
    void 내부_헤더가_native_헤더로_새면_누출_판정이_잡아낸다() throws Exception {
        Inbox other = connectAndSubscribe(OTHER_ID);
        ChatMessageBroadcastResponse payload = text(SENDER_ID);

        messagingTemplate.convertAndSend(
                TOPIC,
                payload,
                Map.<String, Object>of(ChatMessageBroadcastListener.HIDDEN_FROM_MEMBER_IDS_HEADER, Set.of(BLOCKER_ID))
        );

        Frame leaked = other.await(payload.messageId());
        assertThat(StompFrameLeakAssertions.leaks(leaked.headers(), Set.of(BLOCKER_ID)))
                .anySatisfy(violation -> assertThat(violation)
                        .contains(ChatMessageBroadcastListener.HIDDEN_FROM_MEMBER_IDS_HEADER));
    }

    @Test
    void 차단_대상이_보낸_수정과_삭제_프레임도_차단한_회원의_세션에는_가지_않는다() throws Exception {
        Inbox blocker = connectAndSubscribe(BLOCKER_ID);
        Inbox other = connectAndSubscribe(OTHER_ID);

        long editedId = broadcast(edited(SENDER_ID), Set.of(BLOCKER_ID));
        long deletedId = broadcast(deleted(SENDER_ID), Set.of(BLOCKER_ID));
        long marker = broadcast(system(), Set.of());

        assertThat(other.await(editedId).body()).contains("\"editedAt\"");
        assertThat(other.await(deletedId).body()).contains("\"deleted\":true");
        blocker.await(marker);
        Thread.sleep(QUIET_MILLIS);
        assertThat(blocker.has(editedId)).isFalse();
        assertThat(blocker.has(deletedId)).isFalse();
    }

    @Test
    void SYSTEM_메시지는_차단과_무관하게_모든_구독자가_받는다() throws Exception {
        Inbox blocker = connectAndSubscribe(BLOCKER_ID);
        Inbox other = connectAndSubscribe(OTHER_ID);

        long systemId = broadcast(system(), Set.of());

        blocker.await(systemId);
        other.await(systemId);
    }

    @Test
    void 차단을_해제한_직후의_메시지는_같은_세션이_다시_받는다() throws Exception {
        Inbox blocker = connectAndSubscribe(BLOCKER_ID);

        long whileBlocked = broadcast(text(SENDER_ID), Set.of(BLOCKER_ID));
        long afterUnblock = broadcast(text(SENDER_ID), Set.of());

        blocker.await(afterUnblock);
        Thread.sleep(QUIET_MILLIS);
        assertThat(blocker.has(whileBlocked)).isFalse();
    }

    @Test
    void 토큰을_재발급해_재접속한_세션에도_차단이_그대로_적용된다() throws Exception {
        Inbox first = connectAndSubscribe(BLOCKER_ID);
        first.session().disconnect();

        Inbox reconnected = connectAndSubscribe(BLOCKER_ID);
        Inbox other = connectAndSubscribe(OTHER_ID);

        long textId = broadcast(text(SENDER_ID), Set.of(BLOCKER_ID));
        long marker = broadcast(system(), Set.of());

        other.await(textId);
        reconnected.await(marker);
        Thread.sleep(QUIET_MILLIS);
        assertThat(reconnected.has(textId)).isFalse();
    }

    private Inbox connectAndSubscribe(Long memberId) throws Exception {
        // 매번 새로 발급한 액세스 토큰으로 연결한다(토큰 재발급 후 재접속과 같은 경로).
        String accessToken = jwtTokenProvider.issue(memberId).accessToken();
        StompHeaders connectHeaders = new StompHeaders();
        connectHeaders.add("Authorization", "Bearer " + accessToken);
        StompSession session = stompClient.connectAsync(
                "ws://localhost:{port}/ws",
                (WebSocketHttpHeaders) null,
                connectHeaders,
                new StompSessionHandlerAdapter() {
                },
                port
        ).get(TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
        sessions.add(session);

        Inbox inbox = new Inbox(session);
        session.subscribe(TOPIC, inbox);
        waitUntilSubscribed(inbox);
        return inbox;
    }

    /** SUBSCRIBE는 비동기로 등록되므로 SYSTEM 탐침이 도착할 때까지 반복 발행한다. */
    private void waitUntilSubscribed(Inbox inbox) throws InterruptedException {
        long deadline = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            long probe = broadcast(system(), Set.of());
            Thread.sleep(50);
            if (inbox.has(probe)) {
                return;
            }
        }
        throw new AssertionError("구독 등록을 확인하지 못했습니다.");
    }

    private long broadcast(ChatMessageBroadcastResponse payload, Set<Long> hiddenFrom) {
        broadcastListener.onChatMessageBroadcast(new ChatMessageBroadcastEvent(payload, hiddenFrom));
        return payload.messageId();
    }

    private ChatMessageBroadcastResponse text(Long senderId) {
        return payload("TEXT", "안녕하세요", null, new ChatSenderResponse(senderId, "보낸이", "PALBANG"));
    }

    private ChatMessageBroadcastResponse image(Long senderId) {
        return payload(
                "IMAGE",
                null,
                new ChatImageResponse(1L, "https://media.example.com/chat/1", "COMPLETED"),
                new ChatSenderResponse(senderId, "보낸이", "PALBANG")
        );
    }

    private ChatMessageBroadcastResponse edited(Long senderId) {
        OffsetDateTime at = OffsetDateTime.of(2026, 11, 5, 18, 5, 0, 0, ZoneOffset.ofHours(9));
        return new ChatMessageBroadcastResponse(
                MESSAGE_IDS.incrementAndGet(), STUDY_ID, "TEXT", "고친 내용", null,
                new ChatSenderResponse(senderId, "보낸이", "PALBANG"), at, false, at
        );
    }

    private ChatMessageBroadcastResponse deleted(Long senderId) {
        return new ChatMessageBroadcastResponse(
                MESSAGE_IDS.incrementAndGet(), STUDY_ID, "TEXT", null, null,
                new ChatSenderResponse(senderId, "보낸이", "PALBANG"),
                OffsetDateTime.of(2026, 11, 5, 18, 0, 0, 0, ZoneOffset.ofHours(9)), true, null
        );
    }

    private ChatMessageBroadcastResponse system() {
        return payload("SYSTEM", "일정이 변경되었어요.", null, null);
    }

    private ChatMessageBroadcastResponse payload(
            String type,
            String content,
            ChatImageResponse image,
            ChatSenderResponse sender
    ) {
        return new ChatMessageBroadcastResponse(
                MESSAGE_IDS.incrementAndGet(),
                STUDY_ID,
                type,
                content,
                image,
                sender,
                OffsetDateTime.of(2026, 11, 5, 18, 0, 0, 0, ZoneOffset.ofHours(9)),
                false,
                null
        );
    }

    private void insertActiveMember(Long memberId) {
        jdbcTemplate.update(
                "INSERT INTO member ("
                        + "id, email, nickname, selected_character_id, "
                        + "age_group_public_agreed, service_notification_agreed, "
                        + "ad_notification_agreed, status, created_at, updated_at"
                        + ") VALUES (?, ?, ?, 'PALBANG', FALSE, TRUE, FALSE, 'ACTIVE', "
                        + "CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                memberId, "chat-block-" + memberId + "@example.com",
                "chat-block-" + memberId
        );
    }

    private record Frame(StompHeaders headers, String body) {
    }

    private static final class Inbox implements StompFrameHandler {

        private final StompSession session;
        private final List<Frame> frames = new CopyOnWriteArrayList<>();

        private Inbox(StompSession session) {
            this.session = session;
        }

        StompSession session() {
            return session;
        }

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            frames.add(new Frame(headers, new String((byte[]) payload, StandardCharsets.UTF_8)));
        }

        boolean has(long messageId) {
            return frames.stream().anyMatch(frame -> isMessage(frame, messageId));
        }

        Frame frame(long messageId) {
            return frames.stream()
                    .filter(frame -> isMessage(frame, messageId))
                    .findFirst()
                    .orElseThrow();
        }

        Frame await(long messageId) throws InterruptedException {
            long deadline = System.currentTimeMillis() + TIMEOUT_MILLIS;
            while (System.currentTimeMillis() < deadline) {
                if (has(messageId)) {
                    return frame(messageId);
                }
                Thread.sleep(20);
            }
            throw new AssertionError("메시지 " + messageId + "를 받지 못했습니다.");
        }

        private static boolean isMessage(Frame frame, long messageId) {
            return frame.body().contains("\"messageId\":" + messageId + ",");
        }
    }
}
