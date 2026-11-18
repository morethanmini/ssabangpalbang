package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.LinkReviewRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.LinkReviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.TransactionLinkItem;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.util.Map;

import static com.ssafy.ssabangpalbang.apartment.admin.relink.RelinkPostgresFixtures.trade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * S15P31F104-226 연결 검수 상태를 실제 PostgreSQL에서 검증한다: 확인 시 근거(매처 버전·적용 규칙 id·aptSeq 원문 최대 id) 저장, 원문 추가·
 * 규칙 변경 후 조회 시 STALE, 다시 확인하면 CONFIRMED, 보류·취소, 연결 없음 404, 연결당 1행. 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class TransactionLinkReviewPostgresTest {

    private static final String PREFIX = "T226V-";
    private static final String X = "T226V-X";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static RelinkPostgresFixtures fixtures;

    private TransactionLinkReviewService reviewService;
    private TransactionReviewQueryService queryService;
    private long apartmentB;
    private long ruleId;
    private long firstSourceId;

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
        fixtures = new RelinkPostgresFixtures(dataSource);
    }

    @BeforeEach
    void setUp() {
        reviewService = fixtures.reviewService();
        queryService = fixtures.reviewQueryService();
        apartmentB = fixtures.apartment(PREFIX + "B", "베타단지", "서울특별시 강남구 개포로 200", "2010-03");
        ruleId = fixtures.rule(X, "", apartmentB);
        fixtures.storedTransactionWithSource(
                trade("엑스단지", X, "", LocalDate.of(2025, 1, 2), 3, "개포로", "00200", "2010"), apartmentB, "MANUAL_RULE"
        );
        fixtures.storedTransactionWithSource(
                trade("엑스단지", X, "", LocalDate.of(2025, 1, 3), 4, "개포로", "00200", "2010"), apartmentB, "MANUAL_RULE"
        );
        firstSourceId = fixtures.jdbc().queryForObject("SELECT MAX(id) FROM transaction_source_record", Long.class);
    }

    @AfterEach
    void cleanup() {
        fixtures.cleanup(PREFIX);
    }

    @Test
    void 연결을_확인하면_CONFIRMED와_검수자_근거가_저장된다() {
        LinkReviewResponse response = reviewService.review(confirm(), 9L);

        assertThat(response.status()).isEqualTo("CONFIRMED");
        assertThat(response.reviewedBy()).isEqualTo("ADMIN:9");
        assertThat(response.reviewedAt()).isNotNull();
        assertThat(response.basisMatcherVersion()).isEqualTo("match-v2");
        assertThat(response.basisRuleId()).isEqualTo(ruleId);
        assertThat(response.basisSourceMaxId()).isEqualTo(firstSourceId);
        Map<String, Object> row = fixtures.jdbc().queryForMap("SELECT * FROM transaction_link_review WHERE apt_seq = ?", X);
        assertThat(row).containsEntry("apt_dong", "")
                .containsEntry("apartment_id", apartmentB)
                .containsEntry("status", "CONFIRMED")
                .containsEntry("reviewed_by", "ADMIN:9")
                .containsEntry("note", "원문 확인")
                .containsEntry("basis_rule_id", ruleId);
        assertThat(link().reviewStatus()).isEqualTo("CONFIRMED");
        assertThat(link().reviewedBy()).isEqualTo("ADMIN:9");
    }

    @Test
    void 확인_후_그_aptSeq_원문이_추가되면_STALE이고_다시_확인하면_CONFIRMED다() {
        reviewService.review(confirm(), 9L);

        fixtures.source(trade("엑스단지", X, "", LocalDate.of(2025, 2, 1), 7, "개포로", "00200", "2010"));

        assertThat(link().reviewStatus()).isEqualTo("STALE");
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_link_review WHERE status = 'CONFIRMED'"))
                .as("저장 값은 바꾸지 않는다").isEqualTo(1);

        reviewService.review(confirm(), 10L);

        assertThat(link().reviewStatus()).isEqualTo("CONFIRMED");
        assertThat(link().reviewedBy()).isEqualTo("ADMIN:10");
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_link_review")).as("연결당 1행").isEqualTo(1);
    }

    @Test
    void 확인_후_적용_규칙이_바뀌면_STALE이다() {
        reviewService.review(confirm(), 9L);

        fixtures.jdbc().update("UPDATE apartment_match_rule SET deleted_at = now() WHERE id = ?", ruleId);
        fixtures.rule(X, "", apartmentB);

        assertThat(link().reviewStatus()).isEqualTo("STALE");
    }

    @Test
    void 확인_후_매처_버전이_다르게_저장된_검수는_STALE이다() {
        reviewService.review(confirm(), 9L);

        fixtures.jdbc().update("UPDATE transaction_link_review SET basis_matcher_version = 'match-v1'");

        assertThat(link().reviewStatus()).isEqualTo("STALE");
    }

    @Test
    void 보류와_검수_취소를_저장할_수_있고_STALE은_저장할_수_없다() {
        reviewService.review(new LinkReviewRequest(X, null, apartmentB, "ON_HOLD", "현장 확인 필요"), null);
        assertThat(link().reviewStatus()).isEqualTo("ON_HOLD");
        assertThat(link().reviewedBy()).isEqualTo("ADMIN:0");

        reviewService.review(new LinkReviewRequest(X, "", apartmentB, "UNREVIEWED", null), 9L);
        assertThat(link().reviewStatus()).isEqualTo("UNREVIEWED");

        Throwable stale = catchThrowable(
                () -> reviewService.review(new LinkReviewRequest(X, "", apartmentB, "STALE", null), 9L)
        );
        assertThat(stale).isInstanceOf(BusinessException.class);
        assertThat(((BusinessException) stale).getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
    }

    @Test
    void 저장_거래가_없는_연결은_404이고_아무것도_저장하지_않는다() {
        long other = fixtures.apartment(PREFIX + "C", "감마단지", "서울특별시 강남구 개포로 300", null);

        Throwable noTransaction = catchThrowable(
                () -> reviewService.review(new LinkReviewRequest(X, "", other, "CONFIRMED", null), 9L)
        );
        Throwable noDongLink = catchThrowable(
                () -> reviewService.review(new LinkReviewRequest(X, "101", apartmentB, "CONFIRMED", null), 9L)
        );

        assertThat(((BusinessException) noTransaction).getErrorCode()).isEqualTo(ErrorCode.TRANSACTION_LINK_NOT_FOUND);
        assertThat(((BusinessException) noDongLink).getErrorCode())
                .as("동 규칙이 없는 동은 단지 전체 연결에 속한다").isEqualTo(ErrorCode.TRANSACTION_LINK_NOT_FOUND);
        assertThat(fixtures.count("SELECT COUNT(*) FROM transaction_link_review")).isZero();
    }

    private LinkReviewRequest confirm() {
        return new LinkReviewRequest(X, "", apartmentB, "CONFIRMED", "원문 확인");
    }

    private TransactionLinkItem link() {
        return queryService.getLinks(null, X, null, null, null, null, null, null, null).content().stream()
                .filter(item -> item.apartment().id() == apartmentB && item.aptDong().isEmpty())
                .findFirst()
                .orElseThrow();
    }
}
