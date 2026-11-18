package com.ssafy.ssabangpalbang.batch.transaction;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * {@code apartment_transaction} 다중 VALUES UPSERT(docs/BATCH_INGEST.md 10.5). TransactionSyncJob Writer(160)와
 * 결손 재처리(161)가 같은 SQL을 쓴다.
 *
 * <ul>
 *   <li>키는 {@code dedup_key}, {@code collected_at}은 처음 저장할 때만 정한다.</li>
 *   <li>가격·해제·매칭 값이 실제로 바뀐 행만 UPDATE하고 {@code RETURNING (xmax = 0)}으로 INSERT/UPDATE를 구분한다.
 *       반환되지 않은 행은 변경없음이다.</li>
 *   <li>호출자의 트랜잭션 안에서 실행한다. 이 클래스는 트랜잭션을 열지 않는다.</li>
 * </ul>
 */
@Repository
public class TransactionUpsertRepository {

    // 행당 파라미터 12개. PostgreSQL 바인드 파라미터 한도(32,767)를 넘지 않도록 한 문장의 행 수를 제한한다.
    public static final int MAX_ROWS_PER_STATEMENT = 1000;

    private static final String UPSERT_PREFIX = """
            INSERT INTO apartment_transaction AS t (
                apartment_id, deal_date, exclusive_area, price, floor, is_canceled, canceled_date,
                dedup_key, apt_seq, apt_dong, match_method, matcher_version, collected_at, updated_at
            ) VALUES
            """;
    private static final String UPSERT_ROW = "(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now(), now())";
    private static final String UPSERT_SUFFIX = """

            ON CONFLICT (dedup_key) DO UPDATE SET
                apartment_id = EXCLUDED.apartment_id,
                price = EXCLUDED.price,
                is_canceled = EXCLUDED.is_canceled,
                canceled_date = EXCLUDED.canceled_date,
                apt_seq = EXCLUDED.apt_seq,
                apt_dong = EXCLUDED.apt_dong,
                match_method = EXCLUDED.match_method,
                matcher_version = EXCLUDED.matcher_version,
                updated_at = now()
            WHERE (
                t.apartment_id, t.price, t.is_canceled, t.canceled_date,
                t.apt_seq, t.apt_dong, t.match_method, t.matcher_version
            ) IS DISTINCT FROM (
                EXCLUDED.apartment_id, EXCLUDED.price, EXCLUDED.is_canceled, EXCLUDED.canceled_date,
                EXCLUDED.apt_seq, EXCLUDED.apt_dong, EXCLUDED.match_method, EXCLUDED.matcher_version
            )
            RETURNING t.dedup_key, (t.xmax = 0) AS inserted
            """;

    private final JdbcTemplate jdbcTemplate;

    public TransactionUpsertRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    /**
     * @param rows {@code dedup_key}가 서로 달라야 한다. 한 문장에 같은 키가 두 번 있으면 PostgreSQL이
     *             {@code ON CONFLICT ... cannot affect row a second time} 오류를 내므로 호출자가 먼저 합친다.
     * @return INSERT·UPDATE 행 수(변경없음은 어느 쪽에도 세지 않는다)
     */
    public UpsertCounts upsert(Collection<TransactionSyncItem.Upsert> rows) {
        if (rows.isEmpty()) {
            return new UpsertCounts(0, 0);
        }
        List<TransactionSyncItem.Upsert> list = List.copyOf(rows);
        requireDistinctKeys(list);
        int inserted = 0;
        int updated = 0;
        for (int start = 0; start < list.size(); start += MAX_ROWS_PER_STATEMENT) {
            List<TransactionSyncItem.Upsert> slice =
                    list.subList(start, Math.min(list.size(), start + MAX_ROWS_PER_STATEMENT));
            List<Boolean> changedRows = jdbcTemplate.query(
                    connection -> upsertStatement(connection, slice),
                    (resultSet, rowNumber) -> resultSet.getBoolean("inserted")
            );
            for (Boolean insertedRow : changedRows) {
                if (Boolean.TRUE.equals(insertedRow)) {
                    inserted++;
                } else {
                    updated++;
                }
            }
        }
        return new UpsertCounts(inserted, updated);
    }

    /**
     * 이미 저장된 거래를 단지에서 떼어낸다(행 삭제). {@code apartment_transaction.apartment_id}가 NOT NULL이라 미매칭 거래는
     * 행으로 둘 수 없다. 호출자가 같은 트랜잭션에서 같은 키의 PENDING 결손을 기록해야 한다(2026-10-21 사용자 결정 D2).
     *
     * @return 삭제한 행 수
     */
    public int deleteByDedupKeys(Collection<String> dedupKeys) {
        if (dedupKeys.isEmpty()) {
            return 0;
        }
        return jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(
                    "DELETE FROM apartment_transaction WHERE dedup_key = ANY (?)"
            );
            statement.setArray(1, connection.createArrayOf("varchar", dedupKeys.toArray()));
            return statement;
        });
    }

    private static void requireDistinctKeys(List<TransactionSyncItem.Upsert> rows) {
        Set<String> keys = new HashSet<>();
        for (TransactionSyncItem.Upsert row : rows) {
            if (!keys.add(row.dedupKey())) {
                throw new IllegalArgumentException("같은 dedup_key가 두 번 들어왔습니다. 호출자가 먼저 합쳐야 합니다.");
            }
        }
    }

    private static PreparedStatement upsertStatement(
            Connection connection,
            List<TransactionSyncItem.Upsert> upserts
    ) throws SQLException {
        StringBuilder sql = new StringBuilder(UPSERT_PREFIX);
        for (int index = 0; index < upserts.size(); index++) {
            sql.append(index == 0 ? "    " : ",\n    ").append(UPSERT_ROW);
        }
        sql.append(UPSERT_SUFFIX);
        PreparedStatement statement = connection.prepareStatement(sql.toString());
        int parameter = 1;
        for (TransactionSyncItem.Upsert upsert : upserts) {
            TransactionRow row = upsert.row();
            statement.setLong(parameter++, row.apartmentId());
            statement.setObject(parameter++, row.dealDate());
            setDecimal(statement, parameter++, row.exclusiveArea());
            statement.setLong(parameter++, row.price());
            setInteger(statement, parameter++, row.floor());
            statement.setBoolean(parameter++, row.canceled());
            setDate(statement, parameter++, row.canceledDate());
            statement.setString(parameter++, upsert.dedupKey());
            statement.setString(parameter++, row.aptSeq());
            statement.setString(parameter++, row.aptDong());
            statement.setString(parameter++, row.matchMethod().name());
            statement.setString(parameter++, row.matcherVersion());
        }
        return statement;
    }

    private static void setDecimal(PreparedStatement statement, int index, BigDecimal value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.NUMERIC);
        } else {
            statement.setBigDecimal(index, value);
        }
    }

    private static void setInteger(PreparedStatement statement, int index, Integer value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.INTEGER);
        } else {
            statement.setInt(index, value);
        }
    }

    private static void setDate(PreparedStatement statement, int index, LocalDate value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.DATE);
        } else {
            statement.setObject(index, value);
        }
    }

    public record UpsertCounts(int inserted, int updated) {
    }
}
