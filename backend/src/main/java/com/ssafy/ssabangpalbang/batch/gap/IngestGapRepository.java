package com.ssafy.ssabangpalbang.batch.gap;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Array;
import java.sql.PreparedStatement;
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
                    statement.setString(2, gap.taskType().name());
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
}
