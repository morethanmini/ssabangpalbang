package com.ssafy.ssabangpalbang.inquiry.workflow;

import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.*;
import java.util.*;

@Service @RequiredArgsConstructor @Transactional
public class InquiryWorkflowService {
    private static final String SELECT="SELECT i.*,(SELECT b.business_name FROM business_account b WHERE b.id=i.recipient_business_id) AS recipient_name,EXISTS(SELECT 1 FROM member m WHERE m.id=i.member_id AND m.status='ACTIVE' AND m.deleted_at IS NULL) AS owner_active,EXISTS(SELECT 1 FROM business_account b WHERE b.id=i.recipient_business_id AND b.status='ACTIVE' AND b.deleted_at IS NULL) AS recipient_active FROM bm_inquiry i";
    private static final Set<String> REVIEW_ACTIONS=Set.of("REVIEW_VALID","REVIEW_INVALID","DISPUTE");
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final InquiryPolicy policy;
    private final InquiryCipher cipher;
    private final InquiryRecipientAccess recipients;
    private final AdminBmAccessService access;
    private final InquiryMetricRecorder metricRecorder;

    /** FE-025: resolve recipient/type from the stored profile, never a URL-supplied business. */
    public Map<String,Object> partnerTerms(long profileId) {
        ready();if(profileId<=0)invalid();
        var profiles=jdbc.query("SELECT business_id,service_type FROM partner_profile WHERE id=? AND deleted_at IS NULL",
            (rs,n)->new Object[]{rs.getLong(1),rs.getString(2)},profileId);
        if(profiles.isEmpty())throw new BusinessException(ErrorCode.PARTNER_NOT_FOUND);
        var profile=profiles.get(0);
        InquiryKind kind=switch((String)profile[1]) {
            case "MOVING_PARTNER" -> InquiryKind.MOVING;
            case "INTERIOR_PARTNER" -> InquiryKind.INTERIOR;
            default -> throw new BusinessException(ErrorCode.INQUIRY_RECIPIENT_UNAVAILABLE);
        };
        var result=new LinkedHashMap<>(terms(kind,profileId,(Long)profile[0]));
        result.put("kind",kind.name());result.put("resourceId",profileId);return Map.copyOf(result);
    }

    /** Resolve the recipient from the campaign, never a guessed/client-provided business ID. */
    public Map<String,Object> presaleTerms(long campaignId) {
        ready();if(campaignId<=0)invalid();
        var owners=jdbc.query("SELECT business_id FROM presale_campaign WHERE id=? AND deleted_at IS NULL",(rs,n)->rs.getLong(1),campaignId);
        if(owners.isEmpty())throw new BusinessException(ErrorCode.CAMPAIGN_NOT_FOUND);
        var result=new LinkedHashMap<>(terms(InquiryKind.PRESALE,campaignId,owners.get(0)));
        result.put("kind","PRESALE");result.put("resourceId",campaignId);return Map.copyOf(result);
    }

    /** Bind the selected listing to its office's current business; no client-supplied owner. */
    public Map<String,Object> listingTerms(long listingId) {
        ready();if(listingId<=0)invalid();
        var owners=jdbc.query("""
            SELECT o.business_id FROM property_listing l JOIN broker_office o ON o.id=l.office_id
            WHERE l.id=? AND l.deleted_at IS NULL AND o.deleted_at IS NULL
            """,(rs,n)->rs.getLong(1),listingId);
        if(owners.isEmpty())throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
        var result=new LinkedHashMap<>(terms(InquiryKind.BROKER_LISTING,listingId,owners.get(0)));
        result.put("kind","BROKER_LISTING");result.put("resourceId",listingId);return Map.copyOf(result);
    }

