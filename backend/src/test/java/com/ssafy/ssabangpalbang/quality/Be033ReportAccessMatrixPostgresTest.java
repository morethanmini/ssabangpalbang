package com.ssafy.ssabangpalbang.quality;

import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.SttAudioDeletionPort;
import com.ssafy.ssabangpalbang.fieldvisit.stt.integration.SttDispatchPort;
import com.ssafy.ssabangpalbang.media.service.GatewayMediaAccessUrlProvider;
import com.ssafy.ssabangpalbang.media.service.MediaAccessUrl;
import io.restassured.RestAssured;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;

/**
 * BE-033(S15P31F104-146) 리포트 열람 권한표를 실제 HTTP·인증 필터·PostgreSQL로 확인한다.
 * 권한표는 docs/contracts/be-033-report-access-matrix.md(PM-001 권한표 기준)에 있다.
 * 한 단지에 정상 스터디 리포트 3개(공개본 살아 있음·철회·숨김)와 취소·삭제된 스터디 리포트를 두고 역할별로 부른다.
 */
@Tag("postgres")
@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.kafka.listener.auto-startup=false",
                "management.health.redis.enabled=false",
                "ssabangpalbang.fieldvisit.stt.reliability.enabled=false"
        }
)
@ActiveProfiles("test")
@Testcontainers
class Be033ReportAccessMatrixPostgresTest {

