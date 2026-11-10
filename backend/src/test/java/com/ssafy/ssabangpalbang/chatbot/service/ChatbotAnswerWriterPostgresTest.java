package com.ssafy.ssabangpalbang.chatbot.service;

import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiAnswerResponse;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiClient;
import com.ssafy.ssabangpalbang.chatbot.client.ChatbotAiException;
import com.ssafy.ssabangpalbang.chatbot.integration.ChatbotAnswerRequestedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * 답변 저장이 <b>실제로 커밋되는지</b> 검증한다.
 *
 * <p>회귀 방지용이다. 트랜잭션 경계를 워커 자신에게 되돌리면(자기 호출) 프록시를
 * 거치지 않아 변경 감지가 사라지고, 단위 테스트는 통과하는데 DB에는 PENDING이
 * 그대로 남는다. 그 상황을 잡는 유일한 테스트다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class ChatbotAnswerWriterPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test", false
        ).withDockerfile(Path.of("..", "infra", "postgres", "Dockerfile"));
        String imageId = image.get();
        return new PostgreSQLContainer<>(
                DockerImageName.parse(imageId)
                        .asCompatibleSubstituteFor("postgres")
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
        registry.add(
                "spring.datasource.driver-class-name",
                () -> "org.postgresql.Driver"
        );
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.data.redis.port", () -> 6379);
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    @Autowired
    private ChatbotAnswerWriter writer;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private ChatbotAiClient chatbotAiClient;

    /** 장소 검색(카카오)은 외부 호출이라 결과만 정한다. 원장은 append-only라 테스트 정리를 위해 모의로 둔다. */
    @MockitoBean
    private ChatbotPlaceSearchService placeSearchService;

    @MockitoBean
    private com.ssafy.ssabangpalbang.locationledger.service.LocationUsageRecorder locationUsageRecorder;

    private Long conversationId;
    private Long assistantMessageId;
    private Long apartmentId;
    private Long memberId;
    /** 이 단지의 완료 리포트(BE-001 서버 출처 검증이 통과시키는 리포트). */
    private Long reportId;
    private final java.util.List<Long> studyIds = new java.util.ArrayList<>();

    @BeforeEach
    void setUp() {
        cleanup();
        seed();
    }

    @AfterEach
    void tearDown() {
        cleanup();
    }

    private ChatbotAnswerRequestedEvent event() {
        return new ChatbotAnswerRequestedEvent(
                conversationId, assistantMessageId, apartmentId, "테스트 아파트", "교통 어때요?"
        );
    }

    private Map<String, Object> assistantRow() {
        return jdbcTemplate.queryForMap(
                """
                        SELECT status, content, basis_type, basis_label,
                               sources_json::text AS sources_json,
                               fail_reason, completed_at
                        FROM chatbot_message WHERE id = ?
                        """,
                assistantMessageId
        );
    }

    @Test
    void 성공_응답이_DB에_COMPLETED로_커밋된다() {
        when(chatbotAiClient.generateAnswer(any())).thenReturn(
                new ChatbotAiAnswerResponse(
                        "REPORT", "리포트 기반", "옥수역까지 도보 8분입니다.",
                        List.of(new ChatbotAiAnswerResponse.Source(
                                "REPORT", reportId, reportId, "테스트 아파트 임장 리포트",
                                null, null, "2026-07-25T16:00:00+09:00", null
                        )),
                        0.72, false
                )
        );

        writer.generate(event());

        Map<String, Object> row = assistantRow();
        assertThat(row.get("status")).isEqualTo("COMPLETED");
        assertThat(row.get("content")).isEqualTo("옥수역까지 도보 8분입니다.");
        assertThat(row.get("basis_type")).isEqualTo("REPORT");
        assertThat(row.get("basis_label")).isEqualTo("리포트 기반");
        // postgres 가 jsonb 를 정규화해 저장하므로 공백·키 순서가 달라진다.
        assertThat((String) row.get("sources_json"))
                .contains("\"reportId\"")
                .contains(String.valueOf(reportId))
                .contains("\"retrievedAt\"")
                .contains("\"sourceType\"")
                .contains("REPORT");
        assertThat(row.get("completed_at")).isNotNull();
    }

    @Test
    void 내_위치_장소_질문의_검색_결과가_places_json에_jsonb로_왕복되고_사용자_좌표는_없다() {
        when(chatbotAiClient.generateAnswer(any())).thenReturn(
                new ChatbotAiAnswerResponse("WEB", "웹 기반", "근처 편의점 정보입니다.", List.of(), 0.5, false)
        );
        when(placeSearchService.search(any(), org.mockito.ArgumentMatchers.anyDouble(),
                org.mockito.ArgumentMatchers.anyDouble(), any(), org.mockito.ArgumentMatchers.isNull(),
                org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(new com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult(
                        com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult.Status.FOUND,
                        com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult.ReferencePointKind.CURRENT_LOCATION,
                        List.of(new com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchResult.Place(
                                "26338954", "GS25 테스트점", "가정,생활 > 편의점", "서울 성동구 1",
                                37.6001, 127.2001, 237, "http://place.map.kakao.com/26338954"))
                ));

        writer.generate(new ChatbotAnswerRequestedEvent(
                conversationId, assistantMessageId, apartmentId, "테스트 아파트", "근처 편의점 있어?",
                new com.ssafy.ssabangpalbang.chatbot.dto.PlaceSearchOrigin(memberId, 37.5987654, 127.1987654)
        ));

        String places = jdbcTemplate.queryForObject(
                "SELECT places_json::text FROM chatbot_message WHERE id = ?", String.class, assistantMessageId);
        assertThat(places)
                .contains("\"26338954\"")
                .contains("\"CURRENT_LOCATION\"")
                .contains("\"distanceRoundingMeters\": 100")
                .contains("\"distanceMeters\": 200")
                .contains("https://place.map.kakao.com/26338954")
                .doesNotContain("37.5987654", "127.1987654");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT jsonb_typeof(places_json) FROM chatbot_message WHERE id = ?", String.class, assistantMessageId))
                .isEqualTo("object");
        org.mockito.Mockito.verify(locationUsageRecorder).record(memberId,
                com.ssafy.ssabangpalbang.locationledger.domain.LocationUsagePurpose.CHATBOT_LOCATION,
                com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageOutcome.USED, null, null);
    }

    @Test
    void 다른_단지나_미완료_리포트나_취소된_스터디_리포트만_인용하면_근거_없음으로_커밋된다() {
        Long otherApartmentReport = report(otherApartment(), "DONE");
        Long inProgressReport = report(apartmentId, "IN_PROGRESS");
        Long canceledStudyReport = report(apartmentId, "DONE");
        jdbcTemplate.update("UPDATE study SET status = 'CANCELED', canceled_at = now() "
                + "WHERE id = (SELECT study_id FROM report WHERE id = ?)", canceledStudyReport);
        when(chatbotAiClient.generateAnswer(any())).thenReturn(
                new ChatbotAiAnswerResponse(
                        "REPORT", "리포트 기반", "옥수역까지 도보 8분입니다.",
                        List.of(
                                new ChatbotAiAnswerResponse.Source("REPORT", otherApartmentReport,
                                        otherApartmentReport, "다른 단지 리포트", null, null, null, null),
                                new ChatbotAiAnswerResponse.Source("REPORT", inProgressReport,
                                        inProgressReport, "미완료 리포트", null, null, null, null),
                                new ChatbotAiAnswerResponse.Source("REPORT", canceledStudyReport,
                                        canceledStudyReport, "취소된 스터디 리포트", null, null, null, null)
                        ),
                        0.72, false
                )
        );

        writer.generate(event());

        Map<String, Object> row = assistantRow();
        assertThat(row.get("status")).isEqualTo("COMPLETED");
        assertThat(row.get("basis_type")).isEqualTo("NONE");
        assertThat(row.get("basis_label")).isNull();
        assertThat((String) row.get("sources_json")).isEqualTo("[]");
    }

    @Test
    void AI_실패가_DB에_FAILED로_커밋된다() {
        when(chatbotAiClient.generateAnswer(any()))
                .thenThrow(new ChatbotAiException("AI 서비스에 연결하지 못했습니다."));

        writer.generate(event());

        Map<String, Object> row = assistantRow();
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat((String) row.get("fail_reason")).isNotBlank();
        assertThat(row.get("completed_at")).isNotNull();
    }

    @Test
    void markFailed도_DB에_커밋된다() {
        writer.markFailed(assistantMessageId);

        assertThat(assistantRow().get("status")).isEqualTo("FAILED");
    }

    @Test
    void 완료_후_대화의_lastMessageAt이_커밋된다() {
        when(chatbotAiClient.generateAnswer(any())).thenReturn(
                new ChatbotAiAnswerResponse(
                        "WEB", "웹 기반", "공개 자료 기준입니다.",
                        List.of(), null, false
                )
        );

        writer.generate(event());

        Object lastMessageAt = jdbcTemplate.queryForObject(
                "SELECT last_message_at FROM chatbot_conversation WHERE id = ?",
                Object.class,
                conversationId
        );
        assertThat(lastMessageAt).isNotNull();
    }

    private void seed() {
        String suffix = UUID.randomUUID().toString()
                .replace("-", "").substring(0, 12);
        memberId = jdbcTemplate.queryForObject(
                """
                        INSERT INTO member
                            (email, password_hash, nickname, status)
                        VALUES (?, 'hash', ?, 'ACTIVE')
                        RETURNING id
                        """,
                Long.class,
                "writer-" + suffix + "@example.com",
                "작성자" + suffix
        );
        apartmentId = jdbcTemplate.queryForObject(
                """
                        INSERT INTO apartment
                            (complex_code, name, longitude, latitude)
                        VALUES (?, '테스트 아파트', 127.0, 37.0)
                        RETURNING id
                        """,
                Long.class,
                "W-" + suffix
        );
        conversationId = jdbcTemplate.queryForObject(
                """
                        INSERT INTO chatbot_conversation (member_id, apartment_id)
                        VALUES (?, ?) RETURNING id
                        """,
                Long.class,
                memberId,
                apartmentId
        );
        assistantMessageId = jdbcTemplate.queryForObject(
                """
                        INSERT INTO chatbot_message (conversation_id, role, status)
                        VALUES (?, 'ASSISTANT', 'PENDING') RETURNING id
                        """,
                Long.class,
                conversationId
        );
        reportId = report(apartmentId, "DONE");
    }

    /** 그 단지의 스터디·종료 세션·리포트를 만든다. 리포트 ID를 돌려준다. */
    private Long report(Long targetApartmentId, String status) {
        Long studyId = jdbcTemplate.queryForObject(
                "INSERT INTO study (apartment_id, leader_id, goal, capacity) VALUES (?, ?, '목표', 4) RETURNING id",
                Long.class, targetApartmentId, memberId
        );
        studyIds.add(studyId);
        Long sessionId = jdbcTemplate.queryForObject(
                "INSERT INTO field_session (study_id, status) VALUES (?, 'ENDED') RETURNING id", Long.class, studyId
        );
        return jdbcTemplate.queryForObject(
                "INSERT INTO report (study_id, apartment_id, field_session_id, status) VALUES (?, ?, ?, ?) RETURNING id",
                Long.class, studyId, targetApartmentId, sessionId, status
        );
    }

    private Long otherApartment() {
        return jdbcTemplate.queryForObject(
                """
                        INSERT INTO apartment (complex_code, name, longitude, latitude)
                        VALUES (?, '다른 아파트', 127.1, 37.1) RETURNING id
                        """,
                Long.class,
                "W-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12)
        );
    }

    private void cleanup() {
        for (Long studyId : studyIds) {
            jdbcTemplate.update("DELETE FROM report WHERE study_id = ?", studyId);
            jdbcTemplate.update("DELETE FROM field_session WHERE study_id = ?", studyId);
            jdbcTemplate.update("DELETE FROM study WHERE id = ?", studyId);
        }
        studyIds.clear();
        jdbcTemplate.update(
                "DELETE FROM chatbot_message WHERE conversation_id IN "
                        + "(SELECT id FROM chatbot_conversation)"
        );
        jdbcTemplate.update("DELETE FROM chatbot_conversation");
        jdbcTemplate.update(
                "DELETE FROM apartment WHERE complex_code LIKE 'W-%'"
        );
        jdbcTemplate.update(
                "DELETE FROM member WHERE email LIKE 'writer-%@example.com'"
        );
    }
}
