package com.ssafy.ssabangpalbang.apartment.admin.transfer;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * 수동 단지 삭제·이관(2026-10-26 결정 D1) JDBC 접근. 변경 메서드는 호출자 트랜잭션 안에서 부른다.
 */
@Repository
@RequiredArgsConstructor
public class ApartmentTransferRepository {

    private final JdbcTemplate jdbcTemplate;

    /**
     * 이 아파트에 붙은 저장 거래 수를 {@code (apt_seq, apt_dong)}별로 센다(aptSeq·동 오름차순). 저장 값은 앞뒤 공백을 뗀 값이다.
     * {@code apt_seq}가 없는 거래(재적재 전 행)는 aptSeq 빈 문자열로 묶는다.
     */
    public List<TransactionKeyCount> countTransactionsByKey(long apartmentId) {
        return jdbcTemplate.query("""
                        SELECT COALESCE(apt_seq, '') AS apt_seq, COALESCE(apt_dong, '') AS apt_dong, COUNT(*) AS transaction_count
                        FROM apartment_transaction
                        WHERE apartment_id = ?
                        GROUP BY COALESCE(apt_seq, ''), COALESCE(apt_dong, '')
                        ORDER BY 1, 2
                        """,
                (resultSet, rowNumber) -> new TransactionKeyCount(
                        resultSet.getString("apt_seq"),
                        resultSet.getString("apt_dong"),
                        resultSet.getInt("transaction_count")
                ),
                apartmentId
        );
    }

    /** 이 aptSeq들의 살아 있는 수동 매칭 규칙(aptSeq·동 오름차순). */
    public List<LiveRule> findLiveRules(Collection<String> aptSeqs) {
        if (aptSeqs.isEmpty()) {
            return List.of();
        }
        return jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement("""
                            SELECT id, apt_seq, apt_dong, apartment_id
                            FROM apartment_match_rule
                            WHERE deleted_at IS NULL
                              AND apt_seq = ANY (?)
                            ORDER BY apt_seq, apt_dong, id
                            """);
                    statement.setArray(1, connection.createArrayOf("varchar", aptSeqs.toArray()));
                    return statement;
                },
                (resultSet, rowNumber) -> new LiveRule(
                        resultSet.getLong("id"),
                        resultSet.getString("apt_seq"),
                        resultSet.getString("apt_dong"),
                        resultSet.getLong("apartment_id")
                )
        );
    }

    /**
     * 이 아파트를 가리키는 지운 수동 매칭 규칙(V40 소프트 삭제, "이 아파트에 자동 매칭하지 않음" 표시)을 지우고 지운 행을 돌려준다(id 오름차순).
     * 호출자 트랜잭션 안에서 부른다. 이관에서 수동 단지가 없어지면 이 표시는 뜻이 없고, 대상 아파트로 옮기면 그 aptSeq(+동) 거래가 대상에
     * 자동 매칭되지 않아 다음 수집이 대상의 저장 거래를 떼어낸다(2026-10-26 round1 N1).
     */
    public List<DiscardedRule> deleteDeletedRules(long apartmentId) {
        List<DiscardedRule> rows = jdbcTemplate.query("""
                        DELETE FROM apartment_match_rule
                        WHERE apartment_id = ?
                          AND deleted_at IS NOT NULL
                        RETURNING id, apt_seq, apt_dong, deleted_at
                        """,
                (resultSet, rowNumber) -> new DiscardedRule(
                        resultSet.getLong("id"),
                        resultSet.getString("apt_seq"),
                        resultSet.getString("apt_dong"),
                        resultSet.getObject("deleted_at", OffsetDateTime.class).toInstant().toString()
                ),
                apartmentId
        );
        return rows.stream().sorted(Comparator.comparingLong(DiscardedRule::id)).toList();
    }

    public long insertHistory(
            long manualApartmentId,
            long targetApartmentId,
            String manualSnapshotJson,
            String ruleRelinksJson,
            List<Long> relinkHistoryIds,
            String movedCountsJson,
            String deletedCountsJson,
            String reason,
            Long transferredBy
    ) {
        Long id = jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement("""
                            INSERT INTO apartment_transfer_history (
                                manual_apartment_id, target_apartment_id, manual_snapshot, rule_relinks,
                                relink_history_ids, moved_counts, deleted_counts, reason, transferred_by, transferred_at
                            ) VALUES (?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, now())
                            RETURNING id
                            """);
                    statement.setLong(1, manualApartmentId);
                    statement.setLong(2, targetApartmentId);
                    statement.setString(3, manualSnapshotJson);
                    statement.setString(4, ruleRelinksJson);
                    statement.setArray(5, connection.createArrayOf("bigint", relinkHistoryIds.toArray(Long[]::new)));
                    statement.setString(6, movedCountsJson);
                    statement.setString(7, deletedCountsJson);
                    statement.setString(8, reason);
                    statement.setObject(9, transferredBy, Types.BIGINT);
                    return statement;
                },
                resultSet -> resultSet.next() ? resultSet.getLong(1) : null
        );
        if (id == null) {
            throw new IllegalStateException("이관 이력 INSERT가 id를 돌려주지 않았습니다.");
        }
        return id;
    }

    /** 저장 거래 수({@code (apt_seq, apt_dong)} 묶음). {@code aptSeq}가 빈 문자열이면 aptSeq 없는 거래다. */
    public record TransactionKeyCount(String aptSeq, String aptDong, int count) {
    }

    /** 살아 있는 수동 매칭 규칙. {@code aptDong}이 빈 문자열이면 단지 전체 규칙이다. */
    public record LiveRule(long id, String aptSeq, String aptDong, long apartmentId) {
    }

    /** 이관에서 지운 "지운 수동 매칭 규칙" 1행. {@code deletedAt}은 원래 소프트 삭제 시각(ISO-8601 UTC). */
    public record DiscardedRule(long id, String aptSeq, String aptDong, String deletedAt) {
    }
}
