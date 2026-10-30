package com.ssafy.ssabangpalbang.metrics;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.sql.Timestamp;
import java.time.Instant;

/** Read committed business rows, never request bodies. Bounded, retryable reconciliation, not a second domain write. */
@Component @RequiredArgsConstructor
public class ServiceMetricsReconciler {
    private final JdbcTemplate jdbc;
    private final ServiceMetricsService service;
    private final MetricsPolicy policy;
    @Scheduled(fixedDelayString="${app.metrics.reconcile-delay-ms:60000}")
    public void refresh() {
        if(!policy.ready())return;
        capture(MetricType.ONBOARDING_COMPLETED,"SELECT member_id AS member_id,member_id AS source_id,onboarding_completed_at AS occurred_at FROM member_preference WHERE onboarding_completed_at IS NOT NULL");
        capture(MetricType.STUDY_JOINED,"SELECT member_id,id AS source_id,joined_at AS occurred_at FROM study_member");
        capture(MetricType.FIELD_RECORD_CREATED,"SELECT author_id AS member_id,id AS source_id,created_at AS occurred_at FROM field_record WHERE deleted_at IS NULL");
        capture(MetricType.REPORT_COMPLETED,"SELECT s.leader_id AS member_id,r.id AS source_id,r.completed_at AS occurred_at FROM report r JOIN study s ON s.id=r.study_id WHERE r.status='DONE'");
        capture(MetricType.REPORT_PUBLISHED,"SELECT published_by AS member_id,id AS source_id,published_at AS occurred_at FROM report_publication");
    }
    private void capture(MetricType type,String source) {
        // source is a compile-time allow-list, never an HTTP identifier/expression.
        String sql="SELECT f.* FROM ("+source+") f JOIN service_metric_consent c ON c.member_id=f.member_id "
                +"JOIN member m ON m.id=f.member_id WHERE m.status='ACTIVE' AND m.deleted_at IS NULL "
                +"AND c.version=? AND f.occurred_at>=c.agreed_at AND f.occurred_at>? AND NOT EXISTS "
                +"(SELECT 1 FROM service_metric_event e WHERE e.member_id=f.member_id AND e.resource_id=f.source_id AND e.event_type=? AND e.origin='SERVER') "
                +"ORDER BY f.member_id,f.source_id LIMIT 500";
        var rows=jdbc.query(sql,(rs,n)->new Fact(rs.getLong("member_id"),rs.getLong("source_id"),rs.getTimestamp("occurred_at").toInstant()),
                policy.consentVersion(),Timestamp.from(service.cutoff()),type.name());
        for(Fact f:rows)service.recordServerAt(f.member(),type,f.source(),f.occurredAt());
    }
    private record Fact(long member,long source,Instant occurredAt) {}
}
