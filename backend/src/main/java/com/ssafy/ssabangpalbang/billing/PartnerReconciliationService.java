package com.ssafy.ssabangpalbang.billing;

import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.inquiry.workflow.InquiryPolicy;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.sql.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** Valid-lead connection fee only. Service completion is evidence, never another billable unit. */
@Service @RequiredArgsConstructor
public class PartnerReconciliationService {
    private static final ZoneId KST=ZoneId.of("Asia/Seoul");
    private final BillingService billing;
    private final JdbcTemplate jdbc;
    private final InquiryPolicy policy;
    private final Clock clock;

    public record Checks(BillingAmounts expectedOriginal,List<String> mismatches) {
        public Checks {mismatches=List.copyOf(mismatches);}
    }
    public record Current(long version,String validity,String lifecycle,String stage,String memberConfirmation,
        String recipientConfirmation,String reviewStatus,String holdReason,UUID evidenceReference,Instant lastApprovedAt) {}
    public record Source(BillingViews.Source snapshot,Current current,boolean currentCollectible,
        boolean approvedServiceCompleted,List<String> reviewReasons) {
        public Source {reviewReasons=List.copyOf(reviewReasons);}
    }
    public record Summary(long reserved,long retained,long currentCollectible,long approvedServiceCompleted,long unavailable) {}
    public record Target(String kind,long resourceId) {}
    public record History(List<BillingViews.Operation> items,Long nextAfter) {
        public History {items=List.copyOf(items);}
    }
    public record Report(String mode,boolean liveBillingEnabled,String billingBasis,boolean serviceCompletionAffectsPrice,
        String adjustmentPolicy,Instant asOf,BillingViews.Contract contract,BillingViews.Invoice invoice,Checks checks,
        Target invoiceTarget,Summary summary,List<Source> sources,History history,List<String> reviewReasons) {
        public Report {sources=List.copyOf(sources);reviewReasons=List.copyOf(reviewReasons);}
    }

