package com.ssafy.ssabangpalbang.inquiry.workflow;

import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.sql.Timestamp;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.*;
import java.util.*;

/** BE-047. Operator-recorded recipient reports are never authenticated recipient actions. */
@Service @RequiredArgsConstructor @Transactional
public class PartnerProgressService {
    private static final Set<String> MEMBER_ACTIONS=Set.of("CONFIRM_COMPLETE","REJECT_COMPLETE","DISPUTE","CANCEL");
    private static final Set<String> ADMIN_ACTIONS=Set.of("START_CONSULTING","RECORD_CONTRACT","RECORD_PARTNER_COMPLETE",
        "RECORD_PARTNER_REJECT","APPROVE_COMPLETE","RESCHEDULE","HOLD","RELEASE_HOLD","DISPUTE");
    private static final Set<String> PROTECTIVE=Set.of("CANCEL","DISPUTE","REJECT_COMPLETE","RECORD_PARTNER_REJECT","HOLD");
    private static final Set<String> EVIDENCE=Set.of("RECORD_CONTRACT","RECORD_PARTNER_COMPLETE","RECORD_PARTNER_REJECT","APPROVE_COMPLETE","RELEASE_HOLD");
    private static final Set<String> DISPUTE_REASONS=Set.of("COMPLETION_MISMATCH","CONTRACT_MISMATCH","SERVICE_CANCELLED");
    private static final Set<String> HOLD_REASONS=Set.of("EVIDENCE_PENDING","DUPLICATE","CONTACT_UNREACHABLE","SCHEDULE_CHANGED");
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final InquiryPolicy policy;
    private final InquiryWorkflowService inquiries;
    private final AdminBmAccessService access;

    public PartnerProgressView ownGet(long member,UUID id,Long beforeActionId) {
        return view(lock(id,member),false,beforeActionId);
    }
    public PartnerProgressView adminGet(UUID id,Long beforeActionId) {
        access.requireActiveBmAdmin();return view(lock(id,null),true,beforeActionId);
    }
    public PartnerProgressView ownAction(long member,UUID id,PartnerProgressAction action) {
        if(action==null||action.action()==null||!MEMBER_ACTIONS.contains(action.action()))throw new BusinessException(ErrorCode.FORBIDDEN);
        return apply(lock(id,member),action,member,null);
    }
    public PartnerProgressView adminAction(UUID id,PartnerProgressAction action) {
        long admin=access.requireActiveBmAdmin();
        if(action==null||action.action()==null||!ADMIN_ACTIONS.contains(action.action()))throw new BusinessException(ErrorCode.FORBIDDEN);
        return apply(lock(id,null),action,null,admin);
    }

