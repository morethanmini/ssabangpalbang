package com.ssafy.ssabangpalbang.billing;

import com.ssafy.ssabangpalbang.inquiry.workflow.InquiryPolicy;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** Locks inquiry facts after the caller's business lock. Never copies contact/member data. */
@Component @RequiredArgsConstructor
public class BillingSourceService {
    private final JdbcTemplate jdbc;
    private final InquiryPolicy policy;
    private final com.ssafy.ssabangpalbang.advertising.service.PresaleBillingGuard presale;
    private final com.ssafy.ssabangpalbang.broker.service.BrokerBillingGuard broker;
    public void validateTerms(long business,BillingTerms terms){presale.requireTerms(business,terms);broker.requireTerms(business,terms);}
    public void requireInvoiceBudget(long business,BillingTerms terms,long gross){presale.requireInvoiceBudget(business,terms,gross);}
    public void target(long business, BillingTerms t) {
        String table=switch(t.kind()) {case "PRESALE"->"presale_campaign";case "BROKER"->"broker_office";default->"partner_profile";};
        var rows=jdbc.query("SELECT business_id FROM "+table+" WHERE id=? AND deleted_at IS NULL",(rs,n)->rs.getLong(1),t.resourceId());
        if(rows.isEmpty()||rows.get(0)!=business)throw new BusinessException(ErrorCode.BILLING_SOURCE_CHANGED);
        String expected=switch(t.kind()) {case "PRESALE"->"DEVELOPER_ADVERTISER";case "BROKER"->"REAL_ESTATE_BROKER";case "MOVING"->"MOVING_PARTNER";default->"INTERIOR_PARTNER";};
        if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM business_account WHERE id=? AND business_type=? AND deleted_at IS NULL)",Boolean.class,business,expected)))
            throw new BusinessException(ErrorCode.BILLING_SOURCE_CHANGED);
        String regionSql=switch(t.kind()) {
            case "PRESALE" -> """
                SELECT EXISTS(SELECT 1 FROM presale_campaign c JOIN presale_campaign_revision r
                ON r.campaign_id=c.id AND r.revision=c.current_revision
                WHERE c.id=? AND r.details->>'regionCode' ~ '^11([0-9]{3})?$')
                """;
            case "BROKER" -> """
                SELECT EXISTS(SELECT 1 FROM broker_office o WHERE o.id=?
                  AND EXISTS(SELECT 1 FROM jsonb_array_elements_text(CASE WHEN jsonb_typeof(o.details->'serviceRegionCodes')='array'
                    THEN o.details->'serviceRegionCodes' ELSE '[]'::jsonb END) AS r(code) WHERE code ~ '^11([0-9]{3})?$')
                  AND NOT EXISTS(SELECT 1 FROM jsonb_array_elements_text(CASE WHEN jsonb_typeof(o.details->'serviceRegionCodes')='array'
                    THEN o.details->'serviceRegionCodes' ELSE '[]'::jsonb END) AS r(code) WHERE code !~ '^11([0-9]{3})?$'))
                """;
            default -> "SELECT EXISTS(SELECT 1 FROM partner_profile_region WHERE partner_id=? AND region_code ~ '^11([0-9]{3})?$')";
        };
        if(!Boolean.TRUE.equals(jdbc.queryForObject(regionSql,Boolean.class,t.resourceId())))
            throw new BusinessException(ErrorCode.BILLING_SOURCE_CHANGED);
    }
    public List<BillingViews.Source> candidates(long business,BillingTerms t,LocalDate from,LocalDate to) {
        if(!t.perLead())return List.of();
        if(!policy.qualificationReady()||!Objects.equals(policy.qualificationPolicyVersion(),t.qualificationPolicyVersion()))
            throw new BusinessException(ErrorCode.BILLING_POLICY_PENDING);
        return jdbc.query("""
            SELECT i.id,i.row_version,i.qualified_at,i.qualification_policy_version FROM bm_inquiry i
            WHERE i.recipient_business_id=? AND i.kind=? AND i.resource_id=?
              AND i.qualified_at>=? AND i.qualified_at<? AND i.validity_status='VALID'
              AND i.qualification_policy_version=? AND i.acceptance_status='ACCEPTED'
              AND i.contact_status='REACHABLE' AND i.delivery_status='DELIVERED'
              AND i.lifecycle IN ('ACTIVE','COMPLETED')
              AND i.partner_review_status NOT IN ('ON_HOLD','DISPUTED')
              AND i.partner_member_confirmation<>'REJECTED' AND i.partner_recipient_confirmation<>'REJECTED'
              AND EXISTS(SELECT 1 FROM member m WHERE m.id=i.member_id AND m.status='ACTIVE' AND m.deleted_at IS NULL)
              AND NOT EXISTS(SELECT 1 FROM bm_billing_source s WHERE s.source_id=i.id)
            ORDER BY i.id LIMIT 1001 FOR UPDATE OF i
            """,(rs,n)->new BillingViews.Source(rs.getObject(1,UUID.class),rs.getLong(2),rs.getTimestamp(3).toInstant(),rs.getString(4)),
            business,t.kind(),t.resourceId(),ts(from),ts(to),t.qualificationPolicyVersion());
    }
    public boolean unchanged(long business,BillingTerms t,List<BillingViews.Source> sources,Instant at) {
        try {target(business,t);}catch(BusinessException e){return false;}
        if(!presale.collectible(business,t,at)||!broker.collectible(business,t,at))return false;
        if(!t.perLead())return true;
        if(!policy.qualificationReady()||!Objects.equals(policy.qualificationPolicyVersion(),t.qualificationPolicyVersion()))return false;
        for(var source:sources) {
            if(!Objects.equals(source.policyVersion(),t.qualificationPolicyVersion()))return false;
            var valid=jdbc.query("""
                SELECT i.id FROM bm_inquiry i WHERE i.id=? AND i.recipient_business_id=? AND i.kind=? AND i.resource_id=?
                AND i.validity_status='VALID' AND i.qualification_policy_version=? AND i.qualified_at IS NOT NULL
                AND i.acceptance_status='ACCEPTED' AND i.delivery_status='DELIVERED' AND i.contact_status='REACHABLE'
                AND i.lifecycle IN ('ACTIVE','COMPLETED')
                AND i.partner_review_status NOT IN ('ON_HOLD','DISPUTED')
                AND i.partner_member_confirmation<>'REJECTED' AND i.partner_recipient_confirmation<>'REJECTED'
                AND EXISTS(SELECT 1 FROM member m WHERE m.id=i.member_id AND m.status='ACTIVE' AND m.deleted_at IS NULL)
                FOR UPDATE OF i
                """,(rs,n)->rs.getObject(1,UUID.class),source.id(),business,t.kind(),t.resourceId(),source.policyVersion());
            if(valid.isEmpty())return false;
        }
        // A resolved dispute may produce a newer qualification timestamp under the same approved
        // policy. Keep the original billable-period snapshot; do not charge the inquiry a second time.
        return true;
    }
    private static Timestamp ts(LocalDate date) {return Timestamp.from(date.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant());}
}
