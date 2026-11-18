package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.RelinkItemResult;
import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.RelinkOperation;
import com.ssafy.ssabangpalbang.apartment.admin.relink.domain.RelinkStatus;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkCounts;
import com.ssafy.ssabangpalbang.batch.matching.ApartmentMatchRuleRepository.AttachedTransaction;
import com.ssafy.ssabangpalbang.batch.matching.MatchMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 재연결 엔진 JDBC 접근(S15P31F104-226): 범위 안 저장 거래, 원문, 범위 안 PENDING 결손, 이력·항목. 쓰기는 호출자 트랜잭션 안에서 한다.
 *
 * <p>범위 조건은 {@link RelinkCommand}에서 만든다: aptSeq 범위는 {@code apt_seq = ?}(+ {@code apt_dong = ?})와 계약일
 * {@code [fromYm 1일, toYm 다음 달 1일)}, 전환은 {@code match_method = 'NAME_PARTIAL'}. 저장 거래의 {@code apt_seq}·{@code apt_dong}은
 * 정규화(앞뒤 공백 제거) 값이다.
 */
@Repository
public class TransactionRelinkRepository {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final String SCOPE_SELECT = """
            SELECT t.id, t.dedup_key, t.apartment_id, t.match_method, t.matcher_version, t.apt_seq, t.apt_dong,
                   t.deal_date, t.exclusive_area, t.price, t.floor, t.is_canceled, t.canceled_date,
                   a.legal_dong_code, a.district_code
            FROM apartment_transaction t
            JOIN apartment a ON a.id = t.apartment_id
            WHERE t.id > ?
            """;

    private static final RowMapper<ScopeTransaction> SCOPE_ROW_MAPPER = (resultSet, rowNumber) -> new ScopeTransaction(
            resultSet.getLong("id"),
            resultSet.getString("dedup_key"),
            resultSet.getLong("apartment_id"),
            resultSet.getString("match_method"),
            resultSet.getString("matcher_version"),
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
    );

    private static final String HISTORY_SELECT = """
            SELECT id, operation, apt_seq, apt_dong, scope::text AS scope, target::text AS target, reason, status,
                   counts::text AS counts, rule_changed, rule_id, last_transaction_id, transactions_done, recovery_done,
                   attempt_count, last_error, requested_by, started_at, finished_at
            FROM transaction_relink_history
            """;

    private final JdbcTemplate jdbcTemplate;