    private PartnerProgressView apply(Context c,PartnerProgressAction a,Long member,Long admin) {
        validate(a);
        if(a.recipientBusinessId()!=c.inquiry().businessId())invalid();
        var previous=jdbc.query("SELECT actor_member_id,actor_admin_id,fingerprint FROM bm_inquiry_action WHERE inquiry_id=? AND request_id=?",
            (rs,n)->new Object[]{rs.getObject(1,Long.class),rs.getObject(2,Long.class),rs.getString(3)},c.inquiry().id(),a.requestId());
        String hash=hash(a);
        if(!previous.isEmpty()) {
            var p=previous.get(0);
            if(!Objects.equals(member,p[0])||!Objects.equals(admin,p[1])||!hash.equals(p[2]))throw new BusinessException(ErrorCode.INQUIRY_REQUEST_CONFLICT);
            return view(c,admin!=null,null);
        }
        if(a.version()!=c.inquiry().version())throw new BusinessException(ErrorCode.INQUIRY_VERSION_CONFLICT);
        // Time is a new-action condition. An accepted exact UUID/body remains replayable later.
        if("RESCHEDULE".equals(a.action())&&a.scheduledDate().isBefore(LocalDate.ofInstant(clock.instant(),ZoneId.of("Asia/Seoul"))))invalid();
        if(!Set.of("ACTIVE","COMPLETED").contains(c.inquiry().lifecycle()))state();
        if(!PROTECTIVE.contains(a.action())) {
            if(!policy.ready())throw new BusinessException(ErrorCode.INQUIRY_UNAVAILABLE);
            if(!c.ownerActive()||!c.businessActive()||!"DELIVERED".equals(c.inquiry().deliveryStatus())||!"ACCEPTED".equals(c.inquiry().acceptanceStatus()))state();
        }
        var s=c.state();String stage=s.stage(),own=s.member(),recipient=s.recipient(),review=s.review(),reason=s.reason();
        LocalDate date=s.date();UUID evidence=s.evidence();Instant approved=s.approved();
        switch(a.action()) {
            case "START_CONSULTING" -> {if(!"PENDING".equals(stage)||held(s))state();stage="CONSULTING";}
            case "RECORD_CONTRACT" -> {if(!"CONSULTING".equals(stage)||held(s))state();stage="CONTRACTED";evidence=a.evidenceReference();}
            case "RECORD_PARTNER_COMPLETE" -> {
                if(!"CONTRACTED".equals(stage)||"CONFIRMED".equals(recipient)||"ON_HOLD".equals(review))state();
                recipient="CONFIRMED";evidence=a.evidenceReference();
            }
            case "CONFIRM_COMPLETE" -> {
                if(!"CONTRACTED".equals(stage)||"CONFIRMED".equals(own)||"ON_HOLD".equals(review))state();own="CONFIRMED";
            }
            case "APPROVE_COMPLETE" -> {
                if(!"CONTRACTED".equals(stage)||!"CONFIRMED".equals(own)||!"CONFIRMED".equals(recipient)||"ON_HOLD".equals(review))state();
                stage="COMPLETED";review="APPROVED";reason=null;evidence=a.evidenceReference();approved=clock.instant();
                inquiries.finishPartnerPurpose(c.inquiry().id(),false);
            }
            case "REJECT_COMPLETE","RECORD_PARTNER_REJECT","DISPUTE" -> {
                if(!Set.of("CONTRACTED","COMPLETED").contains(stage))state();
                stage="CONTRACTED";review="DISPUTED";reason=a.reasonCode();
                own="REJECT_COMPLETE".equals(a.action())?"REJECTED":"PENDING";
                recipient="RECORD_PARTNER_REJECT".equals(a.action())?"REJECTED":"PENDING";
                if(a.evidenceReference()!=null)evidence=a.evidenceReference();
            }
            case "CANCEL" -> {
                if(!"ACTIVE".equals(c.inquiry().lifecycle()))state();
                inquiries.finishPartnerPurpose(c.inquiry().id(),true);
            }
            case "HOLD" -> {if("DISPUTED".equals(review))state();review="ON_HOLD";reason=a.reasonCode();}
            case "RELEASE_HOLD" -> {
                if(!"ON_HOLD".equals(review))state();review="COMPLETED".equals(stage)?"APPROVED":"PENDING";
                reason=null;evidence=a.evidenceReference();
            }
            case "RESCHEDULE" -> {
                if(!Set.of("CONSULTING","CONTRACTED").contains(stage)||"DISPUTED".equals(review))state();
                date=a.scheduledDate();review="ON_HOLD";reason="SCHEDULE_CHANGED";
            }
            default -> invalid();
        }
        jdbc.update("""
            UPDATE bm_inquiry SET partner_stage=?,partner_member_confirmation=?,partner_recipient_confirmation=?,
            partner_review_status=?,partner_hold_reason=?,partner_service_date=?,partner_evidence_reference=?,partner_completed_at=?,
            row_version=row_version+1,updated_at=? WHERE id=?
            """,stage,own,recipient,review,reason,date,evidence,approved==null?null:Timestamp.from(approved),Timestamp.from(clock.instant()),c.inquiry().id());
        String subject=member!=null?"MEMBER":Set.of("RECORD_PARTNER_COMPLETE","RECORD_PARTNER_REJECT","RESCHEDULE").contains(a.action())?"RECIPIENT":"OPERATOR";
        jdbc.update("""
            INSERT INTO bm_inquiry_action(inquiry_id,request_id,actor_member_id,actor_admin_id,action,fingerprint,created_at,
             reason_code,partner_subject,evidence_reference,scheduled_date) VALUES (?,?,?,?,?,?,?,?,?,?,?)
            """,c.inquiry().id(),a.requestId(),member,admin,a.action(),hash,Timestamp.from(clock.instant()),a.reasonCode(),subject,a.evidenceReference(),a.scheduledDate());
        return view(lock(c.inquiry().id(),member),admin!=null,null);
    }

