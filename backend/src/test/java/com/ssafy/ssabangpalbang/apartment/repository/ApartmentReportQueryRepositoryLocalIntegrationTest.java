package com.ssafy.ssabangpalbang.apartment.repository;

import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@Tag("postgres")
@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class ApartmentReportQueryRepositoryLocalIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES =
            Be033PostgresContainerFactory.create();

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }

    @Autowired private ApartmentReportQueryRepository repository;
    @Autowired private EntityManager entityManager;

    @Test
    @Transactional
    void 유효한_스터디의_DONE_리포트만_정렬하고_찜과_카운트를_일치시킨다() {
        long apartmentId = insertApartment();
        long memberId = insertMember();
        long includedStudy = insertStudy(apartmentId, memberId, "COMPLETED", null);
        long pendingStudy = insertStudy(apartmentId, memberId, "COMPLETED", null);
        long deletedStudy = insertStudy(
                apartmentId, memberId, "COMPLETED", Instant.now());
        long canceledStudy = insertStudy(apartmentId, memberId, "CANCELED", null);
        long includedReport = insertReport(
                apartmentId, includedStudy, "DONE", Instant.now());
        insertReport(apartmentId, pendingStudy, "PENDING", Instant.now());
        insertReport(apartmentId, deletedStudy, "DONE", Instant.now());
        insertReport(apartmentId, canceledStudy, "DONE", Instant.now());
        favorite(memberId, includedReport);

        var page = repository.findPublicReports(apartmentId, memberId, 0, 20);

        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent()).singleElement().satisfies(row -> {
            assertThat(row.reportId()).isEqualTo(includedReport);
            assertThat(row.favoritedByMe()).isTrue();
        });
        assertThat(repository.countByApartmentId(apartmentId))
                .isEqualTo(page.getTotalElements());
    }

    @Test
    @Transactional
    void 살아_있는_공개본_ID만_싣고_공개본_유무로_목록과_카운트를_거르지_않는다() {
        long apartmentId = insertApartment();
        long memberId = insertMember();
        long republished = insertReport(apartmentId,
                insertStudy(apartmentId, memberId, "COMPLETED", null), "DONE",
                Instant.parse("2026-10-30T00:00:00Z"));
        long withdrawn = insertReport(apartmentId,
                insertStudy(apartmentId, memberId, "COMPLETED", null), "DONE",
                Instant.parse("2026-10-29T00:00:00Z"));
        long unpublished = insertReport(apartmentId,
                insertStudy(apartmentId, memberId, "COMPLETED", null), "DONE",
                Instant.parse("2026-10-28T00:00:00Z"));
        publication(republished, 1, memberId, true);
        long live = publication(republished, 2, memberId, false);
        publication(withdrawn, 1, memberId, true);

        var page = repository.findPublicReports(apartmentId, memberId, 0, 20);

        assertThat(page.getContent())
                .extracting(ApartmentReportRow::reportId, ApartmentReportRow::publicationId)
                .containsExactly(
                        tuple(republished, live),
                        tuple(withdrawn, null),
                        tuple(unpublished, null));
        assertThat(page.getTotalElements()).isEqualTo(3);
        assertThat(repository.countByApartmentId(apartmentId)).isEqualTo(3);
    }

    @Test
    @Transactional
    void 공개본_전용_목록과_개수는_살아_있는_공개본만_세고_서로_일치한다() {
        long apartmentId = insertApartment();
        long otherApartmentId = insertApartment();
        long memberId = insertMember();
        long live = insertReport(apartmentId,
                insertStudy(apartmentId, memberId, "COMPLETED", null), "DONE",
                Instant.parse("2026-10-30T00:00:00Z"));
        long withdrawn = insertReport(apartmentId,
                insertStudy(apartmentId, memberId, "COMPLETED", null), "DONE",
                Instant.parse("2026-10-29T00:00:00Z"));
        long hidden = insertReport(apartmentId,
                insertStudy(apartmentId, memberId, "COMPLETED", null), "DONE",
                Instant.parse("2026-10-28T00:00:00Z"));
        long deletedStudyReport = insertReport(apartmentId,
                insertStudy(apartmentId, memberId, "COMPLETED", Instant.now()), "DONE",
                Instant.parse("2026-10-27T00:00:00Z"));
        long canceledStudy = insertStudy(apartmentId, memberId, "COMPLETED", null);
        long canceledStudyReport = insertReport(apartmentId, canceledStudy, "DONE",
                Instant.parse("2026-10-26T00:00:00Z"));
        insertReport(apartmentId,
                insertStudy(apartmentId, memberId, "COMPLETED", null), "DONE",
                Instant.parse("2026-10-25T00:00:00Z"));
        long livePublication = publication(live, 1, memberId, false);
        publication(withdrawn, 1, memberId, true);
        long hiddenPublication = publication(hidden, 1, memberId, false);
        publication(deletedStudyReport, 1, memberId, false);
        publication(canceledStudyReport, 1, memberId, false);
        entityManager.createNativeQuery(
                        "UPDATE report_publication SET hidden_at = now() WHERE id = :id")
                .setParameter("id", hiddenPublication)
                .executeUpdate();
        entityManager.createNativeQuery(
                        "UPDATE study SET canceled_at = now() WHERE id = :id")
                .setParameter("id", canceledStudy)
                .executeUpdate();

        var page = repository.findPublishedReports(apartmentId, memberId, 0, 20);

        assertThat(page.getContent())
                .extracting(ApartmentReportRow::reportId, ApartmentReportRow::publicationId)
                .containsExactly(tuple(live, livePublication));
        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(repository.countPublishedByApartmentId(apartmentId)).isEqualTo(1);
        assertThat(repository.countPublishedByApartmentIds(
                java.util.List.of(apartmentId, otherApartmentId)))
                .containsExactly(new ApartmentCountRow(apartmentId, 1));
        assertThat(repository.countPublishedByApartmentId(otherApartmentId)).isZero();
    }

    private long publication(long reportId, int version, long memberId, boolean withdrawn) {
        return ((Number) entityManager.createNativeQuery("""
                INSERT INTO report_publication (
                    report_id, version, status, content_json, published_by,
                    withdrawn_at, withdrawn_by, withdraw_reason
                ) VALUES (
                    :reportId, :version, :status, CAST('{}' AS jsonb), :memberId,
                    CASE WHEN :withdrawn THEN now() END,
                    CASE WHEN :withdrawn THEN :memberId END,
                    CASE WHEN :withdrawn THEN 'LEADER' END
                ) RETURNING id
                """).setParameter("reportId", reportId)
                .setParameter("version", version)
                .setParameter("status", withdrawn ? "WITHDRAWN" : "PUBLISHED")
                .setParameter("memberId", memberId)
                .setParameter("withdrawn", withdrawn)
                .getSingleResult()).longValue();
    }

    private long insertApartment() {
        return ((Number) entityManager.createNativeQuery("""
                INSERT INTO apartment (complex_code, name, longitude, latitude)
                VALUES (:code, '리포트 테스트', 127.0, 37.5) RETURNING id
                """).setParameter("code", UUID.randomUUID().toString())
                .getSingleResult()).longValue();
    }

    private long insertMember() {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        return ((Number) entityManager.createNativeQuery("""
                INSERT INTO member (email, nickname, selected_character_id, status)
                VALUES (:email, :nickname, 'PALBANG', 'ACTIVE') RETURNING id
                """).setParameter("email", suffix + "@test.local")
                .setParameter("nickname", suffix.substring(0, 20))
                .getSingleResult()).longValue();
    }

    private long insertStudy(
            long apartmentId, long memberId, String status, Instant deletedAt
    ) {
        return ((Number) entityManager.createNativeQuery("""
                INSERT INTO study (
                    apartment_id, leader_id, title, goal, capacity, status, deleted_at
                ) VALUES (
                    :apartmentId, :memberId, :title, '목표', 5, :status, :deletedAt
                ) RETURNING id
                """).setParameter("apartmentId", apartmentId)
                .setParameter("memberId", memberId)
                .setParameter("title", UUID.randomUUID().toString())
                .setParameter("status", status)
                .setParameter("deletedAt", deletedAt)
                .getSingleResult()).longValue();
    }

    private long insertReport(
            long apartmentId, long studyId, String status, Instant completedAt
    ) {
        long sessionId = insertFieldSession(studyId);
        return ((Number) entityManager.createNativeQuery("""
                INSERT INTO report (
                    study_id, apartment_id, field_session_id,
                    status, result_json, completed_at
                ) VALUES (
                    :studyId, :apartmentId, :sessionId,
                    :status, CAST(:json AS jsonb), :completedAt
                ) RETURNING id
                """).setParameter("studyId", studyId)
                .setParameter("apartmentId", apartmentId)
                .setParameter("sessionId", sessionId)
                .setParameter("status", status)
                .setParameter("json", "{\"title\":\"리포트\"}")
                .setParameter("completedAt", completedAt)
                .getSingleResult()).longValue();
    }

    private long insertFieldSession(long studyId) {
        return ((Number) entityManager.createNativeQuery("""
                INSERT INTO field_session (study_id, status, ended_at)
                VALUES (:studyId, 'ENDED', now())
                RETURNING id
                """)
                .setParameter("studyId", studyId)
                .getSingleResult()).longValue();
    }

    private void favorite(long memberId, long reportId) {
        entityManager.createNativeQuery("""
                INSERT INTO report_favorite (member_id, report_id)
                VALUES (:memberId, :reportId)
                """).setParameter("memberId", memberId)
                .setParameter("reportId", reportId)
                .executeUpdate();
    }
}
