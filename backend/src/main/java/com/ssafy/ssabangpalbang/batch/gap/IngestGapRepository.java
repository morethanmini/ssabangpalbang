package com.ssafy.ssabangpalbang.batch.gap;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Types;
import java.util.Collection;
import java.util.List;

/**
 * 결손 원장({@code ingest_gap}) JDBC 접근. 같은 {@code (data_type, gap_key)}의 PENDING은 1건만 둔다
 * (부분 UNIQUE {@code uq_ingest_gap_pending}). 해결된 뒤 다시 관측되면 새 PENDING 행을 만든다.
 */
@Repository
@RequiredArgsConstructor
public class IngestGapRepository {

    private final JdbcTemplate jdbcTemplate;

    /** PENDING 결손을 기록하거나, 이미 있으면 마지막 관측 정보를 갱신한다. */
    public void upsertPending(List<PendingGap> gaps) {
        if (gaps.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate("""
                        INSERT INTO ingest_gap (
                            data_type, task_type, task_id, gap_key, payload,
                            reason_code, reason_detail, matcher_version, status, created_at, last_seen_at
                        ) VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, 'PENDING', now(), now())
                        ON CONFLICT (data_type, gap_key) WHERE status = 'PENDING'
                        DO UPDATE SET
                            task_type = EXCLUDED.task_type,
                            task_id = EXCLUDED.task_id,
                            payload = EXCLUDED.payload,
                            reason_code = EXCLUDED.reason_code,
                            reason_detail = EXCLUDED.reason_detail,
                            matcher_version = EXCLUDED.matcher_version,
                            last_seen_at = now()
                        """,
                gaps,
                gaps.size(),
                (PreparedStatement statement, PendingGap gap) -> {
                    statement.setString(1, gap.dataType().name());
                    statement.setString(2, gap.taskType() == null ? null : gap.taskType().name());
                    if (gap.taskId() == null) {
                        statement.setNull(3, Types.BIGINT);
                    } else {
                        statement.setLong(3, gap.taskId());
                    }
                    statement.setString(4, gap.gapKey());
                    statement.setString(5, gap.payloadJson());
                    statement.setString(6, gap.reasonCode());
                    statement.setString(7, gap.reasonDetail());
                    statement.setString(8, gap.matcherVersion());
                }
        );
    }

    /** 이번 실행에서 저장에 성공한 키의 PENDING 결손을 배치 해결로 닫는다. 닫은 행 수를 돌려준다. */
    public int resolveByBatch(IngestDataType dataType, Collection<String> gapKeys) {
        if (gapKeys.isEmpty()) {
            return 0;
        }
        return jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    UPDATE ingest_gap
                    SET status = 'RESOLVED',
                        resolved_at = now(),
                        resolved_by = 'BATCH'
                    WHERE data_type = ?
                      AND status = 'PENDING'
                      AND gap_key = ANY (?)
                    """);
            Array keys = connection.createArrayOf("varchar", gapKeys.toArray());
            statement.setString(1, dataType.name());
            statement.setArray(2, keys);
            return statement;
        });
    }

    /**
     * 재처리 대상 PENDING 실거래 결손을 id 오름차순으로 최대 {@code limit}건 잠근다(161). 호출자의 트랜잭션 안에서
     * 실행해야 하며, 다른 실행이 잠근 행은 기다리지 않고 건너뛴다({@code FOR UPDATE SKIP LOCKED}).
     * {@link ReprocessScope.AllExceptJobExecution}이면 그 실행의 수집 원장이 기록·재관측한 결손을 뺀다.
     *
     * @param afterId 이 id보다 큰 결손만 조회한다. 다시 실패해 PENDING으로 남은 결손을 같은 실행에서 또 집지 않도록
     *                호출자가 직전 묶음의 마지막 id를 넘긴다
     */
    public List<LockedGap> lockPendingTransactionGaps(ReprocessScope scope, long afterId, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit은 1 이상이어야 합니다.");
        }
        if (scope instanceof ReprocessScope.ByGapIds byGapIds && byGapIds.gapIds().isEmpty()) {
            return List.of();
        }
        StringBuilder sql = new StringBuilder("""
                SELECT id, gap_key, payload::text AS payload
                FROM ingest_gap
                WHERE data_type = 'TRANSACTION'
                  AND status = 'PENDING'
                  AND id > ?
                """);
        if (scope instanceof ReprocessScope.ByAptSeq) {
            sql.append("  AND payload ->> 'aptSeq' = ?\n");
        } else if (scope instanceof ReprocessScope.ByGapIds) {
            sql.append("  AND id = ANY (?)\n");
        } else if (scope instanceof ReprocessScope.AllExceptJobExecution) {
            // NOT IN·NOT (A AND B)로 쓰면 task_id(또는 task_type)가 NULL일 때 조건이 NULL이 돼 행이 빠질 수 있다.
            // NOT EXISTS는 항상 참/거짓이라 task_id NULL·다른 원장 유형 결손은 대상에 남는다.
            sql.append("""
                      AND NOT EXISTS (
                          SELECT 1
                          FROM transaction_ingest_task ingest_task
                          WHERE ingest_gap.task_type = 'TRANSACTION_INGEST'
                            AND ingest_task.id = ingest_gap.task_id
                            AND ingest_task.job_execution_id = ?
                      )
                    """);
        }
        // 하위 조회의 transaction_ingest_task는 잠그지 않도록 잠금 대상을 ingest_gap으로 한정한다.
        sql.append("""
                ORDER BY id
                LIMIT ?
                FOR UPDATE OF ingest_gap SKIP LOCKED
                """);
        return jdbcTemplate.query(
                connection -> {
                    PreparedStatement statement = connection.prepareStatement(sql.toString());
                    int parameter = 1;
                    statement.setLong(parameter++, afterId);
                    if (scope instanceof ReprocessScope.ByAptSeq byAptSeq) {
                        statement.setString(parameter++, byAptSeq.aptSeq());
                    } else if (scope instanceof ReprocessScope.ByGapIds byGapIds) {
                        statement.setArray(parameter++, connection.createArrayOf("bigint", byGapIds.gapIds().toArray()));
                    } else if (scope instanceof ReprocessScope.AllExceptJobExecution except) {
                        statement.setLong(parameter++, except.jobExecutionId());
                    }
                    statement.setInt(parameter, limit);
                    return statement;
                },
                (resultSet, rowNumber) -> new LockedGap(
                        resultSet.getLong("id"),
                        resultSet.getString("gap_key"),
                        resultSet.getString("payload")
                )
        );
    }

    /**
     * 재처리에 성공한 결손을 id로 닫는다(161). {@code RAW:} 키 결손은 새 dedup_key와 {@code gap_key}가 달라
     * 키로는 닫을 수 없으므로 id를 쓴다. PENDING인 행만 바꾸며, 바꾼 행 수를 돌려준다.
     *
     * @param resolvedBy {@code BATCH} 또는 {@code ADMIN:{memberId}}(V38 CHECK 형식)
     */
    public int resolveById(Collection<Long> ids, String resolvedBy) {
        if (ids.isEmpty()) {
            return 0;
        }
        return jdbcTemplate.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    UPDATE ingest_gap
                    SET status = 'RESOLVED',
                        resolved_at = now(),
                        resolved_by = ?
                    WHERE status = 'PENDING'
                      AND id = ANY (?)
                    """);
            statement.setString(1, resolvedBy);
            statement.setArray(2, connection.createArrayOf("bigint", ids.toArray()));
            return statement;
        });
    }

    /**
     * 재처리에서 다시 실패한 결손(161): PENDING 유지, {@code retry_count+1}, {@code last_retried_at=now()},
     * 사유·상세·매처 버전을 이번 결과로 바꾼다. {@code gap_key}·{@code payload}·{@code last_seen_at}·{@code task_*}는
     * 바꾸지 않는다. 바꾼 행 수를 돌려준다.
     */
    public int markRetried(List<RetriedGap> gaps) {
        if (gaps.isEmpty()) {
            return 0;
        }
        int[][] counts = jdbcTemplate.batchUpdate("""
                        UPDATE ingest_gap
                        SET retry_count = retry_count + 1,
                            last_retried_at = now(),
                            reason_code = ?,
                            reason_detail = ?,
                            matcher_version = ?
                        WHERE id = ?
                          AND status = 'PENDING'
                        """,
                gaps,
                gaps.size(),
                (PreparedStatement statement, RetriedGap gap) -> {
                    statement.setString(1, gap.reasonCode());
                    statement.setString(2, gap.reasonDetail());
                    statement.setString(3, gap.matcherVersion());
                    statement.setLong(4, gap.id());
                }
        );
        int updated = 0;
        for (int[] batch : counts) {
            for (int count : batch) {
                // 드라이버가 건수를 알려주지 않으면(SUCCESS_NO_INFO) 1건 반영으로 본다.
                updated += count == Statement.SUCCESS_NO_INFO ? 1 : Math.max(count, 0);
            }
        }
        return updated;
    }

    public enum IngestDataType {
        APARTMENT,
        TRANSACTION
    }

    public enum IngestTaskType {
        APARTMENT_INGEST,
        TRANSACTION_INGEST,
        GAP_REPROCESS
    }

    /**
     * @param taskType    기록한 원장 유형. 수집·재처리 원장 밖에서 만든 결손(수동 규칙 삭제로 떼어낸 거래, D2)은 null이고
     *                    {@code taskId}도 null이다
     * @param payloadJson API 원본 항목 JSON. 서비스 키 등 요청 비밀값을 넣지 않는다.
     * @param reasonCode  {@link ApartmentGapReason} 등 data_type별 enum 이름
     */
    public record PendingGap(
            IngestDataType dataType,
            IngestTaskType taskType,
            Long taskId,
            String gapKey,
            String payloadJson,
            String reasonCode,
            String reasonDetail,
            String matcherVersion
    ) {
    }

    /** 재처리용으로 잠근 결손 1건. {@code payloadJson}은 {@code ingest_gap.payload} 원문 JSON이다. */
    public record LockedGap(long id, String gapKey, String payloadJson) {
    }

    /** @param reasonCode {@link GapReasonCode} 이름. {@code matcherVersion}은 필드 오류 결손이면 null */
    public record RetriedGap(long id, String reasonCode, String reasonDetail, String matcherVersion) {
    }
}
