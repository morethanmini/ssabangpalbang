package com.ssafy.ssabangpalbang.batch.matching;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * 수동 매칭 규칙({@code apartment_match_rule}) 삭제용 JDBC 접근(2026-10-21 사용자 결정 D2). 호출자 트랜잭션 안에서 쓴다.
 * 규칙 키는 매칭 스냅샷과 같이 앞뒤 공백을 제거해 비교한다(저장된 실거래 {@code apt_seq}·{@code apt_dong}은 정규화 값이다).
 */
@Repository
@RequiredArgsConstructor
public class ApartmentMatchRuleRepository {

    private final JdbcTemplate jdbcTemplate;

    /** 규칙 1행을 잠그고 읽는다. 없으면 빈 값. */
    public Optional<RuleRow> lockById(long ruleId) {
        return jdbcTemplate.query("""
                        SELECT id, btrim(apt_seq) AS apt_seq, btrim(apt_dong) AS apt_dong, apartment_id,
                               deleted_at IS NOT NULL AS deleted
                        FROM apartment_match_rule
                        WHERE id = ?
                        FOR UPDATE
                        """,
                (resultSet, rowNumber) -> new RuleRow(
                        resultSet.getLong("id"),
                        resultSet.getString("apt_seq"),
                        resultSet.getString("apt_dong"),
                        resultSet.getLong("apartment_id"),
                        resultSet.getBoolean("deleted")
                ),
                ruleId
        ).stream().findFirst();
    }

    /** 살아 있는 규칙을 소프트 삭제한다. 바꾼 행 수(0 또는 1)를 돌려준다. */
    public int softDelete(long ruleId) {
        return jdbcTemplate.update("""
                UPDATE apartment_match_rule
                SET deleted_at = now(),
                    updated_at = now()
                WHERE id = ? AND deleted_at IS NULL
                """, ruleId);
    }

    /**
     * 그 규칙으로 단지에 붙어 있는 실거래를 잠그고 읽는다({@code match_method='MANUAL_RULE'}, 같은 aptSeq·같은 아파트).
     * 동 규칙이면 같은 동 거래만, 단지 전체 규칙이면 살아 있는 동 규칙이 따로 있는 동의 거래는 뺀다(그 거래는 동 규칙으로
     * 붙었다, 매처의 동 → 단지 전체 순서). 결손 payload를 다시 만들 수 있도록 붙어 있던 아파트의 법정동·시군구 코드도 읽는다.
     */
    public List<AttachedTransaction> lockAttachedTransactions(RuleRow rule) {
        String sql = """
                SELECT t.dedup_key, t.apt_seq, t.apt_dong, t.deal_date, t.exclusive_area, t.price, t.floor,
                       t.is_canceled, t.canceled_date, a.legal_dong_code, a.district_code
                FROM apartment_transaction t
                JOIN apartment a ON a.id = t.apartment_id
                """ + attachedCondition(rule) + """
                ORDER BY t.id
                FOR UPDATE OF t
                """;
        return jdbcTemplate.query(sql, (resultSet, rowNumber) -> new AttachedTransaction(
                resultSet.getString("dedup_key"),
                resultSet.getString("apt_seq"),
                resultSet.getString("apt_dong"),
                resultSet.getObject("deal_date", LocalDate.class),
                resultSet.getBigDecimal("exclusive_area"),
                (Long) resultSet.getObject("price"),
                (Integer) resultSet.getObject("floor"),
                resultSet.getBoolean("is_canceled"),
                resultSet.getObject("canceled_date", LocalDate.class),
                resultSet.getString("legal_dong_code"),
                resultSet.getString("district_code")
        ), attachedParameters(rule));
    }

    /** 규칙 1행을 잠그지 않고 읽는다(삭제 미리보기, S15P31F104-207). 없으면 빈 값. */
    public Optional<RuleRow> findById(long ruleId) {
        return jdbcTemplate.query("""
                        SELECT id, btrim(apt_seq) AS apt_seq, btrim(apt_dong) AS apt_dong, apartment_id,
                               deleted_at IS NOT NULL AS deleted
                        FROM apartment_match_rule
                        WHERE id = ?
                        """,
                (resultSet, rowNumber) -> new RuleRow(
                        resultSet.getLong("id"),
                        resultSet.getString("apt_seq"),
                        resultSet.getString("apt_dong"),
                        resultSet.getLong("apartment_id"),
                        resultSet.getBoolean("deleted")
                ),
                ruleId
        ).stream().findFirst();
    }

    /**
     * 그 규칙으로 붙어 있는 실거래 수(잠그지 않음, 207 삭제 미리보기). {@link #lockAttachedTransactions}와 같은 조건이라 바로
     * 삭제하면 떼어낼 수와 같다.
     */
    public int countAttachedTransactions(RuleRow rule) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*)\nFROM apartment_transaction t\n" + attachedCondition(rule),
                Integer.class,
                attachedParameters(rule)
        );
        return count == null ? 0 : count;
    }

    /**
     * 규칙으로 붙은 실거래 조건({@code t} = apartment_transaction). 동 규칙이면 같은 동 거래만, 단지 전체 규칙이면 살아 있는 동
     * 규칙이 따로 있는 동의 거래는 뺀다(그 거래는 동 규칙으로 붙었다, 매처의 동 → 단지 전체 순서).
     */
    private static String attachedCondition(RuleRow rule) {
        String base = """
                WHERE t.match_method = 'MANUAL_RULE'
                  AND t.apartment_id = ?
                  AND t.apt_seq = ?
                """;
        if (!rule.aptDong().isEmpty()) {
            return base + """
                      AND t.apt_dong = ?
                    """;
        }
        return base + """
                  AND NOT EXISTS (
                      SELECT 1
                      FROM apartment_match_rule live
                      WHERE live.deleted_at IS NULL
                        AND btrim(live.apt_dong) <> ''
                        AND btrim(live.apt_seq) = t.apt_seq
                        AND btrim(live.apt_dong) = t.apt_dong
                  )
                """;
    }

    private static Object[] attachedParameters(RuleRow rule) {
        return rule.aptDong().isEmpty()
                ? new Object[]{rule.apartmentId(), rule.aptSeq()}
                : new Object[]{rule.apartmentId(), rule.aptSeq(), rule.aptDong()};
    }

    /** 규칙 1행. 키는 앞뒤 공백을 제거한 값이다. */
    public record RuleRow(long id, String aptSeq, String aptDong, long apartmentId, boolean deleted) {
    }

    /**
     * 규칙으로 붙어 있던 실거래 1행과, 붙어 있던 아파트의 코드.
     *
     * @param legalDongCode 붙어 있던 아파트의 법정동코드(10자리 기대, 없을 수 있음)
     * @param districtCode  붙어 있던 아파트의 시군구 코드(5자리 기대, 없을 수 있음)
     */
    public record AttachedTransaction(
            String dedupKey,
            String aptSeq,
            String aptDong,
            LocalDate dealDate,
            BigDecimal exclusiveArea,
            Long price,
            Integer floor,
            boolean canceled,
            LocalDate canceledDate,
            String legalDongCode,
            String districtCode
    ) {
    }
}
