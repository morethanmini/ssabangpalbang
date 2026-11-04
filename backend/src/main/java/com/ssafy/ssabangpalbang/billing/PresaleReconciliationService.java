package com.ssafy.ssabangpalbang.billing;

import com.fasterxml.jackson.databind.*;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** No ledger writes: compare one immutable invoice with the retained operational facts. */
@Service @RequiredArgsConstructor
public class PresaleReconciliationService {
    private final BillingService billing;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Clock clock;

    public record Performance(String measurement,boolean retentionLimited,long observedImpressions,long qualifiedImpressions,
        long observedClicks,long qualifiedClicks,long qualifiedDetailViews,long excludedEvents) {}
    public record History(List<BillingViews.Operation> items,Long nextAfter) {
        public History { items=List.copyOf(items); }
    }
    public record Report(String mode,boolean liveBillingEnabled,String billingBasis,String budgetBasis,String adjustmentPolicy,Instant asOf,
        BillingViews.Contract contract,BillingViews.Invoice invoice,PresaleReconciliation.Campaign campaign,
        PresaleReconciliation.Checks checks,Performance performance,History history,List<String> reviewReasons) {
        public Report { reviewReasons=List.copyOf(reviewReasons); }
    }

    // BillingService uses locking reads. Keep the transaction writable for those locks, but do not
    // execute any mutations. REPEATABLE_READ makes ledger, retained events and cursor one snapshot.
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Report report(long business,UUID id,long after) {
        var invoice=billing.invoice(business,id); // real BM/session gate + feature flag + business scope
        if(after<0)invalid();
        var contract=billing.contract(business,invoice.contractId());
        if(!"PRESALE".equals(contract.terms().kind()))invalid();
        Instant asOf=clock.instant();
        var campaign=campaign(business,contract.terms().resourceId());
        var checks=PresaleReconciliation.compare(contract,invoice,campaign);
        var performance=performance(business,contract.terms().resourceId(),invoice.from(),invoice.to(),asOf);
        var history=billing.invoiceHistory(business,id,after,100);
        Long next=null;
        if(!history.isEmpty()) {
            long last=history.get(history.size()-1).id();
            if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM bm_billing_operation WHERE business_id=? AND entity_id=? AND id>?)",Boolean.class,business,id,last)))next=last;
        }
        var reasons=new LinkedHashSet<String>();
        reasons.add("RETAINED_EVENTS_ONLY");
        reasons.addAll(checks.mismatches());reasons.addAll(invoice.holdReasons());
        if(performance.observedImpressions()==0)reasons.add("NO_RETAINED_IMPRESSIONS");
        if(asOf.isBefore(invoice.to().atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant()))reasons.add("PERIOD_STILL_OPEN");
        if(campaign!=null) {
            if(campaign.deleted())reasons.add("CAMPAIGN_DELETED");
            if(!"APPROVED".equals(campaign.status()))reasons.add("CAMPAIGN_NOT_APPROVED");
        }
        switch(checks.budgetStatus()) {
            case "EXCEEDED" -> reasons.add("BUDGET_EXCEEDED");
            case "NOT_SPECIFIED" -> reasons.add("BUDGET_NOT_SPECIFIED");
            default -> { }
        }
        // Approved manual-evidence policy: do not infer downtime or an automatic refund from
        // a paused current state or the absence of consent-dependent retained observations.
        if(performance.observedImpressions()==0||campaign==null||!"APPROVED".equals(campaign.status())
                ||!checks.mismatches().isEmpty())reasons.add("MANUAL_ADJUSTMENT_REVIEW_REQUIRED");
        return new Report("TEST_ONLY",false,"PERIOD_FIXED","GROSS_CONTRACT_TOTAL","ADMIN_EVIDENCED_MANUAL",asOf,contract,invoice,campaign,checks,performance,
            new History(history,next),List.copyOf(reasons));
    }
    private PresaleReconciliation.Campaign campaign(long business,long id) {
        var rows=jdbc.query("""
            SELECT c.id,c.row_version,c.current_revision,c.status,c.deleted_at,r.details::text
            FROM presale_campaign c LEFT JOIN presale_campaign_revision r
              ON r.campaign_id=c.id AND r.revision=c.current_revision
            WHERE c.business_id=? AND c.id=?
            """,(rs,n)->{
                CampaignDetails d=details(rs.getString(6));var c=d==null?null:d.contract();
                return new PresaleReconciliation.Campaign(rs.getLong(1),rs.getLong(2),rs.getInt(3),rs.getString(4),rs.getTimestamp(5)!=null,
                    d==null?null:d.regionCode(),d==null?null:d.startsAt(),d==null?null:d.endsAt(),c==null?null:c.reference(),c==null?null:c.version(),
                    c==null?null:c.startsAt(),c==null?null:c.endsAt(),d==null?null:d.budgetWon());
            },business,id);
        return rows.isEmpty()?null:rows.get(0);
    }
    private Performance performance(long business,long campaign,LocalDate from,LocalDate to,Instant asOf) {
        return jdbc.queryForObject("""
            SELECT count(*) FILTER(WHERE event_type='AD_IMPRESSION') observed_impressions,
              count(*) FILTER(WHERE event_type='AD_IMPRESSION' AND quality='QUALIFIED') qualified_impressions,
              count(*) FILTER(WHERE event_type='AD_CLICK') observed_clicks,
              count(*) FILTER(WHERE event_type='AD_CLICK' AND quality='QUALIFIED') qualified_clicks,
              count(*) FILTER(WHERE event_type='AD_DETAIL_VIEW' AND quality='QUALIFIED') qualified_details,
              count(*) FILTER(WHERE quality='EXCLUDED') excluded_events
            FROM business_performance_event WHERE business_id=? AND kind='PRESALE' AND resource_id=?
              AND occurred_at>=? AND occurred_at<? AND occurred_at<=? AND received_at<=? AND expires_at>?
            """,(rs,n)->new Performance("APP_REPORTED_VALIDATED_RETAINED_ONLY",true,rs.getLong(1),rs.getLong(2),
                rs.getLong(3),rs.getLong(4),rs.getLong(5),rs.getLong(6)),business,campaign,
            Timestamp.from(from.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant()),
            Timestamp.from(to.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant()),Timestamp.from(asOf),Timestamp.from(asOf),Timestamp.from(asOf));
    }
    private CampaignDetails details(String json) {
        // Reuse the same typed conversion as CampaignPublicationReader. Hibernate JSON snapshots
        // may encode Instant as epoch seconds; a textual-only reader silently loses valid dates.
        try {return json==null?null:mapper.readValue(json,CampaignDetails.class);}
        catch(com.fasterxml.jackson.core.JsonProcessingException e){return null;}
    }
    private static void invalid(){throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
}