    /** Same lock order as inquiry administration and billing collection: member -> business -> inquiry. */
    private Context lock(UUID id,Long member) {
        if(id==null)invalid();
        var owners=jdbc.query("SELECT member_id,recipient_business_id,kind FROM bm_inquiry WHERE id=?",
            (rs,n)->new Object[]{rs.getLong(1),rs.getLong(2),rs.getString(3)},id);
        if(owners.isEmpty())notFound();var row=owners.get(0);long owner=(Long)row[0],business=(Long)row[1];
        if(member!=null&&member!=owner||!Set.of("MOVING","INTERIOR").contains((String)row[2]))notFound();
        var m=jdbc.query("SELECT status='ACTIVE' AND deleted_at IS NULL FROM member WHERE id=? FOR UPDATE",(rs,n)->rs.getBoolean(1),owner);
        if(m.isEmpty()||member!=null&&!m.get(0))throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        var b=jdbc.query("SELECT status='ACTIVE' AND deleted_at IS NULL FROM business_account WHERE id=? FOR UPDATE",(rs,n)->rs.getBoolean(1),business);
        InquiryView inquiry=member==null?inquiries.adminGet(id):inquiries.get(member,id);
        var states=jdbc.query("""
            SELECT partner_stage,partner_member_confirmation,partner_recipient_confirmation,partner_review_status,
             partner_hold_reason,partner_service_date,partner_evidence_reference,partner_completed_at FROM bm_inquiry WHERE id=? FOR UPDATE
            """,(rs,n)->new State(rs.getString(1),rs.getString(2),rs.getString(3),rs.getString(4),rs.getString(5),
                rs.getObject(6,LocalDate.class),rs.getObject(7,UUID.class),rs.getTimestamp(8)==null?null:rs.getTimestamp(8).toInstant()),id);
        if(states.isEmpty())notFound();return new Context(inquiry,states.get(0),m.get(0),!b.isEmpty()&&b.get(0));
    }
    private PartnerProgressView view(Context c,boolean admin,Long before) {
        if(before!=null&&before<=0)invalid();var s=c.state();
        var history=jdbc.query("""
            SELECT id,action,actor_member_id,actor_admin_id,partner_subject,reason_code,evidence_reference,scheduled_date,created_at
            FROM bm_inquiry_action WHERE inquiry_id=? AND partner_subject IS NOT NULL AND id<? ORDER BY id DESC LIMIT 51
            """,(rs,n)->new PartnerProgressView.History(rs.getLong(1),rs.getString(2),rs.getObject(3)==null?"ADMIN_MANUAL":"MEMBER",
                rs.getString(5),rs.getString(6),rs.getObject(7,UUID.class),rs.getObject(8,LocalDate.class),rs.getTimestamp(9).toInstant(),
                admin?rs.getObject(4,Long.class):null,admin?rs.getObject(3,Long.class):null),c.inquiry().id(),before==null?Long.MAX_VALUE:before);
        Long next=history.size()>50?history.get(49).id():null;if(history.size()>50)history=history.subList(0,50);
        String stage=switch(c.inquiry().lifecycle()) {case "CANCELLED","WITHDRAWN","EXPIRED" -> c.inquiry().lifecycle();default -> s.stage();};
        boolean hold=held(s)||Set.of("INVALID","DISPUTED").contains(c.inquiry().validityStatus())
            ||!c.ownerActive()||!c.businessActive()||!Set.of("ACTIVE","COMPLETED").contains(c.inquiry().lifecycle());
        return new PartnerProgressView(c.inquiry(),stage,s.member(),s.recipient(),s.review(),s.reason(),s.date(),s.evidence(),s.approved(),hold,
            !hold&&"COMPLETED".equals(stage)&&"APPROVED".equals(s.review()),List.copyOf(history),next);
    }
    private static String hash(PartnerProgressAction a) {
        // This contains only public structured metadata, not contact/evidence originals. It is
        // body binding, not an authentication signature, and must survive key/readiness loss.
        String payload="partner-progress-v1|"+a.version()+"|"+a.recipientBusinessId()+"|"+a.action()+"|"+a.confirmed()
            +"|"+a.reasonCode()+"|"+a.evidenceReference()+"|"+a.scheduledDate();
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(payload.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException("SHA-256 unavailable",e);}
    }
    private void validate(PartnerProgressAction a) {
        if(a.requestId()==null||a.version()==null||a.version()<0||a.recipientBusinessId()<=0||!a.confirmed())invalid();
        if(EVIDENCE.contains(a.action())!=(a.evidenceReference()!=null))invalid();
        if("RESCHEDULE".equals(a.action())) {
            if(a.scheduledDate()==null||!"SCHEDULE_CHANGED".equals(a.reasonCode()))invalid();
        } else if(a.scheduledDate()!=null)invalid();
        if("CANCEL".equals(a.action())) {if(a.reasonCode()==null||!Set.of("USER_CANCELLED","SCHEDULE_CHANGED","DUPLICATE").contains(a.reasonCode()))invalid();}
        else if(Set.of("REJECT_COMPLETE","RECORD_PARTNER_REJECT","DISPUTE").contains(a.action())) {if(!DISPUTE_REASONS.contains(Objects.toString(a.reasonCode(),"")))invalid();}
        else if("HOLD".equals(a.action())) {if(!HOLD_REASONS.contains(Objects.toString(a.reasonCode(),"")))invalid();}
        else if(!"RESCHEDULE".equals(a.action())&&a.reasonCode()!=null)invalid();
    }
    private static boolean held(State s){return Set.of("ON_HOLD","DISPUTED").contains(s.review())||"REJECTED".equals(s.member())||"REJECTED".equals(s.recipient());}
    private record State(String stage,String member,String recipient,String review,String reason,LocalDate date,UUID evidence,Instant approved){}
    private record Context(InquiryView inquiry,State state,boolean ownerActive,boolean businessActive){}
    private static void invalid(){throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
    private static void state(){throw new BusinessException(ErrorCode.INQUIRY_STATE_INVALID);}
    private static void notFound(){throw new BusinessException(ErrorCode.INQUIRY_NOT_FOUND);}
}
