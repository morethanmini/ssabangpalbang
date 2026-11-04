package com.ssafy.ssabangpalbang.advertising.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;
import com.ssafy.ssabangpalbang.billing.*;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/** Read-only evidence checks. Callers retain their existing business lock or publication snapshot. */
@Component @RequiredArgsConstructor
public class PresaleBillingGuard {
    private static final ZoneId SEOUL=ZoneId.of("Asia/Seoul");
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private record Campaign(CampaignDetails details,String status,boolean approved,boolean deleted) {}
    private record Signed(UUID id,BillingTerms terms) {}
    private record Invoice(UUID contract,String state,LocalDate from,LocalDate to,BigDecimal gross) {}

    public void requireTerms(long business,BillingTerms terms) {
        if(!"PRESALE".equals(terms.kind()))return;
        var c=campaign(business,terms.resourceId());
        if(c==null||c.deleted()||!matches(c.details(),terms))changed();
        PresaleBudgetPolicy.require(c.details().budgetWon(),terms.amounts(1).total());
    }
    public void requireInvoiceBudget(long business,BillingTerms terms,long gross) {
        if(!"PRESALE".equals(terms.kind()))return;
        var c=campaign(business,terms.resourceId());
        if(c==null||c.deleted()||!matches(c.details(),terms))changed();
        PresaleBudgetPolicy.require(c.details().budgetWon(),gross);
    }
    public boolean collectible(long business,BillingTerms terms,Instant at) {
        if(!"PRESALE".equals(terms.kind()))return true;
        var c=campaign(business,terms.resourceId());
        // Normal expiry permits settlement of the original fee, never automatic renewal.
        return c!=null&&!c.deleted()&&c.approved()&&Set.of("APPROVED","EXPIRED").contains(c.status())
            &&matches(c.details(),terms)&&!at.isBefore(c.details().startsAt())
            &&(!"EXPIRED".equals(c.status())||!at.isBefore(c.details().endsAt()));
    }
    public String publicationStatus(long business,long campaign,CampaignDetails d,Instant at) {
        if(d.budgetWon()==null)return "UNLIMITED";
        if(d.contract()==null)return "EVIDENCE_PENDING";
        var signed=jdbc.query("""
            SELECT id,terms::text FROM bm_billing_contract
            WHERE business_id=? AND kind='PRESALE' AND resource_id=? AND reference=? AND contract_version=?
              AND signed_at IS NOT NULL AND signed_at<=?
            """,(rs,n)->new Signed(rs.getObject(1,UUID.class),terms(rs.getString(2))),
            business,campaign,d.contract().reference(),d.contract().version(),java.sql.Timestamp.from(at));
        if(signed.size()!=1||!matches(d,signed.get(0).terms()))return "EVIDENCE_PENDING";
        var s=signed.get(0);var t=s.terms();
        var invoices=jdbc.query("""
            SELECT i.contract_id,i.state,i.period_from,i.period_to,
              i.net::numeric+i.tax::numeric+COALESCE((SELECT SUM(a.net_delta::numeric+a.tax_delta::numeric)
                FROM bm_billing_adjustment a WHERE a.invoice_id=i.id),0) gross
            FROM bm_billing_invoice i WHERE i.business_id=? AND i.kind='PRESALE' AND i.resource_id=?
              AND i.period_from<? AND i.period_to>?
            """,(rs,n)->new Invoice(rs.getObject(1,UUID.class),rs.getString(2),rs.getDate(3).toLocalDate(),rs.getDate(4).toLocalDate(),rs.getBigDecimal(5)),
            business,campaign,t.endsOn(),t.startsOn());
        BigDecimal gross=BigDecimal.valueOf(t.amounts(1).total());
        if(!invoices.isEmpty()) {
            if(invoices.size()!=1)return "EVIDENCE_PENDING";
            var i=invoices.get(0);
            if(!i.contract().equals(s.id())||!i.from().equals(t.startsOn())||!i.to().equals(t.endsOn()))return "EVIDENCE_PENDING";
            if(!Set.of("DRAFT","ISSUED").contains(i.state()))return "HELD";
            gross=i.gross();
        }
        return PresaleBudgetPolicy.within(d.budgetWon(),gross)?"WITHIN_LIMIT":"EXCEEDED";
    }
    public static boolean publishable(String status) {return "UNLIMITED".equals(status)||"WITHIN_LIMIT".equals(status);}
    private Campaign campaign(long business,long id) {
        var rows=jdbc.query("""
            SELECT r.details::text,c.status,c.approved_revision=c.current_revision approved,c.deleted_at
            FROM presale_campaign c JOIN presale_campaign_revision r ON r.campaign_id=c.id AND r.revision=c.current_revision
            WHERE c.business_id=? AND c.id=?
            """,(rs,n)->new Campaign(details(rs.getString(1)),rs.getString(2),rs.getBoolean(3),rs.getTimestamp(4)!=null),business,id);
        return rows.isEmpty()?null:rows.get(0);
    }
    private static boolean matches(CampaignDetails d,BillingTerms t) {
        if(d==null||t==null||!t.complete()||d.contract()==null||d.startsAt()==null||d.endsAt()==null
            ||d.contract().startsAt()==null||d.contract().endsAt()==null)return false;
        var c=d.contract();Instant from=t.startsOn().atStartOfDay(SEOUL).toInstant(),to=t.endsOn().atStartOfDay(SEOUL).toInstant();
        return Objects.equals(c.reference(),t.reference())&&Objects.equals(c.version(),t.version())
            &&d.startsAt().isBefore(d.endsAt())&&!d.startsAt().isBefore(from)&&!d.endsAt().isAfter(to)
            &&!from.isBefore(c.startsAt())&&!to.isAfter(c.endsAt());
    }
    private CampaignDetails details(String json){try{return mapper.readValue(json,CampaignDetails.class);}catch(JsonProcessingException e){return null;}}
    private BillingTerms terms(String json){try{return mapper.readValue(json,BillingTerms.class);}catch(JsonProcessingException e){return null;}}
    private static void changed(){throw new BusinessException(ErrorCode.BILLING_SOURCE_CHANGED);}
}