    // Existing ledger queries lock rows. A writable transaction permits locks, not new records.
    // Keep the same admin -> business -> invoice/contract -> inquiry lock order and one snapshot.
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Report report(long business,UUID id,long after) {
        var invoice=billing.invoice(business,id); // BM cookie, current permission, gate and business scope
        if(after<0)invalid();
        var contract=billing.contract(business,invoice.contractId());var terms=contract.terms();
        if(!terms.perLead()||!terms.complete())invalid();
        var target=jdbc.queryForObject("SELECT kind,resource_id FROM bm_billing_invoice WHERE business_id=? AND id=?",
            (rs,n)->new Target(rs.getString(1),rs.getLong(2)),business,id);
        boolean sameTarget=target!=null&&Objects.equals(target.kind(),terms.kind())&&target.resourceId()==terms.resourceId();
        Instant asOf=clock.instant();var sources=sources(business,invoice,terms,asOf,sameTarget);
        if(sources.size()>1000)invalid();
        var mismatches=new ArrayList<String>();var expected=terms.amounts(sources.size());
        if(!sameTarget)mismatches.add("INVOICE_CONTRACT_MISMATCH");
        if(!invoice.from().isBefore(invoice.to())||invoice.from().isBefore(terms.startsOn())||invoice.to().isAfter(terms.endsOn())
                ||ChronoUnit.DAYS.between(invoice.from(),invoice.to())>93)mismatches.add("INVOICE_PERIOD_MISMATCH");
        if(invoice.quantity()!=sources.size())mismatches.add("QUANTITY_MISMATCH");
        if(invoice.originalNet()!=expected.net()||invoice.originalTax()!=expected.tax())mismatches.add("ORIGINAL_AMOUNT_MISMATCH");
        Instant from=invoice.from().atStartOfDay(KST).toInstant(),to=invoice.to().atStartOfDay(KST).toInstant();
        if(sources.stream().anyMatch(s->s.snapshot().qualifiedAt().isBefore(from)||!s.snapshot().qualifiedAt().isBefore(to)))
            mismatches.add("SOURCE_PERIOD_MISMATCH");
        if(sources.stream().anyMatch(s->!Objects.equals(s.snapshot().policyVersion(),terms.qualificationPolicyVersion())))
            mismatches.add("SOURCE_POLICY_MISMATCH");
        var history=billing.invoiceHistory(business,id,after,100);Long next=null;
        if(!history.isEmpty()) {
            long last=history.get(history.size()-1).id();
            if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM bm_billing_operation WHERE business_id=? AND entity_id=? AND id>?)",Boolean.class,business,id,last)))next=last;
        }
        long retained=sources.stream().filter(s->s.current()!=null).count();
        long collectible=sources.stream().filter(Source::currentCollectible).count();
        long completed=sources.stream().filter(Source::approvedServiceCompleted).count();
        var reasons=new LinkedHashSet<String>();reasons.add("CURRENT_SOURCE_STATE_ONLY");reasons.addAll(mismatches);reasons.addAll(invoice.holdReasons());
        if(collectible!=sources.size())reasons.add("SOURCE_REVIEW_REQUIRED");
        if(retained!=sources.size())reasons.add("SOURCE_UNAVAILABLE");
        if(asOf.isBefore(to))reasons.add("PERIOD_STILL_OPEN");
        if(!mismatches.isEmpty()||!invoice.holdReasons().isEmpty()||collectible!=sources.size())reasons.add("MANUAL_ADJUSTMENT_REVIEW_REQUIRED");
        return new Report("TEST_ONLY",false,"VALID_INQUIRY",false,"ADMIN_EVIDENCED_MANUAL",asOf,contract,invoice,
            new Checks(expected,mismatches),target,new Summary(sources.size(),retained,collectible,completed,sources.size()-retained),
            sources,new History(history,next),List.copyOf(reasons));
    }
    private List<Source> sources(long business,BillingViews.Invoice invoice,BillingTerms terms,Instant asOf,boolean sameTarget) {
        // Scope the LEFT JOIN, not just the invoice: corrupted/erased/mismatched current facts
        // are unavailable; they must never expose another recipient's status/evidence.
        return jdbc.query("""
            SELECT s.source_id,s.source_version,s.qualified_at snapshot_qualified,s.policy_version,
              i.id current_id,i.row_version,i.validity_status,i.lifecycle,i.contact_status,i.delivery_status,
              i.acceptance_status,i.qualification_policy_version,i.qualified_at,i.partner_stage,
              i.partner_member_confirmation,i.partner_recipient_confirmation,i.partner_review_status,
              i.partner_hold_reason,i.partner_evidence_reference,i.partner_completed_at,
              EXISTS(SELECT 1 FROM member m WHERE m.id=i.member_id AND m.status='ACTIVE' AND m.deleted_at IS NULL) owner_active,
              EXISTS(SELECT 1 FROM business_account b WHERE b.id=i.recipient_business_id AND b.status='ACTIVE' AND b.deleted_at IS NULL) business_active
            FROM bm_billing_source s LEFT JOIN bm_inquiry i ON i.id=s.source_id
              AND i.recipient_business_id=? AND i.kind=? AND i.resource_id=? AND ?
            WHERE s.invoice_id=? ORDER BY s.source_id LIMIT 1001
            """,(rs,n)->source(rs,terms,asOf),business,terms.kind(),terms.resourceId(),sameTarget,invoice.id());
    }
    private Source source(ResultSet rs,BillingTerms terms,Instant asOf)throws SQLException {
        var snapshot=new BillingViews.Source(rs.getObject("source_id",UUID.class),rs.getLong("source_version"),
            rs.getTimestamp("snapshot_qualified").toInstant(),rs.getString("policy_version"));
        if(rs.getObject("current_id")==null)return new Source(snapshot,null,false,false,List.of("SOURCE_UNAVAILABLE"));
        var completedAt=rs.getTimestamp("partner_completed_at");
        var current=new Current(rs.getLong("row_version"),rs.getString("validity_status"),rs.getString("lifecycle"),rs.getString("partner_stage"),
            rs.getString("partner_member_confirmation"),rs.getString("partner_recipient_confirmation"),rs.getString("partner_review_status"),
            rs.getString("partner_hold_reason"),rs.getObject("partner_evidence_reference",UUID.class),completedAt==null?null:completedAt.toInstant());
        var reasons=new ArrayList<String>();
        if(!"VALID".equals(current.validity())||rs.getTimestamp("qualified_at")==null)reasons.add("QUALIFICATION_NOT_VALID");
        if(!policy.qualificationReady()||!Objects.equals(policy.qualificationPolicyVersion(),terms.qualificationPolicyVersion())
                ||!Objects.equals(snapshot.policyVersion(),terms.qualificationPolicyVersion())
                ||!Objects.equals(rs.getString("qualification_policy_version"),terms.qualificationPolicyVersion()))reasons.add("QUALIFICATION_POLICY_CHANGED");
        if(!"REACHABLE".equals(rs.getString("contact_status")))reasons.add("CONTACT_NOT_REACHABLE");
        if(!"DELIVERED".equals(rs.getString("delivery_status")))reasons.add("NOT_DELIVERED");
        if(!"ACCEPTED".equals(rs.getString("acceptance_status")))reasons.add("NOT_ACCEPTED");
        if(!Set.of("ACTIVE","COMPLETED").contains(current.lifecycle()))reasons.add("INQUIRY_ENDED");
        if(!rs.getBoolean("owner_active"))reasons.add("MEMBER_INACTIVE");
        if(!rs.getBoolean("business_active"))reasons.add("BUSINESS_INACTIVE");
        if(Set.of("ON_HOLD","DISPUTED").contains(current.reviewStatus())||"REJECTED".equals(current.memberConfirmation())
                ||"REJECTED".equals(current.recipientConfirmation()))reasons.add("PARTNER_EVIDENCE_HELD");
        boolean completed=reasons.isEmpty()&&"COMPLETED".equals(current.stage())&&"APPROVED".equals(current.reviewStatus())
            &&"CONFIRMED".equals(current.memberConfirmation())&&"CONFIRMED".equals(current.recipientConfirmation())
            &&current.evidenceReference()!=null&&current.lastApprovedAt()!=null&&!current.lastApprovedAt().isAfter(asOf);
        return new Source(snapshot,current,reasons.isEmpty(),completed,reasons);
    }
    private static void invalid(){throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
}
