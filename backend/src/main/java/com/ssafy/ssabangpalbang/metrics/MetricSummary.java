package com.ssafy.ssabangpalbang.metrics;
import java.time.LocalDate;
public record MetricSummary(LocalDate date, String eventType, String origin, long events, long members) {}
