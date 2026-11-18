package com.ssafy.ssabangpalbang.billing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.global.error.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

/** No LIVE adapter exists. All amounts, signatures and receipts are explicitly simulations. */
@Service @RequiredArgsConstructor @Transactional
public class BillingService {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final ObjectMapper mapper;
    private final AdminBmAccessService access;
    private final BillingPolicy policy;
    private final BillingSourceService sources;

    public BillingViews.Capability capability() {
        access.requireActiveBmAdmin();return new BillingViews.Capability(policy.enabled(),false,"TEST_ONLY");
    }
    public BillingViews.Contract createContract(long business,BillingRequests.Contract r) {
        long admin=guard(business);if(r==null||r.terms()==null)invalid();test(r.testOnly());
        String hash=hash("CONTRACT",r);var replay=replay(business,r.requestId(),hash);
        if(replay!=null)return contractRow(business,replay);
        active(business);sources.target(business,r.terms());
        if(Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM bm_billing_contract WHERE business_id=? AND reference=? AND contract_version=?)",
                Boolean.class,business,r.terms().reference(),r.terms().version())))conflict();
        UUID id=UUID.randomUUID();var t=r.terms();
        jdbc.update("""
            INSERT INTO bm_billing_contract(id,business_id,kind,resource_id,reference,contract_version,terms,test_only,created_by_admin_id,created_at)
            VALUES (?,?,?,?,?,?,CAST(? AS jsonb),true,?,?)
            """,id,business,t.kind(),t.resourceId(),t.reference(),t.version(),json(t),admin,ts(clock.instant()));
        var result=contractRow(business,id);audit(business,r.requestId(),hash,"CONTRACT",id,admin,null,result,t.evidenceReference());return result;
    }
    public BillingViews.Contract signContract(long business,UUID id,BillingRequests.Sign r) {
        long admin=guard(business);if(r==null)invalid();test(r.testOnly());reference(r.evidenceReference());
        String hash=hash("SIGN:"+id,r);var replay=replay(business,r.requestId(),hash);
        if(replay!=null)return contractRow(business,replay);
        var before=contractRow(business,id);active(business);sources.target(business,before.terms());
        if(!before.complete())throw new BusinessException(ErrorCode.BILLING_POLICY_PENDING);
        if(before.signedAt()!=null)state();
        sources.validateTerms(business,before.terms());
        jdbc.update("UPDATE bm_billing_contract SET signed_at=?,signature_evidence=? WHERE id=?",ts(clock.instant()),r.evidenceReference(),id);
        var result=contractRow(business,id);audit(business,r.requestId(),hash,"SIGN",id,admin,before,result,r.evidenceReference());return result;
    }
    public BillingViews.Contract contract(long business,UUID id) {guard(business);return contractRow(business,id);}
    public List<BillingViews.Contract> contracts(long business) {
        guard(business);var ids=ids("SELECT id FROM bm_billing_contract WHERE business_id=? ORDER BY created_at DESC,id LIMIT 201",business);
        if(ids.size()>200)invalid();return ids.stream().map(id->contractRow(business,id)).toList();
    }
    public List<BillingViews.Operation> contractHistory(long business,UUID id,long after,int size) {
        guard(business);contractRow(business,id);return history(business,id,after,size);
    }
    public List<BillingViews.Operation> invoiceHistory(long business,UUID id,long after,int size) {
        guard(business);invoiceRow(business,id);return history(business,id,after,size);
    }
    private List<BillingViews.Operation> history(long business,UUID id,long after,int size) {
        if(after<0||size<1||size>100)invalid();
        return jdbc.query("SELECT * FROM bm_billing_operation WHERE business_id=? AND entity_id=? AND id>? ORDER BY id LIMIT ?",
            (rs,n)->new BillingViews.Operation(rs.getLong("id"),rs.getString("action"),rs.getLong("actor_admin_id"),instant(rs,"created_at"),
                rs.getString("evidence_reference"),tree(rs.getString("before_state")),tree(rs.getString("after_state"))),business,id,after,size);
    }
    public BillingViews.Estimate estimate(long business,UUID contract,LocalDate from,LocalDate to) {
        guard(business);active(business);return estimate(contractRow(business,contract),from,to);
    }
    private BillingViews.Estimate estimate(BillingViews.Contract c,LocalDate from,LocalDate to) {
        var t=c.terms();period(t,from,to);
        if(!c.complete()||c.signedAt()==null)throw new BusinessException(ErrorCode.BILLING_POLICY_PENDING);
        sources.target(c.businessId(),t);sources.validateTerms(c.businessId(),t);var candidates=sources.candidates(c.businessId(),t,from,to);
        if(candidates.size()>1000)invalid();long quantity=t.perLead()?candidates.size():1;
        try {return new BillingViews.Estimate(quantity,t.amounts(quantity),candidates);}
        catch(IllegalArgumentException e){invalid();return null;}
    }
    public BillingViews.Invoice createInvoice(long business,BillingRequests.Invoice r) {
        if(r==null||r.contractId()==null)invalid();long admin=collectionGuard(business,null,r);test(r.testOnly());
        String hash=hash("INVOICE",r);var replay=replay(business,r.requestId(),hash);if(replay!=null)return invoiceRow(business,replay);
        active(business);var c=contractRow(business,r.contractId());period(c.terms(),r.from(),r.to());
        // The business row serializes creation even across different signed contract versions.
        if(Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS(SELECT 1 FROM bm_billing_invoice WHERE business_id=? AND kind=? AND resource_id=?
             AND period_from<? AND period_to>?)
            """,Boolean.class,business,c.terms().kind(),c.terms().resourceId(),r.to(),r.from())))conflict();
        var estimate=estimate(c,r.from(),r.to());UUID id=UUID.randomUUID();
        jdbc.update("""
            INSERT INTO bm_billing_invoice(id,business_id,contract_id,kind,resource_id,period_from,period_to,quantity,net,tax,
             test_only,state,created_by_admin_id,created_at) VALUES (?,?,?,?,?,?,?,?,?,?,true,'DRAFT',?,?)
            """,id,business,c.id(),c.terms().kind(),c.terms().resourceId(),r.from(),r.to(),estimate.quantity(),estimate.amounts().net(),estimate.amounts().tax(),admin,ts(clock.instant()));
        for(var source:estimate.sources())jdbc.update("""
            INSERT INTO bm_billing_source(invoice_id,source_id,source_version,qualified_at,policy_version) VALUES (?,?,?,?,?)
            """,id,source.id(),source.version(),ts(source.qualifiedAt()),source.policyVersion());
        var result=invoiceRow(business,id);audit(business,r.requestId(),hash,"INVOICE",id,admin,null,result,c.terms().evidenceReference());return result;
    }
    public BillingViews.Invoice invoice(long business,UUID id) {guard(business);return invoiceRow(business,id);}
    public List<BillingViews.Invoice> invoices(long business,LocalDate from,LocalDate to) {
        guard(business);range(from,to,366);
        var ids=ids("SELECT id FROM bm_billing_invoice WHERE business_id=? AND period_from>=? AND period_from<? ORDER BY period_from,id LIMIT 201",business,from,to);
        if(ids.size()>200)invalid();return ids.stream().map(id->invoiceRow(business,id)).toList();
    }
    public BillingViews.Invoice act(long business,UUID id,BillingRequests.Action r) {
        long admin=collectionGuard(business,id,null);if(r==null||r.action()==null)invalid();test(r.testOnly());reference(r.evidenceReference());
        if(!Set.of("ISSUE","HOLD","RELEASE","VOID").contains(r.action()))invalid();
        String hash=hash("ACTION:"+id,r);var replay=replay(business,r.requestId(),hash);if(replay!=null)return invoiceRow(business,replay);
        var before=invoiceRow(business,id);version(before,r.version());String target;
        switch(r.action()) {
            case "ISSUE" -> {if(!"DRAFT".equals(before.state()))state();collectible(before);target="ISSUED";}
            case "HOLD" -> {if(!Set.of("DRAFT","ISSUED").contains(before.state()))state();target="HELD";}
            case "RELEASE" -> {if(!"HELD".equals(before.state()))state();collectible(before);target=before.issuedAt()==null?"DRAFT":"ISSUED";}
            case "VOID" -> {if(before.issuedAt()!=null||!Set.of("DRAFT","HELD").contains(before.state())||before.paid()!=0)state();target="VOID";}
            default -> throw new IllegalStateException();
        }
        if("ISSUE".equals(r.action()))jdbc.update("UPDATE bm_billing_invoice SET state=?,issued_at=?,row_version=row_version+1 WHERE id=?",target,ts(clock.instant()),id);
        else jdbc.update("UPDATE bm_billing_invoice SET state=?,row_version=row_version+1 WHERE id=?",target,id);
        var result=invoiceRow(business,id);audit(business,r.requestId(),hash,r.action(),id,admin,before,result,r.evidenceReference());return result;
    }
    public BillingViews.Invoice adjust(long business,UUID id,BillingRequests.Adjustment r) {
        long admin=guard(business);if(r==null)invalid();test(r.testOnly());reference(r.evidenceReference());
        if(r.netDelta()==0||r.netDelta() < -1_000_000_000_000L||r.netDelta()>1_000_000_000_000L||r.reason()==null
                ||!Set.of("DUPLICATE","INVALID","CANCEL","DISPUTE_RESOLUTION","OUTAGE","CORRECTION").contains(r.reason()))invalid();
        String hash=hash("ADJUST:"+id,r);var replay=replay(business,r.requestId(),hash);if(replay!=null)return invoiceRow(business,replay);
        var before=invoiceRow(business,id);version(before,r.version());if("VOID".equals(before.state()))state();
        var t=contractRow(business,before.contractId()).terms();long deltaTax;
        try {
            if(!t.complete())throw new BusinessException(ErrorCode.BILLING_POLICY_PENDING);
            long net=Math.addExact(before.net(),r.netDelta());if(net<0)invalid();
            // Round the new cumulative taxable amount, not each delta independently.
            // Otherwise splitting a full credit can leave an uncollectible VAT-only remainder.
            long tax=BillingAmounts.calculate(net,1,t.vatBps(),t.taxRounding()).tax();
            deltaTax=Math.subtractExact(tax,before.tax());long total=Math.addExact(net,tax);
            if(net<0||tax<0||total<before.paid())invalid();
            if(r.netDelta()>0)sources.requireInvoiceBudget(business,t,total);
        }catch(IllegalArgumentException|ArithmeticException e){invalid();return null;}
        jdbc.update("""
            INSERT INTO bm_billing_adjustment(id,invoice_id,net_delta,tax_delta,reason,evidence_reference,created_by_admin_id,created_at) VALUES (?,?,?,?,?,?,?,?)
            """,UUID.randomUUID(),id,r.netDelta(),deltaTax,r.reason(),r.evidenceReference(),admin,ts(clock.instant()));
        bump(id);var result=invoiceRow(business,id);audit(business,r.requestId(),hash,"ADJUST",id,admin,before,result,r.evidenceReference());return result;
    }
    public BillingViews.Invoice payment(long business,UUID id,BillingRequests.Payment r) {
        long admin=collectionGuard(business,id,null);if(r==null||r.receivedAt()==null||r.amount()<=0||r.amount()>1_000_000_000_000_000L||r.receivedAt().isAfter(clock.instant()))invalid();
        test(r.testOnly());reference(r.evidenceReference());String hash=hash("PAYMENT:"+id,r);
        var replay=replay(business,r.requestId(),hash);if(replay!=null)return invoiceRow(business,replay);
        var before=invoiceRow(business,id);version(before,r.version());
        if(before.issuedAt()==null||"VOID".equals(before.state())||r.receivedAt().isBefore(before.issuedAt()))state();
        if(r.reversalOf()==null) {
            if(!"ISSUED".equals(before.state()))state();collectible(before);if(r.amount()>before.balance())invalid();
        } else {
            var original=before.payments().stream().filter(p->p.id().equals(r.reversalOf())&&p.reversalOf()==null).findFirst().orElseThrow(()->new BusinessException(ErrorCode.BILLING_NOT_FOUND));
            if(original.amount()!=r.amount()||r.receivedAt().isBefore(original.receivedAt())||before.payments().stream().anyMatch(p->r.reversalOf().equals(p.reversalOf())))conflict();
        }
        jdbc.update("""
            INSERT INTO bm_billing_payment(id,invoice_id,amount,received_at,evidence_reference,reversal_of,created_by_admin_id,created_at) VALUES (?,?,?,?,?,?,?,?)
            """,UUID.randomUUID(),id,r.amount(),ts(r.receivedAt()),r.evidenceReference(),r.reversalOf(),admin,ts(clock.instant()));
        bump(id);var result=invoiceRow(business,id);audit(business,r.requestId(),hash,r.reversalOf()==null?"PAYMENT":"PAYMENT_REVERSAL",id,admin,before,result,r.evidenceReference());return result;
    }
    public String csv(long business,LocalDate from,LocalDate to) {
        var rows=invoices(business,from,to);var out=new StringBuilder("mode,invoice_id,contract_id,period_from,period_to,state,quantity,net_krw,tax_krw,total_krw,paid_krw,balance_krw\r\n");
        for(var r:rows)out.append("TEST_ONLY,").append(r.id()).append(',').append(r.contractId()).append(',').append(r.from()).append(',').append(r.to()).append(',')
                .append(r.state()).append(',').append(r.quantity()).append(',').append(r.net()).append(',').append(r.tax()).append(',').append(r.total()).append(',').append(r.paid()).append(',').append(r.balance()).append("\r\n");
        return out.toString();
    }
    private BillingViews.Contract contractRow(long business,UUID id) {
        if(id==null)invalid();var rows=jdbc.query("SELECT * FROM bm_billing_contract WHERE business_id=? AND id=? FOR UPDATE",(rs,n)->{
            var t=parseTerms(rs.getString("terms"));return new BillingViews.Contract(id,business,true,t,t.complete(),instant(rs,"signed_at"),rs.getString("signature_evidence"),instant(rs,"created_at"));
        },business,id);if(rows.isEmpty())notFound();return rows.get(0);
    }
    private record InvoiceRow(UUID contract,String kind,long resource,LocalDate from,LocalDate to,long quantity,long net,long tax,String state,long version,Instant issuedAt,Instant createdAt) {}
    private BillingViews.Invoice invoiceRow(long business,UUID id) {
        if(id==null)invalid();var rows=jdbc.query("SELECT * FROM bm_billing_invoice WHERE business_id=? AND id=? FOR UPDATE",(rs,n)->new InvoiceRow(rs.getObject("contract_id",UUID.class),rs.getString("kind"),rs.getLong("resource_id"),rs.getDate("period_from").toLocalDate(),rs.getDate("period_to").toLocalDate(),
            rs.getLong("quantity"),rs.getLong("net"),rs.getLong("tax"),rs.getString("state"),rs.getLong("row_version"),instant(rs,"issued_at"),instant(rs,"created_at")),business,id);
        if(rows.isEmpty())notFound();var row=rows.get(0);var contract=contractRow(business,row.contract());
        var sourceRows=jdbc.query("SELECT * FROM bm_billing_source WHERE invoice_id=? ORDER BY source_id",(rs,n)->new BillingViews.Source(rs.getObject("source_id",UUID.class),rs.getLong("source_version"),instant(rs,"qualified_at"),rs.getString("policy_version")),id);
        var adjustments=jdbc.query("SELECT * FROM bm_billing_adjustment WHERE invoice_id=? ORDER BY created_at,id",(rs,n)->new BillingViews.Adjustment(rs.getObject("id",UUID.class),rs.getLong("net_delta"),rs.getLong("tax_delta"),rs.getString("reason"),rs.getString("evidence_reference"),instant(rs,"created_at")),id);
        var payments=jdbc.query("SELECT * FROM bm_billing_payment WHERE invoice_id=? ORDER BY created_at,id",(rs,n)->new BillingViews.Payment(rs.getObject("id",UUID.class),rs.getLong("amount"),instant(rs,"received_at"),rs.getString("evidence_reference"),rs.getObject("reversal_of",UUID.class)),id);
        long net=row.net(),tax=row.tax(),paid=0;
        for(var a:adjustments){net=Math.addExact(net,a.netDelta());tax=Math.addExact(tax,a.taxDelta());}
        for(var p:payments)paid=Math.addExact(paid,p.reversalOf()==null?p.amount():-p.amount());
        var reasons=new ArrayList<String>();if(!isActive(business))reasons.add("BUSINESS_INACTIVE");
        if(!Objects.equals(row.kind(),contract.terms().kind())||row.resource()!=contract.terms().resourceId()
                ||!sources.unchanged(business,contract.terms(),sourceRows,clock.instant()))reasons.add("SOURCE_CHANGED");
        long total=Math.addExact(net,tax);
        try {sources.requireInvoiceBudget(business,contract.terms(),total);}
        catch(BusinessException e){reasons.add(e.getErrorCode()==ErrorCode.BILLING_BUDGET_EXCEEDED?"BUDGET_EXCEEDED":"SOURCE_CHANGED");}
        return new BillingViews.Invoice(id,contract.id(),business,true,row.from(),row.to(),row.quantity(),row.net(),row.tax(),net,tax,total,paid,total-paid,row.state(),row.version(),row.issuedAt(),row.createdAt(),sourceRows,adjustments,payments,reasons);
    }
    private long guard(long business) {
        long admin=gate(business);lockBusiness(business);return admin;
    }
    private long gate(long business) {
        long admin=access.requireActiveBmAdmin();if(!policy.enabled())throw new BusinessException(ErrorCode.BILLING_DISABLED);
        if(business<=0)invalid();return admin;
    }
    private void lockBusiness(long business) {
        if(jdbc.query("SELECT id FROM business_account WHERE id=? FOR UPDATE",(rs,n)->rs.getLong(1),business).isEmpty())notFound();
    }
    /** Collection order: admin -> source members (ascending) -> business -> invoice/contract -> inquiry.
     * Never move the member lock into BillingSourceService after the business lock: inquiry admin
     * transitions already acquire member before business, and withdrawal updates that same member row.
     */
    private long collectionGuard(long business,UUID invoice,BillingRequests.Invoice draft) {
        long admin=gate(business);String sql;Object[] args;
        if(draft!=null) {
            var terms=jdbc.query("SELECT terms FROM bm_billing_contract WHERE business_id=? AND id=?",
                (rs,n)->parseTerms(rs.getString(1)),business,draft.contractId());
            if(terms.isEmpty())notFound();var t=terms.get(0);period(t,draft.from(),draft.to());
            // Inquiry qualification timestamps are server-assigned. A closed KST interval cannot
            // acquire later-qualified leads, so its immutable reservation cannot lose future work.
            if(t.perLead()&&draft.to().isAfter(LocalDate.ofInstant(clock.instant(),ZoneId.of("Asia/Seoul"))))
                throw new BusinessException(ErrorCode.BILLING_PERIOD_OPEN);
            sql="""
                SELECT m.id FROM member m WHERE EXISTS(
                  SELECT 1 FROM bm_inquiry i JOIN bm_billing_contract c
                    ON c.business_id=i.recipient_business_id AND c.kind=i.kind AND c.resource_id=i.resource_id
                  WHERE c.business_id=? AND c.id=? AND c.kind IN ('MOVING','INTERIOR')
                    AND i.member_id=m.id AND i.qualified_at>=? AND i.qualified_at<?)
                ORDER BY m.id
                """;
            args=new Object[]{business,draft.contractId(),dateStart(draft.from()),dateStart(draft.to())};
        } else {
            if(invoice==null)invalid();
            sql="""
                SELECT m.id FROM member m WHERE EXISTS(
                  SELECT 1 FROM bm_inquiry i JOIN bm_billing_source s ON s.source_id=i.id
                    JOIN bm_billing_invoice v ON v.id=s.invoice_id
                  WHERE v.business_id=? AND v.id=? AND i.recipient_business_id=v.business_id AND i.member_id=m.id)
                ORDER BY m.id
                """;
            args=new Object[]{business,invoice};
        }
        var locked=new HashSet<>(jdbc.query(sql+" FOR UPDATE OF m",(rs,n)->rs.getLong(1),args));
        lockBusiness(business);
        // A source inserted between the initial owner scan and business lock must not sneak in
        // without its owner lock. No new inquiry can be inserted through the app while we hold
        // the business row. Abort/retry rather than reverse the lock order or silently omit it.
        if(!locked.containsAll(jdbc.query(sql,(rs,n)->rs.getLong(1),args)))
            throw new BusinessException(ErrorCode.BILLING_SOURCE_CHANGED);
        return admin;
    }
    private boolean isActive(long business) {return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM business_account WHERE id=? AND status='ACTIVE' AND deleted_at IS NULL)",Boolean.class,business));}
    private void active(long business) {if(!isActive(business))throw new BusinessException(ErrorCode.BILLING_SOURCE_CHANGED);}
    private void collectible(BillingViews.Invoice i) {if(!i.holdReasons().isEmpty())throw new BusinessException(ErrorCode.BILLING_SOURCE_CHANGED);}
    private UUID replay(long business,UUID request,String hash) {
        if(request==null)invalid();var rows=jdbc.query("SELECT fingerprint,entity_id FROM bm_billing_operation WHERE business_id=? AND request_id=?",(rs,n)->new Object[]{rs.getString(1),rs.getObject(2,UUID.class)},business,request);
        if(rows.isEmpty())return null;if(!hash.equals(rows.get(0)[0]))conflict();return (UUID)rows.get(0)[1];
    }
    private void audit(long business,UUID request,String hash,String action,UUID id,long admin,Object before,Object after,String evidence) {
        jdbc.update("""
            INSERT INTO bm_billing_operation(business_id,request_id,fingerprint,action,entity_id,actor_admin_id,before_state,after_state,evidence_reference,created_at)
            VALUES (?,?,?,?,?,?,CAST(? AS jsonb),CAST(? AS jsonb),?,?)
            """,business,request,hash,action,id,admin,before==null?null:json(before),json(after),evidence,ts(clock.instant()));
    }
    private List<UUID> ids(String sql,Object... args) {return jdbc.query(sql,(rs,n)->rs.getObject(1,UUID.class),args);}
    private void bump(UUID id) {jdbc.update("UPDATE bm_billing_invoice SET row_version=row_version+1 WHERE id=?",id);}
    private String json(Object value) {try{return mapper.writeValueAsString(value);}catch(JsonProcessingException e){throw new IllegalStateException("Billing serialization failed");}}
    private BillingTerms parseTerms(String value) {try{return mapper.readValue(value,BillingTerms.class);}catch(JsonProcessingException e){throw new IllegalStateException("Billing contract cannot be read");}}
    private com.fasterxml.jackson.databind.JsonNode tree(String value) {try{return value==null?null:mapper.readTree(value);}catch(JsonProcessingException e){throw new IllegalStateException("Billing history cannot be read");}}
    private String hash(String action,Object r) {try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((action+"|"+json(r)).getBytes(StandardCharsets.UTF_8)));}catch(NoSuchAlgorithmException e){throw new IllegalStateException("SHA-256 unavailable");}}
    private static void period(BillingTerms t,LocalDate from,LocalDate to) {
        range(from,to,t.perLead()?93:1830);if(from.isBefore(t.startsOn())||to.isAfter(t.endsOn()))invalid();
        if("PRESALE".equals(t.kind())&&(!from.equals(t.startsOn())||!to.equals(t.endsOn())))invalid();
        if("BROKER".equals(t.kind())&&(from.getDayOfMonth()!=1||!to.equals(from.plusMonths(1))))invalid();
    }
    private static void range(LocalDate from,LocalDate to,int days) {if(from==null||to==null||!from.isBefore(to)||ChronoUnit.DAYS.between(from,to)>days)invalid();}
    private static void version(BillingViews.Invoice i,long version) {if(version<0||i.version()!=version)conflict();}
    private static void reference(String value) {if(!BillingTerms.token(value))invalid();}
    private static void test(boolean value) {if(!value)throw new BusinessException(ErrorCode.BILLING_TEST_ONLY);}
    private static Timestamp ts(Instant at) {return Timestamp.from(at);}
    private static Timestamp dateStart(LocalDate date) {return ts(date.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant());}
    private static Instant instant(ResultSet rs,String name)throws SQLException {var value=rs.getTimestamp(name);return value==null?null:value.toInstant();}
    private static void invalid() {throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);}
    private static void notFound() {throw new BusinessException(ErrorCode.BILLING_NOT_FOUND);}
    private static void conflict() {throw new BusinessException(ErrorCode.BILLING_CONFLICT);}
    private static void state() {throw new BusinessException(ErrorCode.BILLING_STATE_INVALID);}
}