    public Map<String,Object> terms(InquiryKind kind,long resource,long business) {
        ready();if(kind==null||resource<=0||business<=0)invalid();lockBusiness(business);
        recipients.requireEligible(kind,resource,business);
        String name=jdbc.queryForObject("SELECT business_name FROM business_account WHERE id=?",String.class,business);
        var result=new LinkedHashMap<String,Object>(Map.of("version",policy.consentVersion(),"notice",policy.consentNotice(),"recipientBusinessId",business,
            "recipientName",name,"purpose","선택 업체에 상담 연결","fields",List.of("표시 이름","휴대전화","상담 종류","선택 광고·매물 또는 구 단위 희망 지역·일정"),
            "unprocessedMaxDays",30,"evidenceRetentionDays",policy.evidenceRetentionDays()));
        if(partner(kind)) {
            var regions=jdbc.query("SELECT region_code FROM partner_profile_region WHERE partner_id=? ORDER BY region_code",(rs,n)->rs.getString(1),resource);
            var allowed=regions.contains("11")?com.ssafy.ssabangpalbang.batch.BatchIngestProperties.SEOUL_LAWD_CODES.stream().sorted().toList():regions;
            if(allowed.isEmpty())throw new BusinessException(ErrorCode.INQUIRY_RECIPIENT_UNAVAILABLE);
            result.put("allowedDistrictCodes",allowed);
            result.put("fields",List.of("표시 이름","휴대전화","상담 종류","희망 자치구","희망 일정(선택)","전용면적(선택)","요청 사항(선택)"));
        }
        return Map.copyOf(result);
    }

