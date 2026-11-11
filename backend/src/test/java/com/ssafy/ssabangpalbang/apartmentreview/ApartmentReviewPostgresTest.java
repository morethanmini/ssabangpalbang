package com.ssafy.ssabangpalbang.apartmentreview;

import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentReferenceMover;
import com.ssafy.ssabangpalbang.apartmentreview.domain.ApartmentReviewExperienceType;
import com.ssafy.ssabangpalbang.apartmentreview.dto.request.ApartmentReviewUpsertRequest;
import com.ssafy.ssabangpalbang.apartmentreview.dto.response.ApartmentReviewListResponse;
import com.ssafy.ssabangpalbang.apartmentreview.dto.response.ApartmentReviewMyResponse;
import com.ssafy.ssabangpalbang.apartmentreview.dto.response.ApartmentReviewSummaryResponse;
import com.ssafy.ssabangpalbang.apartmentreview.repository.ApartmentReviewRepository;
import com.ssafy.ssabangpalbang.apartmentreview.service.ApartmentReviewService;
import com.ssafy.ssabangpalbang.chat.port.StudyMembershipPort;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportTargetReader;
import com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService;
import com.ssafy.ssabangpalbang.moderation.text.CommunityTextModerationService;
import com.ssafy.ssabangpalbang.moderation.text.TextModerationResult;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceApplicationRepository;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceCertificationBadge;
import com.ssafy.ssabangpalbang.residenceverification.ResidenceCertificationService;
import com.ssafy.ssabangpalbang.visitreview.ApartmentReviewPendingService;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationBadge;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationRepository;
import com.ssafy.ssabangpalbang.visitreview.certification.VisitCertificationService;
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
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * S15P31F104-214(BE-072) 아파트 리뷰를 실제 PostgreSQL(Flyway 전체)에서 검증한다: 1인 1리뷰·재전송·수정 표시, 삭제 후 재작성,
 * 숨김 수정 거부, 0.5 단위, 공개 목록(차단·탈퇴·커서), 집계, 215 작성 대기 완료, 단지 병합(PM-025 #9), 탈퇴 파기, 신고 대상.
 */
@Tag("postgres")
@Testcontainers
class ApartmentReviewPostgresTest {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();
    private static final Instant NOW = Instant.parse("2026-10-29T01:00:00Z");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbcTemplate;
    private static JdbcClient jdbcClient;

    private CommunityTextModerationService moderation;
    private ApartmentReviewService service;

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
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcClient = JdbcClient.create(dataSource);
    }

    @BeforeEach
    void setUp() {
        moderation = mock(CommunityTextModerationService.class);
        when(moderation.inspect(any())).thenReturn(TextModerationResult.CLEAN);
        service = new ApartmentReviewService(
                new ApartmentReviewRepository(jdbcClient),
                moderation,
                new ApartmentReviewPendingService(jdbcClient),
                Clock.fixed(NOW, ZoneOffset.UTC),
                mock(UgcRulesAgreementService.class),
                new VisitCertificationService(
                        new VisitCertificationRepository(jdbcClient), Clock.fixed(NOW, ZoneOffset.UTC)),
                new ResidenceCertificationService(
                        new ResidenceApplicationRepository(jdbcTemplate, jdbcClient), Clock.fixed(NOW, ZoneOffset.UTC))
        );
    }

    @Test
    void 같은_회원이_두_번_보내도_리뷰는_하나고_내용이_바뀔_때만_수정됨이다() {
        long apartment = apartment();
        long member = member();

        ApartmentReviewMyResponse first = service.upsert(member, apartment, request("4.5", "조용해요"));
        ApartmentReviewMyResponse resent = service.upsert(member, apartment, request("4.5", "조용해요"));
        ApartmentReviewMyResponse changed = service.upsert(member, apartment, request("3.0", "주차가 불편해요"));

        assertThat(resent.reviewId()).isEqualTo(first.reviewId());
        assertThat(resent.edited()).isFalse();
        assertThat(changed.reviewId()).isEqualTo(first.reviewId());
        assertThat(changed.edited()).isTrue();
        assertThat(changed.rating()).isEqualByComparingTo("3.0");
        assertThat(count("SELECT count(*) FROM apartment_review WHERE member_id = ?", member)).isEqualTo(1);
        verify(moderation).reportIfNeeded(any(), eq(ContentReportTargetType.APARTMENT_REVIEW),
                eq(first.reviewId()), eq(member), eq("주차가 불편해요"));
    }

    @Test
    void 지운_뒤_다시_쓰면_새_리뷰가_되고_지운_리뷰는_사유와_함께_남는다() {
        long apartment = apartment();
        long member = member();
        long oldId = service.upsert(member, apartment, request("2.0", null)).reviewId();

        service.deleteMine(member, apartment);
        service.deleteMine(member, apartment);
        assertThat(service.findMine(member, apartment)).isNull();
        long newId = service.upsert(member, apartment, request("5.0", null)).reviewId();

        assertThat(newId).isNotEqualTo(oldId);
        assertThat(jdbcTemplate.queryForMap("SELECT status, deleted_reason FROM apartment_review WHERE id = ?", oldId))
                .containsEntry("status", "DELETED").containsEntry("deleted_reason", "AUTHOR");
    }

    @Test
    void 숨겨진_리뷰는_수정도_삭제도_할_수_없고_내_리뷰로는_보인다() {
        long apartment = apartment();
        long member = member();
        long id = service.upsert(member, apartment, request("1.0", "나쁨")).reviewId();
        jdbcTemplate.update("UPDATE apartment_review SET status = 'HIDDEN' WHERE id = ?", id);

        assertThatThrownBy(() -> service.upsert(member, apartment, request("5.0", "좋음")))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.APARTMENT_REVIEW_HIDDEN);
        // 지우고 다시 쓰면 새 PUBLISHED 행이 생겨 숨김을 우회한다.
        assertThatThrownBy(() -> service.deleteMine(member, apartment))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.APARTMENT_REVIEW_HIDDEN);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM apartment_review WHERE id = ?", String.class, id))
                .isEqualTo("HIDDEN");
        assertThat(service.findMine(member, apartment).status()).isEqualTo("HIDDEN");
        assertThat(service.findMine(member, apartment).content()).isEqualTo("나쁨");
    }

    @Test
    void 별점은_0_5_단위만_받는다() {
        long apartment = apartment();
        long member = member();

        assertThatThrownBy(() -> service.upsert(member, apartment, request("4.25", null)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
        assertThat(service.upsert(member, apartment, request("4.50", null)).rating()).isEqualByComparingTo("4.5");
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE apartment_review SET rating = 4.3 WHERE member_id = ?", member))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void 없는_아파트는_404다() {
        assertThatThrownBy(() -> service.summarize(Long.MAX_VALUE, null))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.APARTMENT_NOT_FOUND);
    }

    @Test
    void 공개_목록은_최신순_커서로_넘기고_차단한_작성자는_빼고_탈퇴한_작성자는_가린다() {
        long apartment = apartment();
        long viewer = member();
        long blocked = member();
        long withdrawn = member();
        long writer = member();
        service.upsert(viewer, apartment, request("5.0", "내 리뷰"));
        service.upsert(blocked, apartment, request("1.0", "차단한 사람"));
        service.upsert(withdrawn, apartment, request("3.0", "탈퇴한 사람"));
        service.upsert(writer, apartment, request("4.0", "최신"));
        jdbcTemplate.update("INSERT INTO member_block (blocker_id, blocked_id) VALUES (?, ?)", viewer, blocked);
        jdbcTemplate.update("UPDATE member SET status = 'WITHDRAWN', deleted_at = now() WHERE id = ?", withdrawn);

        ApartmentReviewListResponse first = service.list(viewer, apartment, null, null, 2);
        ApartmentReviewListResponse second = service.list(viewer, apartment, null, first.nextCursor(), 2);

        assertThat(first.content()).extracting(ApartmentReviewListResponse.Item::content)
                .containsExactly("최신", "탈퇴한 사람");
        assertThat(first.hasNext()).isTrue();
        assertThat(first.content().get(1).author().memberId()).isNull();
        assertThat(first.content().get(1).author().nickname()).isEqualTo("탈퇴한 회원");
        assertThat(second.content()).extracting(ApartmentReviewListResponse.Item::content).containsExactly("내 리뷰");
        assertThat(second.content().get(0).mine()).isTrue();
        assertThat(second.hasNext()).isFalse();
        assertThat(service.list(blocked, apartment, null, null, 10).content()).hasSize(4);
    }

    @Test
    void 집계는_공개_리뷰만_세고_0_5점은_내림한다() {
        long apartment = apartment();
        service.upsert(member(), apartment, request("4.5", null));
        service.upsert(member(), apartment, request("4.0", null));
        service.upsert(member(), apartment, request("1.0", null));
        long hidden = service.upsert(member(), apartment, request("5.0", null)).reviewId();
        jdbcTemplate.update("UPDATE apartment_review SET status = 'HIDDEN' WHERE id = ?", hidden);

        ApartmentReviewSummaryResponse summary = service.summarize(apartment, null);

        assertThat(summary.reviewCount()).isEqualTo(3);
        assertThat(summary.averageRating()).isEqualByComparingTo("3.2");
        assertThat(summary.ratingCounts()).containsExactly(
                Map.entry("1", 1L), Map.entry("2", 0L), Map.entry("3", 0L), Map.entry("4", 2L), Map.entry("5", 0L));
        assertThat(service.summarize(apartment(), null).averageRating()).isNull();
    }

    @Test
    void 경험_유형을_주면_목록과_집계가_그_유형만_본다() {
        long apartment = apartment();
        service.upsert(member(), apartment, request("5.0", "방문1", ApartmentReviewExperienceType.VISITED));
        service.upsert(member(), apartment, request("3.0", "방문2", ApartmentReviewExperienceType.VISITED));
        service.upsert(member(), apartment, request("1.0", "거주", ApartmentReviewExperienceType.RESIDENT));
        long viewer = member();

        assertThat(service.list(viewer, apartment, ApartmentReviewExperienceType.RESIDENT, null, 10).content())
                .extracting(ApartmentReviewListResponse.Item::content).containsExactly("거주");
        assertThat(service.list(viewer, apartment, ApartmentReviewExperienceType.VISITED, null, 1))
                .satisfies(page -> {
                    assertThat(page.content()).extracting(ApartmentReviewListResponse.Item::content).containsExactly("방문2");
                    assertThat(page.hasNext()).isTrue();
                });
        assertThat(service.list(viewer, apartment, null, null, 10).content()).hasSize(3);

        ApartmentReviewSummaryResponse visited = service.summarize(apartment, ApartmentReviewExperienceType.VISITED);
        assertThat(visited.reviewCount()).isEqualTo(2);
        assertThat(visited.averageRating()).isEqualByComparingTo("4.0");
        assertThat(service.summarize(apartment, null).reviewCount()).isEqualTo(3);
    }

    @Test
    void 리뷰를_제출하면_215_작성_대기가_완료된다() {
        long apartment = apartment();
        long member = member();
        long session = endedFieldSession(apartment, member);
        new ApartmentReviewPendingService(jdbcClient).markPending(member, apartment, 1L, session, NOW);

        long reviewId = service.upsert(member, apartment, request("4.0", null)).reviewId();

        assertThat(jdbcTemplate.queryForMap(
                "SELECT status, review_id FROM apartment_review_pending WHERE member_id = ?", member))
                .containsEntry("status", "COMPLETED").containsEntry("review_id", reviewId);
    }

    @Test
    void 끝까지_임장에_참여한_작성자의_리뷰에만_임장_인증이_붙는다_215() {
        long apartment = apartment();
        long participant = member();
        long visitorOnly = member();
        long session = endedFieldSession(apartment, participant);
        jdbcTemplate.update("""
                INSERT INTO field_participant (session_id, member_id, status, started_at, ended_at, end_reason)
                VALUES (?, ?, 'ENDED', ?, ?, 'SELF')
                """, session, participant,
                Timestamp.from(NOW.minusSeconds(7200)), Timestamp.from(NOW.minusSeconds(3600)));

        ApartmentReviewMyResponse mine = service.upsert(participant, apartment, request("4.0", "주차 넉넉"));
        service.upsert(visitorOnly, apartment, request("3.0", "혼자 둘러봄"));

        assertThat(mine.visitCertification()).isEqualTo(new VisitCertificationBadge(true, true));
        List<ApartmentReviewListResponse.Item> items = service.list(member(), apartment, null, null, 10).content();
        assertThat(items).extracting(ApartmentReviewListResponse.Item::visitCertification)
                .containsExactlyInAnyOrder(new VisitCertificationBadge(true, true), VisitCertificationBadge.NONE);
    }

    @Test
    void 거주_인증_기간에_쓴_리뷰에만_거주_인증이_붙고_심사자_회수는_없앤다_218() {
        long apartment = apartment();
        long resident = member();
        long movedOut = member();
        long revoked = member();
        long plain = member();
        Instant written = Instant.now();
        residence(resident, apartment, "APPROVED", NOW.minus(Duration.ofDays(30)), null, null);
        residence(movedOut, apartment, "REVOKED", NOW.plus(Duration.ofDays(1)), written.plus(Duration.ofDays(1)), "MOVED_OUT");
        residence(revoked, apartment, "REVOKED", NOW.minus(Duration.ofDays(30)), written.plus(Duration.ofDays(1)), "ADMIN_REVOKED");

        ApartmentReviewMyResponse mine = service.upsert(resident, apartment, request("4.0", "조용함"));
        service.upsert(movedOut, apartment, request("3.0", "이사 감"));
        service.upsert(revoked, apartment, request("5.0", "회수됨"));
        service.upsert(plain, apartment, request("2.0", "그냥 봄"));

        assertThat(mine.residenceCertification()).isEqualTo(new ResidenceCertificationBadge(true, true));
        Map<Long, ResidenceCertificationBadge> badges = service.list(member(), apartment, null, null, 10).content().stream()
                .collect(Collectors.toMap(item -> item.author().memberId(), ApartmentReviewListResponse.Item::residenceCertification));
        assertThat(badges).containsExactlyInAnyOrderEntriesOf(Map.of(
                resident, new ResidenceCertificationBadge(true, true),
                movedOut, new ResidenceCertificationBadge(true, false),
                revoked, ResidenceCertificationBadge.NONE,
                plain, ResidenceCertificationBadge.NONE));
    }

    @Test
    void 단지를_병합하면_같은_회원의_리뷰는_최근_수정본만_남고_모두_대표로_옮겨진다() {
        long representative = apartment();
        long absorbed = apartment();
        long both = member();
        long onlyAbsorbed = member();
        long older = service.upsert(both, representative, request("2.0", "예전")).reviewId();
        long newer = service.upsert(both, absorbed, request("5.0", "최근")).reviewId();
        long other = service.upsert(onlyAbsorbed, absorbed, request("3.0", null)).reviewId();
        jdbcTemplate.update("UPDATE apartment_review SET updated_at = ? WHERE id = ?",
                Timestamp.from(Instant.parse("2000-01-01T00:00:00Z")), older);

        new ApartmentReferenceMover(jdbcTemplate).move(representative, List.of(absorbed));

        assertThat(jdbcTemplate.queryForList(
                "SELECT id, apartment_id, status, deleted_reason FROM apartment_review WHERE id IN (?, ?, ?) ORDER BY id",
                older, newer, other))
                .extracting(row -> List.of(row.get("apartment_id"), row.get("status"), String.valueOf(row.get("deleted_reason"))))
                .containsExactly(
                        List.of(representative, "DELETED", "MERGE"),
                        List.of(representative, "PUBLISHED", "null"),
                        List.of(representative, "PUBLISHED", "null")
                );
    }

    @Test
    void 글도_삭제를_고른_탈퇴_회원의_리뷰는_탈퇴_사유로_지워진다() {
        long apartment = apartment();
        long member = member();
        long id = service.upsert(member, apartment, request("3.5", "탈퇴 전")).reviewId();

        new MemberDataPurgeRepository(jdbcTemplate).softDeleteContents(member, NOW);

        assertThat(jdbcTemplate.queryForMap("SELECT status, deleted_reason FROM apartment_review WHERE id = ?", id))
                .containsEntry("status", "DELETED").containsEntry("deleted_reason", "WITHDRAWAL");
    }

    @Test
    void 공개_리뷰만_신고할_수_있고_신고_당시_내용에_별점이_들어간다() {
        long apartment = apartment();
        long writer = member();
        long id = service.upsert(writer, apartment, request("1.5", "별로")).reviewId();
        ContentReportTargetReader reader = new ContentReportTargetReader(jdbcClient, mock(StudyMembershipPort.class), null, null, null, null);

        assertThat(reader.read(ContentReportTargetType.APARTMENT_REVIEW, id, "", member()))
                .hasValueSatisfying(target -> {
                    assertThat(target.ownerId()).isEqualTo(writer);
                    assertThat(target.snapshot()).isEqualTo("별점 1.5\n\n별로");
                });
        jdbcTemplate.update("UPDATE apartment_review SET status = 'HIDDEN' WHERE id = ?", id);
        assertThat(reader.read(ContentReportTargetType.APARTMENT_REVIEW, id, "", member())).isEmpty();
        jdbcTemplate.update("""
                INSERT INTO content_report (reporter_id, target_type, target_id, reason)
                VALUES (?, 'APARTMENT_REVIEW', ?, 'SPAM')
                """, member(), id);
    }

    private static ApartmentReviewUpsertRequest request(String rating, String content) {
        return request(rating, content, ApartmentReviewExperienceType.VISITED);
    }

    private static ApartmentReviewUpsertRequest request(
            String rating,
            String content,
            ApartmentReviewExperienceType experienceType
    ) {
        return new ApartmentReviewUpsertRequest(new BigDecimal(rating), content, experienceType);
    }

    private long apartment() {
        return jdbcTemplate.queryForObject("""
                INSERT INTO apartment (
                    complex_code, name, address, district_code, district_name, dong_name, legal_dong_code,
                    longitude, latitude
                ) VALUES (?, '리뷰단지', '서울특별시 리뷰로 1', '11500', '테스트구', '테스트동', '1150010300', 126.85, 37.55)
                RETURNING id
                """, Long.class, "T214-" + UUID.randomUUID());
    }

    private long member() {
        int sequence = SEQUENCE.incrementAndGet();
        return jdbcTemplate.queryForObject(
                "INSERT INTO member (email, nickname) VALUES (?, ?) RETURNING id", Long.class,
                "t214-" + sequence + "-" + UUID.randomUUID() + "@test.local", "t214-" + UUID.randomUUID().toString().substring(0, 8)
        );
    }

    /** 승인 기간 [approvedAt, endedAt 또는 approvedAt+1년). 지금 시각은 NOW 고정 시계, 리뷰 작성 시각은 DB now()다. */
    private void residence(long member, long apartment, String status, Instant approvedAt, Instant endedAt, String endReason) {
        jdbcTemplate.update("""
                INSERT INTO residence_application (
                    id, member_id, apartment_id, document_type, status, submitted_at, decided_at, approved_at, valid_until,
                    ended_at, end_reason, name_matched, address_matched, recent_issued, issuer_verified
                ) VALUES (?, ?, ?, 'MAIL', ?, ?, ?, ?, ?, ?, ?, TRUE, TRUE, TRUE, TRUE)
                """, UUID.randomUUID(), member, apartment, status, Timestamp.from(approvedAt), Timestamp.from(approvedAt),
                Timestamp.from(approvedAt), Timestamp.from(approvedAt.plus(Duration.ofDays(365))),
                endedAt == null ? null : Timestamp.from(endedAt), endReason);
    }

    private long endedFieldSession(long apartment, long leader) {
        long study = jdbcTemplate.queryForObject(
                "INSERT INTO study (apartment_id, leader_id, goal, capacity) VALUES (?, ?, 'goal', 5) RETURNING id",
                Long.class, apartment, leader);
        return jdbcTemplate.queryForObject("""
                INSERT INTO field_session (study_id, status, started_at, ended_at, end_reason)
                VALUES (?, 'ENDED', now(), now(), 'ALL_ENDED')
                RETURNING id
                """, Long.class, study);
    }

    private int count(String sql, Object... args) {
        return jdbcTemplate.queryForObject(sql, Integer.class, args);
    }
}
