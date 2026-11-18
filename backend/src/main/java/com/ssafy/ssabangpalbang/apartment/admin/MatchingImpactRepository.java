package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.ApartmentRow;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchSnapshot.MatchRuleRow;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

/**
 * 매칭 영향 경고({@link ManualMatchingImpactCalculator})용 조회. 159 매칭 스냅샷 로더와 같은 컬럼을 시군구 범위로만 읽는다.
 */
@Repository
@RequiredArgsConstructor
public class MatchingImpactRepository {

    private static final RowMapper<ApartmentRow> APARTMENT_ROW_MAPPER = (resultSet, rowNumber) -> new ApartmentRow(
            resultSet.getLong("id"),
            resultSet.getString("name"),
            resultSet.getString("address"),
            resultSet.getString("dong_name"),
            resultSet.getString("legal_dong_code"),
            resultSet.getString("district_code")
    );

    private final JdbcTemplate jdbcTemplate;

    /** 이 시군구들의 아파트(매칭 스냅샷 컬럼). */
    public List<ApartmentRow> findApartments(Collection<String> districtCodes) {
        return jdbcTemplate.query(
                connection -> statement(connection.prepareStatement("""
                        SELECT id, name, address, dong_name, legal_dong_code, district_code
                        FROM apartment
                        WHERE district_code = ANY (?)
                        """), districtCodes),
                APARTMENT_ROW_MAPPER
        );
    }

    /** 이 시군구들의 병합 흡수 별칭(대표 아파트 id의 후보, S15P31F104-238). */
    public List<ApartmentRow> findAbsorbedAliases(Collection<String> districtCodes) {
        return jdbcTemplate.query(
                connection -> statement(connection.prepareStatement("""
                        SELECT k.apartment_id AS id, k.name, k.address, k.dong_name, k.legal_dong_code, a.district_code
                        FROM apartment_kapt_alias k
                        JOIN apartment a ON a.id = k.apartment_id
                        WHERE k.role = 'ABSORBED'
                          AND a.district_code = ANY (?)
                        """), districtCodes),
                APARTMENT_ROW_MAPPER
        );
    }

    /** 수동 규칙 전체(살아 있는 규칙·지운 규칙). 매칭 스냅샷과 같다. */
    public List<MatchRuleRow> findMatchRules() {
        return jdbcTemplate.query("""
                        SELECT apt_seq, apt_dong, apartment_id, deleted_at IS NOT NULL AS deleted
                        FROM apartment_match_rule
                        """,
                (resultSet, rowNumber) -> new MatchRuleRow(
                        resultSet.getString("apt_seq"),
                        resultSet.getString("apt_dong"),
                        resultSet.getLong("apartment_id"),
                        resultSet.getBoolean("deleted")
                )
        );
    }

    /**
     * 이 시군구들 아파트에 붙은 자동 매칭 저장 거래(수동 규칙 거래 제외)와 그 거래의 최근 원문 payload(없으면 null)를 하나씩 넘긴다.
     */
    public void forEachAutoMatchedTransaction(Collection<String> districtCodes, Consumer<StoredTransaction> consumer) {
        jdbcTemplate.query(
                connection -> statement(connection.prepareStatement("""
                        SELECT t.apartment_id, t.match_method, s.payload::text AS payload
                        FROM apartment_transaction t
                        JOIN apartment a ON a.id = t.apartment_id
                        LEFT JOIN LATERAL (
                            SELECT r.payload
                            FROM transaction_source_record r
                            WHERE r.dedup_key = t.dedup_key
                            ORDER BY r.last_seen_at DESC, r.id DESC
                            LIMIT 1
                        ) s ON TRUE
                        WHERE a.district_code = ANY (?)
                          AND t.match_method IS DISTINCT FROM 'MANUAL_RULE'
                        """), districtCodes),
                (RowCallbackHandler) resultSet -> consumer.accept(new StoredTransaction(
                        resultSet.getLong("apartment_id"),
                        resultSet.getString("match_method"),
                        resultSet.getString("payload")
                ))
        );
    }

    private static PreparedStatement statement(PreparedStatement statement, Collection<String> districtCodes)
            throws SQLException {
        statement.setArray(1, statement.getConnection().createArrayOf("varchar", districtCodes.toArray()));
        return statement;
    }

    /** 저장 거래 1건. {@code payloadJson}은 최근 원문({@code transaction_source_record.payload}), 없으면 null. */
    public record StoredTransaction(long apartmentId, String matchMethod, String payloadJson) {
    }
}
