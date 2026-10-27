package com.ssafy.ssabangpalbang.batch.matching;

import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.function.UnaryOperator;

/**
 * 매칭 스냅샷을 만든다. 조회는 아파트 1회 + 병합 흡수 별칭 1회 + 수동 규칙 1회뿐이다. 스냅샷 수명(Job 1회)과 빈 범위는
 * 호출하는 Job(160)이 정한다. 수동 규칙 조회는 지운 규칙(V40 {@code deleted_at})도 함께 읽는다(자동 매칭 금지 표시,
 * 2026-10-21 사용자 결정 D2). 흡수 별칭(V70 {@code apartment_kapt_alias}, ABSORBED, S15P31F104-238)은 흡수된 단지의
 * 이름·주소를 대표 아파트 id의 후보로 넣는다(시군구는 대표 아파트 값, 병합은 같은 시군구끼리만 한다).
 */
@Component
@RequiredArgsConstructor
public class ApartmentMatchSnapshotLoader {

    private static final Logger log = LoggerFactory.getLogger(ApartmentMatchSnapshotLoader.class);

    static final String APARTMENT_SQL = """
            SELECT id, name, address, dong_name, legal_dong_code, district_code
            FROM apartment
            """;
    static final String ABSORBED_ALIAS_SQL = """
            SELECT k.apartment_id AS id, k.name, k.address, k.dong_name, k.legal_dong_code, a.district_code
            FROM apartment_kapt_alias k
            JOIN apartment a ON a.id = k.apartment_id
            WHERE k.role = 'ABSORBED'
            """;
    static final String MATCH_RULE_SQL = """
            SELECT apt_seq, apt_dong, apartment_id, deleted_at IS NOT NULL AS deleted
            FROM apartment_match_rule
            """;

    private static final RowMapper<ApartmentRow> APARTMENT_ROW_MAPPER = (resultSet, rowNumber) -> new ApartmentRow(
            resultSet.getLong("id"),
            resultSet.getString("name"),
            resultSet.getString("address"),
            resultSet.getString("dong_name"),
            resultSet.getString("legal_dong_code"),
            resultSet.getString("district_code")
    );

    private final JdbcTemplate jdbcTemplate;

    public ApartmentMatchSnapshot load() {
        return load(UnaryOperator.identity());
    }

    /**
     * 수동 규칙 목록을 바꿔 스냅샷을 만든다(S15P31F104-226 재연결 미리보기: 규칙을 저장하기 전에 "저장했다면"의 판정을 계산한다).
     * DB는 바꾸지 않는다. 조회 횟수는 {@link #load()}와 같다.
     *
     * @param rulesOverride DB에서 읽은 규칙(살아 있는 규칙·지운 규칙) → 판정에 쓸 규칙
     */
    public ApartmentMatchSnapshot load(UnaryOperator<List<MatchRuleRow>> rulesOverride) {
        List<ApartmentRow> apartments = jdbcTemplate.query(APARTMENT_SQL, APARTMENT_ROW_MAPPER);
        List<ApartmentRow> absorbedAliases = jdbcTemplate.query(ABSORBED_ALIAS_SQL, APARTMENT_ROW_MAPPER);
        List<MatchRuleRow> loaded = jdbcTemplate.query(
                MATCH_RULE_SQL,
                (resultSet, rowNumber) -> new MatchRuleRow(
                        resultSet.getString("apt_seq"),
                        resultSet.getString("apt_dong"),
                        resultSet.getLong("apartment_id"),
                        resultSet.getBoolean("deleted")
                )
        );
        List<MatchRuleRow> rules = rulesOverride.apply(loaded);
        ApartmentMatchSnapshot snapshot = ApartmentMatchSnapshot.of(apartments, absorbedAliases, rules);
        log.info("[batch-matching] 매칭 스냅샷 생성: 아파트 {}건, 흡수 별칭 {}건, 수동 규칙 {}건, 지운 규칙 {}건, matcherVersion={}",
                snapshot.apartmentCount(), snapshot.aliasCount(), snapshot.ruleCount(), snapshot.deletedRuleCount(),
                ApartmentMatcher.MATCHER_VERSION);
        return snapshot;
    }
}
