package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet.MatchKeyValue;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySets;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.LinkReviewRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.LinkTransactionItem;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.TransactionLinkItem;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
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

import static com.ssafy.ssabangpalbang.apartment.admin.relink.RelinkPostgresFixtures.trade;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * S15P31F104-226 연결 검수 조회를 실제 PostgreSQL에서 검증한다: 연결 묶음(동 규칙이 있는 동은 따로), 정렬(부분일치·이름 일치 먼저),
 * 필터(매칭 방식·버전·검수 상태·원문 유무), 차이 경고(주소·연도·도로명 후보 2개 이상, 확정 수치 아님), 연결 거래 조회. 값은 모두 가짜다.
 */
@Tag("postgres")
@Testcontainers
class TransactionReviewQueryPostgresTest {

    private static final String PREFIX = "T226Q-";
    private static final String PARTIAL = "T226Q-P";
    private static final String NAME = "T226Q-N";
    private static final String NO_SOURCE = "T226Q-R";
    private static final String DONG = "T226Q-D";
    private static final String JUGONG = "T226Q-J";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static RelinkPostgresFixtures fixtures;

    private TransactionReviewQueryService queryService;
    private long gaepoXi;
    private long alpha;
    private long beta;
    private long jugong6;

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
        queryService = fixtures.reviewQueryService();
        gaepoXi = fixtures.apartment(PREFIX + "G", "개포자이아파트", "서울특별시 강남구 개포로109길 69", "2004-06");
        alpha = fixtures.apartment(PREFIX + "A", "알파단지", "서울특별시 강남구 개포로 100", "2004-06");
        beta = fixtures.apartment(PREFIX + "B", "베타단지", "서울특별시 강남구 개포로 200", "2010-03");
        jugong6 = fixtures.apartment(PREFIX + "J6", "개포주공6단지", "서울특별시 강남구 개포로 311", null);
        fixtures.apartment(PREFIX + "J7", "개포주공7단지", "서울특별시 강남구 개포로 311", null);

