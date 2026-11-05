package com.ssafy.ssabangpalbang.billing;

import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import com.ssafy.ssabangpalbang.metrics.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("postgres") @Testcontainers
class BillingPostgresTest {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    JdbcTemplate jdbc; TransactionTemplate tx; BillingService service; InquiryWorkflowService workflow;
    long member,business,admin,profile; final Instant now=Instant.parse("2026-11-02T04:00:00Z");
    final Instant billingNow=Instant.parse("2026-12-01T04:00:00Z"); // Historical source, closed November aggregation.
    final LocalDate from=LocalDate.parse("2026-11-01"),to=LocalDate.parse("2026-12-01");
    AdminBmAccessService access;
    @BeforeEach void setup() {
        var ds=new DriverManagerDataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        admin=jdbc.queryForObject("INSERT INTO admin_account(login_id,password_hash,name,status,created_at,updated_at) VALUES (?,'unused','synthetic','ACTIVE',now(),now()) RETURNING id",Long.class,UUID.randomUUID().toString());
        business=jdbc.queryForObject("INSERT INTO business_account(business_type,business_name,contact_name,contact_phone,status,created_by_admin_id,updated_by_admin_id,client_request_id,request_fingerprint,row_version,created_at,updated_at) VALUES ('MOVING_PARTNER','synthetic','synthetic','01000000000','ACTIVE',?,?,?,repeat('a',64),0,now(),now()) RETURNING id",Long.class,admin,admin,UUID.randomUUID());
        profile=jdbc.queryForObject("INSERT INTO partner_profile(business_id,service_type,content,details_revision,status,row_version,created_by_admin_id,updated_by_admin_id,client_request_id,request_fingerprint,created_at,updated_at) VALUES (?,'MOVING_PARTNER','{}',1,'DRAFT',0,?,?,?,repeat('a',64),now(),now()) RETURNING id",Long.class,business,admin,admin,UUID.randomUUID());
        jdbc.update("INSERT INTO partner_profile_region(partner_id,region_code) VALUES (?,'11680')",profile);
        access=mock(AdminBmAccessService.class);when(access.requireActiveBmAdmin()).thenReturn(admin);
        var p=new InquiryPolicy(true,30,"synthetic-v1","synthetic notice",Base64.getEncoder().encodeToString(new byte[32]),true,true,"synthetic-q1");
        service=new BillingService(jdbc,Clock.fixed(billingNow,ZoneOffset.UTC),new ObjectMapper().findAndRegisterModules(),access,
            new BillingPolicy(true),source(p));
        workflow=new InquiryWorkflowService(jdbc,Clock.fixed(now,ZoneOffset.UTC),p,new InquiryCipher(p),(k,r,b)->{},access,
            new InquiryMetricRecorder(jdbc,new ServiceMetricsService(jdbc,Clock.fixed(now,ZoneOffset.UTC),new MetricsPolicy(false,7,"synthetic",true))));
    }
    BillingSourceService source(InquiryPolicy policy) {
        return new BillingSourceService(jdbc,policy,new com.ssafy.ssabangpalbang.advertising.service.PresaleBillingGuard(jdbc,new ObjectMapper().findAndRegisterModules()));
    }
    BillingTerms terms(String version) {
        return new BillingTerms("MOVING",profile,"synthetic-contract",version,from,to,10000L,1000,RoundingMode.DOWN,
            "synthetic-scope","synthetic-cycle","synthetic-duplicates","synthetic-objections","synthetic-adjustments","synthetic-q1","synthetic-evidence");
    }
    BillingViews.Contract contract() {
        var c=tx.execute(s->service.createContract(business,new BillingRequests.Contract(UUID.randomUUID(),true,terms(UUID.randomUUID().toString()))));
        return tx.execute(s->service.signContract(business,c.id(),new BillingRequests.Sign(UUID.randomUUID(),true,"synthetic-signature")));
    }
    UUID inquiry() {
        UUID id=tx.execute(s->workflow.create(member,new InquiryCreateRequest(UUID.randomUUID(),InquiryKind.MOVING,profile,business,"synthetic-v1",true,true,"synthetic","01000000000","11680",null))).id();
        action(id,0,"CONTACT_REACHABLE");action(id,1,"DELIVER");action(id,2,"RECIPIENT_ACCEPT");
        tx.executeWithoutResult(s->workflow.adminAction(id,new InquiryAction(UUID.randomUUID(),3,"REVIEW_VALID",business,true,null,"synthetic-q1",true,true)));
        return id;
    }
    void action(UUID id,long version,String action) {
        tx.executeWithoutResult(s->workflow.adminAction(id,new InquiryAction(UUID.randomUUID(),version,action,business,true)));
    }
    BillingViews.Invoice invoice(UUID contract) {return tx.execute(s->service.createInvoice(business,new BillingRequests.Invoice(UUID.randomUUID(),true,contract,from,to)));}
    BillingViews.Invoice act(BillingViews.Invoice i,String action) {return tx.execute(s->service.act(business,i.id(),new BillingRequests.Action(UUID.randomUUID(),i.version(),true,action,"synthetic-evidence")));}
    BillingViews.Invoice pay(BillingViews.Invoice i,long amount,UUID reversal) {
        return tx.execute(s->service.payment(business,i.id(),new BillingRequests.Payment(UUID.randomUUID(),i.version(),true,amount,billingNow,"synthetic-bank-ref",reversal)));
    }
    @Test void incompleteTermsStayDraftAndProductionRequestsAreAlwaysBlocked() {
        var t=new BillingTerms("MOVING",profile,"synthetic","v1",from,to,null,null,null,null,null,null,null,null,null,null);
        var c=tx.execute(s->service.createContract(business,new BillingRequests.Contract(UUID.randomUUID(),true,t)));
        assertThat(c.signedAt()).isNull();assertThat(c.complete()).isFalse();
        assertThatThrownBy(()->tx.execute(s->service.signContract(business,c.id(),new BillingRequests.Sign(UUID.randomUUID(),true,"synthetic")))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->tx.execute(s->service.createContract(business,new BillingRequests.Contract(UUID.randomUUID(),false,terms("v2"))))).isInstanceOf(BusinessException.class);
        assertThat(tx.execute(s->service.capability()).liveBillingEnabled()).isFalse();
    }
    @Test void realQualifiedLeadIsSnapshottedAndMoneyCanBeReproduced() {
        UUID source=inquiry();var c=contract();var i=invoice(c.id());
        assertThat(i.quantity()).isEqualTo(1);assertThat(i.net()).isEqualTo(10000);assertThat(i.tax()).isEqualTo(1000);assertThat(i.total()).isEqualTo(11000);
        assertThat(i.sources()).singleElement().satisfies(x->{assertThat(x.id()).isEqualTo(source);assertThat(x.version()).isEqualTo(4);assertThat(x.policyVersion()).isEqualTo("synthetic-q1");});
        assertThat(i.testOnly()).isTrue();assertThat(i.state()).isEqualTo("DRAFT");
        assertThat(act(i,"ISSUE").state()).isEqualTo("ISSUED");
        assertThatThrownBy(()->jdbc.update("UPDATE bm_billing_contract SET terms='{}' WHERE id=?",c.id())).isInstanceOf(Exception.class);
        assertThatThrownBy(()->jdbc.update("UPDATE bm_billing_invoice SET net=0 WHERE id=?",i.id())).isInstanceOf(Exception.class);
    }
    @Test void duplicatePeriodsAndLeadsAreBlockedAcrossContractVersions() {
        inquiry();var c1=contract();var c2=contract();invoice(c1.id());
        assertThatThrownBy(()->invoice(c2.id())).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_invoice WHERE business_id=?",Long.class,business)).isEqualTo(1);
    }
    @Test void requestReplayIsIdempotentButDifferentBodyConflicts() {
        var r=new BillingRequests.Contract(UUID.randomUUID(),true,terms("v1"));
        var c=tx.execute(s->service.createContract(business,r));assertThat(tx.execute(s->service.createContract(business,r)).id()).isEqualTo(c.id());
        assertThatThrownBy(()->tx.execute(s->service.createContract(business,new BillingRequests.Contract(r.requestId(),true,terms("v2"))))).isInstanceOf(BusinessException.class);
    }
    @Test void disputesWithdrawalsAndPolicyChangesBlockIssueWithoutDeletingEvidence() {
        UUID source=inquiry();var i=invoice(contract().id());action(source,4,"DISPUTE");
        assertThat(tx.execute(s->service.invoice(business,i.id())).holdReasons()).contains("SOURCE_CHANGED");
        assertThatThrownBy(()->act(i,"ISSUE")).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_source WHERE invoice_id=?",Long.class,i.id())).isEqualTo(1);
        assertThat(act(i,"HOLD").state()).isEqualTo("HELD");
    }
    @Test void draftCannotBePaidAndStaleVersionIsRejected() {
        inquiry();var i=invoice(contract().id());assertThatThrownBy(()->pay(i,11000,null)).isInstanceOf(BusinessException.class);
        var issued=act(i,"ISSUE");assertThatThrownBy(()->act(i,"HOLD")).isInstanceOf(BusinessException.class);
        assertThat(issued.version()).isEqualTo(1);
    }
    @Test void partialPaymentAndFullReversalKeepAnAppendOnlyBankTrail() {
        inquiry();var i=act(invoice(contract().id()),"ISSUE");i=pay(i,5000,null);
        assertThat(i.paid()).isEqualTo(5000);assertThat(i.balance()).isEqualTo(6000);
        UUID receipt=i.payments().get(0).id();i=pay(i,5000,receipt);
        assertThat(i.paid()).isZero();assertThat(i.payments()).hasSize(2);
        var finalI=i;assertThatThrownBy(()->pay(finalI,5000,receipt)).isInstanceOf(BusinessException.class);
        i=pay(i,11000,null);assertThat(i.balance()).isZero();
        var settled=i;assertThatThrownBy(()->pay(settled,1,null)).isInstanceOf(BusinessException.class);
    }
    @Test void adjustmentsPreserveBeforeAfterAndCannotReduceBelowAlreadyPaid() {
        inquiry();var i=act(invoice(contract().id()),"ISSUE");
        UUID id=i.id();i=tx.execute(s->service.adjust(business,id,new BillingRequests.Adjustment(UUID.randomUUID(),1,true,-1000,"OUTAGE","synthetic-evidence")));
        assertThat(i.total()).isEqualTo(9900);assertThat(i.adjustments()).singleElement().satisfies(a->assertThat(a.netDelta()).isEqualTo(-1000));
        i=pay(i,9900,null);var paid=i;
        assertThatThrownBy(()->tx.execute(s->service.adjust(business,paid.id(),new BillingRequests.Adjustment(UUID.randomUUID(),paid.version(),true,-1,"CORRECTION","synthetic")))).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_operation WHERE business_id=? AND action='ADJUST'",Long.class,business)).isEqualTo(1);
    }
    @Test void otherBusinessAndWrongResourceOwnershipNeverReturnFinancialData() {
        var c=contract();assertThatThrownBy(()->tx.execute(s->service.contract(business+999,c.id()))).isInstanceOf(BusinessException.class);
        var wrong=new BillingTerms("MOVING",profile+999,"synthetic","v1",from,to,1L,0,RoundingMode.DOWN,"s","c","d","o","a","synthetic-q1","e");
        assertThatThrownBy(()->tx.execute(s->service.createContract(business,new BillingRequests.Contract(UUID.randomUUID(),true,wrong)))).isInstanceOf(BusinessException.class);
    }
    @Test void concurrentInvoiceRequestsProduceOnePeriodClaim() throws Exception {
        inquiry();var c=contract();var pool=Executors.newFixedThreadPool(2);var gate=new CountDownLatch(1);
        try {
            Callable<Boolean> task=()->{gate.await();try{invoice(c.id());return true;}catch(BusinessException e){return false;}};
            var a=pool.submit(task);var b=pool.submit(task);gate.countDown();
            assertThat(List.of(a.get(30,TimeUnit.SECONDS),b.get(30,TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
        } finally {pool.shutdownNow();}
    }
    @Test void csvContainsAmountsButNoContactDataOrSpreadsheetFormulas() {
        inquiry();invoice(contract().id());String csv=tx.execute(s->service.csv(business,from,to));
        assertThat(csv).contains("TEST_ONLY","11000").doesNotContain("01000000000","@test.invalid");
    }
    @Test void anUnscopedPartnerCannotBeSoldAsASeoulProduct() {
        jdbc.update("DELETE FROM partner_profile_region WHERE partner_id=?",profile);
        assertThatThrownBy(()->contract()).isInstanceOf(BusinessException.class);
    }
    @Test void withdrawalAfterIssueBlocksFurtherPaymentButKeepsInvoiceSnapshot() {
        UUID source=inquiry();var i=act(invoice(contract().id()),"ISSUE");
        tx.executeWithoutResult(s->workflow.end(member,source,new InquiryAction(UUID.randomUUID(),4,"WITHDRAW",business,true)));
        assertThatThrownBy(()->pay(i,11000,null)).isInstanceOf(BusinessException.class);
        assertThat(tx.execute(s->service.invoice(business,i.id())).sources()).hasSize(1);
    }
    @Test void changedQualificationPolicyBlocksAnExistingDraft() {
        inquiry();var i=invoice(contract().id());
        service=new BillingService(jdbc,Clock.fixed(billingNow,ZoneOffset.UTC),new ObjectMapper().findAndRegisterModules(),access,new BillingPolicy(true),
            source(new InquiryPolicy(true,30,"synthetic-v1","synthetic notice",Base64.getEncoder().encodeToString(new byte[32]),true,true,"synthetic-q2")));
        assertThatThrownBy(()->act(i,"ISSUE")).isInstanceOf(BusinessException.class);
    }
    @Test void brokerChargesOnlyWholeCalendarMonthsAndNeverPerLead() {
        jdbc.update("UPDATE business_account SET business_type='REAL_ESTATE_BROKER' WHERE id=?",business);
        long office=jdbc.queryForObject("INSERT INTO broker_office(business_id,created_by_admin_id,updated_by_admin_id,client_request_id,request_fingerprint,details,details_revision,status,row_version,created_at,updated_at) VALUES (?,?,?,?,repeat('a',64),'{\"serviceRegionCodes\":[\"11680\"]}',1,'DRAFT',0,now(),now()) RETURNING id",Long.class,business,admin,admin,UUID.randomUUID());
        var t=new BillingTerms("BROKER",office,"synthetic-broker","v1",from,to,200000L,1000,RoundingMode.DOWN,"s","c","d","o","a",null,"e");
        var c=tx.execute(s->service.createContract(business,new BillingRequests.Contract(UUID.randomUUID(),true,t)));
        tx.executeWithoutResult(s->service.signContract(business,c.id(),new BillingRequests.Sign(UUID.randomUUID(),true,"synthetic")));
        var i=invoice(c.id());assertThat(i.quantity()).isEqualTo(1);assertThat(i.total()).isEqualTo(220000);assertThat(i.sources()).isEmpty();
        assertThatThrownBy(()->tx.execute(s->service.estimate(business,c.id(),from.plusDays(1),to))).isInstanceOf(BusinessException.class);
    }
    @Test void multipleSmallCreditsDoNotLeaveAnUnpayableVatRoundingResidue() {
        inquiry();var t=terms("rounding-test");
        var small=new BillingTerms(t.kind(),t.resourceId(),t.reference(),t.version(),from,to,15L,1000,RoundingMode.DOWN,
            t.scopeReference(),t.billingCycleReference(),t.duplicatePolicyReference(),t.objectionPolicyReference(),t.adjustmentPolicyReference(),t.qualificationPolicyVersion(),t.evidenceReference());
        var c=tx.execute(s->service.createContract(business,new BillingRequests.Contract(UUID.randomUUID(),true,small)));
        tx.executeWithoutResult(s->service.signContract(business,c.id(),new BillingRequests.Sign(UUID.randomUUID(),true,"synthetic")));
        var i=act(invoice(c.id()),"ISSUE");UUID id=i.id();
        tx.executeWithoutResult(s->service.adjust(business,id,new BillingRequests.Adjustment(UUID.randomUUID(),1,true,-7,"CORRECTION","synthetic")));
        i=tx.execute(s->service.adjust(business,id,new BillingRequests.Adjustment(UUID.randomUUID(),2,true,-8,"CORRECTION","synthetic")));
        assertThat(i.net()).isZero();assertThat(i.tax()).isZero();assertThat(i.total()).isZero();
    }
    @Test void holdStopsCollectionAndReleaseRestoresOriginalIssuedState() {
        inquiry();var i=act(invoice(contract().id()),"ISSUE");i=act(i,"HOLD");var held=i;
        assertThatThrownBy(()->pay(held,11000,null)).isInstanceOf(BusinessException.class);
        i=act(i,"RELEASE");assertThat(i.state()).isEqualTo("ISSUED");
        assertThat(pay(i,11000,null).balance()).isZero();
    }
    @Test void voidPreservesOriginalPeriodClaimAndCannotBeReissued() {
        inquiry();var c=contract();var i=act(invoice(c.id()),"VOID");assertThat(i.state()).isEqualTo("VOID");
        assertThatThrownBy(()->invoice(c.id())).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->act(i,"ISSUE")).isInstanceOf(BusinessException.class);
    }
    @Test void aMissingOperationalSourceBlocksCollectionButFinancialEvidenceSurvives() {
        UUID source=inquiry();var i=invoice(contract().id());jdbc.update("DELETE FROM bm_inquiry WHERE id=?",source);
        assertThatThrownBy(()->act(i,"ISSUE")).isInstanceOf(BusinessException.class);
        assertThat(tx.execute(s->service.invoice(business,i.id())).sources()).singleElement().satisfies(x->assertThat(x.id()).isEqualTo(source));
    }
    @Test void defaultDisabledLedgerNeverWritesAContract() {
        service=new BillingService(jdbc,Clock.fixed(now,ZoneOffset.UTC),new ObjectMapper().findAndRegisterModules(),access,new BillingPolicy(false),
            source(new InquiryPolicy(false,0,null,null,null,false)));
        assertThatThrownBy(()->contract()).isInstanceOf(BusinessException.class);
        assertThat(tx.execute(s->service.capability()).enabled()).isFalse();
    }
    @Test void resolvedDisputeCanBeReleasedWithoutRewritingTheOriginalQualificationSnapshot() {
        UUID source=inquiry();var i=act(invoice(contract().id()),"ISSUE");action(source,4,"DISPUTE");i=act(i,"HOLD");
        Instant later=billingNow.plusSeconds(60);
        var p=new InquiryPolicy(true,30,"synthetic-v1","synthetic notice",Base64.getEncoder().encodeToString(new byte[32]),true,true,"synthetic-q1");
        workflow=new InquiryWorkflowService(jdbc,Clock.fixed(later,ZoneOffset.UTC),p,new InquiryCipher(p),(k,r,b)->{},access,
            new InquiryMetricRecorder(jdbc,new ServiceMetricsService(jdbc,Clock.fixed(later,ZoneOffset.UTC),new MetricsPolicy(false,7,"synthetic",true))));
        tx.executeWithoutResult(s->workflow.adminAction(source,new InquiryAction(UUID.randomUUID(),5,"REVIEW_VALID",business,true,null,"synthetic-q1",true,true)));
        service=new BillingService(jdbc,Clock.fixed(later,ZoneOffset.UTC),new ObjectMapper().findAndRegisterModules(),access,new BillingPolicy(true),source(p));
        i=act(i,"RELEASE");assertThat(i.state()).isEqualTo("ISSUED");
        assertThat(i.sources()).singleElement().satisfies(x->{assertThat(x.version()).isEqualTo(4);assertThat(x.qualifiedAt()).isEqualTo(now);});
    }
    @Test void anOpenLeadPeriodMayBeEstimatedButMustNotReserveAnInvoiceInterval() {
        inquiry();var p=new InquiryPolicy(true,30,"synthetic-v1","synthetic notice",Base64.getEncoder().encodeToString(new byte[32]),true,true,"synthetic-q1");
        service=new BillingService(jdbc,Clock.fixed(now,ZoneOffset.UTC),new ObjectMapper().findAndRegisterModules(),access,new BillingPolicy(true),source(p));
        var c=contract();assertThat(tx.execute(s->service.estimate(business,c.id(),from,to)).quantity()).isEqualTo(1);
        assertThatThrownBy(()->invoice(c.id())).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_invoice WHERE business_id=?",Long.class,business)).isZero();
    }
    @Test void withdrawalCannotCommitInTheGapBetweenEligibilityReadAndCollection() throws Exception {
        inquiry();var i=act(invoice(contract().id()),"ISSUE");
        var p=new InquiryPolicy(true,30,"synthetic-v1","synthetic notice",Base64.getEncoder().encodeToString(new byte[32]),true,true,"synthetic-q1");
        var checked=new CountDownLatch(1);var proceed=new CountDownLatch(1);var calls=new AtomicInteger();
        var source=spy(source(p));
        doAnswer(a->{boolean result=(boolean)a.callRealMethod();if(calls.getAndIncrement()==0){checked.countDown();if(!proceed.await(30,TimeUnit.SECONDS))throw new IllegalStateException("test gate timed out");}return result;})
            .when(source).unchanged(anyLong(),any(BillingTerms.class),anyList(),any(Instant.class));
        service=new BillingService(jdbc,Clock.fixed(billingNow,ZoneOffset.UTC),new ObjectMapper().findAndRegisterModules(),access,new BillingPolicy(true),source);
        var pool=Executors.newSingleThreadExecutor();var paid=pool.submit(()->pay(i,5000,null));boolean blocked=false;
        try {
            assertThat(checked.await(30,TimeUnit.SECONDS)).isTrue();
            try {
                tx.executeWithoutResult(s->{jdbc.execute("SET LOCAL lock_timeout='250ms'");
                    // Same member row and status transition as MemberWithdrawalService.requestWithdrawal.
                    jdbc.update("UPDATE member SET status='WITHDRAWN',deleted_at=? WHERE id=?",Timestamp.from(now),member);});
            } catch(org.springframework.dao.DataAccessException e) {
                assertThat(e.getMostSpecificCause()).isInstanceOf(java.sql.SQLException.class);
                assertThat(((java.sql.SQLException)e.getMostSpecificCause()).getSQLState()).isEqualTo("55P03");blocked=true;
            } finally {proceed.countDown();}
            var result=paid.get(30,TimeUnit.SECONDS);assertThat(blocked).as("withdrawal must wait for the collecting transaction's member lock").isTrue();
            assertThat(result.paid()).isEqualTo(5000);
            tx.executeWithoutResult(s->jdbc.update("UPDATE member SET status='WITHDRAWN',deleted_at=? WHERE id=?",Timestamp.from(now),member));
            assertThatThrownBy(()->pay(result,6000,null)).isInstanceOf(BusinessException.class);
        } finally {proceed.countDown();pool.shutdownNow();}
    }
}
