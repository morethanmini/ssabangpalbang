package com.ssafy.ssabangpalbang.chat.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.security.AdminPrincipal;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.chat.service.ChatMessageWriter;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.MemberSanctionType;
import com.ssafy.ssabangpalbang.moderation.dto.request.MemberSanctionReleaseRequest;
import com.ssafy.ssabangpalbang.moderation.dto.request.MemberSanctionRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.MemberSanctionResponse;
import com.ssafy.ssabangpalbang.moderation.service.MemberSanctionService;
import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.lang.reflect.Type;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * BE-035(148) 7일 소통 제한이 실제 스터디 채팅 경로에 일관되게 적용되는지 확인한다.
 *
 * <p>운영 코드(BE-025 {@code UgcRulesAgreementService.requireWritable}, BE-026 조기 해제)는 그대로 두고,
 * 실제 JWT CONNECT 인증 → STOMP SEND(/pub) → {@code ChatMessageService} → {@code /user/queue/errors} 경로와
 * REST(이력·수정·삭제), 실제 PostgreSQL(Flyway 전체 적용, member_sanction 행)을 함께 쓴다. 제재 부과·해제는
 * 관리자 HTTP 대신 같은 서비스({@link MemberSanctionService})를 호출한다(관리자 인증은 BE-026 테스트 범위).
 * 시간 경계는 {@code @Primary} 시계로만 고정하고, 고정하지 않은 동안에는 실제 시각을 쓴다.</p>
 */
@Tag("postgres")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.kafka.listener.auto-startup=false",
                "management.health.redis.enabled=false"
        }
)
@ActiveProfiles("test")
@Testcontainers
class ChatSanctionStompPostgresE2ETest {

