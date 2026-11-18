package com.ssafy.ssabangpalbang.metrics;

import java.time.*;
import java.util.List;

/** Operational conversion facts, not revenue recognition. Money is exact integer KRW text. */
public record FinancialMetricReport(Instant asOf, FinancialMetricMode mode, boolean available,
        String unavailableReason, String source, String timeBasis, String currency, Long businessId,
        List<Row> rows, Cash cash) {
    public FinancialMetricReport { rows=List.copyOf(rows); }
    public record Row(LocalDate date,String kind,String eventType,long events,
                      String netKrw,String taxKrw,String totalKrw,String cashKrw) {}
    public record Cash(String grossReceivedKrw,String reversedKrw,String netReceivedKrw) {}
}
