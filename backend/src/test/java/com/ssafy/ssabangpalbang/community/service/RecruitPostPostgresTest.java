package com.ssafy.ssabangpalbang.community.service;

import com.ssafy.ssabangpalbang.community.domain.BoardType;
import com.ssafy.ssabangpalbang.community.dto.request.PostCreateRequest;
import com.ssafy.ssabangpalbang.community.dto.request.PostListCondition;
import com.ssafy.ssabangpalbang.community.dto.request.PostUpdateRequest;
import com.ssafy.ssabangpalbang.community.dto.response.PostDetailResponse;
import com.ssafy.ssabangpalbang.community.dto.response.PostListItemResponse;
import com.ssafy.ssabangpalbang.community.dto.response.PostRecruitStudyResponse;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * S15P31F104-249(MENTOR-06) 스터디 모집글을 실제 PostgreSQL(Flyway 전체)에서 검증한다: 스터디장만 등록, 스터디당 하나,
 * 지역·단지·모집 상태 필터, 마감·취소가 글에 바로 반영되는지, 전체 목록에 섞이지 않는지, V115 제약.
 */
@Tag("postgres")
@SpringBootTest(properties = {
        "spring.kafka.listener.auto-startup=false",
        "management.health.redis.enabled=false"
})
@ActiveProfiles("test")
@Testcontainers
class RecruitPostPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = buildContainer();

    private static PostgreSQLContainer<?> buildContainer() {
        ImageFromDockerfile image = new ImageFromDockerfile(
                "ssabangpalbang-postgres-test",
                false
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

    @Autowired JdbcTemplate jdbc;
    @Autowired PostCommandService postCommandService;
    @Autowired PostQueryService postQueryService;

    private long leader;
    private long viewer;
    private long seongdongApartment;
    private long gangnamApartment;
    private long seongdongStudy;

    @BeforeEach
    void setUp() {
        for (String table : List.of(
                "ugc_rules_agreement", "content_report", "post_comment", "post_attachment", "post",
                "schedule", "study_application", "study_member", "study"
        )) {
            jdbc.update("DELETE FROM " + table);
        }
        leader = member();
        viewer = member();
        seongdongApartment = apartment("11200");
        gangnamApartment = apartment("11680");
        seongdongStudy = study(seongdongApartment, leader);
    }

    @Test
    void 스터디장이_올린_모집글은_스터디의_단지와_요약을_달고_나온다() {
        jdbc.update(
                "INSERT INTO schedule (study_id, start_at) VALUES (?, now() + INTERVAL '3 days')",
                seongdongStudy
        );

        // 요청의 apartmentId(강남)는 무시되고 스터디의 단지(성동)가 붙는다.
        long postId = postCommandService.create(leader, new PostCreateRequest(
                "RECRUIT", "성동 임장 같이 가요", "주말 오전 임장", gangnamApartment, seongdongStudy, List.of()
        )).postId();

        PostListItemResponse item = recruitList(null, null, null, null).get(0);
        assertThat(item.postId()).isEqualTo(postId);
        assertThat(item.boardType()).isEqualTo(BoardType.RECRUIT);
        assertThat(item.apartment().apartmentId()).isEqualTo(seongdongApartment);
        PostRecruitStudyResponse study = item.study();
        assertThat(study.studyId()).isEqualTo(seongdongStudy);
        assertThat(study.status()).isEqualTo("RECRUITING");
        assertThat(study.capacity()).isEqualTo(5);
        assertThat(study.currentMemberCount()).isEqualTo(1);
        assertThat(study.scheduleStartAt()).isNotNull();
        assertThat(study.recruiting()).isTrue();

        PostDetailResponse detail = postQueryService.getDetail(viewer, postId);
        assertThat(detail.study().studyId()).isEqualTo(seongdongStudy);
    }

    @Test
    void 스터디장이_아니거나_모집_중이_아니거나_이미_글이_있으면_올릴_수_없다() {
        assertRejected(viewer, seongdongStudy, ErrorCode.POST_RECRUIT_FORBIDDEN);
        assertRejected(leader, null, ErrorCode.INVALID_INPUT_VALUE);
        assertRejected(leader, 999_999L, ErrorCode.STUDY_NOT_FOUND);

        long closedStudy = study(gangnamApartment, leader);
        jdbc.update("UPDATE study SET status = 'CLOSED' WHERE id = ?", closedStudy);
        assertRejected(leader, closedStudy, ErrorCode.POST_RECRUIT_STUDY_NOT_RECRUITING);

        long postId = createRecruit(seongdongStudy);
        assertRejected(leader, seongdongStudy, ErrorCode.POST_RECRUIT_ALREADY_EXISTS);

        // 글을 내리면(종료) 같은 스터디로 다시 올릴 수 있다.
        postCommandService.delete(leader, postId);
        createRecruit(seongdongStudy);

        // 일반 글에는 studyId를 붙일 수 없다.
        assertThatThrownBy(() -> postCommandService.create(leader, new PostCreateRequest(
                "FREE", "제목", "본문", null, seongdongStudy, List.of()
        ))).extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    void 지역과_단지로_걸러_볼_수_있다() {
        long seongdongPost = createRecruit(seongdongStudy);
        long gangnamPost = createRecruit(study(gangnamApartment, leader));

        assertThat(ids(recruitList("11", null, null, null))).containsExactly(gangnamPost, seongdongPost);
        assertThat(ids(recruitList("11", "11200", null, null))).containsExactly(seongdongPost);
        assertThat(ids(recruitList(null, "11680", null, null))).containsExactly(gangnamPost);
        assertThat(ids(recruitList(null, null, gangnamApartment, null))).containsExactly(gangnamPost);
        assertThat(recruitList("26", null, null, null)).isEmpty();

        assertThatThrownBy(() -> recruitList("11", "26110", null, null))
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
        assertThatThrownBy(() -> recruitList(null, null, null, "CLOSED"))
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    void 모집_마감과_취소가_글을_고치지_않아도_바로_반영된다() {
        long postId = createRecruit(seongdongStudy);

        jdbc.update("UPDATE study SET status = 'CLOSED' WHERE id = ?", seongdongStudy);
        assertThat(recruitList(null, null, null, null)).isEmpty();
        PostListItemResponse closed = recruitList(null, null, null, "ALL").get(0);
        assertThat(closed.postId()).isEqualTo(postId);
        assertThat(closed.study().recruiting()).isFalse();

        jdbc.update("UPDATE study SET status = 'RECRUITING' WHERE id = ?", seongdongStudy);
        assertThat(ids(recruitList(null, null, null, null))).containsExactly(postId);

        // 스터디장이 탈퇴 유예에 들어가면 신청이 막히므로 기본 목록에서 빠진다.
        jdbc.update("UPDATE member SET status = 'WITHDRAWN' WHERE id = ?", leader);
        assertThat(recruitList(null, null, null, null)).isEmpty();
        jdbc.update("UPDATE member SET status = 'ACTIVE' WHERE id = ?", leader);

        jdbc.update(
                "UPDATE study SET status = 'CANCELED', canceled_at = now() WHERE id = ?",
                seongdongStudy
        );
        assertThat(recruitList(null, null, null, "ALL")).isEmpty();
        assertThat(postQueryService.getDetail(viewer, postId).study().recruiting()).isFalse();
    }

    @Test
    void 전체_목록에는_모집글이_섞이지_않는다() {
        createRecruit(seongdongStudy);
        long freePost = postCommandService.create(leader, new PostCreateRequest(
                "FREE", "자유글", "본문", null, List.of()
        )).postId();

        List<PostListItemResponse> all = postQueryService.getPosts(
                viewer, new PostListCondition(null, null, null, null, 20)
        ).content();

        assertThat(ids(all)).containsExactly(freePost);
        assertThat(all.get(0).study()).isNull();
    }

    @Test
    void 모집글은_게시판과_단지를_바꿀_수_없고_제목과_본문만_고친다() {
        long postId = createRecruit(seongdongStudy);

        PostUpdateRequest toFree = new PostUpdateRequest();
        toFree.setBoardType("FREE");
        assertThatThrownBy(() -> postCommandService.update(leader, postId, toFree))
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);

        PostUpdateRequest moveApartment = new PostUpdateRequest();
        moveApartment.setApartmentId(gangnamApartment);
        assertThatThrownBy(() -> postCommandService.update(leader, postId, moveApartment))
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);

        long freePost = postCommandService.create(leader, new PostCreateRequest(
                "FREE", "자유글", "본문", null, List.of()
        )).postId();
        PostUpdateRequest toRecruit = new PostUpdateRequest();
        toRecruit.setBoardType("RECRUIT");
        assertThatThrownBy(() -> postCommandService.update(leader, freePost, toRecruit))
                .extracting("errorCode").isEqualTo(ErrorCode.INVALID_INPUT_VALUE);

        PostUpdateRequest retitle = new PostUpdateRequest();
        retitle.setTitle("제목 바꿈");
        assertThat(postCommandService.update(leader, postId, retitle).title()).isEqualTo("제목 바꿈");
    }

    @Test
    void V115_제약이_모집글과_스터디_연결을_지킨다() {
        // 게시판 CHECK는 넓히지 않았다(CD 가드는 DROP CONSTRAINT를 받지 않음). 모집글은 FREE로 저장한다.
        long postId = createRecruit(seongdongStudy);
        assertThat(jdbc.queryForObject("SELECT board_type FROM post WHERE id = ?", String.class, postId))
                .isEqualTo("FREE");

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO post (board_type, author_id, title, content) VALUES ('RECRUIT', ?, '제목', '본문')",
                leader
        )).hasMessageContaining("ck_post_board_type");
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO post (board_type, author_id, title, content, study_id) VALUES ('INFORMATION', ?, '제목', '본문', ?)",
                leader, study(gangnamApartment, leader)
        )).hasMessageContaining("ck_post_recruit_study");
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO post (board_type, author_id, title, content, study_id) VALUES ('FREE', ?, '제목', '본문', ?)",
                leader, seongdongStudy
        )).hasMessageContaining("uq_post_recruit_study");
    }

    @Test
    void 자유게시판과_인기글에는_모집글이_섞이지_않는다() {
        createRecruit(seongdongStudy);
        long freePost = postCommandService.create(leader, new PostCreateRequest(
                "FREE", "자유글", "본문", null, List.of()
        )).postId();

        List<PostListItemResponse> free = postQueryService.getPosts(
                viewer, new PostListCondition("FREE", null, null, null, 20)
        ).content();
        assertThat(ids(free)).containsExactly(freePost);
        assertThat(free.get(0).boardType()).isEqualTo(BoardType.FREE);

        // 수정 응답도 상세처럼 RECRUIT로 보인다(저장값 FREE가 새지 않는다).
        long recruitPost = recruitList(null, null, null, null).get(0).postId();
        PostUpdateRequest retitle = new PostUpdateRequest();
        retitle.setTitle("제목 바꿈");
        assertThat(postCommandService.update(leader, recruitPost, retitle).boardType()).isEqualTo("RECRUIT");
    }

    private void assertRejected(long memberId, Long studyId, ErrorCode expected) {
        assertThatThrownBy(() -> postCommandService.create(memberId, new PostCreateRequest(
                "RECRUIT", "모집", "본문", null, studyId, List.of()
        ))).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(expected);
    }

    private long createRecruit(long studyId) {
        return postCommandService.create(leader, new PostCreateRequest(
                "RECRUIT", "모집", "본문", null, studyId, List.of()
        )).postId();
    }

    private List<PostListItemResponse> recruitList(
            String cityCode, String districtCode, Long apartmentId, String recruitmentStatus
    ) {
        return postQueryService.getPosts(viewer, new PostListCondition(
                "RECRUIT", null, null, null, cityCode, districtCode, apartmentId, recruitmentStatus, 20
        )).content();
    }

    private List<Long> ids(List<PostListItemResponse> items) {
        return items.stream().map(PostListItemResponse::postId).toList();
    }

    private long member() {
        long id = jdbc.queryForObject("""
                INSERT INTO member (email, password_hash, nickname)
                VALUES (?, 'hash', ?)
                RETURNING id
                """, Long.class, UUID.randomUUID() + "@example.com", "m" + UUID.randomUUID().toString().substring(0, 8));
        jdbc.update(
                "INSERT INTO ugc_rules_agreement (member_id, rules_version) VALUES (?, ?)",
                id, UgcRulesAgreementService.CURRENT_VERSION
        );
        return id;
    }

    private long apartment(String districtCode) {
        return jdbc.queryForObject("""
                INSERT INTO apartment (complex_code, name, district_code, district_name, longitude, latitude)
                VALUES (?, '단지', ?, '구', 127.0, 37.5) RETURNING id
                """, Long.class, "M06-" + UUID.randomUUID(), districtCode);
    }

    private long study(long apartmentId, long leaderId) {
        long studyId = jdbc.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'goal', 5, 'mentor06', 'RECRUITING') RETURNING id
                """, Long.class, apartmentId, leaderId);
        jdbc.update(
                "INSERT INTO study_member (study_id, member_id, role) VALUES (?, ?, 'LEADER')",
                studyId, leaderId
        );
        return studyId;
    }
}
