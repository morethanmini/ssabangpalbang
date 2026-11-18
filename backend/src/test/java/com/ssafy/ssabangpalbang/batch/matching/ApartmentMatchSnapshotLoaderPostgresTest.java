package com.ssafy.ssabangpalbang.batch.matching;

import com.ssafy.ssabangpalbang.batch.gap.GapReasonCode;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult.Matched;
import com.ssafy.ssabangpalbang.batch.matching.MatchResult.Unmatched;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * S15P31F104-159 로더 계약: Flyway 적용 스키마의 {@code apartment}·{@code apartment_match_rule}과 238 병합 흡수 별칭
 * ({@code apartment_kapt_alias})을 쿼리 3회로 읽어 스냅샷을 만들고, 그 뒤 매칭은 DB를 조회하지 않는다. 별칭 매칭 자체는
 * {@code ApartmentMatcherAliasTest}·{@code ApartmentSyncAliasPostgresTest}가 본다.
 */
@Tag("postgres")
@Testcontainers
class ApartmentMatchSnapshotLoaderPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = Be033PostgresContainerFactory.create();

    private static JdbcTemplate jdbcTemplate;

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
    }

    @AfterEach
    void cleanup() {
        jdbcTemplate.update("DELETE FROM apartment_match_rule WHERE apt_seq LIKE 'T159-%'");
        jdbcTemplate.update("DELETE FROM apartment WHERE complex_code LIKE 'T159-%'");
    }

    @Test
    @SuppressWarnings("unchecked")
    void 아파트와_흡수_별칭과_수동_규칙을_쿼리_3회로_읽고_매칭_중에는_조회하지_않는다() {
        long woosung101 = insertApartment("T159-1", "등촌우성101동", "서울특별시 강서구 화곡로68길 115",
                "11500", "화곡동", "1150010300");
        long woosung102 = insertApartment("T159-2", "등촌우성102동", "서울특별시 강서구 화곡로68길 103",
                "11500", "화곡동", "1150010300");
        long jibunOnly = insertApartment("T159-3", "화곡푸르지오", "서울특별시 강서구 화곡동 123-4",
                "11500", "화곡동", "1150010300");
        long manual = insertApartment("T159-MANUAL", "수동등록단지", null, null, null, null);
        jdbcTemplate.update(
                "INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES (?, ?, ?)",
                "T159-SEQ", "", manual
        );
        jdbcTemplate.update(
                "INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES (?, ?, ?)",
                "T159-SEQ", "101", woosung101
        );
        Integer apartmentTotal = jdbcTemplate.queryForObject("SELECT count(*) FROM apartment", Integer.class);
        Integer ruleTotal = jdbcTemplate.queryForObject("SELECT count(*) FROM apartment_match_rule", Integer.class);

        JdbcTemplate spied = spy(jdbcTemplate);
        ApartmentMatchSnapshot snapshot = new ApartmentMatchSnapshotLoader(spied).load();
        // spy는 내부 위임 호출도 기록하므로 RowMapper 오버로드 호출 수만 센다.
        verify(spied, times(3)).query(anyString(), any(RowMapper.class));
        clearInvocations(spied);
        ApartmentMatcher matcher = new ApartmentMatcher(snapshot);

        assertThat(snapshot.apartmentCount()).isEqualTo(apartmentTotal);
        assertThat(snapshot.ruleCount()).isEqualTo(ruleTotal);
        assertThat(matcher.match(trade("등촌우성", "", "", "화곡로68길", "00103", "00000")))
                .isEqualTo(new Matched(woosung102, MatchMethod.ROAD_ADDRESS, ApartmentMatcher.MATCHER_VERSION));
        assertThat(matcher.match(trade("화곡 푸르지오", null, null, null, null, null)))
                .isEqualTo(new Matched(jibunOnly, MatchMethod.NAME, ApartmentMatcher.MATCHER_VERSION));
        assertThat(matcher.match(trade("무관", "T159-SEQ", "101", null, null, null)))
                .isEqualTo(new Matched(woosung101, MatchMethod.MANUAL_RULE, ApartmentMatcher.MATCHER_VERSION));
        assertThat(matcher.match(trade("무관", "T159-SEQ", "205", null, null, null)))
                .isEqualTo(new Matched(manual, MatchMethod.MANUAL_RULE, ApartmentMatcher.MATCHER_VERSION));
        MatchResult notFound = matcher.match(trade("없는단지", "T159-NONE", "", null, null, null));
        assertThat(notFound).isInstanceOf(Unmatched.class);
        assertThat(((Unmatched) notFound).reasonCode()).isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);

        verifyNoInteractions(spied);
    }

    @Test
    @SuppressWarnings("unchecked")
    void 지운_규칙도_같은_규칙_조회로_읽어_쿼리는_3회이고_그_아파트로의_자동_매칭을_막는다() {
        long woosung102 = insertApartment("T159-D2", "등촌우성102동", "서울특별시 강서구 화곡로68길 103",
                "11500", "화곡동", "1150010300");
        long other = insertApartment("T159-D3", "다른단지", "서울특별시 강서구 화곡로68길 200",
                "11500", "화곡동", "1150010300");
        // 같은 키를 두 번 만들고 지운 뒤(V40 부분 UNIQUE라 삭제된 규칙은 여러 개 쌓일 수 있다) 다른 키는 살아 있다.
        for (int i = 0; i < 2; i++) {
            jdbcTemplate.update("""
                    INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id, deleted_at)
                    VALUES ('T159-DEL', '', ?, now())
                    """, woosung102);
        }
        jdbcTemplate.update(
                "INSERT INTO apartment_match_rule (apt_seq, apt_dong, apartment_id) VALUES ('T159-LIVE', '', ?)", other
        );
        Integer liveTotal = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM apartment_match_rule WHERE deleted_at IS NULL", Integer.class
        );

        JdbcTemplate spied = spy(jdbcTemplate);
        ApartmentMatchSnapshot snapshot = new ApartmentMatchSnapshotLoader(spied).load();
        verify(spied, times(3)).query(anyString(), any(RowMapper.class));
        clearInvocations(spied);
        ApartmentMatcher matcher = new ApartmentMatcher(snapshot);

        assertThat(snapshot.ruleCount()).as("살아 있는 규칙만 수동 매칭에 쓴다").isEqualTo(liveTotal);
        assertThat(snapshot.deletedRuleCount()).isEqualTo(1);
        MatchResult blocked = matcher.match(trade("무관", "T159-DEL", "101", "화곡로68길", "00103", "00000"));
        assertThat(blocked).isInstanceOf(Unmatched.class);
        assertThat(((Unmatched) blocked).reasonCode()).isEqualTo(GapReasonCode.APARTMENT_NOT_FOUND);
        assertThat(matcher.match(trade("무관", "T159-DEL", "", "화곡로68길", "00200", "00000")))
                .isEqualTo(new Matched(other, MatchMethod.ROAD_ADDRESS, ApartmentMatcher.MATCHER_VERSION));
        assertThat(matcher.match(trade("무관", "T159-LIVE", "", null, null, null)))
                .isEqualTo(new Matched(other, MatchMethod.MANUAL_RULE, ApartmentMatcher.MATCHER_VERSION));
        verifyNoInteractions(spied);
    }

    private static TradeMatchInput trade(
            String aptNm,
            String aptSeq,
            String aptDong,
            String roadNm,
            String bonbun,
            String bubun
    ) {
        return new TradeMatchInput("11500", "10300", "화곡동", aptNm, aptSeq, aptDong, roadNm, bonbun, bubun);
    }

    private static long insertApartment(
            String complexCode,
            String name,
            String address,
            String districtCode,
            String dongName,
            String legalDongCode
    ) {
        return jdbcTemplate.queryForObject("""
                        INSERT INTO apartment (
                            complex_code, name, address, district_code, dong_name, legal_dong_code, longitude, latitude
                        ) VALUES (?, ?, ?, ?, ?, ?, 126.85, 37.55)
                        RETURNING id
                        """,
                Long.class,
                complexCode, name, address, districtCode, dongName, legalDongCode
        );
    }
}
