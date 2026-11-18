package com.ssafy.ssabangpalbang.moderation.text;

import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * BE-028 자동 점검 신고(content_report, source=AUTO_MODERATION). 접수 상태(RECEIVED) 신고가 있으면 사유·내용만 고치고,
 * 운영자가 보고 있는(IN_REVIEW) 신고는 증거를 바꾸지 않는다.
 */
@Repository
@RequiredArgsConstructor
public class AutoModerationReportRepository {

    static final int MAX_SNAPSHOT_LENGTH = 10_000;

    private final JdbcClient jdbc;

    public void upsertOpen(
            ContentReportTargetType targetType,
            Long targetId,
            Long ownerId,
            ContentReportReason reason,
            String description,
            String snapshot
    ) {
        jdbc.sql("""
                        INSERT INTO content_report (
                            reporter_id, target_type, target_id, target_part, target_owner_id,
                            reason, description, snapshot, source
                        )
                        VALUES (
                            NULL, :targetType, :targetId, '', :ownerId,
                            :reason, :description, :snapshot, 'AUTO_MODERATION'
                        )
                        ON CONFLICT (target_type, target_id)
                            WHERE source = 'AUTO_MODERATION' AND status IN ('RECEIVED', 'IN_REVIEW')
                        DO UPDATE SET reason = EXCLUDED.reason,
                                      description = EXCLUDED.description,
                                      snapshot = EXCLUDED.snapshot,
                                      updated_at = now()
                        WHERE content_report.status = 'RECEIVED'
                        """)
                .param("targetType", targetType.name())
                .param("targetId", targetId)
                .param("ownerId", ownerId)
                .param("reason", reason.name())
                .param("description", description)
                .param("snapshot", truncate(snapshot))
                .update();
    }

    private static String truncate(String snapshot) {
        if (snapshot == null || snapshot.length() <= MAX_SNAPSHOT_LENGTH) {
            return snapshot;
        }
        return snapshot.substring(0, MAX_SNAPSHOT_LENGTH);
    }
}
