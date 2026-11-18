package com.ssafy.ssabangpalbang.billing;

import com.ssafy.ssabangpalbang.broker.service.BrokerBillingGuard;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

/** Office-level monthly exposure fee. Inquiries and listing counts are never billing units. */
@Service @RequiredArgsConstructor
public class BrokerReconciliationService {
    private static final ZoneId KST=ZoneId.of("Asia/Seoul");
    private final BillingService billing;
    private final BrokerBillingGuard broker;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public record Checks(BillingAmounts expectedOriginal,List<String> mismatches) {
        public Checks {mismatches=List.copyOf(mismatches);}
    }
    public record Listings(boolean currentStateOnly,long totalRetained,long activeStatus,long suspended,long deleted,long reviewPending,long completedOrExpired) {}
    public record Inquiries(boolean retentionLimited,String timeBasis,long received,long pending,long valid,long invalid,long disputed,
        long cancelled,long withdrawn,long expired,long completed) {}
    public record History(List<BillingViews.Operation> items,Long nextAfter) {
        public History {items=List.copyOf(items);}
    }
    public record Report(String mode,boolean liveBillingEnabled,String billingBasis,boolean inquiriesAffectPrice,String adjustmentPolicy,
        Instant asOf,BillingViews.Contract contract,BillingViews.Invoice invoice,Checks checks,BrokerBillingGuard.Snapshot office,
        Listings listings,Inquiries inquiries,History history,List<String> reviewReasons) {
        public Report {reviewReasons=List.copyOf(reviewReasons);}
    }