        // 옛 match-v1 부분일치 저장분: 개포자이르네(언주로7길 6, 2022) → 개포자이아파트(개포로109길 69, 2004)
        fixtures.storedTransactionWithSource(
                trade("개포자이르네", PARTIAL, "", LocalDate.of(2023, 5, 2), 9, "언주로7길", "00006", "2022"),
                gaepoXi, "NAME_PARTIAL"
        );
        // 이름 일치, 원문 주소·연도가 아파트와 맞음
        fixtures.storedTransactionWithSource(
                trade("알파", NAME, "", LocalDate.of(2024, 2, 3), 5, "개포로", "00100", "2005"),
                alpha, "NAME"
        );
        // 원문 없음(207 이전 저장분)
        fixtures.storedTransaction(trade("알파단지", NO_SOURCE, "", LocalDate.of(2020, 1, 3), 2, null, null, null),
                alpha, "ROAD_ADDRESS");
        fixtures.storedTransaction(trade("알파단지", NO_SOURCE, "", LocalDate.of(2020, 1, 4), 3, null, null, null),
                alpha, "ROAD_ADDRESS");
        // 동 규칙이 있는 동은 따로 연결
        fixtures.rule(DONG, "101", beta);
        fixtures.storedTransaction(trade("디단지", DONG, "101", LocalDate.of(2024, 3, 1), 1, null, null, null),
                beta, "MANUAL_RULE");
        fixtures.storedTransaction(trade("디단지", DONG, "102", LocalDate.of(2024, 3, 2), 2, null, null, null),
                alpha, "ROAD_ADDRESS");
        // 같은 도로명 키 후보 2개(개포주공6·7)
        fixtures.storedTransactionWithSource(
                trade("개포주공6단지", JUGONG, "", LocalDate.of(2024, 4, 1), 4, "개포로", "00311", null),
                jugong6, "ROAD_ADDRESS"
        );
    }

    @AfterEach
    void cleanup() {
        fixtures.cleanup(PREFIX);
    }

    @Test
    void 연결은_부분일치_이름_일치_순으로_먼저_나오고_원문_표본과_차이_경고를_담는다() {
        PageResponse<TransactionLinkItem> page = queryService.getLinks(
                "11680", null, null, null, null, null, null, 0, 20
        );

        assertThat(page.totalElements()).isEqualTo(6);
        TransactionLinkItem first = page.content().get(0);
        assertThat(first.aptSeq()).isEqualTo(PARTIAL);
        assertThat(first.aptDong()).isEmpty();
        assertThat(first.apartment().id()).isEqualTo(gaepoXi);
        assertThat(first.matchMethods()).containsExactly("NAME_PARTIAL");
        assertThat(first.sourceAvailable()).isTrue();
        assertThat(first.sourceSample().aptNm()).isEqualTo("개포자이르네");
        assertThat(first.sourceSample().roadAddress()).isEqualTo("언주로7길 6");
        assertThat(first.sourceSample().buildYear()).isEqualTo("2022");
        assertThat(first.warnings()).as("주소·연도 차이는 경고일 뿐 확정 아님")
                .containsExactly("ADDRESS_MISMATCH", "BUILD_YEAR_GAP");
        assertThat(first.reviewStatus()).isEqualTo("UNREVIEWED");
        TransactionLinkItem second = page.content().get(1);
        assertThat(second.aptSeq()).isEqualTo(NAME);
        assertThat(second.warnings()).isEmpty();
    }

    @Test
    void 필터는_매칭_방식_버전_원문_유무_경고로_거른다() {
        assertThat(queryService.getLinks(null, null, "NAME", null, null, null, null, null, null).content())
                .extracting(TransactionLinkItem::aptSeq).containsExactly(NAME);
        assertThat(queryService.getLinks(null, null, null, "match-v1", null, null, null, null, null).totalElements())
                .isEqualTo(6);
        assertThat(queryService.getLinks(null, null, null, "match-v2", null, null, null, null, null).totalElements())
                .isZero();
        PageResponse<TransactionLinkItem> noSource = queryService.getLinks(
                null, null, null, null, null, null, false, null, null
        );
        assertThat(noSource.content()).extracting(TransactionLinkItem::aptSeq).contains(NO_SOURCE, DONG)
                .doesNotContain(PARTIAL, NAME, JUGONG);
        assertThat(noSource.content()).allSatisfy(item -> {
            assertThat(item.sourceAvailable()).isFalse();
            assertThat(item.sourceMissingCount()).isPositive();
        });
        PageResponse<TransactionLinkItem> yearGap = queryService.getLinks(
                null, null, null, null, null, "BUILD_YEAR_GAP", null, 0, 20
        );
        assertThat(yearGap.totalElements()).isEqualTo(1);
        assertThat(yearGap.content()).extracting(TransactionLinkItem::aptSeq).containsExactly(PARTIAL);
        PageResponse<TransactionLinkItem> multiple = queryService.getLinks(
                null, null, null, null, null, "MULTIPLE_ROAD_CANDIDATES", null, 0, 20
        );
        assertThat(multiple.content()).singleElement().satisfies(item -> {
            assertThat(item.aptSeq()).isEqualTo(JUGONG);
            assertThat(item.roadCandidateIds()).hasSize(2).contains(jugong6);
            assertThat(item.warnings()).containsExactly("MULTIPLE_ROAD_CANDIDATES");
        });
    }

    @Test
    void 살아_있는_동_규칙이_있는_동의_거래는_그_동_연결로_따로_묶인다() {
        PageResponse<TransactionLinkItem> page = queryService.getLinks(
                null, DONG, null, null, null, null, null, null, null
        );

        assertThat(page.content()).hasSize(2);
        assertThat(page.content()).anySatisfy(item -> {
            assertThat(item.aptDong()).isEqualTo("101");
            assertThat(item.apartment().id()).isEqualTo(beta);
            assertThat(item.activeRuleId()).isNotNull();
        });
        assertThat(page.content()).anySatisfy(item -> {
            assertThat(item.aptDong()).isEmpty();
            assertThat(item.apartment().id()).isEqualTo(alpha);
            assertThat(item.activeRuleId()).isNull();
        });
    }

    @Test
    void 검수_상태_필터는_저장된_상태와_STALE을_구분한다() {
        fixtures.reviewService().review(new LinkReviewRequest(NAME, "", alpha, "CONFIRMED", "확인"), 9L);
        fixtures.reviewService().review(new LinkReviewRequest(NO_SOURCE, "", alpha, "ON_HOLD", null), 9L);

        assertThat(queryService.getLinks(null, null, null, null, "CONFIRMED", null, null, null, null).content())
                .extracting(TransactionLinkItem::aptSeq).containsExactly(NAME);
        assertThat(queryService.getLinks(null, null, null, null, "ON_HOLD", null, null, null, null).content())
                .extracting(TransactionLinkItem::aptSeq).containsExactly(NO_SOURCE);
        assertThat(queryService.getLinks(null, null, null, null, "UNREVIEWED", null, null, null, null).totalElements())
                .isEqualTo(4);

        fixtures.source(trade("알파", NAME, "", LocalDate.of(2024, 9, 9), 6, "개포로", "00100", "2005"));

        assertThat(queryService.getLinks(null, null, null, null, "STALE", null, null, null, null).content())
                .extracting(TransactionLinkItem::aptSeq).containsExactly(NAME);
        assertThat(queryService.getLinks(null, null, null, null, "ON_HOLD", null, null, null, null).content())
                .as("보류는 근거가 바뀌어도 그대로").extracting(TransactionLinkItem::aptSeq).containsExactly(NO_SOURCE);
    }

    @Test
    void 연결_거래_조회는_원문을_함께_돌려주고_원문이_없으면_false다() {
        PageResponse<LinkTransactionItem> withSource = queryService.getLinkTransactions(PARTIAL, null, gaepoXi, null, null);
        assertThat(withSource.content()).singleElement().satisfies(item -> {
            assertThat(item.sourceAvailable()).isTrue();
            assertThat(item.source().get("aptNm").asText()).isEqualTo("개포자이르네");
            assertThat(item.matchMethod()).isEqualTo("NAME_PARTIAL");
        });
        PageResponse<LinkTransactionItem> withoutSource = queryService.getLinkTransactions(NO_SOURCE, "", null, 0, 1);
        assertThat(withoutSource.totalElements()).isEqualTo(2);
        assertThat(withoutSource.totalPages()).isEqualTo(2);
        assertThat(withoutSource.content()).singleElement().satisfies(item -> {
            assertThat(item.sourceAvailable()).isFalse();
            assertThat(item.source()).isNull();
        });
    }

    @Test
    void 원문_표본에는_매처와_같은_정제_기준_값을_붙인다() {
        TransactionLinkItem partial = queryService.getLinks(null, PARTIAL, null, null, null, null, null, null, null)
                .content().get(0);

        MatchKeySet keys = partial.sourceSample().matchKeys();
        assertThat(keys.roadAddress()).isEqualTo(
                new MatchKeyValue("11680|언주로7길|6|0", "강남구 언주로7길 6", "언주로7길 00006-00000")
        );
        assertThat(keys.legalDong()).isEqualTo(new MatchKeyValue("1168010300", "개포동", "개포동 (1168010300)"));
        assertThat(keys.name()).as("동 이름 접두(개포)를 뗀 정규화 단지명")
                .isEqualTo(new MatchKeyValue("자이르네", "자이르네", "개포자이르네"));
        TransactionLinkItem noSource = queryService.getLinks(null, NO_SOURCE, null, null, null, null, null, null, null)
                .content().get(0);
        assertThat(noSource.sourceSample()).isNull();
    }

    @Test
    void 연결_아파트에는_224_상세와_같은_정제_기준_값을_붙인다() {
        TransactionLinkItem partial = queryService.getLinks(null, PARTIAL, null, null, null, null, null, null, null)
                .content().get(0);

        MatchKeySet keys = partial.apartment().matchKeys();
        assertThat(keys.roadAddress()).isEqualTo(new MatchKeyValue(
                "11680|개포로109길|69|0", "강남구 개포로109길 69", "서울특별시 강남구 개포로109길 69"
        ));
        assertThat(keys.legalDong()).isEqualTo(new MatchKeyValue("1168010300", "개포동", "개포동 (1168010300)"));
        assertThat(keys.name()).as("동 이름 접두(개포)와 접미(아파트)를 뗀 정규화 단지명")
                .isEqualTo(new MatchKeyValue("자이", "자이", "개포자이아파트"));
        assertThat(keys).as("224 상세 matchKeys와 같은 계산")
                .isEqualTo(MatchKeySets.ofApartment(
                        "개포자이아파트", "서울특별시 강남구 개포로109길 69", "개포동", "1168010300", "11680"
                ));
        TransactionLinkItem noSource = queryService.getLinks(null, NO_SOURCE, null, null, null, null, null, null, null)
                .content().get(0);
        assertThat(noSource.sourceSample()).as("원문이 없어도 아파트 쪽 기준 값은 있다").isNull();
        assertThat(noSource.apartment().matchKeys().roadAddress().key()).isEqualTo("11680|개포로|100|0");
    }

    @Test
    void apartmentId_필터는_그_아파트에_붙은_연결만_다른_필터와_AND로_준다() {
        PageResponse<TransactionLinkItem> alphaLinks = queryService.getLinks(
                null, null, alpha, null, null, null, null, null, 0, 20
        );

        assertThat(alphaLinks.totalElements()).isEqualTo(3);
        assertThat(alphaLinks.content()).extracting(TransactionLinkItem::aptSeq)
                .containsExactlyInAnyOrder(NAME, NO_SOURCE, DONG);
        assertThat(alphaLinks.content()).allSatisfy(item -> assertThat(item.apartment().id()).isEqualTo(alpha));
        assertThat(queryService.getLinks(null, DONG, beta, null, null, null, null, null, null, null).content())
                .singleElement().satisfies(item -> {
                    assertThat(item.aptDong()).isEqualTo("101");
                    assertThat(item.apartment().id()).isEqualTo(beta);
                });
        assertThat(queryService.getLinks(null, null, gaepoXi, null, null, null, "BUILD_YEAR_GAP", null, null, null)
                .content()).as("경고 필터 경로").extracting(TransactionLinkItem::aptSeq).containsExactly(PARTIAL);
        assertThat(queryService.getLinks(null, null, alpha, null, null, null, "BUILD_YEAR_GAP", null, null, null)
                .totalElements()).isZero();
        assertThat(queryService.getLinks(null, null, 987_654_321L, null, null, null, null, null, null, null)
                .totalElements()).isZero();
    }

    @Test
    void apartmentId가_1_미만이면_400이다() {
        Throwable zero = catchThrowable(() -> queryService.getLinks(null, null, 0L, null, null, null, null, null, null, null));

        assertThat(zero).isInstanceOfSatisfying(BusinessException.class, exception -> {
            assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
            assertThat(exception.getData()).containsEntry("field", "apartmentId");
        });
    }

    @Test
    void 필터_형식이_틀리면_400이다() {
        Throwable status = catchThrowable(() -> queryService.getLinks(null, null, null, null, "WRONG", null, null, null, null));
        Throwable warning = catchThrowable(() -> queryService.getLinks(null, null, null, null, null, "WRONG", null, null, null));
        Throwable size = catchThrowable(() -> queryService.getLinks(null, null, null, null, null, null, null, 0, 101));

        assertThat(status).isInstanceOf(BusinessException.class);
        assertThat(((BusinessException) status).getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
        assertThat(((BusinessException) warning).getData()).containsEntry("field", "warning");
        assertThat(((BusinessException) size).getData()).containsEntry("field", "size");
    }
}
