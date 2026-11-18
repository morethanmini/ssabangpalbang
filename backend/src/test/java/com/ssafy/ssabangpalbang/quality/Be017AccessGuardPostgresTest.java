package com.ssafy.ssabangpalbang.quality;

import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.auth.token.RefreshTokenStore;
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
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * BE-017 core 인수 조건 "타인 ID/직접 API·삭제 요청 우회가 차단된다"를 실제 필터·서비스·DB로 확인한다.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class Be017AccessGuardPostgresTest {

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

    @MockitoBean RefreshTokenStore refreshTokenStore;
    @MockitoBean StringRedisTemplate stringRedisTemplate;

    private Long ownerId;
    private Long otherId;
    private Long postId;
    private Long commentId;

    @BeforeEach
    void setUp() {
        jdbcTemplate.update("DELETE FROM member_withdrawal");
        jdbcTemplate.update("DELETE FROM post_comment");
        jdbcTemplate.update("DELETE FROM post");
        jdbcTemplate.update("DELETE FROM member");

        ownerId = insertMember("owner@be017.test", "글주인", "ACTIVE");
        otherId = insertMember("other@be017.test", "다른회원", "ACTIVE");
        postId = jdbcTemplate.queryForObject("""
                INSERT INTO post (board_type, author_id, title, content)
                VALUES ('FREE', ?, '주인 글', '본문')
                RETURNING id
                """, Long.class, ownerId);
        commentId = jdbcTemplate.queryForObject("""
                INSERT INTO post_comment (post_id, author_id, content)
                VALUES (?, ?, '주인 댓글')
                RETURNING id
                """, Long.class, postId, ownerId);
    }

    @Test
    void 탈퇴한_회원의_아직_유효한_Access_Token은_403이다() throws Exception {
        String token = accessToken(ownerId);
        mockMvc.perform(get("/api/v1/members/me").header("Authorization", token))
                .andExpect(status().isOk());

        jdbcTemplate.update(
                "UPDATE member SET status = 'WITHDRAWN', deleted_at = now() WHERE id = ?",
                ownerId
        );

        mockMvc.perform(get("/api/v1/members/me").header("Authorization", token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_MEMBER_WITHDRAWN"));
        mockMvc.perform(delete("/api/v1/posts/{postId}", postId)
                        .header("Authorization", token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_MEMBER_WITHDRAWN"));
    }

    @Test
    void 남의_게시글과_댓글은_ID를_알아도_수정_삭제할_수_없다() throws Exception {
        String token = accessToken(otherId);

        mockMvc.perform(patch("/api/v1/posts/{postId}", postId)
                        .header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"가로채기\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("POST_UPDATE_FORBIDDEN"));
        mockMvc.perform(delete("/api/v1/posts/{postId}", postId)
                        .header("Authorization", token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("POST_DELETE_FORBIDDEN"));
        mockMvc.perform(delete("/api/v1/comments/{commentId}", commentId)
                        .header("Authorization", token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMENT_DELETE_FORBIDDEN"));
    }

    @Test
    void 남의_Refresh_Token으로는_회원_탈퇴를_요청할_수_없다() throws Exception {
        String ownerRefreshToken = jwtTokenProvider.issue(ownerId).refreshToken();

        mockMvc.perform(delete("/api/v1/members/me")
                        .header("Authorization", accessToken(otherId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken":"%s","confirmationText":"회원탈퇴"}
                                """.formatted(ownerRefreshToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_REFRESH_TOKEN_INVALID"));
        mockMvc.perform(get("/api/v1/members/me")
                        .header("Authorization", accessToken(ownerId)))
                .andExpect(status().isOk());
    }

    private String accessToken(Long memberId) {
        return "Bearer " + jwtTokenProvider.issue(memberId).accessToken();
    }

    private Long insertMember(String email, String nickname, String status) {
        return jdbcTemplate.queryForObject("""
                INSERT INTO member (email, password_hash, nickname, status)
                VALUES (?, 'hash', ?, ?)
                RETURNING id
                """, Long.class, email, nickname, status);
    }
}