    public InquiryView create(long member,InquiryCreateRequest r) {
        ready();validate(r);lockMember(member);
        var existing=jdbc.query(SELECT+" WHERE member_id=? AND request_id=? FOR UPDATE",this::row,member,r.requestId());
        String payload=payload(r);String fingerprint=cipher.fingerprint(payload);
        if(!existing.isEmpty()){
            if(!existing.get(0).fingerprint().equals(fingerprint))conflict();
            return existing.get(0).view();
        }
        validateNew(r);
        lockBusiness(r.recipientBusinessId());
        recipients.requireEligible(r.kind(),r.resourceId(),r.recipientBusinessId(),r.desiredDistrict());
        UUID id=UUID.randomUUID();Instant now=clock.instant();
        String encrypted=cipher.encrypt(contact(r),aad(id,member,r.recipientBusinessId()));
        jdbc.update("""
            INSERT INTO bm_inquiry(id,member_id,request_id,recipient_business_id,kind,resource_id,consent_version,
                consented_at,received_at,updated_at,contact_ciphertext,fingerprint,evidence_retention_days) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)
            """,id,member,r.requestId(),r.recipientBusinessId(),r.kind().name(),r.resourceId(),r.consentVersion(),
                ts(now),ts(now),ts(now),encrypted,fingerprint,policy.evidenceRetentionDays());
        metricRecorder.record(id,com.ssafy.ssabangpalbang.metrics.MetricType.INQUIRY_RECEIVED);
        return required(id).view();
    }
    public InquiryView get(long member,UUID id) {
        lockMember(member);var r=required(id);if(r.member()!=member)notFound();return r.view();
    }
    public List<InquiryView> list(long member,int page,int size) {
        return list(member,page,size,false);
    }
    public List<InquiryView> list(long member,int page,int size,boolean partnerOnly) {
        lockMember(member);page(page,size);
        return jdbc.query(SELECT+" WHERE member_id=?"+(partnerOnly?" AND kind IN ('MOVING','INTERIOR')":"")+" ORDER BY received_at DESC,id LIMIT ? OFFSET ?",
                this::row,member,size,page*size).stream().map(Row::view).toList();
    }
    public InquiryView end(long member,UUID id,InquiryAction a) {
        lockMember(member);var r=required(id);if(r.member()!=member)notFound();
        if(a==null||a.action()==null||!Set.of("CANCEL","WITHDRAW").contains(a.action())||!a.confirmed()||a.recipientBusinessId()!=r.view().businessId())invalid();
        validateReviewFields(a);
        if(replayed(r,a,member,null))return r.view();
        version(r,a);
        if(!"ACTIVE".equals(r.view().lifecycle()))state();
        finish(r,"CANCEL".equals(a.action())?"CANCELLED":"WITHDRAWN");
        audit(id,a,member,null);return required(id).view();
    }
    public InquiryView adminGet(UUID id){access.requireActiveBmAdmin();return required(id).view();}
    public List<InquiryView> adminList(int page,int size){
        access.requireActiveBmAdmin();page(page,size);
        return jdbc.query(SELECT+" ORDER BY received_at DESC,id LIMIT ? OFFSET ?",this::row,size,page*size)
                .stream().map(Row::view).toList();
    }
    /** Explicit operator confirmation is an historical manual delivery assertion, not a network send. */
    public InquiryView adminAction(UUID id,InquiryAction a) {
        long admin=access.requireActiveBmAdmin();
        boolean ownerActive=lockMemberForHistory(owner(id));
        long business=business(id);lockBusinessForHistory(business);
        var r=required(id);
        if(a==null||a.action()==null||!Set.of("CONTACT_REACHABLE","CONTACT_UNREACHABLE","DELIVER","PURPOSE_COMPLETED","DELETION_REQUESTED","DELETION_CONFIRMED",
            "RECIPIENT_ACCEPT","RECIPIENT_REJECT","REVIEW_VALID","REVIEW_INVALID","DISPUTE").contains(a.action()))invalid();
        validateReviewFields(a);
        if(replayed(r,a,null,admin))return r.view();
        version(r,a);
        if(a.recipientBusinessId()!=business||!a.confirmed())invalid();
        Instant now=clock.instant();
        switch(a.action()){
            case "RECIPIENT_ACCEPT","RECIPIENT_REJECT" -> {
                if(!ownerActive||!"ACTIVE".equals(r.view().lifecycle())||!"DELIVERED".equals(r.view().deliveryStatus())
                    ||!"PENDING".equals(r.view().acceptanceStatus()))state();
                boolean accepted="RECIPIENT_ACCEPT".equals(a.action());
                if(accepted) {
                    jdbc.update("UPDATE bm_inquiry SET acceptance_status='ACCEPTED',accepted_at=?,row_version=row_version+1,updated_at=? WHERE id=?",ts(now),ts(now),id);
                    metricRecorder.record(id,com.ssafy.ssabangpalbang.metrics.MetricType.INQUIRY_ACCEPTED);
                } else jdbc.update("UPDATE bm_inquiry SET acceptance_status='REJECTED',rejected_at=?,validity_status='INVALID',validity_reason='RECIPIENT_REJECTED',reviewed_at=?,row_version=row_version+1,updated_at=? WHERE id=?",ts(now),ts(now),ts(now),id);
            }
            case "REVIEW_VALID","REVIEW_INVALID","DISPUTE" -> review(r,a,ownerActive,now);
            case "DELETION_REQUESTED" -> {
                if(!"REQUIRED".equals(r.view().deletionFollowUp()))state();
                update(id,"deletion_follow_up='REQUESTED'",now);
            }
            case "DELETION_CONFIRMED" -> {
                if(!"REQUESTED".equals(r.view().deletionFollowUp()))state();
                update(id,"deletion_follow_up='CONFIRMED'",now);
            }
            case "PURPOSE_COMPLETED" -> {
                if(!"ACTIVE".equals(r.view().lifecycle()))state();
                finish(r,"COMPLETED");
                metricRecorder.record(id,com.ssafy.ssabangpalbang.metrics.MetricType.INQUIRY_COMPLETED);
            }
            default -> {
                ready();
                if(!ownerActive)state();
                if(!"ACTIVE".equals(r.view().lifecycle())||!"NOT_DELIVERED".equals(r.view().deliveryStatus())
                        ||!now.isBefore(r.view().receivedAt().plus(Duration.ofDays(30))))state();
                lockBusiness(business);recipients.requireEligible(InquiryKind.valueOf(r.view().kind()),r.view().resourceId(),business);
                if("DELIVER".equals(a.action())){
                    if(!"REACHABLE".equals(r.view().contactStatus()))state();
                    jdbc.update("UPDATE bm_inquiry SET delivery_status='DELIVERED',delivered_at=?,row_version=row_version+1,updated_at=? WHERE id=?",ts(now),ts(now),id);
                    metricRecorder.record(id,com.ssafy.ssabangpalbang.metrics.MetricType.INQUIRY_DELIVERED);
                } else update(id,"contact_status='"+("CONTACT_REACHABLE".equals(a.action())?"REACHABLE":"UNREACHABLE")+"'",now);
            }
        }
        audit(id,a,null,admin);return required(id).view();
    }
    public InquiryContact adminContact(UUID id) {
        long admin=access.requireActiveBmAdmin();ready();
        if(!lockMemberForHistory(owner(id)))state();
        var r=required(id);
        if(!"ACTIVE".equals(r.view().lifecycle())||r.encrypted()==null
                ||"NOT_DELIVERED".equals(r.view().deliveryStatus())&&!clock.instant().isBefore(r.view().receivedAt().plus(Duration.ofDays(30))))state();
        String value=cipher.decrypt(r.encrypted(),aad(id,r.member(),r.view().businessId()));
        audit(id,new InquiryAction(UUID.randomUUID(),r.view().version(),"READ_CONTACT",r.view().businessId(),true),null,admin);
        try {
            var parts=value.split("\\.",-1);if(parts.length!=4&&parts.length!=6)throw new IllegalArgumentException();
            String name=decoded(parts[0]),phone=decoded(parts[1]),district=decoded(parts[2]),date=decoded(parts[3]);
            String area=parts.length==6?decoded(parts[4]):"",note=parts.length==6?decoded(parts[5]):"";
            return new InquiryContact(name,phone,district.isEmpty()?null:district,date.isEmpty()?null:LocalDate.parse(date),
                area.isEmpty()?null:new java.math.BigDecimal(area),note.isEmpty()?null:note);
        } catch(RuntimeException e){throw new BusinessException(ErrorCode.INQUIRY_UNAVAILABLE);}
    }
    public int expire() {
        if(!policy.cleanupEnabled())return 0;
        Instant now=clock.instant();
        // No external I/O; inquiry row locking also serializes cancellation/delivery/expiry.
        var rows=jdbc.query(SELECT+" WHERE lifecycle='ACTIVE' AND delivery_status='NOT_DELIVERED' AND received_at<=? ORDER BY received_at,id LIMIT 500 FOR UPDATE SKIP LOCKED",this::row,ts(now.minus(Duration.ofDays(30))));
        for(var r:rows)finish(r,"EXPIRED");
        // Do not silently forget unconfirmed recipient deletion. Minimized evidence remains operationally held.
        jdbc.update("DELETE FROM bm_inquiry WHERE evidence_expires_at<=? AND deletion_follow_up NOT IN ('REQUIRED','REQUESTED')",ts(now));
        return rows.size();
    }
    /** Internal BE-047 transition; caller already owns the member/business/inquiry locks and validates both parties. */
    void finishPartnerPurpose(UUID id,boolean cancelled) {
        var r=required(id);
        if(!Set.of("MOVING","INTERIOR").contains(r.view().kind()))state();
        if(!cancelled&&"COMPLETED".equals(r.view().lifecycle()))return;
        if(!"ACTIVE".equals(r.view().lifecycle()))state();
        finish(r,cancelled?"CANCELLED":"COMPLETED");
        if(!cancelled)metricRecorder.record(id,com.ssafy.ssabangpalbang.metrics.MetricType.INQUIRY_COMPLETED);
    }
    private void finish(Row r,String lifecycle) {
        Instant now=clock.instant();
        // Evidence duration is approved config, never inferred from a legal claim.
        jdbc.update("""
            UPDATE bm_inquiry SET lifecycle=?,contact_ciphertext=NULL,finalized_at=?,evidence_expires_at=CAST(? AS TIMESTAMPTZ)+evidence_retention_days*INTERVAL '1 day',
              deletion_follow_up=CASE WHEN delivery_status='DELIVERED' THEN 'REQUIRED' ELSE 'NONE' END,
              row_version=row_version+1,updated_at=? WHERE id=?
            """,lifecycle,ts(now),ts(now),ts(now),r.view().id());
    }
    private void update(UUID id,String assignments,Instant now){
        jdbc.update("UPDATE bm_inquiry SET "+assignments+",row_version=row_version+1,updated_at=? WHERE id=?",ts(now),id);
    }
    private void review(Row r,InquiryAction a,boolean ownerActive,Instant now) {
        var v=r.view();
        if(!Set.of("ACTIVE","COMPLETED").contains(v.lifecycle()))state();
        if("REVIEW_VALID".equals(a.action())) {
            if(!policy.qualificationReady())throw new BusinessException(ErrorCode.INQUIRY_UNAVAILABLE);
            if(!Objects.equals(a.policyVersion(),policy.qualificationPolicyVersion())||!a.duplicateChecked()||!a.exclusionsChecked())invalid();
            if(!ownerActive||!"ACCEPTED".equals(v.acceptanceStatus())||!"DELIVERED".equals(v.deliveryStatus())||!"REACHABLE".equals(v.contactStatus()))state();
            jdbc.update("UPDATE bm_inquiry SET validity_status='VALID',validity_reason=NULL,qualification_policy_version=?,reviewed_at=?,qualified_at=?,row_version=row_version+1,updated_at=? WHERE id=?",
                a.policyVersion(),ts(now),ts(now),ts(now),v.id());
            // Only the first persisted qualification is a new milestone. Never backfill after
            // later consent, revocation, or retention cleanup; re-review only changes current state.
            if(v.qualifiedAt()==null)metricRecorder.record(v.id(),com.ssafy.ssabangpalbang.metrics.MetricType.INQUIRY_VALID);
        } else {
            boolean dispute="DISPUTE".equals(a.action());
            if(dispute&&!"VALID".equals(v.validityStatus()))state();
            jdbc.update("UPDATE bm_inquiry SET validity_status=?,validity_reason=?,reviewed_at=?,row_version=row_version+1,updated_at=? WHERE id=?",
                dispute?"DISPUTED":"INVALID",dispute?"DISPUTED":a.reasonCode(),ts(now),ts(now),v.id());
        }
    }
    private static void validateReviewFields(InquiryAction a) {
        if("REVIEW_INVALID".equals(a.action())) {
            if(a.reasonCode()==null||!Set.of("DUPLICATE","FRAUDULENT","INTERNAL_TEST","REGION_OR_KIND_MISMATCH","CONTACT_UNREACHABLE").contains(a.reasonCode()))invalid();
        } else if(a.reasonCode()!=null)invalid();
        if(!"REVIEW_VALID".equals(a.action())&&(a.policyVersion()!=null||a.duplicateChecked()||a.exclusionsChecked()))invalid();
        if(a.policyVersion()!=null&&(a.policyVersion().isBlank()||a.policyVersion().length()>100))invalid();
    }
    private boolean replayed(Row r,InquiryAction a,Long member,Long admin) {
        if(a==null||a.requestId()==null)invalid();
        var events=jdbc.query("SELECT actor_member_id,actor_admin_id,fingerprint FROM bm_inquiry_action WHERE inquiry_id=? AND request_id=?",
                (rs,n)->new Object[]{rs.getObject(1,Long.class),rs.getObject(2,Long.class),rs.getString(3)},r.view().id(),a.requestId());
        if(events.isEmpty())return false;var e=events.get(0);
        if(!Objects.equals(member,e[0])||!Objects.equals(admin,e[1])||!actionHash(a).equals(e[2]))conflict();
        return true;
    }
    private String actionHash(InquiryAction a){
        String payload=a.version()+"|"+a.action()+"|"+a.recipientBusinessId()+"|"+a.confirmed();
        // Preserve fingerprints of already-published five-field actions.
        if(REVIEW_ACTIONS.contains(a.action()))payload+="|"+a.reasonCode()+"|"+a.policyVersion()+"|"+a.duplicateChecked()+"|"+a.exclusionsChecked();
        return cipher.fingerprint(payload);
    }
    private void audit(UUID id,InquiryAction a,Long member,Long admin) {
        jdbc.update("INSERT INTO bm_inquiry_action(inquiry_id,request_id,actor_member_id,actor_admin_id,action,fingerprint,created_at,reason_code,policy_version,duplicate_checked,exclusions_checked) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                id,a.requestId(),member,admin,a.action(),actionHash(a),ts(clock.instant()),a.reasonCode(),a.policyVersion(),a.duplicateChecked(),a.exclusionsChecked());
    }
    private void version(Row r,InquiryAction a){if(a.version()!=r.view().version())throw new BusinessException(ErrorCode.INQUIRY_VERSION_CONFLICT);}
    private long business(UUID id){var ids=jdbc.query("SELECT recipient_business_id FROM bm_inquiry WHERE id=?",(rs,n)->rs.getLong(1),id);if(ids.isEmpty())notFound();return ids.get(0);}
    private long owner(UUID id){var ids=jdbc.query("SELECT member_id FROM bm_inquiry WHERE id=?",(rs,n)->rs.getLong(1),id);if(ids.isEmpty())notFound();return ids.get(0);}
    private boolean lockMemberForHistory(long id){var states=jdbc.query("SELECT status='ACTIVE' AND deleted_at IS NULL FROM member WHERE id=? FOR UPDATE",(rs,n)->rs.getBoolean(1),id);if(states.isEmpty())notFound();return states.get(0);}
    private Row required(UUID id){if(id==null)invalid();var rows=jdbc.query(SELECT+" WHERE id=? FOR UPDATE",this::row,id);if(rows.isEmpty())notFound();return rows.get(0);}
    private Row row(ResultSet rs,int n)throws SQLException{
        boolean candidate=policy.qualificationReady()&&Objects.equals(policy.qualificationPolicyVersion(),rs.getString("qualification_policy_version"))
            &&Set.of("MOVING","INTERIOR").contains(rs.getString("kind"))
            &&rs.getBoolean("owner_active")&&rs.getBoolean("recipient_active")&&Set.of("ACTIVE","COMPLETED").contains(rs.getString("lifecycle"))
            &&"VALID".equals(rs.getString("validity_status"))&&"ACCEPTED".equals(rs.getString("acceptance_status"))
            &&"DELIVERED".equals(rs.getString("delivery_status"))&&"REACHABLE".equals(rs.getString("contact_status"))
            &&!Set.of("ON_HOLD","DISPUTED").contains(rs.getString("partner_review_status"))
            &&!"REJECTED".equals(rs.getString("partner_member_confirmation"))
            &&!"REJECTED".equals(rs.getString("partner_recipient_confirmation"));
        return new Row(rs.getLong("member_id"),rs.getString("fingerprint"),rs.getString("contact_ciphertext"),
            new InquiryView(rs.getObject("id",UUID.class),rs.getLong("recipient_business_id"),rs.getString("kind"),rs.getLong("resource_id"),
                rs.getString("lifecycle"),rs.getString("contact_status"),rs.getString("delivery_status"),rs.getTimestamp("received_at").toInstant(),
                instant(rs,"delivered_at"),rs.getLong("row_version"),rs.getString("deletion_follow_up"),candidate,
                rs.getString("acceptance_status"),instant(rs,"accepted_at"),instant(rs,"rejected_at"),rs.getString("validity_status"),rs.getString("validity_reason"),
                rs.getString("qualification_policy_version"),instant(rs,"reviewed_at"),instant(rs,"qualified_at"),rs.getString("recipient_name")));
    }
    private static Instant instant(ResultSet rs,String name)throws SQLException{return rs.getTimestamp(name)==null?null:rs.getTimestamp(name).toInstant();}
    private record Row(long member,String fingerprint,String encrypted,InquiryView view){}
    private void lockMember(long id){if(jdbc.query("SELECT id FROM member WHERE id=? AND status='ACTIVE' AND deleted_at IS NULL FOR UPDATE",(rs,n)->rs.getLong(1),id).isEmpty())throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);}
    private void lockBusiness(long id){if(jdbc.query("SELECT id FROM business_account WHERE id=? AND status='ACTIVE' AND deleted_at IS NULL FOR UPDATE",(rs,n)->rs.getLong(1),id).isEmpty())throw new BusinessException(ErrorCode.INQUIRY_RECIPIENT_UNAVAILABLE);}
    private void lockBusinessForHistory(long id){jdbc.query("SELECT id FROM business_account WHERE id=? FOR UPDATE",(rs,n)->rs.getLong(1),id);}
    private void ready(){if(!policy.ready())throw new BusinessException(ErrorCode.INQUIRY_UNAVAILABLE);}
    private void validate(InquiryCreateRequest r) {
        if(r==null||r.requestId()==null||r.kind()==null||r.resourceId()<=0||r.recipientBusinessId()<=0||!r.agreed()||!r.contactConfirmed()
                ||r.consentVersion()==null||r.consentVersion().isBlank()||r.consentVersion().length()>100||r.displayName()==null||r.displayName().isBlank()
                ||r.displayName().length()>40||r.displayName().codePoints().anyMatch(Character::isISOControl)
                ||r.phone()==null||!r.phone().matches("01[016789][0-9]{7,8}"))invalid();
        boolean local=partner(r.kind());
        if(local&&(r.desiredDistrict()==null||!com.ssafy.ssabangpalbang.batch.BatchIngestProperties.SEOUL_LAWD_CODES.contains(r.desiredDistrict())))invalid();
        if(r.housingAreaSqm()!=null&&(r.housingAreaSqm().signum()<=0||r.housingAreaSqm().compareTo(new java.math.BigDecimal("1000"))>0
                ||r.housingAreaSqm().scale()>2))invalid();
        if(r.requestNote()!=null&&(r.requestNote().length()>500||r.requestNote().codePoints().anyMatch(c->Character.isISOControl(c)&&c!='\n'&&c!='\r')))invalid();
        if(!local&&(r.desiredDistrict()!=null||r.desiredDate()!=null||r.housingAreaSqm()!=null||note(r)!=null))invalid();
    }
    private void validateNew(InquiryCreateRequest r) {
        if(!Objects.equals(policy.consentVersion(),r.consentVersion()))invalid();
        if(r.desiredDate()!=null&&r.desiredDate().isBefore(LocalDate.ofInstant(clock.instant(),ZoneId.of("Asia/Seoul"))))invalid();
    }
    private String payload(InquiryCreateRequest r){
        return r.kind()+"|"+r.resourceId()+"|"+r.recipientBusinessId()+"|"+r.consentVersion()+"|"+contact(r);
    }
    private String contact(InquiryCreateRequest r) {
        String legacy=encoded(r.displayName())+"."+encoded(r.phone())+"."+encoded(r.desiredDistrict())+"."+encoded(r.desiredDate()==null?null:r.desiredDate().toString());
        String note=note(r);
        if(r.housingAreaSqm()==null&&note==null)return legacy;
        return legacy+"."+encoded(r.housingAreaSqm()==null?null:r.housingAreaSqm().stripTrailingZeros().toPlainString())+"."+encoded(note);
    }
    private static String note(InquiryCreateRequest r){return r.requestNote()==null||r.requestNote().isBlank()?null:r.requestNote().strip().replace("\r\n","\n").replace('\r','\n');}
    private static boolean partner(InquiryKind kind){return kind==InquiryKind.MOVING||kind==InquiryKind.INTERIOR;}
    private static String encoded(String s){return Base64.getUrlEncoder().withoutPadding().encodeToString(Objects.toString(s,"").getBytes(StandardCharsets.UTF_8));}
    private static String decoded(String s){return new String(Base64.getUrlDecoder().decode(s),StandardCharsets.UTF_8);}
    private static String aad(UUID id,long member,long business){return "bm-inquiry-v1:"+id+":"+member+":"+business;}
    private static Timestamp ts(Instant value){return Timestamp.from(value);}
    private static void page(int p,int s){if(p<0||s<1||s>100||(long)p*s>10000)invalid();}
    private static void invalid(){throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
    private static void state(){throw new BusinessException(ErrorCode.INQUIRY_STATE_INVALID);}
    private static void conflict(){throw new BusinessException(ErrorCode.INQUIRY_REQUEST_CONFLICT);}
    private static void notFound(){throw new BusinessException(ErrorCode.INQUIRY_NOT_FOUND);}
}
