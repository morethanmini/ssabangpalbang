package com.ssafy.ssabangpalbang.metrics;

import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@Service @RequiredArgsConstructor @Transactional
public class ServiceMetricsService {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final MetricsPolicy policy;
    @Transactional(readOnly=true)
    public String storedConsentVersion(long member) {
        if(member<=0||!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM member WHERE id=? AND status='ACTIVE' AND deleted_at IS NULL)",Boolean.class,member)))
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        var rows=jdbc.queryForList("SELECT version FROM service_metric_consent WHERE member_id=?",String.class,member);
        return rows.isEmpty()?null:rows.get(0);
    }

    public void consent(long member, String version) {
        requireReady(); lockMember(member);
        if (!Objects.equals(version,policy.consentVersion())) invalid();
        // Reconfirming the same consent must not move the capture boundary.
        jdbc.update("""
            INSERT INTO service_metric_consent(member_id,version,agreed_at) VALUES (?,?,?)
            ON CONFLICT(member_id) DO UPDATE SET version=excluded.version,agreed_at=excluded.agreed_at
            WHERE service_metric_consent.version<>excluded.version
            """,member,version,Timestamp.from(clock.instant()));
    }
    public void revoke(long member) {
        lockMember(member);
        jdbc.update("DELETE FROM business_performance_event WHERE member_id=?",member);
        jdbc.update("DELETE FROM service_metric_event WHERE member_id=?",member);
        jdbc.update("DELETE FROM service_metric_consent WHERE member_id=?",member);
    }
    public boolean recordClient(long member, MetricRequest r) {
        requireReady(); validate(r);
        if (!r.type().clientAllowed()) invalid();
        lockMember(member); requireConsent(member);
        return insert(member,r,"CLIENT",null,clock.instant());
    }
    /** Member application facts only. Financial facts use the independent business ledger. */
    public boolean recordServer(long member, MetricType type, long sourceId) {
        return recordServerAt(member,type,sourceId,clock.instant());
    }
    public boolean recordServerAt(long member, MetricType type, long sourceId,Instant occurredAt) {
        if (!policy.ready()) return false;
        if(type==null||!Set.of(MetricType.ONBOARDING_COMPLETED,MetricType.STUDY_JOINED,MetricType.FIELD_RECORD_CREATED,
                MetricType.REPORT_COMPLETED,MetricType.REPORT_PUBLISHED).contains(type)||sourceId<=0)invalid();
        lockMember(member);
        if(!hasConsent(member))return false;
        Instant consentAt=jdbc.queryForObject("SELECT agreed_at FROM service_metric_consent WHERE member_id=?",(rs,n)->rs.getTimestamp(1).toInstant(),member);
        if(occurredAt==null||occurredAt.isBefore(consentAt)||occurredAt.isAfter(clock.instant())||!occurredAt.isAfter(cutoff()))return false;
        UUID id=UUID.nameUUIDFromBytes(("SERVER:"+type+":"+sourceId).getBytes(StandardCharsets.UTF_8));
        return insert(member,new MetricRequest(id,type,"GENERAL",sourceId,"APP"),"SERVER",null,occurredAt);
    }
    Instant cutoff(){return clock.instant().minus(Duration.ofDays(Math.max(0,policy.retentionDays())));}
    /** UUID inquiry source is never truncated into the numeric resource ID namespace. */
    public boolean recordInquiryAt(long member,MetricType type,UUID source,long business,Instant at) {
        if(!policy.ready())return false;
        if(source==null||business<=0||!Set.of(MetricType.INQUIRY_RECEIVED,MetricType.INQUIRY_DELIVERED,MetricType.INQUIRY_COMPLETED,MetricType.INQUIRY_ACCEPTED,MetricType.INQUIRY_VALID).contains(type))invalid();
        lockMember(member);
        if(!hasConsent(member))return false;
        Instant agreed=jdbc.queryForObject("SELECT agreed_at FROM service_metric_consent WHERE member_id=?",(rs,n)->rs.getTimestamp(1).toInstant(),member);
        if(at==null||at.isBefore(agreed)||at.isAfter(clock.instant())||!at.isAfter(cutoff()))return false;
        UUID event=UUID.nameUUIDFromBytes(("INQUIRY:"+type+":"+source).getBytes(StandardCharsets.UTF_8));
        return insert(member,new MetricRequest(event,type,"GENERAL",null,"APP"),"SERVER",business,at);
    }
    private boolean insert(long member,MetricRequest r,String origin,Long business,Instant now) {
        String fingerprint=hash(r.type()+"|"+r.resourceKind()+"|"+r.resourceId()+"|"+r.placement()+"|"+origin);
        int count=jdbc.update("""
            INSERT INTO service_metric_event(member_id,event_id,event_type,origin,resource_kind,resource_id,
              placement,business_id,fingerprint,occurred_at,expires_at) VALUES (?,?,?,?,?,?,?,?,?,?,?)
            ON CONFLICT(member_id,origin,event_id) DO NOTHING
            """,member,r.eventId(),r.type().name(),origin,r.resourceKind(),r.resourceId(),r.placement(),business,
                fingerprint,Timestamp.from(now),Timestamp.from(now.plus(Duration.ofDays(policy.retentionDays()))));
        if(count==0&&!fingerprint.equals(jdbc.queryForObject(
                "SELECT fingerprint FROM service_metric_event WHERE member_id=? AND origin=? AND event_id=?",String.class,member,origin,r.eventId())))
            throw new BusinessException(ErrorCode.METRICS_REQUEST_CONFLICT);
        return count==1;
    }
    @Transactional(readOnly=true)
    public List<MetricSummary> summary(LocalDate from,LocalDate to) {
        validateRange(from,to);
        return jdbc.query("""
            SELECT (occurred_at AT TIME ZONE 'Asia/Seoul')::date AS day,event_type,origin,
              count(*) AS events,count(DISTINCT member_id) AS members
            FROM service_metric_event WHERE occurred_at>=? AND occurred_at<? AND expires_at>?
              AND event_type NOT IN ('CONTRACT_SIGNED','INVOICE_ISSUED','PAYMENT_RECEIVED')
            GROUP BY day,event_type,origin ORDER BY day,event_type,origin
            """,(rs,n)->new MetricSummary(rs.getDate("day").toLocalDate(),rs.getString("event_type"),
                rs.getString("origin"),rs.getLong("events"),rs.getLong("members")),
                boundary(from),boundary(to),Timestamp.from(clock.instant()));
    }
    public int expire() {
        if(!policy.cleanupEnabled())return 0;
        var now=Timestamp.from(clock.instant());
        return jdbc.update("""
            WITH locked_members AS (
                SELECT m.id FROM member m WHERE EXISTS (
                    SELECT 1 FROM service_metric_event e WHERE e.member_id=m.id AND e.expires_at<=?)
                ORDER BY m.id LIMIT 500 FOR UPDATE SKIP LOCKED
            ) DELETE FROM service_metric_event e USING locked_members m
              WHERE e.member_id=m.id AND e.expires_at<=?
            """,now,now);
    }
    public static void validateRange(LocalDate from,LocalDate to) {
        if(from==null||to==null||!from.isBefore(to)||Duration.between(from.atStartOfDay(),to.atStartOfDay()).toDays()>93)invalid();
    }
    public static Timestamp boundary(LocalDate day) {
        return Timestamp.from(day.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant());
    }
    private void requireReady(){ if(!policy.ready())throw new BusinessException(ErrorCode.METRICS_DISABLED); }
    private boolean hasConsent(long member){ return Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT EXISTS(SELECT 1 FROM service_metric_consent WHERE member_id=? AND version=?)",Boolean.class,member,policy.consentVersion())); }
    private void requireConsent(long member){ if(!hasConsent(member))throw new BusinessException(ErrorCode.METRICS_CONSENT_REQUIRED); }
    private void lockMember(long member){
        if(member<=0||jdbc.query("SELECT id FROM member WHERE id=? AND status='ACTIVE' AND deleted_at IS NULL FOR UPDATE",
                (rs,n)->rs.getLong(1),member).isEmpty())throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
    }
    private static void validate(MetricRequest r) {
        if(r==null||r.eventId()==null||r.type()==null||!Set.of("GENERAL","PRESALE","PARTNER","BROKER_LISTING").contains(Objects.toString(r.resourceKind(),""))
                ||!Set.of("APP","MAP","LIST","DETAIL","REPORT").contains(Objects.toString(r.placement(),""))
                ||(r.resourceId()!=null&&r.resourceId()<=0))invalid();
        boolean ad=r.type()==MetricType.AD_IMPRESSION||r.type()==MetricType.AD_CLICK||r.type()==MetricType.AD_DETAIL_VIEW;
        if(ad&&("GENERAL".equals(r.resourceKind())||r.resourceId()==null))invalid();
        if(!ad&&!"GENERAL".equals(r.resourceKind()))invalid();
    }
    private static String hash(String s) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException("SHA-256 unavailable");}
    }
    private static void invalid(){throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
}