    public TransactionRelinkRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = Objects.requireNonNull(jdbcTemplate);
    }

    // ---------------------------------------------------------------------
    // 범위 안 저장 거래
    // ---------------------------------------------------------------------

    /**
     * 범위 안 저장 거래를 id 오름차순으로 {@code limit}건 읽는다. {@code lock}이면 {@code FOR UPDATE OF t}(실행 묶음), 아니면
     * 잠그지 않는다(미리보기).
     */
    public List<ScopeTransaction> findScopeTransactions(RelinkCommand command, long afterId, int limit, boolean lock) {
        List<Object> parameters = new ArrayList<>();
        parameters.add(afterId);
        String sql = SCOPE_SELECT + scopeCondition(command, parameters) + """
                ORDER BY t.id
                LIMIT ?
                """ + (lock ? "FOR UPDATE OF t\n" : "");
        parameters.add(limit);
        return jdbcTemplate.query(sql, SCOPE_ROW_MAPPER, parameters.toArray());
    }

    private static String scopeCondition(RelinkCommand command, List<Object> parameters) {
        if (command.conversion()) {
            return "  AND t.match_method = '" + MatchMethod.NAME_PARTIAL.name() + "'\n";
        }
        StringBuilder sql = new StringBuilder("  AND t.apt_seq = ?\n");
        parameters.add(command.aptSeq());
        if (!command.aptDong().isEmpty()) {
            sql.append("  AND t.apt_dong = ?\n");
            parameters.add(command.aptDong());
        }
        if (command.fromDate() != null) {
            sql.append("  AND t.deal_date >= ?\n");
            parameters.add(Date.valueOf(command.fromDate()));
        }
        if (command.toDateExclusive() != null) {
            sql.append("  AND t.deal_date < ?\n");
            parameters.add(Date.valueOf(command.toDateExclusive()));
        }
        return sql.toString();
    }

    /** 거래별 가장 최근 관측 원문(마지막 관측 시각 → id 내림차순 1건). 원문이 없는 키는 결과에 없다. */
    public Map<String, LatestSource> findLatestSources(Collection<String> dedupKeys) {
        Map<String, LatestSource> result = new LinkedHashMap<>();
        if (dedupKeys.isEmpty()) {
            return result;
        }
        jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement("""
                            SELECT DISTINCT ON (dedup_key) dedup_key, id, payload::text AS payload
                            FROM transaction_source_record
                            WHERE dedup_key = ANY (?)
                            ORDER BY dedup_key, last_seen_at DESC, id DESC
                            """);
                    statement.setArray(1, connection.createArrayOf("varchar", dedupKeys.toArray()));
                    return statement;
                },
                (RowCallbackHandler) resultSet -> result.put(
                        resultSet.getString("dedup_key"),
                        new LatestSource(resultSet.getLong("id"), resultSet.getString("dedup_key"),
                                resultSet.getString("payload"))
                )
        );
        return result;
    }

    /**
     * 판정 결과로 아파트·매칭 방식·매처 버전을 바꾼다(값이 같으면 바꾸지 않는다). 바꾼 행 수를 돌려준다.
     */
    public int updateLinks(List<LinkUpdate> updates) {
        if (updates.isEmpty()) {
            return 0;
        }
        int[][] counts = jdbcTemplate.batchUpdate("""
                        UPDATE apartment_transaction
                        SET apartment_id = ?,
                            match_method = ?,
                            matcher_version = ?,
                            updated_at = now()
                        WHERE id = ?
                          AND (apartment_id, match_method, matcher_version) IS DISTINCT FROM (?, ?, ?)
                        """,
                updates,
                updates.size(),
                (PreparedStatement statement, LinkUpdate update) -> {
                    statement.setLong(1, update.apartmentId());
                    statement.setString(2, update.matchMethod().name());
                    statement.setString(3, update.matcherVersion());
                    statement.setLong(4, update.transactionId());
                    statement.setLong(5, update.apartmentId());
                    statement.setString(6, update.matchMethod().name());
                    statement.setString(7, update.matcherVersion());
                }
        );
        return sum(counts);
    }

    // ---------------------------------------------------------------------
    // 범위 안 PENDING 결손
    // ---------------------------------------------------------------------

    /** 범위 안 PENDING 실거래 결손(payload aptSeq(+동)·계약월). id 오름차순. 전환이면 빈 목록. */
    public List<PendingGapRow> findPendingGapsInScope(RelinkCommand command) {
        if (command.conversion()) {
            return List.of();
        }
        List<Object> parameters = new ArrayList<>();
        StringBuilder sql = new StringBuilder("""
                SELECT id, gap_key, payload::text AS payload
                FROM ingest_gap
                WHERE data_type = 'TRANSACTION'
                  AND status = 'PENDING'
                  AND payload ->> 'aptSeq' = ?
                """);
        parameters.add(command.aptSeq());
        if (!command.aptDong().isEmpty()) {
            sql.append("  AND COALESCE(payload ->> 'aptDong', '') = ?\n");
            parameters.add(command.aptDong());
        }
        // 계약월은 payload 원문(문자열)이다. 숫자가 아니면 기간 범위 밖으로 본다(CASE로 형 변환 오류를 막는다).
        String dealYm = """
                CASE WHEN (payload ->> 'dealYear') ~ '^[0-9]{4}$' AND (payload ->> 'dealMonth') ~ '^[0-9]{1,2}$'
                     THEN (payload ->> 'dealYear')::int * 100 + (payload ->> 'dealMonth')::int END
                """;
        if (command.fromYm() != null) {
            sql.append("  AND ").append(dealYm.strip()).append(" >= ?\n");
            parameters.add(Integer.parseInt(command.fromYm()));
        }
        if (command.toYm() != null) {
            sql.append("  AND ").append(dealYm.strip()).append(" <= ?\n");
            parameters.add(Integer.parseInt(command.toYm()));
        }
        sql.append("ORDER BY id\n");
        return jdbcTemplate.query(sql.toString(), (resultSet, rowNumber) -> new PendingGapRow(
                resultSet.getLong("id"),
                resultSet.getString("gap_key"),
                resultSet.getString("payload")
        ), parameters.toArray());
    }

    /**
     * 같은 키의 PENDING 결손 payload를 원문으로 바꾼다(규칙 해제로 떼어낸 거래: D2가 저장 행 값으로 만든 payload에는 단지명·도로명이
     * 없어, 원문이 있으면 다른 후보로 자동 매칭될 수 있게 한다). 바꾼 행 수를 돌려준다.
     */
    public int replacePendingGapPayloads(Map<String, String> payloadByGapKey) {
        if (payloadByGapKey.isEmpty()) {
            return 0;
        }
        List<Map.Entry<String, String>> entries = List.copyOf(payloadByGapKey.entrySet());
        int[][] counts = jdbcTemplate.batchUpdate("""
                        UPDATE ingest_gap
                        SET payload = CAST(? AS jsonb)
                        WHERE data_type = 'TRANSACTION'
                          AND status = 'PENDING'
                          AND gap_key = ?
                        """,
                entries,
                entries.size(),
                (PreparedStatement statement, Map.Entry<String, String> entry) -> {
                    statement.setString(1, entry.getValue());
                    statement.setString(2, entry.getKey());
                }
        );
        return sum(counts);
    }

    // ---------------------------------------------------------------------
    // 이력
    // ---------------------------------------------------------------------

    public long insertHistory(RelinkCommand command, String scopeJson, String targetJson, String requestedBy) {
        Long id = jdbcTemplate.queryForObject("""
                        INSERT INTO transaction_relink_history (
                            operation, apt_seq, apt_dong, scope, target, reason, status, counts, requested_by,
                            started_at, updated_at
                        ) VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, 'RUNNING', '{}'::jsonb, ?, now(), now())
                        RETURNING id
                        """, Long.class,
                command.operation().name(),
                command.aptSeq(),
                command.aptDong(),
                scopeJson,
                targetJson,
                command.reason(),
                requestedBy
        );
        if (id == null) {
            throw new IllegalStateException("재연결 이력을 만들지 못했습니다.");
        }
        return id;
    }

    public Optional<HistoryRow> findHistory(long historyId) {
        return jdbcTemplate.query(HISTORY_SELECT + "WHERE id = ?\n", this::historyRow, historyId)
                .stream().findFirst();
    }

    /** 규칙 변경을 커밋할 때 같은 트랜잭션에서 기록한다. */
    public void markRuleChanged(long historyId, Long ruleId, String countsJson) {
        jdbcTemplate.update("""
                UPDATE transaction_relink_history
                SET rule_changed = TRUE,
                    rule_id = ?,
                    counts = CAST(? AS jsonb),
                    updated_at = now()
                WHERE id = ?
                """, ruleId, countsJson, historyId);
    }

    /** 거래 묶음을 커밋할 때 같은 트랜잭션에서 진행 위치·건수를 기록한다. */
    public void saveBatchProgress(long historyId, long lastTransactionId, String countsJson) {
        jdbcTemplate.update("""
                UPDATE transaction_relink_history
                SET last_transaction_id = ?,
                    counts = CAST(? AS jsonb),
                    updated_at = now()
                WHERE id = ?
                """, lastTransactionId, countsJson, historyId);
    }

    public void markTransactionsDone(long historyId) {
        jdbcTemplate.update("""
                UPDATE transaction_relink_history
                SET transactions_done = TRUE,
                    updated_at = now()
                WHERE id = ?
                """, historyId);
    }

    public void markRecoveryDone(long historyId, String countsJson) {
        jdbcTemplate.update("""
                UPDATE transaction_relink_history
                SET recovery_done = TRUE,
                    counts = CAST(? AS jsonb),
                    updated_at = now()
                WHERE id = ?
                """, countsJson, historyId);
    }

    /** 실행을 끝낸다. {@code countsJson}이 null이면 건수는 그대로 둔다. */
    public void finish(long historyId, RelinkStatus status, String countsJson, String lastError) {
        jdbcTemplate.update("""
                UPDATE transaction_relink_history
                SET status = ?,
                    counts = COALESCE(CAST(? AS jsonb), counts),
                    last_error = ?,
                    finished_at = now(),
                    updated_at = now()
                WHERE id = ?
                """, status.name(), countsJson, lastError, historyId);
    }

    /**
     * 기동 시 정리(162 {@code InterruptedExecutionRecovery}): 서버 중단으로 {@code RUNNING}에 남은 이력을 끝낸다. 무엇이든 커밋했으면
     * (규칙 변경·거래 묶음·거래 완료) {@code PARTIAL}, 아니면 {@code FAILED}이고 {@code last_error}는 {@code lastError}다. 재시도로
     * 이어서 실행할 수 있다. 바꾼 이력 id(오름차순)를 돌려준다.
     */
    public List<Long> finishInterrupted(String lastError) {
        return jdbcTemplate.queryForList("""
                        UPDATE transaction_relink_history
                        SET status = CASE WHEN rule_changed OR last_transaction_id > 0 OR transactions_done
                                          THEN 'PARTIAL' ELSE 'FAILED' END,
                            last_error = ?,
                            finished_at = now(),
                            updated_at = now()
                        WHERE status = 'RUNNING'
                        RETURNING id
                        """, Long.class, lastError).stream().sorted().toList();
    }

    /**
     * 이 이력이 떼어낸 거래(항목 {@code DETACHED}) 중 지금 다시 저장돼 있는 거래의 아파트별 수(건수 내림차순 → 아파트 id).
     * 복구 단계(161) 뒤에 불러 규칙 해제 미리보기의 {@code changes}와 대조한다.
     */
    public List<RelinkCounts.RecoveredTo> countRecoveredDetached(long historyId) {
        return jdbcTemplate.query("""
                        SELECT t.apartment_id, COUNT(*) AS transaction_count
                        FROM apartment_transaction t
                        WHERE t.dedup_key IN (
                            SELECT i.dedup_key
                            FROM transaction_relink_item i
                            WHERE i.history_id = ?
                              AND i.result = 'DETACHED'
                        )
                        GROUP BY t.apartment_id
                        ORDER BY transaction_count DESC, t.apartment_id
                        """,
                (resultSet, rowNumber) -> new RelinkCounts.RecoveredTo(
                        resultSet.getLong("apartment_id"), resultSet.getInt("transaction_count")
                ),
                historyId
        );
    }

    /** 재시도 시작: RUNNING으로 되돌리고 시도 횟수를 올린다. SUCCEEDED는 바꾸지 않는다. 바꾼 행 수를 돌려준다. */
    public int markRetrying(long historyId) {
        return jdbcTemplate.update("""
                UPDATE transaction_relink_history
                SET status = 'RUNNING',
                    finished_at = NULL,
                    last_error = NULL,
                    attempt_count = attempt_count + 1,
                    updated_at = now()
                WHERE id = ?
                  AND status <> 'SUCCEEDED'
                """, historyId);
    }

    public long countHistories(String aptSeq, String status) {
        List<Object> parameters = new ArrayList<>();
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transaction_relink_history\n" + historyWhere(aptSeq, status, parameters),
                Long.class,
                parameters.toArray()
        );
        return count == null ? 0 : count;
    }

    public List<HistoryRow> findHistories(String aptSeq, String status, int limit, long offset) {
        List<Object> parameters = new ArrayList<>();
        String sql = HISTORY_SELECT + historyWhere(aptSeq, status, parameters) + "ORDER BY id DESC\nLIMIT ? OFFSET ?\n";
        parameters.add(limit);
        parameters.add(offset);
        return jdbcTemplate.query(sql, this::historyRow, parameters.toArray());
    }

    private static String historyWhere(String aptSeq, String status, List<Object> parameters) {
        StringBuilder where = new StringBuilder("WHERE TRUE\n");
        if (aptSeq != null) {
            where.append("  AND apt_seq = ?\n");
            parameters.add(aptSeq);
        }
        if (status != null) {
            where.append("  AND status = ?\n");
            parameters.add(status);
        }
        return where.toString();
    }

    private HistoryRow historyRow(ResultSet resultSet, int rowNumber) throws SQLException {
        return new HistoryRow(
                resultSet.getLong("id"),
                RelinkOperation.valueOf(resultSet.getString("operation")),
                resultSet.getString("apt_seq"),
                resultSet.getString("apt_dong"),
                resultSet.getString("scope"),
                resultSet.getString("target"),
                resultSet.getString("reason"),
                RelinkStatus.valueOf(resultSet.getString("status")),
                resultSet.getString("counts"),
                resultSet.getBoolean("rule_changed"),
                (Long) resultSet.getObject("rule_id"),
                resultSet.getLong("last_transaction_id"),
                resultSet.getBoolean("transactions_done"),
                resultSet.getBoolean("recovery_done"),
                resultSet.getInt("attempt_count"),
                resultSet.getString("last_error"),
                resultSet.getString("requested_by"),
                seoul(resultSet, "started_at"),
                seoul(resultSet, "finished_at")
        );
    }

    // ---------------------------------------------------------------------
    // 항목
    // ---------------------------------------------------------------------

    public void insertItems(long historyId, List<ItemInsert> items) {
        if (items.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate("""
                        INSERT INTO transaction_relink_item (
                            history_id, transaction_id, dedup_key, before_apartment_id, after_apartment_id,
                            before_match_method, after_match_method, result, gap_reason_code, created_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, now())
                        """,
                items,
                items.size(),
                (PreparedStatement statement, ItemInsert item) -> {
                    statement.setLong(1, historyId);
                    setLong(statement, 2, item.transactionId());
                    statement.setString(3, item.dedupKey());
                    setLong(statement, 4, item.beforeApartmentId());
                    setLong(statement, 5, item.afterApartmentId());
                    statement.setString(6, item.beforeMatchMethod());
                    statement.setString(7, item.afterMatchMethod());
                    statement.setString(8, item.result().name());
                    statement.setString(9, item.gapReasonCode());
                }
        );
    }

    public long countItems(long historyId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM transaction_relink_item WHERE history_id = ?", Long.class, historyId
        );
        return count == null ? 0 : count;
    }

    public List<ItemRow> findItems(long historyId, int limit, long offset) {
        return jdbcTemplate.query("""
                        SELECT id, transaction_id, dedup_key, before_apartment_id, after_apartment_id,
                               before_match_method, after_match_method, result, gap_reason_code, created_at
                        FROM transaction_relink_item
                        WHERE history_id = ?
                        ORDER BY id
                        LIMIT ? OFFSET ?
                        """,
                (resultSet, rowNumber) -> new ItemRow(
                        resultSet.getLong("id"),
                        (Long) resultSet.getObject("transaction_id"),
                        resultSet.getString("dedup_key"),
                        (Long) resultSet.getObject("before_apartment_id"),
                        (Long) resultSet.getObject("after_apartment_id"),
                        resultSet.getString("before_match_method"),
                        resultSet.getString("after_match_method"),
                        resultSet.getString("result"),
                        resultSet.getString("gap_reason_code"),
                        seoul(resultSet, "created_at")
                ),
                historyId, limit, offset
        );
    }

    // ---------------------------------------------------------------------
    // 도우미
    // ---------------------------------------------------------------------

    private static int sum(int[][] counts) {
        int updated = 0;
        for (int[] batch : counts) {
            for (int count : batch) {
                // 드라이버가 건수를 알려주지 않으면(SUCCESS_NO_INFO) 1건 반영으로 본다.
                updated += count == Statement.SUCCESS_NO_INFO ? 1 : Math.max(count, 0);
            }
        }
        return updated;
    }

    private static void setLong(PreparedStatement statement, int index, Long value) throws SQLException {
        if (value == null) {
            statement.setNull(index, Types.BIGINT);
        } else {
            statement.setLong(index, value);
        }
    }

    private static OffsetDateTime seoul(ResultSet resultSet, String column) throws SQLException {
        OffsetDateTime value = resultSet.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    // ---------------------------------------------------------------------
    // 행
    // ---------------------------------------------------------------------

    /**
     * 범위 안 저장 거래 1행과 연결된 아파트의 코드(원문 없이 떼어낼 때 결손 payload를 만든다).
     */
    public record ScopeTransaction(
            long id,
            String dedupKey,
            long apartmentId,
            String matchMethod,
            String matcherVersion,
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

        /** D2 결손 payload 형식(저장 행 값)으로 바꾸기 위한 값. */
        public AttachedTransaction toAttached() {
            return new AttachedTransaction(dedupKey, aptSeq, aptDong, dealDate, exclusiveArea, price, floor, canceled,
                    canceledDate, legalDongCode, districtCode);
        }
    }

    /** 거래의 최근 원문. {@code payloadJson}은 {@code transaction_source_record.payload}다. */
    public record LatestSource(long id, String dedupKey, String payloadJson) {
    }

    public record LinkUpdate(long transactionId, long apartmentId, MatchMethod matchMethod, String matcherVersion) {
    }

    public record PendingGapRow(long id, String gapKey, String payloadJson) {
    }

    public record ItemInsert(
            Long transactionId,
            String dedupKey,
            Long beforeApartmentId,
            Long afterApartmentId,
            String beforeMatchMethod,
            String afterMatchMethod,
            RelinkItemResult result,
            String gapReasonCode
    ) {
    }

    public record ItemRow(
            long id,
            Long transactionId,
            String dedupKey,
            Long beforeApartmentId,
            Long afterApartmentId,
            String beforeMatchMethod,
            String afterMatchMethod,
            String result,
            String gapReasonCode,
            OffsetDateTime createdAt
    ) {
    }

    /** 이력 1행. JSON 컬럼은 문자열이다. */
    public record HistoryRow(
            long id,
            RelinkOperation operation,
            String aptSeq,
            String aptDong,
            String scopeJson,
            String targetJson,
            String reason,
            RelinkStatus status,
            String countsJson,
            boolean ruleChanged,
            Long ruleId,
            long lastTransactionId,
            boolean transactionsDone,
            boolean recoveryDone,
            int attemptCount,
            String lastError,
            String requestedBy,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt
    ) {
    }
}
