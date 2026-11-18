package com.ssafy.ssabangpalbang.businessmetrics;

import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.metrics.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@Service @RequiredArgsConstructor @Transactional
public class BusinessPerformanceService {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final MetricsPolicy metrics;
    private final PerformancePolicy policy;
    private final PerformanceTargetResolver targets;
    private final AdminBmAccessService access;
    private final com.ssafy.ssabangpalbang.inquiry.workflow.InquiryPolicy inquiryPolicy;

    public PerformanceResult record(long member,AdPerformanceRequest r) {
        if(!metrics.ready()||!policy.ready())throw new BusinessException(ErrorCode.METRICS_DISABLED);
        validate(r);lockMember(member);
        String fingerprint=hash(r.eventId()+"|"+r.type()+"|"+r.kind()+"|"+r.resourceId()+"|"+r.placement()+"|"+r.occurredAt()+"|"+r.visibleMillis()+"|"+r.visiblePercent());
        var old=jdbc.query("SELECT fingerprint,quality,exclusion_reason FROM business_performance_event WHERE member_id=? AND event_id=?",
            (rs,n)->new String[]{rs.getString(1),rs.getString(2),rs.getString(3)},member,r.eventId());
        if(!old.isEmpty()){
            if(!fingerprint.equals(old.get(0)[0]))throw new BusinessException(ErrorCode.METRICS_REQUEST_CONFLICT);
            return new PerformanceResult(false,old.get(0)[1],old.get(0)[2]);
        }
        Instant now=clock.instant(),at=r.occurredAt();
        var consents=jdbc.query("SELECT agreed_at FROM service_metric_consent WHERE member_id=? AND version=?",
            (rs,n)->rs.getTimestamp(1).toInstant(),member,metrics.consentVersion());
        if(consents.isEmpty())throw new BusinessException(ErrorCode.METRICS_CONSENT_REQUIRED);
        if(at.isBefore(consents.get(0))||at.isAfter(now)||at.isBefore(now.minusSeconds(policy.attributionSeconds()))
                ||!at.isAfter(now.minus(Duration.ofDays(metrics.retentionDays()))))invalid();
        long business=targets.lockEligible(r.kind(),r.resourceId(),r.placement());
        String excluded=null;Long impression=null;
        if(policy.excludedMemberIds().contains(member))excluded="INTERNAL_OR_AUTOMATION";
        else if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM business_metric_viewer WHERE business_id=? AND member_id=? AND revoked_at IS NULL)",Boolean.class,business,member)))excluded="SELF";
        else if(r.type()==MetricType.AD_IMPRESSION&&(r.visibleMillis()<policy.minimumVisibleMillis()||r.visiblePercent()<policy.minimumVisiblePercent()))excluded="NOT_VISIBLE";
        if(excluded==null&&Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM business_performance_event WHERE member_id=? AND business_id=? AND kind=?
              AND resource_id=? AND event_type=? AND quality='QUALIFIED' AND occurred_at>? AND occurred_at<? AND expires_at>?)
            """,Boolean.class,member,business,r.kind().name(),r.resourceId(),r.type().name(),
                ts(at.minusSeconds(policy.dedupSeconds())),ts(at.plusSeconds(policy.dedupSeconds())),ts(now))))excluded="DUPLICATE";
        if(excluded==null&&r.type()==MetricType.AD_CLICK) {
            var impressions=jdbc.query("""
                SELECT i.id FROM business_performance_event i WHERE i.member_id=? AND i.business_id=? AND i.kind=?
                  AND i.resource_id=? AND i.event_type='AD_IMPRESSION' AND i.quality='QUALIFIED' AND i.expires_at>?
                  AND i.occurred_at<=? AND i.occurred_at>=?
                  AND NOT EXISTS(SELECT 1 FROM business_performance_event c WHERE c.impression_id=i.id AND c.quality='QUALIFIED' AND c.event_type='AD_CLICK')
                ORDER BY i.occurred_at DESC,i.id DESC LIMIT 1
                """,(rs,n)->rs.getLong(1),member,business,r.kind().name(),r.resourceId(),ts(now),ts(at),ts(at.minusSeconds(policy.attributionSeconds())));
            if(impressions.isEmpty())excluded="NO_ATTRIBUTABLE_IMPRESSION";else impression=impressions.get(0);
        }
        String quality=excluded==null?"QUALIFIED":"EXCLUDED";
        Long storedId=jdbc.queryForObject("""
            INSERT INTO business_performance_event(event_id,member_id,business_id,kind,resource_id,placement,event_type,
              quality,exclusion_reason,impression_id,fingerprint,occurred_at,received_at,expires_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?) RETURNING id
            """,Long.class,r.eventId(),member,business,r.kind().name(),r.resourceId(),r.placement(),r.type().name(),quality,excluded,impression,
                fingerprint,ts(at),ts(now),ts(at.plus(Duration.ofDays(metrics.retentionDays()))));
        if(r.type()==MetricType.AD_IMPRESSION&&"QUALIFIED".equals(quality))reattributeLateClick(member,business,r,storedId,now);
        return new PerformanceResult(true,quality,excluded);
    }
    private void reattributeLateClick(long member,long business,AdPerformanceRequest impression,long id,Instant now) {
        // A moved click frees an older impression slot. Repair that slot as well, not only the new one.
        // Slot times strictly decrease; qualified impression spacing bounds this chain within two attribution windows.
        var slots=new ArrayDeque<Long>();slots.add(id);
        int budget=2*(policy.attributionSeconds()/policy.dedupSeconds()+2)+1;
        while(!slots.isEmpty()) {
            if(--budget<0)throw new BusinessException(ErrorCode.METRICS_RECONCILIATION_LIMIT);
            long slot=slots.removeFirst();
            var times=jdbc.query("""
                SELECT i.occurred_at FROM business_performance_event i WHERE i.id=? AND i.member_id=?
                  AND i.quality='QUALIFIED' AND i.event_type='AD_IMPRESSION' AND i.expires_at>?
                  AND NOT EXISTS(SELECT 1 FROM business_performance_event c WHERE c.impression_id=i.id AND c.quality='QUALIFIED' AND c.event_type='AD_CLICK')
                """,(rs,n)->rs.getTimestamp(1).toInstant(),slot,member,ts(now));
            if(times.isEmpty())continue;
            Instant at=times.get(0);
            var candidates=jdbc.query("""
            SELECT c.id,c.impression_id FROM business_performance_event c
            LEFT JOIN business_performance_event previous ON previous.id=c.impression_id
            WHERE c.member_id=? AND c.business_id=? AND c.kind=? AND c.resource_id=?
              AND c.event_type='AD_CLICK' AND c.expires_at>? AND c.occurred_at>=? AND c.occurred_at<=? AND c.occurred_at>=?
              AND ((c.quality='QUALIFIED' AND previous.occurred_at<?)
                OR (c.quality='EXCLUDED' AND c.exclusion_reason='NO_ATTRIBUTABLE_IMPRESSION'
                  AND NOT EXISTS(SELECT 1 FROM business_performance_event q WHERE q.member_id=c.member_id
                    AND q.business_id=c.business_id AND q.kind=c.kind AND q.resource_id=c.resource_id
                    AND q.event_type='AD_CLICK' AND q.quality='QUALIFIED' AND q.expires_at>?
                    AND q.occurred_at>c.occurred_at-make_interval(secs => ?)
                    AND q.occurred_at<c.occurred_at+make_interval(secs => ?))))
            ORDER BY c.occurred_at,c.id LIMIT 1 FOR UPDATE OF c
            """,(rs,n)->new AttributionCandidate(rs.getLong(1),rs.getObject(2,Long.class)),member,business,impression.kind().name(),impression.resourceId(),ts(now),ts(at),
                ts(at.plusSeconds(policy.attributionSeconds())),ts(now.minusSeconds(policy.attributionSeconds())),ts(at),ts(now),policy.dedupSeconds(),policy.dedupSeconds());
            if(!candidates.isEmpty()) {
                var c=candidates.get(0);
                jdbc.update("UPDATE business_performance_event SET quality='QUALIFIED',exclusion_reason=NULL,impression_id=? WHERE id=?",slot,c.id());
                if(c.previousImpression()!=null)slots.addLast(c.previousImpression());
            }
        }
    }
    private record AttributionCandidate(long id,Long previousImpression) {}
    public void grantViewer(long business,long member) {
        long admin=access.requireActiveBmAdmin();if(member<=0||business<=0)invalid();lockMember(member);lockBusiness(business);
        jdbc.update("""
            INSERT INTO business_metric_viewer(business_id,member_id,granted_by_admin_id,granted_at) VALUES (?,?,?,?)
            ON CONFLICT(business_id,member_id) DO UPDATE SET granted_by_admin_id=excluded.granted_by_admin_id,granted_at=excluded.granted_at,revoked_at=NULL
            """,business,member,admin,ts(clock.instant()));
        grantAudit(business,member,admin,"GRANT");
    }
    public void revokeViewer(long business,long member) {
        long admin=access.requireActiveBmAdmin();
        // Revocation remains possible after withdrawal; lock the member before business to match ingestion.
        if(member<=0||business<=0)invalid();
        if(jdbc.query("SELECT id FROM member WHERE id=? FOR UPDATE",(rs,n)->rs.getLong(1),member).isEmpty())throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        if(jdbc.query("SELECT id FROM business_account WHERE id=? FOR UPDATE",(rs,n)->rs.getLong(1),business).isEmpty())throw new BusinessException(ErrorCode.BUSINESS_NOT_FOUND);
        jdbc.update("UPDATE business_metric_viewer SET revoked_at=? WHERE business_id=? AND member_id=?",ts(clock.instant()),business,member);
        grantAudit(business,member,admin,"REVOKE");
    }
    public BusinessPerformanceReport reportForAdmin(Long business,LocalDate from,LocalDate to) {
        access.requireActiveBmAdmin();if(business!=null&&business<=0)invalid();
        return report(business,from,to);
    }
    public BusinessPerformanceReport reportForBusiness(long member,long business,LocalDate from,LocalDate to) {
        lockMember(member);lockBusiness(business);
        if(jdbc.query("SELECT member_id FROM business_metric_viewer WHERE member_id=? AND business_id=? AND revoked_at IS NULL FOR UPDATE",(rs,n)->rs.getLong(1),member,business).isEmpty())
            throw new BusinessException(ErrorCode.FORBIDDEN);
        return report(business,from,to);
    }
    private BusinessPerformanceReport report(Long business,LocalDate from,LocalDate to) {
        ServiceMetricsService.validateRange(from,to);var start=ServiceMetricsService.boundary(from);var end=ServiceMetricsService.boundary(to);var now=ts(clock.instant());
        String filter=business==null?"":" AND e.business_id=?";var args=new ArrayList<Object>(List.of(now,start,end,now));if(business!=null)args.add(business);
        var ads=jdbc.query("""
            SELECT (e.occurred_at AT TIME ZONE 'Asia/Seoul')::date AS day,e.business_id,e.kind,e.resource_id,e.placement,
              count(*) FILTER(WHERE e.event_type='AD_IMPRESSION') AS observed_impressions,
              count(*) FILTER(WHERE e.event_type='AD_IMPRESSION' AND e.quality='QUALIFIED') AS impressions,
              count(*) FILTER(WHERE e.event_type='AD_CLICK') AS observed_clicks,
              count(*) FILTER(WHERE e.event_type='AD_CLICK' AND e.quality='QUALIFIED') AS period_clicks,
              COALESCE(sum(CASE WHEN e.event_type='AD_IMPRESSION' AND e.quality='QUALIFIED' THEN
                (SELECT count(*) FROM business_performance_event c WHERE c.impression_id=e.id AND c.event_type='AD_CLICK' AND c.quality='QUALIFIED' AND c.expires_at>?)
                ELSE 0 END),0) AS cohort_clicks,
              count(*) FILTER(WHERE e.event_type='AD_DETAIL_VIEW' AND e.quality='QUALIFIED') AS details,
              count(*) FILTER(WHERE e.quality='EXCLUDED') AS excluded
            FROM business_performance_event e WHERE e.occurred_at>=? AND e.occurred_at<? AND e.expires_at>?
            """+filter+" GROUP BY day,e.business_id,e.kind,e.resource_id,e.placement ORDER BY day,e.business_id,e.kind,e.resource_id,e.placement",
            (rs,n)->{
                long impressions=rs.getLong("impressions"),clicks=rs.getLong("cohort_clicks");
                BigDecimal ctr=impressions==0?null:BigDecimal.valueOf(clicks).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(impressions),2,RoundingMode.HALF_UP);
                return new BusinessPerformanceReport.AdRow(rs.getDate("day").toLocalDate(),rs.getLong("business_id"),rs.getString("kind"),rs.getLong("resource_id"),rs.getString("placement"),
                    rs.getLong("observed_impressions"),impressions,rs.getLong("observed_clicks"),rs.getLong("period_clicks"),clicks,rs.getLong("details"),rs.getLong("excluded"),ctr);
            },args.toArray());
        String inquiriesSql="""
            SELECT (f.at AT TIME ZONE 'Asia/Seoul')::date AS day,f.recipient_business_id,f.kind,f.stage,count(*) AS count
            FROM (
              SELECT recipient_business_id,kind,received_at AS at,'INQUIRY_RECEIVED' AS stage FROM bm_inquiry
              UNION ALL SELECT recipient_business_id,kind,delivered_at,'INQUIRY_DELIVERED' FROM bm_inquiry WHERE delivered_at IS NOT NULL
              UNION ALL SELECT recipient_business_id,kind,finalized_at,'INQUIRY_COMPLETED' FROM bm_inquiry WHERE lifecycle='COMPLETED'
              UNION ALL SELECT recipient_business_id,kind,accepted_at,'INQUIRY_ACCEPTED' FROM bm_inquiry WHERE accepted_at IS NOT NULL
              UNION ALL SELECT recipient_business_id,kind,rejected_at,'INQUIRY_REJECTED' FROM bm_inquiry WHERE rejected_at IS NOT NULL
              UNION ALL SELECT i.recipient_business_id,i.kind,i.qualified_at,'INQUIRY_VALID' FROM bm_inquiry i
                JOIN member m ON m.id=i.member_id WHERE i.validity_status='VALID' AND i.acceptance_status='ACCEPTED'
                AND i.delivery_status='DELIVERED' AND i.contact_status='REACHABLE' AND i.lifecycle IN ('ACTIVE','COMPLETED')
                AND m.status='ACTIVE' AND m.deleted_at IS NULL AND i.qualification_policy_version=? AND ?
              UNION ALL SELECT recipient_business_id,kind,reviewed_at,'INQUIRY_INVALID' FROM bm_inquiry WHERE validity_status='INVALID'
              UNION ALL SELECT recipient_business_id,kind,reviewed_at,'INQUIRY_DISPUTED' FROM bm_inquiry WHERE validity_status='DISPUTED'
            ) f WHERE f.at>=? AND f.at<?
            """;
        var inquiryArgs=new ArrayList<Object>(Arrays.asList(inquiryPolicy.qualificationPolicyVersion(),inquiryPolicy.qualificationReady(),start,end));
        if(business!=null){inquiriesSql+=" AND f.recipient_business_id=?";inquiryArgs.add(business);}
        var inquiries=jdbc.query(inquiriesSql+" GROUP BY day,f.recipient_business_id,f.kind,f.stage ORDER BY day,f.recipient_business_id,f.kind,f.stage",
            (rs,n)->new BusinessPerformanceReport.InquiryRow(rs.getDate("day").toLocalDate(),rs.getLong("recipient_business_id"),rs.getString("kind"),rs.getString("stage"),rs.getLong("count")),inquiryArgs.toArray());
        var unavailable=new LinkedHashMap<String,String>();
        if(!inquiryPolicy.qualificationReady())unavailable.put("validInquiry","POLICY_PENDING");
        unavailable.put("contractInvoicePayment","NO_IMPLEMENTED_SOURCE");
        return new BusinessPerformanceReport(clock.instant(),"APP_REPORTED_VALIDATED",true,ads,inquiries,unavailable);
    }
    public int expire() {
        if(!metrics.cleanupEnabled())return 0;
        var now=ts(clock.instant());
        // Same member lock as revoke/ingest; do not race UUID replay or consent withdrawal.
        int n=jdbc.update("""
            WITH owners AS (SELECT m.id FROM member m WHERE EXISTS(SELECT 1 FROM business_performance_event e WHERE e.member_id=m.id AND e.expires_at<=?)
              ORDER BY m.id LIMIT 500 FOR UPDATE SKIP LOCKED)
            DELETE FROM business_performance_event e USING owners m WHERE e.member_id=m.id AND e.expires_at<=?
            """,now,now);
        jdbc.update("DELETE FROM business_metric_grant_audit WHERE created_at<?",ts(clock.instant().minus(Duration.ofDays(365))));
        return n;
    }
    private void grantAudit(long business,long member,long admin,String action){jdbc.update("INSERT INTO business_metric_grant_audit(business_id,member_id,actor_admin_id,action,created_at) VALUES (?,?,?,?,?)",business,member,admin,action,ts(clock.instant()));}
    private void lockMember(long id){if(jdbc.query("SELECT id FROM member WHERE id=? AND status='ACTIVE' AND deleted_at IS NULL FOR UPDATE",(rs,n)->rs.getLong(1),id).isEmpty())throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);}
    private void lockBusiness(long id){if(id<=0||jdbc.query("SELECT id FROM business_account WHERE id=? AND deleted_at IS NULL FOR UPDATE",(rs,n)->rs.getLong(1),id).isEmpty())throw new BusinessException(ErrorCode.BUSINESS_NOT_FOUND);}
    private static void validate(AdPerformanceRequest r){
        if(r==null||r.eventId()==null||r.type()==null||!Set.of(MetricType.AD_IMPRESSION,MetricType.AD_CLICK,MetricType.AD_DETAIL_VIEW).contains(r.type())
            ||r.kind()==null||r.resourceId()<=0||!Set.of("MAP","LIST","DETAIL").contains(Objects.toString(r.placement(),""))
            ||r.occurredAt()==null||r.visibleMillis()<0||r.visibleMillis()>86400000||r.visiblePercent()<0||r.visiblePercent()>100)invalid();
        if(r.kind()!=com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind.PRESALE&&!"DETAIL".equals(r.placement()))invalid();
    }
    private static Timestamp ts(Instant at){return Timestamp.from(at);}
    private static String hash(String s){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException("SHA-256 unavailable");}}
    private static void invalid(){throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
}
