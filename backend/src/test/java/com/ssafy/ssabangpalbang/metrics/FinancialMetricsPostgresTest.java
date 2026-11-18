package com.ssafy.ssabangpalbang.metrics;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.billing.*;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.inquiry.workflow.InquiryPolicy;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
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
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("postgres") @Testcontainers
class FinancialMetricsPostgresTest {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    JdbcTemplate jdbc; TransactionTemplate tx; BillingService billing; FinancialMetricsService metrics;
    AdminBmAccessService access; long admin,business,campaign;
    final LocalDate from=LocalDate.parse("2026-11-01"),to=LocalDate.parse("2026-11-04");
    final TestClock clock=new TestClock();
    static class TestClock extends Clock {
        Instant now=Instant.parse("2026-11-01T03:00:00Z");
        public ZoneId getZone(){return ZoneOffset.UTC;} public Clock withZone(ZoneId z){return this;}
        public Instant instant(){return now;}
    }
    @BeforeEach void setup() {
        clock.now=Instant.parse("2026-11-01T03:00:00Z");
        var ds=new DriverManagerDataSource(PG.getJdbcUrl(),PG.getUsername(),PG.getPassword());
        Flyway.configure().dataSource(ds).load().migrate();jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
        admin=jdbc.queryForObject("INSERT INTO admin_account(login_id,password_hash,name,status,created_at,updated_at) VALUES (?,'unused','synthetic','ACTIVE',now(),now()) RETURNING id",Long.class,UUID.randomUUID().toString());
        business=jdbc.queryForObject("INSERT INTO business_account(business_type,business_name,contact_name,contact_phone,status,created_by_admin_id,updated_by_admin_id,client_request_id,request_fingerprint,row_version,created_at,updated_at) VALUES ('DEVELOPER_ADVERTISER','synthetic','synthetic','01000000000','ACTIVE',?,?,?,repeat('a',64),0,now(),now()) RETURNING id",Long.class,admin,admin,UUID.randomUUID());
        campaign=jdbc.queryForObject("INSERT INTO presale_campaign(business_id,created_by_admin_id,updated_by_admin_id,client_request_id,request_fingerprint,status,current_revision,row_version,created_at,updated_at) VALUES (?,?,?,?,repeat('a',64),'DRAFT',1,0,now(),now()) RETURNING id",Long.class,business,admin,admin,UUID.randomUUID());
        jdbc.update("INSERT INTO presale_campaign_revision(campaign_id,revision,details,created_by_admin_id,created_at) VALUES (?,1,'{\"regionCode\":\"11680\"}',?,now())",campaign,admin);
        access=mock(AdminBmAccessService.class);when(access.requireActiveBmAdmin()).thenReturn(admin);
        billing=new BillingService(jdbc,clock,new ObjectMapper().findAndRegisterModules(),access,new BillingPolicy(true),new BillingSourceService(jdbc,new InquiryPolicy(false,0,null,null,null,false),
            new com.ssafy.ssabangpalbang.advertising.service.PresaleBillingGuard(jdbc,new ObjectMapper().findAndRegisterModules()),
            new com.ssafy.ssabangpalbang.broker.service.BrokerBillingGuard(jdbc,new ObjectMapper().findAndRegisterModules(),clock)));
        metrics=new FinancialMetricsService(jdbc,clock,new BillingPolicy(true),access);
    }
    BillingViews.Contract signed(String reference,String version) {
        // Coherent prior-approved evidence for this metrics-only fixture.
        var d=new ObjectMapper().createObjectNode().put("regionCode","11680")
            .put("startsAt",from.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant().toString())
            .put("endsAt",to.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant().toString());
        d.putObject("contract").put("reference",reference).put("version",version)
            .put("startsAt",from.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant().toString())
            .put("endsAt",to.atStartOfDay(ZoneId.of("Asia/Seoul")).toInstant().toString());
        jdbc.update("UPDATE presale_campaign_revision SET details=CAST(? AS jsonb) WHERE campaign_id=? AND revision=1",d.toString(),campaign);
        jdbc.update("UPDATE presale_campaign SET status='APPROVED',approved_revision=1 WHERE id=?",campaign);
        var t=new BillingTerms("PRESALE",campaign,reference,version,from,to,10000L,1000,RoundingMode.DOWN,"s","c","d","o","a",null,"e");
        var c=tx.execute(s->billing.createContract(business,new BillingRequests.Contract(UUID.randomUUID(),true,t)));
        var request=new BillingRequests.Sign(UUID.randomUUID(),true,"synthetic-signature");
        var result=tx.execute(s->billing.signContract(business,c.id(),request));
        tx.execute(s->billing.signContract(business,c.id(),request)); // Actual idempotency replay.
        return result;
    }
    BillingViews.Invoice draft() {
        var c=signed("synthetic-contract","v1");
        return tx.execute(s->billing.createInvoice(business,new BillingRequests.Invoice(UUID.randomUUID(),true,c.id(),from,to)));
    }
    BillingViews.Invoice issue(BillingViews.Invoice i) {
        return tx.execute(s->billing.act(business,i.id(),new BillingRequests.Action(UUID.randomUUID(),i.version(),true,"ISSUE","e")));
    }
    BillingViews.Invoice adjust(BillingViews.Invoice i,long delta) {
        return tx.execute(s->billing.adjust(business,i.id(),new BillingRequests.Adjustment(UUID.randomUUID(),i.version(),true,delta,"CORRECTION","e")));
    }
    BillingViews.Invoice pay(BillingViews.Invoice i,long amount,UUID reversal) {
        return tx.execute(s->billing.payment(business,i.id(),new BillingRequests.Payment(UUID.randomUUID(),i.version(),true,amount,clock.instant(),"e",reversal)));
    }
    FinancialMetricReport report(LocalDate f,LocalDate t) {return tx.execute(s->metrics.summary(f,t,business,FinancialMetricMode.TEST_ONLY));}
    FinancialMetricReport report(){return report(from,to);}
    FinancialMetricReport.Row row(String type){return report().rows().stream().filter(r->r.eventType().equals(type)).findFirst().orElseThrow();}
    @Test void signedVersionsAndRequestRetriesAreOneCommercialContractEvenOutsideWindow() {
        signed("same","v1");clock.now=Instant.parse("2026-11-02T03:00:00Z");signed("same","v2");
        assertThat(row("CONTRACT_SIGNED").events()).isEqualTo(1);
        assertThat(row("CONTRACT_SIGNED").totalKrw()).isNull();
        assertThat(report(from.plusDays(1),to).rows()).isEmpty();
        assertThat(report()).isEqualTo(report());
    }
    @Test void issuedSnapshotIncludesDraftAdjustmentButIsNotRestatedByLaterCredit() {
        var i=issue(adjust(draft(),-1000));clock.now=Instant.parse("2026-11-02T03:00:00Z");adjust(i,-2000);
        assertThat(row("INVOICE_ISSUED").netKrw()).isEqualTo("9000");
        assertThat(row("INVOICE_ISSUED").totalKrw()).isEqualTo("9900");
        assertThat(row("INVOICE_ADJUSTED").netKrw()).isEqualTo("-2000");
        assertThat(row("INVOICE_ADJUSTED").totalKrw()).isEqualTo("-2200");
        assertThat(row("INVOICE_ADJUSTED").events()).isEqualTo(1);
    }
    @Test void reversalOnAnotherDayIsNegativeNetCashNotAnotherReceipt() {
        var i=pay(issue(draft()),5000,null);UUID receipt=i.payments().get(0).id();
        clock.now=Instant.parse("2026-11-02T03:00:00Z");pay(i,5000,receipt);
        assertThat(report().cash()).isEqualTo(new FinancialMetricReport.Cash("5000","5000","0"));
        assertThat(report(from.plusDays(1),to).cash().netReceivedKrw()).isEqualTo("-5000");
        assertThat(row("PAYMENT_REVERSED").cashKrw()).isEqualTo("-5000");
    }
    @Test void productionDisabledAndKnownEmptyAreDifferent() {
        assertThat(report().available()).isTrue();assertThat(report().cash().netReceivedKrw()).isEqualTo("0");
        var production=tx.execute(s->metrics.summary(from,to,business,FinancialMetricMode.PRODUCTION));
        assertThat(production.available()).isFalse();assertThat(production.cash()).isNull();
        var disabled=new FinancialMetricsService(jdbc,clock,new BillingPolicy(false),access);
        assertThat(tx.execute(s->disabled.summary(from,to,business,FinancialMetricMode.TEST_ONLY)).unavailableReason()).isEqualTo("BILLING_LEDGER_DISABLED");
    }
    @Test void kstFromIsInclusiveToExclusiveAndFutureFactsAreNotVisible() {
        clock.now=Instant.parse("2026-10-31T15:00:00Z");signed("start","v1");
        clock.now=Instant.parse("2026-11-03T15:00:00Z");signed("end","v1");
        assertThat(report().rows()).singleElement().satisfies(r->assertThat(r.date()).isEqualTo(from));
        clock.now=Instant.parse("2026-10-31T14:59:59Z");assertThat(report().rows()).isEmpty();
    }
    @Test void malformedOrOrphanEvidenceIsUnavailableRatherThanZeroOrServerError() {
        signed("good","v1");
        jdbc.update("INSERT INTO bm_billing_operation(business_id,request_id,fingerprint,action,entity_id,actor_admin_id,after_state,created_at) VALUES (?,?,repeat('a',64),'PAYMENT',?,?,'{\"paid\":\"not-a-number\"}',?)",business,UUID.randomUUID(),UUID.randomUUID(),admin,Timestamp.from(clock.instant()));
        assertThat(report().unavailableReason()).isEqualTo("SOURCE_EVIDENCE_INVALID");
        assertThat(report().rows()).isEmpty();assertThat(report().cash()).isNull();
    }
    @Test void invalidDateOrUnknownBusinessCannotMasqueradeAsAnEmptyReport() {
        assertThatThrownBy(()->tx.execute(s->metrics.summary(from,from,business,FinancialMetricMode.TEST_ONLY))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->tx.execute(s->metrics.summary(from,from.plusDays(94),business,FinancialMetricMode.TEST_ONLY))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->tx.execute(s->metrics.summary(from,to,-1L,FinancialMetricMode.TEST_ONLY))).isInstanceOf(BusinessException.class);
        assertThatThrownBy(()->tx.execute(s->metrics.summary(from,to,Long.MAX_VALUE,FinancialMetricMode.TEST_ONLY))).isInstanceOf(BusinessException.class);
    }
    @Test void memberConsentWithdrawalDoesNotEraseOrIdentifyBusinessLedgerFacts() {
        signed("kept","v1");long count=jdbc.queryForObject("SELECT count(*) FROM bm_billing_operation WHERE business_id=?",Long.class,business);
        long member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,'synthetic') RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid");
        var memberMetrics=new ServiceMetricsService(jdbc,clock,new MetricsPolicy(true,7,"v1",true));
        tx.executeWithoutResult(s->{memberMetrics.consent(member,"v1");memberMetrics.recordServer(member,MetricType.ONBOARDING_COMPLETED,member);memberMetrics.revoke(member);
            new com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository(jdbc).deletePersonalData(member,clock.instant());});
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_operation WHERE business_id=?",Long.class,business)).isEqualTo(count);
        assertThat(report().rows()).hasSize(1);
        String json=new ObjectMapper().findAndRegisterModules().valueToTree(report()).toString();
        assertThat(json).doesNotContain("memberId","actor_admin","signature","01000000000","synthetic-signature");
    }
    @Test void aggregateMoneyBeyondLongAndJavascriptPrecisionRemainsExact() {
        // Synthetic historical boundary fixtures, not a change to BillingService's commercial amount limits.
        var c=signed("large","v1");long amount=6_000_000_000_000_000_000L;
        var mapper=new ObjectMapper().findAndRegisterModules();
        for(int n=0;n<3;n++) {
            UUID id=UUID.randomUUID();
            jdbc.update("INSERT INTO bm_billing_invoice(id,business_id,contract_id,kind,resource_id,period_from,period_to,quantity,net,tax,test_only,state,row_version,issued_at,created_by_admin_id,created_at) VALUES (?,?,?,'PRESALE',?,?,?,1,?,0,true,'ISSUED',1,?,?,?)",
                id,business,c.id(),campaign,from.plusDays(n),from.plusDays(n+1),amount,Timestamp.from(clock.instant()),admin,Timestamp.from(clock.instant()));
            var after=mapper.createObjectNode().put("id",id.toString()).put("businessId",business).put("testOnly",true)
                .put("net",amount).put("tax",0).put("total",amount).put("paid",0).put("issuedAt",clock.instant().toString()).put("state","ISSUED");
            var before=after.deepCopy().put("state","DRAFT");before.putNull("issuedAt");
            audit("ISSUE",id,before.toString(),after.toString());
            before=after.deepCopy();after.put("paid",amount);audit("PAYMENT",id,before.toString(),after.toString());
        }
        assertThat(row("INVOICE_ISSUED").totalKrw()).isEqualTo("18000000000000000000");
        assertThat(report().cash().netReceivedKrw()).isEqualTo("18000000000000000000");
    }
    void audit(String action,UUID id,String before,String after) {
        jdbc.update("INSERT INTO bm_billing_operation(business_id,request_id,fingerprint,action,entity_id,actor_admin_id,before_state,after_state,created_at) VALUES (?,?,repeat('a',64),?,?,?,CAST(? AS jsonb),CAST(? AS jsonb),?)",
            business,UUID.randomUUID(),action,id,admin,before,after,Timestamp.from(clock.instant()));
    }
    @Test void scopedReportExcludesOtherBusinessesAndKeepsDeletedBusinessHistory() {
        signed("mine","v1");
        long other=jdbc.queryForObject("INSERT INTO business_account(business_type,business_name,contact_name,contact_phone,status,created_by_admin_id,updated_by_admin_id,client_request_id,request_fingerprint,row_version,created_at,updated_at) VALUES ('DEVELOPER_ADVERTISER','other','synthetic','01000000000','ACTIVE',?,?,?,repeat('a',64),0,now(),now()) RETURNING id",Long.class,admin,admin,UUID.randomUUID());
        var empty=tx.execute(s->metrics.summary(from,to,other,FinancialMetricMode.TEST_ONLY));
        assertThat(empty.rows()).isEmpty();assertThat(empty.cash().netReceivedKrw()).isEqualTo("0");
        jdbc.update("UPDATE business_account SET deleted_at=?,deleted_by_admin_id=? WHERE id=?",Timestamp.from(clock.instant()),admin,business);
        assertThat(row("CONTRACT_SIGNED").events()).isEqualTo(1);
    }
    @Test void simultaneousReadsDoNotCollectOrDuplicateNewFinancialRows()throws Exception {
        signed("read-only","v1");long count=jdbc.queryForObject("SELECT count(*) FROM bm_billing_operation WHERE business_id=?",Long.class,business);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            var a=pool.submit(()->report());var b=pool.submit(()->report());
            assertThat(a.get(20,java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(b.get(20,java.util.concurrent.TimeUnit.SECONDS));
        } finally {pool.shutdownNow();}
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_operation WHERE business_id=?",Long.class,business)).isEqualTo(count);
    }
}
