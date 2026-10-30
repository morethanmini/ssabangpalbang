package com.ssafy.ssabangpalbang.businessmetrics;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
public record BusinessPerformanceReport(Instant asOf,String measurement,boolean retentionLimited,
        List<AdRow> ads,List<InquiryRow> inquiries,Map<String,String> unavailableStages) {
    public BusinessPerformanceReport{ads=List.copyOf(ads);inquiries=List.copyOf(inquiries);unavailableStages=Map.copyOf(unavailableStages);}
    public record AdRow(LocalDate date,long businessId,String kind,long resourceId,String placement,
        long observedImpressions,long qualifiedImpressions,long observedClicks,long qualifiedClicksInPeriod,
        long attributedClicks,long qualifiedDetailViews,long excludedEvents,BigDecimal ctrPercent) {}
    public record InquiryRow(LocalDate date,long businessId,String kind,String stage,long count) {}
}
