package com.ssafy.ssabangpalbang.batch.matching;

import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 매칭 스냅샷을 만든다. 조회는 아파트 1회 + 수동 규칙 1회뿐이다. 스냅샷 수명(Job 1회)과 빈 범위는 호출하는
 * Job(160)이 정한다. 수동 규칙 조회는 지운 규칙(V40 {@code deleted_at})도 함께 읽는다(자동 매칭 금지 표시, 2026-10-21
 * 사용자 결정 D2). 그래서 쿼리 수는 그대로 2회다.
 */
@Component
@RequiredArgsConstructor
public class ApartmentMatchSnapshotLoader {

    private static final Logger log = LoggerFactory.getLogger(ApartmentMatchSnapshotLoader.class);

    static final String APARTMENT_SQL = """
            SELECT id, name, address, dong_name, legal_dong_code, district_code
            FROM apartment
            """;
    static final String MATCH_RULE_SQL = """
            SELECT apt_seq, apt_dong, apartment_id, deleted_at IS NOT NULL AS deleted
            FROM apartment_match_rule
            """;

    private final JdbcTemplate jdbcTemplate;

    public ApartmentMatchSnapshot load() {
        List<ApartmentRow> apartments = jdbcTemplate.query(
                APARTMENT_SQL,
                (resultSet, rowNumber) -> new ApartmentRow(
                        resultSet.getLong("id"),
                        resultSet.getString("name"),
                        resultSet.getString("address"),
                        resultSet.getString("dong_name"),
                        resultSet.getString("legal_dong_code"),
                        resultSet.getString("district_code")
                )
        );
        List<MatchRuleRow> rules = jdbcTemplate.query(
                MATCH_RULE_SQL,
                (resultSet, rowNumber) -> new MatchRuleRow(
                        resultSet.getString("apt_seq"),
                        resultSet.getString("apt_dong"),
                        resultSet.getLong("apartment_id"),
                        resultSet.getBoolean("deleted")
                )
        );
        ApartmentMatchSnapshot snapshot = ApartmentMatchSnapshot.of(apartments, rules);
        log.info("[batch-matching] 매칭 스냅샷 생성: 아파트 {}건, 수동 규칙 {}건, 지운 규칙 {}건, matcherVersion={}",
                snapshot.apartmentCount(), snapshot.ruleCount(), snapshot.deletedRuleCount(),
                ApartmentMatcher.MATCHER_VERSION);
        return snapshot;
    }
}
