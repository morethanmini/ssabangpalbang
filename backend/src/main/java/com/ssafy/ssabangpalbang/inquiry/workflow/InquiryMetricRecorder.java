package com.ssafy.ssabangpalbang.inquiry.workflow;

import com.ssafy.ssabangpalbang.metrics.MetricType;
import com.ssafy.ssabangpalbang.metrics.ServiceMetricsService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.UUID;

/** Invoked inside the inquiry transaction; facts come from stored state, not HTTP assertions. */
@Component @RequiredArgsConstructor
public class InquiryMetricRecorder {
    private final JdbcTemplate jdbc;
    private final ServiceMetricsService metrics;

    public void record(UUID id,MetricType type) {
        String column=switch(type) {
            case INQUIRY_RECEIVED -> "received_at";
            case INQUIRY_DELIVERED -> "delivered_at";
            case INQUIRY_COMPLETED -> "finalized_at";
            case INQUIRY_ACCEPTED -> "accepted_at";
            case INQUIRY_VALID -> "qualified_at";
            default -> throw new IllegalArgumentException("Unsupported inquiry metric");
        };
        String state=switch(type) {
            case INQUIRY_COMPLETED -> " AND i.lifecycle='COMPLETED'";
            case INQUIRY_ACCEPTED -> " AND i.acceptance_status='ACCEPTED'";
            case INQUIRY_VALID -> " AND i.validity_status='VALID'";
            default -> "";
        };
        jdbc.query("SELECT i.member_id,i.recipient_business_id,i."+column+" AS at FROM bm_inquiry i JOIN member m ON m.id=i.member_id WHERE i.id=? AND m.status='ACTIVE' AND m.deleted_at IS NULL AND i."+column+" IS NOT NULL"+state,
            rs->{metrics.recordInquiryAt(rs.getLong("member_id"),type,id,rs.getLong("recipient_business_id"),rs.getTimestamp("at").toInstant());},id);
    }
}
