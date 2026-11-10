package com.ssafy.ssabangpalbang.report.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.domain.MemberStatus;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.report.dto.response.ReportRankingResponse;
import com.ssafy.ssabangpalbang.report.dto.response.ReportRatingResponse;
import com.ssafy.ssabangpalbang.report.repository.ReportPublicationRepository;
import com.ssafy.ssabangpalbang.report.repository.ReportRatingRepository;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-243(MENTOR-02) 공개 리포트 별점·TOP10을 실제 PostgreSQL(Flyway 전체)에서 검증한다: 덮어쓰기·지우기,
 * 스터디 사람의 자기 평가 차단, 철회·숨김·원본 스터디 취소 즉시 제외, 최소 평가 수·보정 점수 순서, 시도·시군구 범위.
 */
@Tag("postgres")
@Testcontainers
class ReportRatingPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbc;
    private static JdbcClient jdbcClient;

    private ReportRatingService service;
    private long viewer;

    @BeforeAll
    static void migrate() {
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()
        );
        dataSource.setDriverClassName("org.postgresql.Driver");
        jdbc = new JdbcTemplate(dataSource);
        jdbcClient = JdbcClient.create(dataSource);
    }

    @BeforeEach
    void setUp() {
        MemberRepository members = mock(MemberRepository.class);
        Member active = mock(Member.class);
        when(active.getStatus()).thenReturn(MemberStatus.ACTIVE);
        when(members.findById(anyLong())).thenReturn(Optional.of(active));
        service = new ReportRatingService(
                members,
                new ReportPublicationRepository(jdbcClient),
                new ReportRatingRepository(jdbcClient)
        );
        // 랭킹은 평가가 있는 리포트만 본다. 다른 테스트의 평가를 지워 범위를 이 테스트 데이터로 좁힌다.
        jdbc.update("DELETE FROM report_rating");
        viewer = member();
    }

    @Test
    void 다시_남기면_덮어쓰고_지우면_요약에서_빠진다() {
        Published p = publish("11680", "강남 리포트");

        service.rate(viewer, p.publicationId(), 4);
        ReportRatingResponse overwritten = service.rate(viewer, p.publicationId(), 2);
        service.rate(member(), p.publicationId(), 5);

        assertThat(overwritten.myScore()).isEqualTo(2);
        assertThat(overwritten.ratingCount()).isEqualTo(1);
        ReportRatingResponse summary = service.get(viewer, p.publicationId());
        assertThat(summary.ratingCount()).isEqualTo(2);
        assertThat(summary.averageScore()).isEqualByComparingTo("3.5");
        assertThat(summary.canRate()).isTrue();

        ReportRatingResponse removed = service.unrate(viewer, p.publicationId());
        assertThat(removed.myScore()).isNull();
        assertThat(removed.ratingCount()).isEqualTo(1);
        assertThat(service.unrate(viewer, p.publicationId()).ratingCount()).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO report_rating (report_id, member_id, score) VALUES (?, ?, 6)", p.reportId(), viewer))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 스터디장_스터디원_임장_참여자는_자기_리포트를_평가하지_못한다() {
        Published p = publish("11680", "자기 평가");

        for (long insider : new long[]{p.leader(), p.studyMember(), p.participant()}) {
            assertError(() -> service.rate(insider, p.publicationId(), 5), ErrorCode.REPORT_PUBLICATION_FORBIDDEN);
            assertThat(service.get(insider, p.publicationId()).canRate()).isFalse();
        }
        assertThat(service.get(viewer, p.publicationId()).ratingCount()).isZero();
    }

    @Test
    void 철회_운영자_숨김_원본_스터디_취소는_바로_평가와_랭킹에서_빠진다() {
        Published withdrawn = publish("11680", "철회");
        Published hidden = publish("11680", "숨김");
        Published canceled = publish("11680", "취소");
        for (Published p : new Published[]{withdrawn, hidden, canceled}) {
            rateBy(p, 5, 5, 5);
        }
        assertThat(service.ranking(viewer, null, null).items()).hasSize(3);

        jdbc.update("UPDATE report_publication SET status = 'WITHDRAWN', withdrawn_at = now(), withdrawn_by = ?, "
                + "withdraw_reason = 'LEADER' WHERE id = ?", withdrawn.leader(), withdrawn.publicationId());
        jdbc.update("UPDATE report_publication SET hidden_at = now() WHERE id = ?", hidden.publicationId());
        jdbc.update("UPDATE study SET status = 'CANCELED', canceled_at = now() WHERE id = ?", canceled.studyId());

        for (Published p : new Published[]{withdrawn, hidden, canceled}) {
            assertError(() -> service.get(viewer, p.publicationId()), ErrorCode.REPORT_NOT_FOUND);
            assertError(() -> service.rate(viewer, p.publicationId(), 3), ErrorCode.REPORT_NOT_FOUND);
        }
        ReportRankingResponse ranking = service.ranking(viewer, null, null);
        assertThat(ranking.items()).isEmpty();
        assertThat(ranking.insufficient()).isTrue();
    }

    @Test
    void 평가_3건_미만은_빼고_평가_수로_보정한_점수_순으로_10개까지_줄_세운다() {
        Published few = publish("11680", "평가 2건");
        rateBy(few, 5, 5);
        assertThat(service.ranking(viewer, null, null).insufficient()).isTrue();

        Published small = publish("11680", "5점 3건");
        rateBy(small, 5, 5, 5);
        Published large = publish("11650", "5점 9건 4점 1건");
        rateBy(large, 5, 5, 5, 5, 5, 5, 5, 5, 5, 4);
        Published low = publish("11650", "2점 3건");
        rateBy(low, 2, 2, 2);

        ReportRankingResponse ranking = service.ranking(viewer, null, null);

        assertThat(ranking.insufficient()).isFalse();
        assertThat(ranking.minRatingCount()).isEqualTo(3);
        // 평균은 small(5.0)이 높지만 3건이라 범위 평균 쪽으로 더 당겨진다.
        assertThat(ranking.items()).extracting(ReportRankingResponse.Item::publicationId)
                .containsExactly(large.publicationId(), small.publicationId(), low.publicationId());
        ReportRankingResponse.Item first = ranking.items().get(0);
        assertThat(first.rank()).isEqualTo(1);
        assertThat(first.title()).isEqualTo("5점 9건 4점 1건");
        assertThat(first.averageScore()).isEqualByComparingTo(new BigDecimal("4.9"));
        assertThat(first.ratingCount()).isEqualTo(10);
        assertThat(first.districtCode()).isEqualTo("11650");
        assertThat(first.visitedOn()).isNotNull();

        for (int i = 0; i < 10; i++) {
            rateBy(publish("11680", "추가 " + i), 4, 4, 4);
        }
        assertThat(service.ranking(viewer, null, null).items()).hasSize(10);
    }

    @Test
    void 시도_시군구로_범위를_좁히고_맞지_않는_조합은_거절한다() {
        Published gangnam = publish("11680", "강남");
        Published seocho = publish("11650", "서초");
        Published busan = publish("26350", "해운대");
        for (Published p : new Published[]{gangnam, seocho, busan}) {
            rateBy(p, 4, 4, 4);
        }

        assertThat(service.ranking(viewer, "11", null).items()).extracting(ReportRankingResponse.Item::publicationId)
                .containsExactlyInAnyOrder(gangnam.publicationId(), seocho.publicationId());
        assertThat(service.ranking(viewer, "11", "11650").items()).extracting(ReportRankingResponse.Item::publicationId)
                .containsExactly(seocho.publicationId());
        assertThat(service.ranking(viewer, null, "26350").items()).extracting(ReportRankingResponse.Item::publicationId)
                .containsExactly(busan.publicationId());
        assertThat(service.ranking(viewer, "41", null).insufficient()).isTrue();
        assertError(() -> service.ranking(viewer, "26", "11680"), ErrorCode.INVALID_INPUT_VALUE);
    }

    private void rateBy(Published p, int... scores) {
        for (int score : scores) {
            service.rate(member(), p.publicationId(), score);
        }
    }

    private Published publish(String districtCode, String title) {
        long apartmentId = jdbc.queryForObject("""
                INSERT INTO apartment (complex_code, name, district_code, district_name, longitude, latitude)
                VALUES (?, ?, ?, '구', 127.0, 37.5) RETURNING id
                """, Long.class, "M02-" + UUID.randomUUID(), title + " 단지", districtCode);
        long leader = member();
        long participant = member();
        long studyMember = member();
        long studyId = jdbc.queryForObject("""
                INSERT INTO study (apartment_id, leader_id, goal, capacity, title, status)
                VALUES (?, ?, 'goal', 5, 'mentor02', 'COMPLETED') RETURNING id
                """, Long.class, apartmentId, leader);
        jdbc.update("INSERT INTO study_member (study_id, member_id) VALUES (?, ?)", studyId, studyMember);
        long sessionId = jdbc.queryForObject("""
                INSERT INTO field_session (study_id, status, started_at, ended_at, ended_by_id, end_reason)
                VALUES (?, 'ENDED', now() - INTERVAL '2 hours', now() - INTERVAL '1 hour', ?, 'ALL_COMPLETED')
                RETURNING id
                """, Long.class, studyId, leader);
        jdbc.update("""
                INSERT INTO field_participant (session_id, member_id, status, started_at, ended_at, end_reason)
                VALUES (?, ?, 'ENDED', now() - INTERVAL '2 hours', now() - INTERVAL '1 hour', 'COMPLETED')
                """, sessionId, participant);
        long reportId = jdbc.queryForObject("""
                INSERT INTO report (study_id, apartment_id, field_session_id, status, progress_stage, result_json, completed_at)
                VALUES (?, ?, ?, 'DONE', 'COMPLETED', '{}'::jsonb, now()) RETURNING id
                """, Long.class, studyId, apartmentId, sessionId);
        long publicationId = jdbc.queryForObject("""
                INSERT INTO report_publication (report_id, version, content_json, published_by)
                VALUES (?, 1, jsonb_build_object('text', jsonb_build_object('title', ?::text)), ?) RETURNING id
                """, Long.class, reportId, title, leader);
        return new Published(publicationId, reportId, studyId, leader, participant, studyMember);
    }

    private long member() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return jdbc.queryForObject("""
                INSERT INTO member (email, nickname, age_group_public_agreed,
                                    service_notification_agreed, ad_notification_agreed)
                VALUES (?, ?, FALSE, TRUE, FALSE) RETURNING id
                """, Long.class, "m02-" + suffix + "@test.local", "m02-" + suffix);
    }

    private static void assertError(Runnable call, ErrorCode expected) {
        assertThatThrownBy(call::run)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode").isEqualTo(expected);
    }

    private record Published(
            long publicationId,
            long reportId,
            long studyId,
            long leader,
            long participant,
            long studyMember
    ) {
    }
}