    // Existing ledger reads use FOR UPDATE. Writable transaction permits those locks, not writes.
    // Office edits share the business lock; inquiry/listing aggregates and history share one snapshot.
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public Report report(long business,UUID id,long after) {
        var invoice=billing.invoice(business,id); // actual admin BM session, feature flag and business scope
        if(after<0)invalid();
        var contract=billing.contract(business,invoice.contractId());var terms=contract.terms();
        if(!"BROKER".equals(terms.kind())||!terms.complete())invalid();
        Instant asOf=clock.instant();
        var office=broker.snapshot(business,terms.resourceId(),asOf);
        var mismatches=new ArrayList<String>();var expected=terms.amounts(1);
        if(!contract.id().equals(invoice.contractId())||contract.businessId()!=invoice.businessId())mismatches.add("INVOICE_CONTRACT_MISMATCH");
        if(invoice.from().getDayOfMonth()!=1||!invoice.to().equals(invoice.from().plusMonths(1))
                ||invoice.from().isBefore(terms.startsOn())||invoice.to().isAfter(terms.endsOn()))mismatches.add("INVOICE_PERIOD_MISMATCH");
        if(invoice.quantity()!=1||!invoice.sources().isEmpty())mismatches.add("QUANTITY_MISMATCH");
        if(invoice.originalNet()!=expected.net()||invoice.originalTax()!=expected.tax())mismatches.add("ORIGINAL_AMOUNT_MISMATCH");
        var listings=listings(business,terms.resourceId());var inquiries=inquiries(business,terms.resourceId(),invoice.from(),invoice.to(),asOf);
        var history=billing.invoiceHistory(business,id,after,100);Long next=null;
        if(!history.isEmpty()) {
            long last=history.get(history.size()-1).id();
            if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM bm_billing_operation WHERE business_id=? AND entity_id=? AND id>?)",Boolean.class,business,id,last)))next=last;
        }
        var reasons=new LinkedHashSet<String>();reasons.add("CURRENT_LISTING_STATE_ONLY");reasons.add("RETAINED_INQUIRIES_ONLY");
        reasons.addAll(mismatches);reasons.addAll(invoice.holdReasons());
        if(office==null)reasons.add("OFFICE_SOURCE_MISSING");else reasons.addAll(office.blockers());
        if(listings.suspended()>0||listings.deleted()>0||listings.completedOrExpired()>0)reasons.add("LISTING_STATE_REVIEW_REQUIRED");
        if(inquiries.invalid()>0||inquiries.disputed()>0)reasons.add("INQUIRY_REVIEW_REQUIRED");
        if(asOf.isBefore(invoice.to().atStartOfDay(KST).toInstant()))reasons.add("PERIOD_STILL_OPEN");
        if(office==null||!office.collectible()||!mismatches.isEmpty()||reasons.contains("LISTING_STATE_REVIEW_REQUIRED")
                ||reasons.contains("INQUIRY_REVIEW_REQUIRED"))reasons.add("MANUAL_ADJUSTMENT_REVIEW_REQUIRED");
        return new Report("TEST_ONLY",false,"MONTHLY_EXPOSURE",false,"ADMIN_EVIDENCED_MANUAL",asOf,contract,invoice,
            new Checks(expected,mismatches),office,listings,inquiries,new History(history,next),List.copyOf(reasons));
    }
    private Listings listings(long business,long office) {
        // office_id is immutable in the listing model; unique (office_id,source_reference) supports this join.
        return jdbc.queryForObject("""
            SELECT count(*) total,
              count(*) FILTER(WHERE l.deleted_at IS NULL AND l.status='ACTIVE') active,
              count(*) FILTER(WHERE l.deleted_at IS NULL AND l.status='SUSPENDED') suspended,
              count(*) FILTER(WHERE l.deleted_at IS NOT NULL) deleted,
              count(*) FILTER(WHERE l.deleted_at IS NULL AND l.status IN ('DRAFT','PENDING_REVIEW','NEEDS_CORRECTION','REJECTED')) review_pending,
              count(*) FILTER(WHERE l.deleted_at IS NULL AND l.lifecycle->>'state' IN ('COMPLETED','EXPIRED')) ended
            FROM property_listing l JOIN broker_office o ON o.id=l.office_id
            WHERE o.business_id=? AND o.id=?
            """,(rs,n)->new Listings(true,rs.getLong("total"),rs.getLong("active"),rs.getLong("suspended"),rs.getLong("deleted"),
                rs.getLong("review_pending"),rs.getLong("ended")),business,office);
    }
    private Inquiries inquiries(long business,long office,LocalDate from,LocalDate to,Instant asOf) {
        // Use the indexed recipient + received_at range, not date casts or per-listing N+1 reads.
        // Erased/expired evidence is not a zero-demand assertion and never changes the monthly price.
        return jdbc.queryForObject("""
            SELECT count(*) total,
              count(*) FILTER(WHERE i.validity_status='PENDING') pending,
              count(*) FILTER(WHERE i.validity_status='VALID') valid,
              count(*) FILTER(WHERE i.validity_status='INVALID') invalid,
              count(*) FILTER(WHERE i.validity_status='DISPUTED') disputed,
              count(*) FILTER(WHERE i.lifecycle='CANCELLED') cancelled,
              count(*) FILTER(WHERE i.lifecycle='WITHDRAWN') withdrawn,
              count(*) FILTER(WHERE i.lifecycle='EXPIRED') expired,
              count(*) FILTER(WHERE i.lifecycle='COMPLETED') completed
            FROM bm_inquiry i JOIN property_listing l ON l.id=i.resource_id
              JOIN broker_office o ON o.id=l.office_id
            WHERE i.recipient_business_id=? AND o.business_id=? AND o.id=? AND i.kind='BROKER_LISTING'
              AND i.received_at>=? AND i.received_at<? AND i.received_at<=?
              AND (i.evidence_expires_at IS NULL OR i.evidence_expires_at>?)
            """,(rs,n)->new Inquiries(true,"RECEIVED_AT_KST_HALF_OPEN",rs.getLong("total"),rs.getLong("pending"),rs.getLong("valid"),
                rs.getLong("invalid"),rs.getLong("disputed"),rs.getLong("cancelled"),rs.getLong("withdrawn"),rs.getLong("expired"),rs.getLong("completed")),
            business,business,office,Timestamp.from(from.atStartOfDay(KST).toInstant()),Timestamp.from(to.atStartOfDay(KST).toInstant()),
            Timestamp.from(asOf),Timestamp.from(asOf));
    }
    private static void invalid(){throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
}
