package com.ssafy.ssabangpalbang.moderation.repository;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportStatus;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class ContentReportRepository {

    private static final String COLUMNS =
            "id, target_type, target_id, target_part, reason, status, created_at";

    private static final RowMapper<Row> ROW_MAPPER = (rs, rowNum) -> new Row(
            rs.getLong("id"),
            ContentReportTargetType.valueOf(rs.getString("target_type")),
            rs.getLong("target_id"),
            rs.getString("target_part").isEmpty() ? null : rs.getString("target_part"),
            ContentReportReason.valueOf(rs.getString("reason")),
            ContentReportStatus.valueOf(rs.getString("status")),
            rs.getTimestamp("created_at").toInstant()
    );

    private final JdbcClient jdbc;

    /**
     * 같은 신고자·대상 행이 이미 있으면 아무것도 넣지 않고 비어 있는 값을 돌려준다.
     * 동시 요청도 유니크 제약이 하나만 남긴다.
     */
    public Optional<Long> insertIfAbsent(NewReport report) {
        return jdbc.sql("""
                        INSERT INTO content_report (
                            reporter_id, target_type, target_id, target_part, target_owner_id,
                            reason, description, snapshot, generation_snapshot_json
                        )
                        VALUES (
                            :reporterId, :targetType, :targetId, :targetPart, :ownerId,
                            :reason, :description, :snapshot, CAST(:generation AS jsonb)
                        )
                        ON CONFLICT (reporter_id, target_type, target_id, target_part) DO NOTHING
                        RETURNING id
                        """)
                .param("reporterId", report.reporterId())
                .param("targetType", report.targetType().name())
                .param("targetId", report.targetId())
                .param("targetPart", report.targetPart())
                .param("ownerId", report.ownerId())
                .param("reason", report.reason().name())
                .param("description", report.description())
                .param("snapshot", report.snapshot())
                .param("generation", report.generationSnapshotJson())
                .query(Long.class)
                .optional();
    }

    public Optional<Row> findById(Long id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM content_report WHERE id = :id")
                .param("id", id)
                .query(ROW_MAPPER)
                .optional();
    }

    public Optional<Row> findByIdAndReporter(Long id, Long reporterId) {
        return jdbc.sql("SELECT " + COLUMNS
                        + " FROM content_report WHERE id = :id AND reporter_id = :reporterId")
                .param("id", id)
                .param("reporterId", reporterId)
                .query(ROW_MAPPER)
                .optional();
    }

    /**
     * 다시 신고하면 아직 검토 전(RECEIVED)인 신고만 새 사유·설명으로 바꾼다.
     * 검토가 시작된 신고는 관리자가 보던 내용이 바뀌지 않게 그대로 둔다.
     */
    public Row refreshIfReceived(
            Long reporterId,
            ContentReportTargetType targetType,
            Long targetId,
            String targetPart,
            ContentReportReason reason,
            String description
    ) {
        jdbc.sql("""
                        UPDATE content_report
                        SET reason = :reason,
                            description = :description,
                            updated_at = now()
                        WHERE reporter_id = :reporterId
                          AND target_type = :targetType
                          AND target_id = :targetId
                          AND target_part = :targetPart
                          AND status = 'RECEIVED'
                        """)
                .param("reason", reason.name())
                .param("description", description)
                .param("reporterId", reporterId)
                .param("targetType", targetType.name())
                .param("targetId", targetId)
                .param("targetPart", targetPart)
                .update();
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM content_report
                        WHERE reporter_id = :reporterId
                          AND target_type = :targetType
                          AND target_id = :targetId
                          AND target_part = :targetPart
                        """)
                .param("reporterId", reporterId)
                .param("targetType", targetType.name())
                .param("targetId", targetId)
                .param("targetPart", targetPart)
                .query(ROW_MAPPER)
                .single();
    }

    public record NewReport(
            Long reporterId,
            ContentReportTargetType targetType,
            Long targetId,
            String targetPart,
            Long ownerId,
            ContentReportReason reason,
            String description,
            String snapshot,
            String generationSnapshotJson
    ) {
        public NewReport(Long reporterId, ContentReportTargetType targetType, Long targetId,
                         String targetPart, Long ownerId, ContentReportReason reason,
                         String description, String snapshot) {
            this(reporterId, targetType, targetId, targetPart, ownerId, reason, description, snapshot, null);
        }
    }

    public record Row(
            Long id,
            ContentReportTargetType targetType,
            Long targetId,
            String targetPart,
            ContentReportReason reason,
            ContentReportStatus status,
            Instant createdAt
    ) {
    }
}
