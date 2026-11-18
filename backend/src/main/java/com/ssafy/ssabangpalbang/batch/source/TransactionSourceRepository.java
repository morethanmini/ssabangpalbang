package com.ssafy.ssabangpalbang.batch.source;

import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionScope;
import com.ssafy.ssabangpalbang.batch.exclusion.IngestExclusionTarget;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 실거래 원문({@code transaction_source_record}, S15P31F104-207) JDBC 접근.
 *
 * <p>쓰기는 수집 Chunk 트랜잭션 안에서 한다({@link #upsert}). 같은 {@code content_hash}가 있으면 마지막 관측
 * ({@code last_seen_run_key}·{@code last_seen_at}·{@code seen_count})만 갱신한다. 원문 행을 지우거나 내용을 덮어쓰지 않는다.
 */
@Repository
@RequiredArgsConstructor
public class TransactionSourceRepository {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private static final RowMapper<SourceRow> ROW_MAPPER = (resultSet, rowNumber) -> new SourceRow(
            resultSet.getLong("id"),
            resultSet.getString("content_hash"),
            resultSet.getString("dedup_key"),
            resultSet.getString("gap_key"),
            resultSet.getString("lawd_code"),
            resultSet.getString("deal_ym"),
            resultSet.getString("payload"),
            resultSet.getString("first_seen_run_key"),
            resultSet.getString("last_seen_run_key"),
            seoul(resultSet.getObject("first_seen_at", OffsetDateTime.class)),
            seoul(resultSet.getObject("last_seen_at", OffsetDateTime.class)),
            resultSet.getInt("seen_count")
    );

    private static final String SELECT = """
            SELECT id, content_hash, dedup_key, gap_key, lawd_code, deal_ym, payload::text AS payload,
                   first_seen_run_key, last_seen_run_key, first_seen_at, last_seen_at, seen_count
            FROM transaction_source_record
            """;

    private final JdbcTemplate jdbcTemplate;

    /**
     * 원문을 기록하거나 마지막 관측을 갱신한다. {@code lawd_code}·{@code deal_ym}·{@code run_key}는 원장 행에서 가져온다.
     * Chunk 트랜잭션 안에서 호출한다. 문장마다 따로 실행되므로 같은 Chunk에 같은 내용이 두 번 있으면 두 번째는 갱신이 된다.
     *
     * @param taskId {@code transaction_ingest_task.id}
     * @throws IllegalStateException 원장 행이 없어 기록하지 못했을 때(Chunk를 롤백한다)
     */
    public void upsert(long taskId, Collection<TransactionSourceRecord> records) {
        if (records.isEmpty()) {
            return;
        }
        List<TransactionSourceRecord> rows = List.copyOf(records);
        int[][] counts = jdbcTemplate.batchUpdate("""
                        INSERT INTO transaction_source_record AS s (
                            content_hash, dedup_key, gap_key, lawd_code, deal_ym, payload,
                            first_seen_run_key, last_seen_run_key, first_seen_at, last_seen_at, seen_count
                        )
                        SELECT ?, ?, ?, t.lawd_code, t.deal_ym, CAST(? AS jsonb), t.run_key, t.run_key, now(), now(), 1
                        FROM transaction_ingest_task t
                        WHERE t.id = ?
                        ON CONFLICT (content_hash) DO UPDATE SET
                            last_seen_run_key = EXCLUDED.last_seen_run_key,
                            last_seen_at = now(),
                            seen_count = s.seen_count + 1
                        """,
                rows,
                rows.size(),
                (PreparedStatement statement, TransactionSourceRecord row) -> {
                    statement.setString(1, row.contentHash());
                    statement.setString(2, row.dedupKey());
                    statement.setString(3, row.gapKey());
                    statement.setString(4, row.payloadJson());
                    statement.setLong(5, taskId);
                }
        );
        for (int[] batch : counts) {
            for (int count : batch) {
                // 드라이버가 건수를 알려주지 않으면(SUCCESS_NO_INFO, 음수) 기록한 것으로 본다.
                if (count == 0) {
                    throw new IllegalStateException("실거래 원문을 기록하지 못했습니다(원장 행 없음): taskId=" + taskId);
                }
            }
        }
    }

    /** dedup_key 또는 gap_key가 {@code key}인 원문(같은 거래로 합쳐진 원문과 같은 키의 결손 원문). 처음 관측순. */
    public List<SourceRow> findByDedupKey(String key) {
        return jdbcTemplate.query(SELECT + """
                WHERE dedup_key = ? OR gap_key = ?
                ORDER BY first_seen_at, id
                """, ROW_MAPPER, key, key);
    }

    /** gap_key가 {@code gapKey}인 원문. 처음 관측순. */
    public List<SourceRow> findByGapKey(String gapKey) {
        return jdbcTemplate.query(SELECT + """
                WHERE gap_key = ?
                ORDER BY first_seen_at, id
                """, ROW_MAPPER, gapKey);
    }

    /** gap_key별 원문 id(오름차순). 원문이 없는 키는 결과에 없다. */
    public Map<String, List<Long>> findIdsByGapKeys(Collection<String> gapKeys) {
        Map<String, List<Long>> result = new LinkedHashMap<>();
        if (gapKeys.isEmpty()) {
            return result;
        }
        jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement("""
                            SELECT gap_key, id
                            FROM transaction_source_record
                            WHERE gap_key = ANY (?)
                            ORDER BY gap_key, id
                            """);
                    statement.setArray(1, connection.createArrayOf("varchar", gapKeys.toArray()));
                    return statement;
                },
                (RowCallbackHandler) resultSet -> result
                        .computeIfAbsent(resultSet.getString("gap_key"), key -> new ArrayList<>())
                        .add(resultSet.getLong("id"))
        );
        return result;
    }

    /**
     * 제외 해제 결손 재생성용(2026-10-26 사용자 결정 D3): 제외 규칙 대상 범위 안 원문을 {@code gap_key}별 최신 1건(마지막 관측 시각 →
     * id 내림차순)으로 고른 뒤, 이미 저장된 키({@code apartment_transaction.dedup_key}가 원문의 gap_key·dedup_key)와 이미
     * PENDING 결손이 있는 키를 뺀다. 범위는 거래 키면 {@code gap_key}, 단지면 원문 payload {@code aptSeq}(+{@code aptDong})다
     * (제외 판정·결손 생성과 같은 기준). 다른 살아 있는 제외 규칙 판정은 호출자가 한다. {@code gap_key} 오름차순.
     */
    public List<ScopeSource> findLatestUnstoredInScope(IngestExclusionTarget target) {
        List<Object> parameters = new ArrayList<>();
        String scope;
        if (target.scope() == IngestExclusionScope.TRANSACTION) {
            scope = "s.gap_key = ?";
            parameters.add(target.gapKey());
        } else if (target.aptDong().isEmpty()) {
            scope = "s.payload ->> 'aptSeq' = ?";
            parameters.add(target.aptSeq());
        } else {
            scope = "s.payload ->> 'aptSeq' = ? AND COALESCE(s.payload ->> 'aptDong', '') = ?";
            parameters.add(target.aptSeq());
            parameters.add(target.aptDong());
        }
        return jdbcTemplate.query("""
                        SELECT latest.gap_key, latest.dedup_key, latest.payload
                        FROM (
                            SELECT DISTINCT ON (s.gap_key) s.gap_key, s.dedup_key, s.payload::text AS payload
                            FROM transaction_source_record s
                            WHERE %s
                            ORDER BY s.gap_key, s.last_seen_at DESC, s.id DESC
                        ) latest
                        WHERE NOT EXISTS (
                            SELECT 1
                            FROM apartment_transaction t
                            WHERE t.dedup_key IN (latest.gap_key, latest.dedup_key)
                        )
                          AND NOT EXISTS (
                            SELECT 1
                            FROM ingest_gap g
                            WHERE g.data_type = 'TRANSACTION'
                              AND g.status = 'PENDING'
                              AND g.gap_key = latest.gap_key
                        )
                        ORDER BY latest.gap_key
                        """.formatted(scope),
                (resultSet, rowNumber) -> new ScopeSource(
                        resultSet.getString("gap_key"),
                        resultSet.getString("dedup_key"),
                        resultSet.getString("payload")
                ),
                parameters.toArray()
        );
    }

    private static OffsetDateTime seoul(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(SEOUL).toOffsetDateTime();
    }

    /** 범위 안 최신 원문 1건({@link #findLatestUnstoredInScope}). {@code dedupKey}는 키를 만들 수 없던 원문이면 null. */
    public record ScopeSource(String gapKey, String dedupKey, String payloadJson) {
    }

    /** 원문 1행. 시각은 Asia/Seoul 오프셋이다. */
    public record SourceRow(
            long id,
            String contentHash,
            String dedupKey,
            String gapKey,
            String lawdCode,
            String dealYm,
            String payloadJson,
            String firstSeenRunKey,
            String lastSeenRunKey,
            OffsetDateTime firstSeenAt,
            OffsetDateTime lastSeenAt,
            int seenCount
    ) {
    }
}
