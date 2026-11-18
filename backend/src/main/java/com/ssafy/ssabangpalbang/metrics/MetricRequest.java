package com.ssafy.ssabangpalbang.metrics;
import jakarta.validation.constraints.*;
import java.util.UUID;
public record MetricRequest(@NotNull UUID eventId, @NotNull MetricType type,
        @NotNull @Pattern(regexp="GENERAL|PRESALE|PARTNER|BROKER_LISTING") String resourceKind,
        @Positive Long resourceId,
        @NotNull @Pattern(regexp="APP|MAP|LIST|DETAIL|REPORT") String placement) {}