    private static final String RESULT_JSON = """
            {
              "title": "BE033 권한표 리포트",
              "summary": "권한표 검증용 요약",
              "metrics": {
                "totalChecklistItemCount": 0,
                "completedChecklistItemCount": 0,
                "averageCompletionRate": 0.0,
                "fieldRecordCount": 0
              },
              "topPositiveFeatures": [],
              "topCautionFeatures": [],
              "commonOpinions": [],
              "conflictingOpinions": [],
              "categories": []
            }
            """;
    private static final String PUBLICATION_JSON = """
            {
              "text": {
                "title": "BE033 권한표 공개본",
                "summary": "공개본 요약",
                "metrics": {
                  "totalChecklistItemCount": 0,
                  "completedChecklistItemCount": 0,
                  "averageCompletionRate": 0.0,
                  "fieldRecordCount": 0
                },
                "topPositiveFeatures": [],
                "topCautionFeatures": [],
                "commonOpinions": [],
                "conflictingOpinions": [],
                "categories": []
              },
              "photos": [],
              "excludedPhotos": []
            }
            """;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    @DynamicPropertySource
    static void registerDynamicProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.data.redis.host", () -> "127.0.0.1");
        registry.add("spring.kafka.bootstrap-servers", () -> "127.0.0.1:9092");
    }

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private SttDispatchPort sttDispatchPort;

    @MockitoBean
    private SttAudioDeletionPort sttAudioDeletionPort;

    @MockitoBean
    private GatewayMediaAccessUrlProvider mediaAccessUrlProvider;

    private Long apartmentId;
    private Long leader;
    private Long participant;
    private Long studyOnlyMember;
    private Long outsider;
    private Long withdrawnMember;

    private Long liveReport;
    private Long withdrawnReport;
    private Long hiddenReport;
    private Long canceledReport;
    private Long deletedReport;

    private Long livePublication;
    private Long withdrawnPublication;
    private Long hiddenPublication;
    private Long canceledPublication;

    private Long fieldPhotoFile;
    private Long chatImageFile;

    @BeforeEach
    void setUp() {
        RestAssured.baseURI = "http://localhost";
        RestAssured.port = port;
        when(mediaAccessUrlProvider.issue(anyLong())).thenReturn(
                new MediaAccessUrl("https://media.example.test/be033-matrix", Instant.now().plusSeconds(600)));
        when(mediaAccessUrlProvider.issueAll(anyCollection())).thenReturn(Map.of());
        seed();
    }

    @AfterEach
    void tearDown() {
        RestAssured.reset();
    }

    @Test
    void 미로그인은_모든_리포트_경로가_401이고_탈퇴_회원은_403이다() {
        for (String path : readPaths()) {
            assertDenied(given().get(path), 401, "AUTH_ACCESS_TOKEN_INVALID", path);
            assertDenied(as(withdrawnMember).get(path), 403, "AUTH_MEMBER_WITHDRAWN", path);
        }
        String favorite = favoritePath(liveReport);
        assertDenied(given().put(favorite), 401, "AUTH_ACCESS_TOKEN_INVALID", favorite);
        assertDenied(as(withdrawnMember).put(favorite), 403, "AUTH_MEMBER_WITHDRAWN", favorite);
    }

    @Test
    void 단지_목록에_보이는_리포트와_직접_ID로_열리는_리포트가_같다() {
        Response list = as(outsider).get(listPath());
        assertThat(list.statusCode()).isEqualTo(200);
        Set<Long> listed = ids(list, "data.content.reportId");
        assertThat(listed).containsExactlyInAnyOrder(liveReport, withdrawnReport, hiddenReport);
        assertThat(list.jsonPath().getLong("data.totalElements")).isEqualTo(3);

        Set<Long> openable = new HashSet<>();
        for (Long reportId : List.of(liveReport, withdrawnReport, hiddenReport, canceledReport, deletedReport)) {
            if (as(outsider).get(detailPath(reportId)).statusCode() == 200) {
                openable.add(reportId);
            }
        }
        assertThat(openable).isEqualTo(listed);
        assertDenied(as(outsider).get(detailPath(canceledReport)), 403, "REPORT_ACCESS_DENIED", "취소");
        assertDenied(as(outsider).get(detailPath(deletedReport)), 403, "REPORT_ACCESS_DENIED", "삭제");

        assertThat(ids(as(outsider).get(cumulativePath()), "data.visits.reportId")).isEqualTo(listed);
    }

    @Test
    void 공개본은_살아_있을_때만_목록과_상세에_실리고_철회_숨김_취소면_빠진다() {
        Response list = as(outsider).get(listPath());
        assertThat(listedPublication(list, liveReport)).isEqualTo(livePublication);
        assertThat(listedPublication(list, withdrawnReport)).isNull();
        assertThat(listedPublication(list, hiddenReport)).isNull();

        assertThat(longOrNull(as(outsider).get(detailPath(liveReport)), "data.publication.publicationId"))
                .isEqualTo(livePublication);
        assertThat(as(outsider).get(detailPath(withdrawnReport)).jsonPath().getMap("data.publication")).isNull();
        assertThat(as(outsider).get(detailPath(hiddenReport)).jsonPath().getMap("data.publication")).isNull();

        assertThat(as(outsider).get(publicationPath(livePublication)).statusCode()).isEqualTo(200);
        for (Long publicationId : List.of(withdrawnPublication, hiddenPublication, canceledPublication)) {
            assertDenied(as(outsider).get(publicationPath(publicationId)), 404, "REPORT_NOT_FOUND",
                    "publication " + publicationId);
        }
    }

    @Test
    void 요약은_활성_회원_누구나_보고_원본_근거는_임장_참여자만_보며_찜해도_열리지_않는다() {
        assertThat(canViewEvidence(outsider)).isFalse();
        assertThat(canViewEvidence(studyOnlyMember)).isFalse();
        assertThat(canViewEvidence(participant)).isTrue();

        assertThat(as(participant).get(evidencePath(liveReport)).statusCode()).isEqualTo(200);
        assertDenied(as(studyOnlyMember).get(evidencePath(liveReport)), 403,
                "REPORT_EVIDENCE_ACCESS_DENIED", "가입만 한 멤버");
        assertDenied(as(outsider).get(evidencePath(liveReport)), 403,
                "REPORT_EVIDENCE_ACCESS_DENIED", "다른 회원");
        assertDenied(as(outsider).get(evidencePath(canceledReport)), 404,
                "REPORT_NOT_FOUND", "취소된 스터디");

        assertThat(as(outsider).put(favoritePath(liveReport)).statusCode()).isEqualTo(200);
        assertDenied(as(outsider).get(evidencePath(liveReport)), 403,
                "REPORT_EVIDENCE_ACCESS_DENIED", "찜한 다른 회원");
    }

    @Test
    void 원본_사진_파일은_임장_참여자와_스터디장만_받고_가입만_한_멤버는_못_받는다() {
        assertThat(as(participant).get(mediaPath(fieldPhotoFile)).statusCode()).isEqualTo(200);
        assertThat(as(leader).get(mediaPath(fieldPhotoFile)).statusCode()).isEqualTo(200);
        assertDenied(as(studyOnlyMember).get(mediaPath(fieldPhotoFile)), 403, "MEDIA_FORBIDDEN", "가입만 한 멤버");
        assertDenied(as(outsider).get(mediaPath(fieldPhotoFile)), 403, "MEDIA_FORBIDDEN", "다른 회원");

        // 원본이 아닌 스터디 파일(채팅 이미지)은 지금처럼 활성 멤버면 받는다.
        assertThat(as(studyOnlyMember).get(mediaPath(chatImageFile)).statusCode()).isEqualTo(200);
    }

    @Test
    void 프로필_내_리포트_찜_목록은_취소_삭제된_스터디_리포트를_빼고_건수도_맞춘다() {
        Set<Long> viewable = Set.of(liveReport, withdrawnReport, hiddenReport);

        Response profile = as(outsider).get("/api/v1/members/" + leader + "?section=REPORTS");
        assertThat(ids(profile, "data.reports.content.reportId")).isEqualTo(viewable);
        assertThat(profile.jsonPath().getLong("data.reportCount")).isEqualTo(3);

        Response mine = as(leader).get("/api/v1/members/me/reports");
        assertThat(ids(mine, "data.content.reportId")).isEqualTo(viewable);
        assertThat(mine.jsonPath().getLong("data.totalElements")).isEqualTo(3);
        assertThat(as(leader).get("/api/v1/members/me").jsonPath().getLong("data.summary.reportCount"))
                .isEqualTo(3);
        assertThat(ids(as(studyOnlyMember).get("/api/v1/members/me/reports"), "data.content.reportId"))
                .containsExactly(liveReport);

        // 찜해 둔 뒤 스터디가 취소·삭제되면 찜 목록에서 빠지고 다시 찜할 수 없다.
        assertThat(ids(as(outsider).get("/api/v1/members/me/favorite-reports"), "data.content.reportId"))
                .containsExactly(liveReport);
        assertDenied(as(outsider).put(favoritePath(canceledReport)), 403,
                "REPORT_FAVORITE_ACCESS_DENIED", "취소");
        assertDenied(as(outsider).put(favoritePath(deletedReport)), 403,
                "REPORT_FAVORITE_ACCESS_DENIED", "삭제");
    }

    private List<String> readPaths() {
        return List.of(
                listPath(),
                detailPath(liveReport),
                evidencePath(liveReport),
                "/api/v1/members/" + leader + "?section=REPORTS",
                "/api/v1/members/me/reports",
                "/api/v1/members/me/favorite-reports",
                publicationPath(livePublication),
                cumulativePath(),
                mediaPath(fieldPhotoFile)
        );
    }

    private boolean canViewEvidence(Long viewer) {
        Response response = as(viewer).get(detailPath(liveReport));
        assertThat(response.statusCode()).isEqualTo(200);
        return response.jsonPath().getBoolean("data.viewer.canViewEvidenceList");
    }

    private Long listedPublication(Response list, Long reportId) {
        return longOrNull(list, "data.content.find { it.reportId == " + reportId + " }.publicationId");
    }

    private static Long longOrNull(Response response, String path) {
        Number value = response.jsonPath().get(path);
        return value == null ? null : value.longValue();
    }

    private static Set<Long> ids(Response response, String path) {
        assertThat(response.statusCode()).as(path).isEqualTo(200);
        return new HashSet<>(response.jsonPath().getList(path, Long.class));
    }

    private static void assertDenied(Response response, int status, String code, String label) {
        assertThat(response.statusCode()).as(label).isEqualTo(status);
        assertThat(response.jsonPath().getString("code")).as(label).isEqualTo(code);
        assertThat(response.asString()).as(label).doesNotContain("권한표 검증용 요약", "공개본 요약");
    }

    private RequestSpecification as(Long memberId) {
        return given().header("Authorization", "Bearer " + jwtTokenProvider.issue(memberId).accessToken());
    }

    private String listPath() {
        return "/api/v1/apartments/" + apartmentId + "/reports";
    }

    private String cumulativePath() {
        return "/api/v1/apartments/" + apartmentId + "/reports/cumulative";
    }

    private static String detailPath(Long reportId) {
        return "/api/v1/reports/" + reportId;
    }

    private static String evidencePath(Long reportId) {
        return "/api/v1/reports/" + reportId + "/evidences";
    }

    private static String favoritePath(Long reportId) {
        return "/api/v1/reports/" + reportId + "/favorite";
    }

    private static String publicationPath(Long publicationId) {
        return "/api/v1/report-publications/" + publicationId;
    }

    private static String mediaPath(Long fileId) {
        return "/api/v1/media/" + fileId;
    }

    private void seed() {
        String key = UUID.randomUUID().toString().substring(0, 8);
        leader = member("leader", key);
        participant = member("participant", key);
        studyOnlyMember = member("member", key);
        outsider = member("outsider", key);
        withdrawnMember = member("withdrawn", key);
        jdbc.update("UPDATE member SET status = 'WITHDRAWN', deleted_at = now() WHERE id = ?", withdrawnMember);
        apartmentId = jdbc.queryForObject("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (?, 'BE033 권한표 단지', 127.0, 37.5) RETURNING id
                """, Long.class, "BE033-MATRIX-" + key);

        Long liveStudy = study();
        joinAsMember(liveStudy, participant);
        joinAsMember(liveStudy, studyOnlyMember);
        Long liveSession = session(liveStudy);
        participate(liveSession, leader);
        participate(liveSession, participant);
        liveReport = report(liveStudy, liveSession);
        livePublication = publication(liveReport);

        Long withdrawnStudy = study();
        withdrawnReport = report(withdrawnStudy, session(withdrawnStudy));
        withdrawnPublication = jdbc.queryForObject("""
                INSERT INTO report_publication (report_id, version, status, content_json, published_by,
                                                withdrawn_at, withdrawn_by, withdraw_reason)
                VALUES (?, 1, 'WITHDRAWN', ?::jsonb, ?, now(), ?, 'LEADER') RETURNING id
                """, Long.class, withdrawnReport, PUBLICATION_JSON, leader, leader);

        Long hiddenStudy = study();
        hiddenReport = report(hiddenStudy, session(hiddenStudy));
        hiddenPublication = publication(hiddenReport);
        jdbc.update("UPDATE report_publication SET hidden_at = now() WHERE id = ?", hiddenPublication);

        Long canceledStudy = study();
        joinAsMember(canceledStudy, studyOnlyMember);
        canceledReport = report(canceledStudy, session(canceledStudy));
        canceledPublication = publication(canceledReport);
        jdbc.update("UPDATE study SET status = 'CANCELED', canceled_at = now() WHERE id = ?", canceledStudy);

        Long deletedStudy = study();
        deletedReport = report(deletedStudy, session(deletedStudy));
        jdbc.update("UPDATE study SET deleted_at = now() WHERE id = ?", deletedStudy);

        for (Long reportId : List.of(liveReport, canceledReport, deletedReport)) {
            jdbc.update("INSERT INTO report_favorite (report_id, member_id) VALUES (?, ?)", reportId, outsider);
        }

        fieldPhotoFile = file(participant, liveStudy, "FIELD_PHOTO", key);
        chatImageFile = file(leader, liveStudy, "CHAT_IMAGE", key);
    }

    private Long member(String role, String key) {
        return jdbc.queryForObject("""
                INSERT INTO member (email, nickname, status) VALUES (?, ?, 'ACTIVE') RETURNING id
                """, Long.class, "be033-matrix-" + role + "-" + key + "@test.local", role + key);
    }

    private Long study() {
        Long studyId = jdbc.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, title, goal, capacity, status)
                VALUES (?, ?, 'be033-matrix', 'BE033 권한표', 5, 'COMPLETED') RETURNING id
                """, Long.class, apartmentId, leader);
        jdbc.update("""
                INSERT INTO study_member (study_id, member_id, role, status) VALUES (?, ?, 'LEADER', 'ACTIVE')
                """, studyId, leader);
        return studyId;
    }

    private void joinAsMember(Long studyId, Long memberId) {
        jdbc.update("""
                INSERT INTO study_member (study_id, member_id, role, status) VALUES (?, ?, 'MEMBER', 'ACTIVE')
                """, studyId, memberId);
    }

    private Long session(Long studyId) {
        return jdbc.queryForObject("""
                INSERT INTO field_session (study_id, status, started_at, ended_at, ended_by_id, end_reason)
                VALUES (?, 'ENDED', now() - interval '2 hours', now() - interval '1 hour', ?, 'ALL_ENDED')
                RETURNING id
                """, Long.class, studyId, leader);
    }

    private void participate(Long sessionId, Long memberId) {
        jdbc.update("""
                INSERT INTO field_participant (session_id, member_id, status, started_at, ended_at,
                                               end_reason, stay_duration_sec)
                VALUES (?, ?, 'ENDED', now() - interval '2 hours', now() - interval '1 hour', 'SELF_ENDED', 3600)
                """, sessionId, memberId);
    }

    private Long report(Long studyId, Long sessionId) {
        return jdbc.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status,
                                    progress_stage, result_json, published_at, completed_at)
                VALUES (?, ?, ?, 'DONE', 'COMPLETED', ?::jsonb, now(), now()) RETURNING id
                """, Long.class, studyId, apartmentId, sessionId, RESULT_JSON);
    }

    private Long publication(Long reportId) {
        return jdbc.queryForObject("""
                INSERT INTO report_publication (report_id, version, content_json, published_by)
                VALUES (?, 1, ?::jsonb, ?) RETURNING id
                """, Long.class, reportId, PUBLICATION_JSON, leader);
    }

    private Long file(Long ownerId, Long studyId, String usage, String key) {
        return jdbc.queryForObject("""
                INSERT INTO file_meta (owner_id, study_id, file_usage, original_name, s3_key,
                                       content_type, size_bytes, upload_status)
                VALUES (?, ?, ?, 'be033.jpg', ?, 'image/jpeg', 10, 'COMPLETED') RETURNING id
                """, Long.class, ownerId, studyId, usage, "be033-matrix/" + key + "/" + usage);
    }
}
