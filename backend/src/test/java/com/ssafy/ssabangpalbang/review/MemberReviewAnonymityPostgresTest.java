package com.ssafy.ssabangpalbang.review;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
import com.ssafy.ssabangpalbang.moderation.service.ContentReportRateLimiter;
import com.ssafy.ssabangpalbang.moderation.service.MemberBlockService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * BE-036 익명 평가 역추적 불가 회귀. 작성자 A가 피평가자 B에게 평가를 쓰고 제3자 C가 신고한 뒤,
 * B·C·D가 앱 API를 불러도 응답에 작성자 키와 A의 회원 ID가 나오지 않는지 실제 필터·서비스·DB로 확인한다.
 *
 * <p>픽스처 회원 ID는 다른 숫자와 겹치지 않게 9000x로 잡는다. 스터디 멤버 목록은 같은 스터디 멤버를
 * 보여 주는 기능이라 A가 멤버로 나오는 것이 정상이므로, 그 응답은 작성자 키와 항목 모양만 본다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class MemberReviewAnonymityPostgresTest {

    private static final long AUTHOR = 90001L;
    private static final long REVIEWEE = 90002L;
    private static final long REPORTER = 90003L;
    private static final long THIRD = 90004L;
    private static final long LEADER = 90005L;
    private static final Pattern AUTHOR_ID = Pattern.compile("(?<!\\d)" + AUTHOR + "(?!\\d)");
    private static final String AUTHOR_NICKNAME = "작성자";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test",
                false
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
        registry.add(
                "spring.kafka.bootstrap-servers",
                () -> "127.0.0.1:9092"
        );
    }

    @Autowired MockMvc mockMvc;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired JwtTokenProvider jwtTokenProvider;
    @Autowired MemberBlockService memberBlockService;

    @MockitoBean RefreshTokenStore refreshTokenStore;
    @MockitoBean StringRedisTemplate stringRedisTemplate;
    @MockitoBean ContentReportRateLimiter contentReportRateLimiter;

    private Long studyId;

    @BeforeEach
    void setUp() {
        when(contentReportRateLimiter.tryAcquire(any())).thenReturn(true);
        for (String table : List.of(
                "content_report", "member_block", "ugc_rules_agreement", "member_review_tag",
                "member_review", "study_member", "study", "apartment", "member"
        )) {
            jdbcTemplate.update("DELETE FROM " + table);
        }
        insertMember(AUTHOR, AUTHOR_NICKNAME);
        insertMember(REVIEWEE, "피평가자");
        insertMember(REPORTER, "신고자");
        insertMember(THIRD, "제삼자");
        insertMember(LEADER, "스터디장");
        Long apartmentId = jdbcTemplate.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES ('BE036', '익명 평가 아파트', 127.0, 37.5)
                RETURNING id
                """, Long.class);
        studyId = jdbcTemplate.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, title, goal, capacity, status)
                VALUES (?, ?, '익명 평가 스터디', '평가 검증', 4, 'COMPLETED')
                RETURNING id
                """, Long.class, apartmentId, LEADER);
        insertStudyMember(LEADER, "LEADER");
        insertStudyMember(AUTHOR, "MEMBER");
        insertStudyMember(REVIEWEE, "MEMBER");
        jdbcTemplate.update("""
                INSERT INTO ugc_rules_agreement (member_id, rules_version)
                VALUES (?, 1)
                """, AUTHOR);
    }

    @Test
    void 신고자_피평가자_제3자의_어떤_응답에도_작성자가_나오지_않는다() throws Exception {
        JsonNode created = call(AUTHOR, post("/api/v1/studies/{studyId}/members/{memberId}/reviews",
                studyId, REVIEWEE)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tags\":[\"PUNCTUAL\",\"SHARES_INFO\"],\"liked\":true,\"content\":\"본문\"}"));
        long reviewId = created.path("data").path("reviewId").asLong();
        assertThat(created.path("code").asText()).isEqualTo("MEMBER_REVIEW_CREATE_SUCCESS");
        assertNoReviewerKey(created.toString());

        String reportBody = "{\"targetType\":\"MEMBER_REVIEW\",\"targetId\":" + reviewId
                + ",\"reason\":\"ABUSE\"}";
        Map<String, String> responses = new LinkedHashMap<>();
        for (long viewer : List.of(REPORTER, REVIEWEE, THIRD)) {
            JsonNode report = call(viewer, post("/api/v1/content-reports")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(reportBody));
            assertThat(report.path("data").path("targetType").asText()).isEqualTo("MEMBER_REVIEW");
            long reportId = report.path("data").path("reportId").asLong();
            responses.put(viewer + " 신고 접수", report.toString());
            responses.put(viewer + " 내 신고 조회",
                    call(viewer, get("/api/v1/content-reports/{reportId}", reportId)).toString());
            responses.put(viewer + " 평가 목록",
                    call(viewer, get("/api/v1/members/{memberId}/reviews", REVIEWEE)).toString());
            responses.put(viewer + " 내 프로필", call(viewer, get("/api/v1/members/me")).toString());
            responses.put(viewer + " 공개 프로필",
                    call(viewer, get("/api/v1/members/{memberId}", REVIEWEE)).toString());
            responses.put(viewer + " 내 스터디", call(viewer, get("/api/v1/members/me/studies")).toString());
        }

        assertThat(responses).hasSize(18);
        responses.forEach((name, body) -> {
            assertNoReviewerKey(body);
            assertThat(AUTHOR_ID.matcher(body).find())
                    .as("%s 응답에 작성자 ID가 있다: %s", name, body)
                    .isFalse();
            assertThat(body)
                    .as("%s 응답에 작성자 닉네임이 있다", name)
                    .doesNotContain(AUTHOR_NICKNAME);
        });
        // 목록 항목에는 평가의 스터디도 없다.
        assertThat(responses.get(REPORTER + " 평가 목록")).doesNotContain("\"studyId\"");
        // 피평가자 본인·제3자·신고자가 받는 목록과 요약은 같다(보는 사람에 따라 갈리지 않는다).
        JsonNode reviewerView = JSON.readTree(responses.get(REVIEWEE + " 평가 목록")).path("data");
        assertThat(JSON.readTree(responses.get(THIRD + " 평가 목록")).path("data")).isEqualTo(reviewerView);
        assertThat(JSON.readTree(responses.get(REPORTER + " 평가 목록")).path("data")).isEqualTo(reviewerView);
        // 프로필 요약은 목록 요약과 같다.
        JsonNode summary = reviewerView.path("summary");
        assertThat(JSON.readTree(responses.get(REVIEWEE + " 내 프로필")).path("data").path("reviewSummary"))
                .isEqualTo(summary);
        assertThat(JSON.readTree(responses.get(THIRD + " 공개 프로필")).path("data").path("reviewSummary"))
                .isEqualTo(summary);
        // 피신고자는 관리자 경로에서만 보이는 DB 연결로 남는다.
        assertThat(jdbcTemplate.queryForList(
                "SELECT DISTINCT target_owner_id FROM content_report", Long.class
        )).containsExactly(AUTHOR);

        // 스터디 멤버 목록: 같은 스터디 멤버라 A는 멤버로 보이지만 작성자 키는 없고 항목 모양이 모두 같다.
        JsonNode members = call(REVIEWEE, get("/api/v1/studies/{studyId}/members", studyId));
        assertNoReviewerKey(members.toString());
        Set<List<String>> shapes = new HashSet<>();
        for (JsonNode member : members.path("data").path("members")) {
            List<String> keys = new ArrayList<>();
            member.fieldNames().forEachRemaining(keys::add);
            shapes.add(keys);
            assertThat(member.path("reviewedByMe").asBoolean())
                    .as("피평가자는 아무도 평가하지 않았다")
                    .isFalse();
        }
        assertThat(members.path("data").path("members")).hasSize(3);
        assertThat(shapes).hasSize(1);
    }

    @Test
    void 차단해도_평가_목록과_요약은_바뀌지_않는다() throws Exception {
        insertReview(AUTHOR, REVIEWEE, true, "본문", "PUNCTUAL");
        insertReview(LEADER, REVIEWEE, false, null, "SHARES_INFO");
        JsonNode revieweeBefore = reviews(REVIEWEE);
        JsonNode thirdBefore = reviews(THIRD);
        assertThat(revieweeBefore.path("content")).hasSize(2);

        memberBlockService.block(REVIEWEE, AUTHOR);

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM member_block WHERE blocker_id = ? AND blocked_id = ?",
                Integer.class, REVIEWEE, AUTHOR
        )).isOne();
        JsonNode revieweeAfter = reviews(REVIEWEE);
        JsonNode thirdAfter = reviews(THIRD);
        assertThat(revieweeAfter.path("content")).hasSize(2);
        assertThat(revieweeAfter.path("summary")).isEqualTo(revieweeBefore.path("summary"));
        assertThat(revieweeAfter).isEqualTo(revieweeBefore);
        assertThat(thirdAfter).isEqualTo(thirdBefore);
    }

    @Test
    void 숨긴_평가를_쓴_대상은_남은_평가_인원에서_빠지고_멤버_목록에는_평가함으로_남는다() throws Exception {
        Long reviewId = insertReview(AUTHOR, REVIEWEE, true, null, "PUNCTUAL");
        jdbcTemplate.update("UPDATE member_review SET status = 'HIDDEN' WHERE id = ?", reviewId);

        JsonNode myStudies = call(AUTHOR, get("/api/v1/members/me/studies"));
        JsonNode study = null;
        for (JsonNode item : myStudies.path("data").path("content")) {
            if (item.path("studyId").asLong() == studyId) {
                study = item;
            }
        }
        assertThat(study).as("작성자의 내 스터디 목록에 스터디가 있다: %s", myStudies).isNotNull();
        // 남은 평가 대상은 스터디장 1명. 숨긴 평가를 쓴 피평가자는 빠진다.
        assertThat(study.path("pendingReviewCount").asLong()).isEqualTo(1L);

        JsonNode members = call(AUTHOR, get("/api/v1/studies/{studyId}/members", studyId));
        Map<Long, Boolean> reviewedByMe = new LinkedHashMap<>();
        members.path("data").path("members").forEach(member -> reviewedByMe.put(
                member.path("memberId").asLong(),
                member.path("reviewedByMe").asBoolean()
        ));
        assertThat(reviewedByMe)
                .containsEntry(REVIEWEE, true)
                .containsEntry(LEADER, false);
        // 숨긴 평가가 있어도 다시 쓸 수 없다.
        JsonNode again = callRaw(AUTHOR, post("/api/v1/studies/{studyId}/members/{memberId}/reviews",
                studyId, REVIEWEE)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tags\":[\"PUNCTUAL\"],\"liked\":true}"), 409);
        assertThat(again.path("code").asText()).isEqualTo("MEMBER_REVIEW_ALREADY_EXISTS");
        // 공개 목록·요약에서는 빠진다.
        JsonNode list = reviews(THIRD);
        assertThat(list.path("content")).isEmpty();
        assertThat(list.path("summary").path("reviewCount").asLong()).isZero();
    }

    private JsonNode reviews(long viewer) throws Exception {
        return call(viewer, get("/api/v1/members/{memberId}/reviews", REVIEWEE)).path("data");
    }

    /** 2xx이고 success=true인 응답 본문. */
    private JsonNode call(long memberId, MockHttpServletRequestBuilder request) throws Exception {
        MockHttpServletResponse response = perform(memberId, request);
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(response.getStatus()).as("요청 실패: %s", body).isBetween(200, 299);
        JsonNode json = JSON.readTree(body);
        assertThat(json.path("success").asBoolean()).as("요청 실패: %s", body).isTrue();
        return json;
    }

    private JsonNode callRaw(long memberId, MockHttpServletRequestBuilder request, int expectedStatus)
            throws Exception {
        MockHttpServletResponse response = perform(memberId, request);
        assertThat(response.getStatus()).isEqualTo(expectedStatus);
        return JSON.readTree(response.getContentAsString(StandardCharsets.UTF_8));
    }

    private MockHttpServletResponse perform(long memberId, MockHttpServletRequestBuilder request)
            throws Exception {
        return mockMvc.perform(request.header("Authorization", accessToken(memberId)))
                .andReturn()
                .getResponse();
    }

    private static void assertNoReviewerKey(String body) {
        assertThat(body)
                .doesNotContain("\"reviewerId\"")
                .doesNotContain("\"reviewerNickname\"")
                .doesNotContain("\"reviewerProfileImageUrl\"")
                .doesNotContain("\"targetOwnerId\"")
                .doesNotContain("\"snapshot\"");
    }

    private String accessToken(long memberId) {
        return "Bearer " + jwtTokenProvider.issue(memberId).accessToken();
    }

    private void insertMember(long id, String nickname) {
        jdbcTemplate.update("""
                INSERT INTO member (id, email, password_hash, nickname)
                VALUES (?, ?, 'hash', ?)
                """, id, "member" + id + "@be036.test", nickname);
    }

    private void insertStudyMember(long memberId, String role) {
        jdbcTemplate.update("""
                INSERT INTO study_member (study_id, member_id, role, status)
                VALUES (?, ?, ?, 'ACTIVE')
                """, studyId, memberId, role);
    }

    private Long insertReview(long reviewer, long reviewee, boolean liked, String content, String tagCode) {
        Long reviewId = jdbcTemplate.queryForObject("""
                INSERT INTO member_review (study_id, reviewer_id, reviewee_id, liked, content)
                VALUES (?, ?, ?, ?, ?)
                RETURNING id
                """, Long.class, studyId, reviewer, reviewee, liked, content);
        jdbcTemplate.update(
                "INSERT INTO member_review_tag (review_id, tag_code) VALUES (?, ?)",
                reviewId,
                tagCode
        );
        return reviewId;
    }
}
