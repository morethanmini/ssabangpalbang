package com.ssafy.ssabangpalbang.metrics;

import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.billing.BillingPolicy;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigInteger;
import java.sql.*;
import java.time.*;
import java.util.*;

@Service @RequiredArgsConstructor @Transactional
public class FinancialMetricsService {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final BillingPolicy billing;
    private final AdminBmAccessService access;

    // Default transaction (not readOnly) is required by the admin permission row lock.
    public FinancialMetricReport summary(LocalDate from,LocalDate to,Long businessId,FinancialMetricMode mode) {
        access.requireActiveBmAdmin();ServiceMetricsService.validateRange(from,to);
        if(mode==null||(businessId!=null&&businessId<=0))throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        if(businessId!=null&&!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM business_account WHERE id=?)",Boolean.class,businessId)))
            throw new BusinessException(ErrorCode.BILLING_NOT_FOUND);
        Instant asOf=clock.instant();
        if(mode==FinancialMetricMode.PRODUCTION)return report(asOf,mode,businessId,"LIVE_BILLING_NOT_SUPPORTED",List.of(),null);
        if(!billing.enabled())return report(asOf,mode,businessId,"BILLING_LEDGER_DISABLED",List.of(),null);
        List<Object> args=new ArrayList<>(List.of(Timestamp.from(asOf),ServiceMetricsService.boundary(to),ServiceMetricsService.boundary(from)));
        if(businessId!=null)args.add(businessId);
        args.add(ServiceMetricsService.boundary(from));args.add(ServiceMetricsService.boundary(to));
        var result=jdbc.query(FinancialMetricsQuery.sql(businessId!=null),(rs,n)->new SourceRow(rs.getLong("invalid"),
            rs.getDate("day")==null?null:new FinancialMetricReport.Row(rs.getDate("day").toLocalDate(),rs.getString("kind"),rs.getString("event_type"),rs.getLong("events"),
                integer(rs,"net"),integer(rs,"tax"),integer(rs,"total"),integer(rs,"cash"))),args.toArray());
        if(result.stream().anyMatch(r->r.invalid()>0))return report(asOf,mode,businessId,"SOURCE_EVIDENCE_INVALID",List.of(),null);
        var rows=result.stream().map(SourceRow::row).filter(Objects::nonNull).toList();
        BigInteger gross=BigInteger.ZERO,reversed=BigInteger.ZERO;
        for(var row:rows) {
            if("PAYMENT_RECEIVED".equals(row.eventType()))gross=gross.add(new BigInteger(row.cashKrw()));
            if("PAYMENT_REVERSED".equals(row.eventType()))reversed=reversed.subtract(new BigInteger(row.cashKrw()));
        }
        return report(asOf,mode,businessId,null,rows,new FinancialMetricReport.Cash(gross.toString(),reversed.toString(),gross.subtract(reversed).toString()));
    }
    private record SourceRow(long invalid,FinancialMetricReport.Row row) {}
    private static String integer(ResultSet rs,String name)throws SQLException {
        var value=rs.getBigDecimal(name);return value==null?null:value.toBigIntegerExact().toString();
    }
    private static FinancialMetricReport report(Instant at,FinancialMetricMode mode,Long business,String reason,
            List<FinancialMetricReport.Row> rows,FinancialMetricReport.Cash cash) {
        return new FinancialMetricReport(at,mode,reason==null,reason,"BILLING_OPERATION_LEDGER","SERVER_RECORDED_AT","KRW",business,rows,cash);
    }
}