    private static final long TIMEOUT_MILLIS = 10_000;
    private static final long QUIET_MILLIS = 400;
    private static final String INTERNAL_MEMO = "운영자만 보는 내부 메모 148";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test", false
        ).withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        String imageId = image.get();
        return new PostgreSQLContainer<>(
                DockerImageName.parse(imageId).asCompatibleSubstituteFor("postgres")
        )
                .withDatabaseName("ssabangpalbang_test")
                .withUsername("test")
                .withPassword("test");
    }

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    /** 고정하지 않으면 실제 시각, {@link #pin}하면 그 시각을 준다. JWT 발급·검증은 고정 전에만 일어난다. */
    static final class PinnableClock extends Clock {
        private volatile Instant pinned;

        void pin(Instant instant) {
            pinned = instant;
        }

        void release() {
            pinned = null;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(instant(), zone);
        }

        @Override
        public Instant instant() {
            Instant value = pinned;
            return value != null ? value : Instant.now();
        }
    }

    @TestConfiguration
    static class ClockConfig {
        @Bean
        @Primary
        PinnableClock pinnableClock() {
            return new PinnableClock();
        }
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private MemberSanctionService sanctionService;

    @Autowired
    private UgcRulesAgreementService ugcRulesAgreementService;

    @Autowired
    private ChatMessageWriter chatMessageWriter;

    @Autowired
    private PinnableClock clock;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient http = HttpClient.newHttpClient();
    private final List<StompSession> sessions = new ArrayList<>();
    private WebSocketStompClient stompClient;
    private ThreadPoolTaskScheduler taskScheduler;

    private Long studyId;
    private Long restrictedId;
    private Long otherId;
    private AdminPrincipal admin;

    @BeforeEach
    void setUp() {
        clock.release();
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        restrictedId = insertMember("restricted-" + suffix);
        otherId = insertMember("other-" + suffix);
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, '제재 채팅 아파트', 127.0, 37.5)
                RETURNING id
                """, Long.class, "SANC-" + suffix);
        studyId = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, title, goal, capacity, status)
                VALUES (?, ?, '제재 채팅 스터디', '검증', 4, 'IN_PROGRESS')
                RETURNING id
                """, Long.class, apartmentId, otherId);
        for (Long memberId : List.of(restrictedId, otherId)) {
            jdbcTemplate.update("INSERT INTO study_member (study_id, member_id) VALUES (?, ?)", studyId, memberId);
            ugcRulesAgreementService.agree(memberId, UgcRulesAgreementService.CURRENT_VERSION);
        }
        Long adminId = jdbcTemplate.queryForObject("""
                INSERT INTO admin_account (login_id, password_hash, name)
                VALUES (?, 'hash', '운영자')
                RETURNING id
                """, Long.class, "mod-" + suffix);
        admin = new AdminPrincipal(adminId, "mod-" + suffix, "운영자", Set.of(AdminPermission.COMMUNITY));

        taskScheduler = new ThreadPoolTaskScheduler();
        taskScheduler.afterPropertiesSet();
        stompClient = new WebSocketStompClient(new StandardWebSocketClient());
        stompClient.setTaskScheduler(taskScheduler);
    }

    @AfterEach
    void tearDown() {
        clock.release();
        for (StompSession session : sessions) {
            if (session.isConnected()) {
                session.disconnect();
            }
        }
        stompClient.stop();
        taskScheduler.shutdown();
    }

    @Test
    void 제한_중_이미_연결된_세션의_TEXT와_IMAGE는_오류_큐로_거절되고_연결은_유지되며_저장_전달되지_않는다() throws Exception {
        Client restricted = connect(restrictedId);
        Client other = connect(otherId);
        MemberSanctionResponse sanction = sanctionService.impose(admin, restrictedId, new MemberSanctionRequest(
                MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE,
                "회원에게 보이는 사유", INTERNAL_MEMO, null));

        String textId = sendText(restricted, "제한 중 보낸 글");
        String imageId = sendImage(restricted, 999_999L);

        JsonNode textError = restricted.errors.await(withClientMessageId(textId));
        JsonNode imageError = restricted.errors.await(withClientMessageId(imageId));
        for (JsonNode error : List.of(textError, imageError)) {
            assertThat(error.path("code").asText()).isEqualTo("COMMUNICATION_RESTRICTED");
            assertThat(instant(error.path("data").path("restrictedUntil"))).isEqualTo(sanction.endsAt());
            // 오류 큐에는 종료 시각만 나간다. 관리자 메모·관리자 계정·사유 코드는 싣지 않는다.
            assertThat(error.path("data").properties()).extracting(Map.Entry::getKey)
                    .containsExactly("restrictedUntil");
            assertThat(error.toString()).doesNotContain(INTERNAL_MEMO, admin.loginId(), "ABUSE");
        }
        assertThat(restricted.session.isConnected()).isTrue();
        assertThat(savedCount(textId, imageId)).isZero();

        // 같은 세션에서 계속 받는다(읽기 유지). 다른 회원의 정상 메시지를 표지로 써서 거절된 글이 퍼지지 않았는지 본다.
        String marker = "다른 회원 정상 메시지 " + UUID.randomUUID();
        sendText(other, marker);
        restricted.topic.await(withContent(marker));
        other.topic.await(withContent(marker));
        Thread.sleep(QUIET_MILLIS);
        assertThat(other.topic.any(withContent("제한 중 보낸 글"))).isFalse();
        assertThat(restricted.topic.any(withContent("제한 중 보낸 글"))).isFalse();
        assertThat(other.topic.any(frame -> frame.path("messageType").asText().equals("IMAGE"))).isFalse();
    }

    @Test
    void 제한_중에도_이력_조회와_SYSTEM_수신과_내_메시지_삭제는_되고_수정은_403으로_막힌다() throws Exception {
        Client restricted = connect(restrictedId);
        Client other = connect(otherId);
        String before = "제한 전 내 글 " + UUID.randomUUID();
        sendText(restricted, before);
        other.topic.await(withContent(before));
        Long messageId = jdbcTemplate.queryForObject(
                "SELECT id FROM chat_message WHERE content = ?", Long.class, before);
        restrict();

        HttpResponse<String> history = rest("GET", "/api/v1/studies/" + studyId + "/chat/messages", restrictedId, null);
        assertThat(history.statusCode()).isEqualTo(200);
        assertThat(history.body()).contains(before);

        // 구독 확인용 SYSTEM 탐침과 섞이지 않도록 고유 문구로 확인한다.
        String system = "일정이 변경되었어요 " + UUID.randomUUID();
        chatMessageWriter.saveSystem(studyId, system);
        JsonNode systemFrame = restricted.topic.await(withContent(system));
        assertThat(systemFrame.path("messageType").asText()).isEqualTo("SYSTEM");

        HttpResponse<String> edit = rest("PATCH", "/api/v1/studies/" + studyId + "/chat/messages/" + messageId,
                restrictedId, "{\"content\":\"고친 내용\"}");
        assertThat(edit.statusCode()).isEqualTo(403);
        assertThat(objectMapper.readTree(edit.body()).path("code").asText()).isEqualTo("COMMUNICATION_RESTRICTED");
        assertThat(jdbcTemplate.queryForObject("SELECT content FROM chat_message WHERE id = ?", String.class, messageId))
                .isEqualTo(before);

        HttpResponse<String> delete = rest("DELETE", "/api/v1/studies/" + studyId + "/chat/messages/" + messageId,
                restrictedId, null);
        assertThat(delete.statusCode()).isEqualTo(200);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT deleted_at IS NOT NULL FROM chat_message WHERE id = ?", Boolean.class, messageId)).isTrue();
        other.topic.await(frame -> frame.path("messageId").asLong() == messageId && frame.path("deleted").asBoolean());
    }

    @Test
    void 제한_회원이_구독_토픽으로_직접_SEND해도_저장_전달되지_않는다() throws Exception {
        Client restricted = connect(restrictedId);
        Client other = connect(otherId);
        restrict();

        StompHeaders headers = new StompHeaders();
        headers.setDestination("/sub/studies/" + studyId + "/chat");
        headers.setContentType(org.springframework.util.MimeTypeUtils.APPLICATION_JSON);
        restricted.session.send(headers, objectMapper.writeValueAsBytes(Map.of(
                "messageType", "TEXT", "content", "토픽 직접 발행", "clientMessageId", UUID.randomUUID().toString())));

        String marker = "표지 " + UUID.randomUUID();
        sendText(other, marker);
        other.topic.await(withContent(marker));
        Thread.sleep(QUIET_MILLIS);
        assertThat(other.topic.any(withContent("토픽 직접 발행"))).isFalse();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM chat_message WHERE content = '토픽 직접 발행'", Long.class)).isZero();
    }

    @Test
    void 종료_1초_전에는_거절하고_종료_시각부터는_같은_세션에서_바로_보낼_수_있다() throws Exception {
        Client restricted = connect(restrictedId);
        Client other = connect(otherId);
        MemberSanctionResponse sanction = restrict();

        // 시계를 고정한 뒤에는 이미 연결된 세션으로만 보낸다. SEND는 CONNECT 때의 인증 주체를 쓰고 JWT를 다시 검증하지 않는다.
        clock.pin(sanction.endsAt().minusSeconds(1));
        String rejected = sendText(restricted, "종료 1초 전");
        assertThat(restricted.errors.await(withClientMessageId(rejected)).path("code").asText())
                .isEqualTo("COMMUNICATION_RESTRICTED");

        clock.pin(sanction.endsAt());
        String allowed = "종료 시각 " + UUID.randomUUID();
        sendText(restricted, allowed);
        other.topic.await(withContent(allowed));
        assertThat(savedCount(rejected)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM chat_message WHERE content = ?",
                Long.class, allowed)).isEqualTo(1L);
    }

    @Test
    void 연장은_종료_시각을_늘리고_조기_해제는_재접속_없이_다음_발행부터_적용된다() throws Exception {
        Client restricted = connect(restrictedId);
        Client other = connect(otherId);
        MemberSanctionResponse first = restrict();
        MemberSanctionResponse extension = restrict();
        assertThat(extension.startsAt()).isEqualTo(first.endsAt());

        String duringExtension = sendText(restricted, "연장 후");
        assertThat(instant(restricted.errors.await(withClientMessageId(duringExtension))
                .path("data").path("restrictedUntil"))).isEqualTo(extension.endsAt());

        sanctionService.release(admin, restrictedId, first.sanctionId(), new MemberSanctionReleaseRequest("운영 검토", false));
        sanctionService.release(admin, restrictedId, extension.sanctionId(), new MemberSanctionReleaseRequest("운영 검토", false));

        String afterRelease = "해제 직후 " + UUID.randomUUID();
        sendText(restricted, afterRelease);
        other.topic.await(withContent(afterRelease));
        assertThat(restricted.session.isConnected()).isTrue();
    }

    @Test
    void 토큰을_새로_발급해_다시_연결해도_제한이_그대로_적용된다() throws Exception {
        Client first = connect(restrictedId);
        restrict();
        String beforeReconnect = sendText(first, "재접속 전");
        assertThat(first.errors.await(withClientMessageId(beforeReconnect)).path("code").asText())
                .isEqualTo("COMMUNICATION_RESTRICTED");
        first.session.disconnect();

        Client reconnected = connect(restrictedId);
        Client other = connect(otherId);
        String afterReconnect = sendText(reconnected, "재접속 후");
        assertThat(reconnected.errors.await(withClientMessageId(afterReconnect)).path("code").asText())
                .isEqualTo("COMMUNICATION_RESTRICTED");
        assertThat(savedCount(beforeReconnect, afterReconnect)).isZero();

        String marker = "표지 " + UUID.randomUUID();
        sendText(other, marker);
        reconnected.topic.await(withContent(marker));
        assertThat(reconnected.topic.any(withContent("재접속 후"))).isFalse();
    }

    private MemberSanctionResponse restrict() {
        return sanctionService.impose(admin, restrictedId, new MemberSanctionRequest(
                MemberSanctionType.COMMUNICATION_RESTRICTION, ContentReportReason.ABUSE, null, null, null));
    }

    private Client connect(Long memberId) throws Exception {
        // 매번 새로 발급한 액세스 토큰으로 실제 CONNECT 인증을 거친다(재발급 후 재접속과 같은 경로).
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
        Client client = new Client(session, new Inbox(objectMapper), new Inbox(objectMapper));
        session.subscribe("/sub/studies/" + studyId + "/chat", client.topic);
        session.subscribe("/user/queue/errors", client.errors);
        waitUntilSubscribed(client);
        return client;
    }

    /** SUBSCRIBE는 비동기로 등록되므로 SYSTEM 탐침이 도착할 때까지 반복해 보낸다. */
    private void waitUntilSubscribed(Client client) throws InterruptedException {
        long deadline = System.currentTimeMillis() + TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            String probe = "구독 확인 " + UUID.randomUUID();
            chatMessageWriter.saveSystem(studyId, probe);
            Thread.sleep(100);
            if (client.topic.any(withContent(probe))) {
                return;
            }
        }
        throw new AssertionError("구독 등록을 확인하지 못했습니다.");
    }

    private String sendText(Client client, String content) throws Exception {
        String clientMessageId = UUID.randomUUID().toString();
        send(client, Map.of("messageType", "TEXT", "content", content, "clientMessageId", clientMessageId));
        return clientMessageId;
    }

    private String sendImage(Client client, Long imageFileId) throws Exception {
        String clientMessageId = UUID.randomUUID().toString();
        send(client, Map.of("messageType", "IMAGE", "imageFileId", imageFileId, "clientMessageId", clientMessageId));
        return clientMessageId;
    }

    private void send(Client client, Map<String, Object> body) throws Exception {
        StompHeaders headers = new StompHeaders();
        headers.setDestination("/pub/studies/" + studyId + "/chat/messages");
        headers.setContentType(org.springframework.util.MimeTypeUtils.APPLICATION_JSON);
        client.session.send(headers, objectMapper.writeValueAsBytes(body));
    }

    private long savedCount(String... clientMessageIds) {
        long total = 0;
        for (String id : clientMessageIds) {
            total += jdbcTemplate.queryForObject(
                    "SELECT count(*) FROM chat_message WHERE client_message_id = ?", Long.class, id);
        }
        return total;
    }

    private HttpResponse<String> rest(String method, String path, Long memberId, String json) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + jwtTokenProvider.issue(memberId).accessToken())
                .timeout(Duration.ofMillis(TIMEOUT_MILLIS));
        if (json == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(json));
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private Long insertMember(String key) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES (?, 'hash', ?)
                RETURNING id
                """, Long.class, key + "@example.com", key);
    }

    private static Instant instant(JsonNode node) {
        if (node.isNumber()) {
            return Instant.ofEpochMilli(Math.round(node.asDouble() * 1000));
        }
        return Instant.parse(node.asText());
    }

    private static Predicate<JsonNode> withClientMessageId(String clientMessageId) {
        return frame -> clientMessageId.equals(frame.path("clientMessageId").asText());
    }

    private static Predicate<JsonNode> withContent(String content) {
        return frame -> content.equals(frame.path("content").asText());
    }

    private record Client(StompSession session, Inbox topic, Inbox errors) {
    }

    private static final class Inbox implements StompFrameHandler {

        private final ObjectMapper objectMapper;
        private final List<JsonNode> frames = new CopyOnWriteArrayList<>();

        private Inbox(ObjectMapper objectMapper) {
            this.objectMapper = objectMapper;
        }

        @Override
        public Type getPayloadType(StompHeaders headers) {
            return byte[].class;
        }

        @Override
        public void handleFrame(StompHeaders headers, Object payload) {
            try {
                frames.add(objectMapper.readTree((byte[]) payload));
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        }

        boolean any(Predicate<JsonNode> predicate) {
            return frames.stream().anyMatch(predicate);
        }

        JsonNode await(Predicate<JsonNode> predicate) throws InterruptedException {
            long deadline = System.currentTimeMillis() + TIMEOUT_MILLIS;
            while (System.currentTimeMillis() < deadline) {
                for (JsonNode frame : frames) {
                    if (predicate.test(frame)) {
                        return frame;
                    }
                }
                Thread.sleep(20);
            }
            throw new AssertionError("기대한 프레임을 받지 못했습니다. 받은 프레임: " + frames);
        }
    }
}
