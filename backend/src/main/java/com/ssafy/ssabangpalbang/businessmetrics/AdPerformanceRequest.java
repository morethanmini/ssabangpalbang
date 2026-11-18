package com.ssafy.ssabangpalbang.businessmetrics;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import com.ssafy.ssabangpalbang.metrics.MetricType;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.UUID;
public record AdPerformanceRequest(@NotNull UUID eventId,@NotNull MetricType type,@NotNull InquiryKind kind,
        @Positive long resourceId,@NotNull @Pattern(regexp="MAP|LIST|DETAIL") String placement,
        @NotNull Instant occurredAt,@Min(0) @Max(86400000) int visibleMillis,@Min(0) @Max(100) int visiblePercent) {}
