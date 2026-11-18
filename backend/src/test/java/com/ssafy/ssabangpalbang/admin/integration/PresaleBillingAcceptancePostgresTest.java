package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.advertising.service.CampaignAppService;
import com.ssafy.ssabangpalbang.billing.*;
import com.ssafy.ssabangpalbang.businessmetrics.*;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import com.ssafy.ssabangpalbang.listing.service.ListingAppService;
import com.ssafy.ssabangpalbang.metrics.*;
import com.ssafy.ssabangpalbang.partner.service.PartnerReadinessService;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Full local admin -> funded period -> app -> test invoice; only external I/O is substituted. */
@Tag("postgres") @Testcontainers
@SpringBootTest(classes={BmAdminIntegrationTestSupport.TestApplication.class,BmCampaignPublicationPostgresTest.PhotoConfig.class},properties={
    "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true","app.billing.enabled=true",
    "ssabangpalbang.bm.photos.enabled=true","ssabangpalbang.advertising.presale.delivery-enabled=true"})
@Import({BillingService.class,BillingSourceService.class,BillingPolicy.Registration.class,InquiryPolicy.Registration.class,
    AdminBillingController.class,PresaleReconciliationService.class,AdminPresaleReconciliationController.class})
class PresaleBillingAcceptancePostgresTest extends BmAdminIntegrationTestSupport {
    static final String APP="/api/v1/advertising/presale-campaigns";
    static final String QUERY="?placement=MAP&west=126.9&south=37.4&east=127.1&north=37.6";
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");}
    @Autowired BmCampaignPublicationPostgresTest.PublicationStorage storage;
    @Autowired CampaignAppService app;
    @Autowired ListingAppService listings;
    @Autowired PartnerReadinessService partners;
    @Autowired AdminBmAccessService access;
    @Autowired PlatformTransactionManager transactions;
    @BeforeEach void io(){storage.reset();storage.afterRead=()->{};when(appTokens.parseAccessToken("test-app-user")).thenReturn(999L);}
    record Fixture(AdminCookies cookies,long business,long campaign,String contract) {
        String base(){return BUSINESSES+"/"+business+"/billing";}
        String detail(){return CAMPAIGNS+"/"+campaign;}
    }
    ObjectNode operation(){return mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true);}
    JsonNode admin(Fixture f)throws Exception{return data(mvc.perform(get(f.detail()).secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andReturn());}
    Fixture fixture(long price,long cap)throws Exception {
        var c=loginBm();var b=businessRequest();((ObjectNode)b.path("details")).put("businessType","DEVELOPER_ADVERTISER");
        long bid=data(mvc.perform(write(post(BUSINESSES),c).content(b.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,bid,0,"PENDING_REVIEW");businessState(c,bid,1,"ACTIVE");
        ObjectNode details=mapper.valueToTree(completeCampaign());
        details.put("startsAt","2026-10-22T15:00:00Z").put("endsAt","2026-10-23T15:00:00Z").put("budgetWon",cap);
        ((ObjectNode)details.path("contract")).put("reference","synthetic-contract").put("version","v1")
            .put("startsAt","2026-10-22T15:00:00Z").put("endsAt","2026-10-23T15:00:00Z");
        var ad=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("businessId",bid);ad.set("details",details);
        long cid=data(mvc.perform(write(post(CAMPAIGNS),c).content(ad.toString())).andExpect(status().isCreated()).andReturn()).path("campaignId").asLong();
        var contract=operation();contract.putObject("terms").put("kind","PRESALE").put("resourceId",cid).put("reference","synthetic-contract").put("version","v1")
            .put("startsOn","2026-10-23").put("endsOn","2026-10-24").put("unitPriceKrw",price).put("vatBps",1000).put("taxRounding","DOWN")
            .put("scopeReference","scope").put("billingCycleReference","cycle").put("duplicatePolicyReference","duplicate")
            .put("objectionPolicyReference","objection").put("adjustmentPolicyReference","adjustment").put("evidenceReference","synthetic-contract");
        String id=data(mvc.perform(write(post(BUSINESSES+"/"+bid+"/billing/contracts"),c).content(contract.toString())).andExpect(status().isCreated()).andReturn()).path("id").asText();
        return new Fixture(c,bid,cid,id);
    }
    void sign(Fixture f)throws Exception {mvc.perform(write(post(f.base()+"/contracts/"+f.contract()+"/sign"),f.cookies()).content(operation().put("evidenceReference","signature").toString())).andExpect(status().isOk());}
    void approve(Fixture f)throws Exception {
        var row=admin(f);mvc.perform(write(patch(f.detail()+"/status"),f.cookies()).content(mapper.createObjectNode().put("version",row.path("version").asLong()).put("status","PENDING_REVIEW").put("reason","자료 검토").toString())).andExpect(status().isOk());
        row=admin(f);var review=mapper.createObjectNode().put("version",row.path("version").asLong()).put("revision",row.path("revision").asLong()).put("decision","APPROVE").put("reason","계약 확인");
        review.putObject("checks").put("contract",true).put("rights",true).put("source",true).put("claims",true);review.putArray("evidenceReferences").add("synthetic-review");
        mvc.perform(write(post(f.detail()+"/reviews"),f.cookies()).content(review.toString())).andExpect(status().isOk());
    }
    ObjectNode invoiceRequest(Fixture f){return operation().put("contractId",f.contract()).put("from","2026-10-23").put("to","2026-10-24");}
    JsonNode invoice(Fixture f)throws Exception{return data(mvc.perform(write(post(f.base()+"/invoices"),f.cookies()).content(invoiceRequest(f).toString())).andExpect(status().isCreated()).andReturn());}
    JsonNode action(Fixture f,JsonNode i,String action)throws Exception {
        var r=operation().put("version",i.path("version").asLong()).put("action",action).put("evidenceReference","synthetic-action");
        return data(mvc.perform(write(post(f.base()+"/invoices/"+i.path("id").asText()+"/actions"),f.cookies()).content(r.toString())).andExpect(status().isOk()).andReturn());
    }
    void visible(Fixture f)throws Exception {mvc.perform(get(APP+"/"+f.campaign()).header("Authorization","Bearer test-app-user")).andExpect(status().isOk());}
    void absent(Fixture f)throws Exception {
        mvc.perform(get(APP+"/"+f.campaign()).header("Authorization","Bearer test-app-user")).andExpect(status().isNotFound());
        var page=data(mvc.perform(get(APP+QUERY).header("Authorization","Bearer test-app-user")).andExpect(status().isOk()).andReturn());
        assertThat(page.path("items").findValuesAsText("campaignId")).doesNotContain(Long.toString(f.campaign()));
    }
    UUID photo(Fixture f)throws Exception {
        var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(32,16,BufferedImage.TYPE_INT_RGB),"png",out);byte[] bytes=out.toByteArray();
        var r=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("originalName","synthetic.png").put("contentType","image/png").put("sizeBytes",bytes.length);
        var prep=data(mvc.perform(write(post(f.detail()+"/photos/uploads"),f.cookies()).content(r.toString())).andExpect(status().isOk()).andReturn());storage.put(prep.path("uploadUrl").asText(),bytes);
        mvc.perform(write(post(f.detail()+"/photos/uploads/"+prep.path("assetId").asText()+"/complete"),f.cookies()).content(mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).toString())).andExpect(status().isOk());
        var apply=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("expectedTargetVersion",admin(f).path("version").asLong()).put("expectedPhotoRevision",0).put("representativeAssetId",prep.path("assetId").asText()).put("reason","사진 적용");
        apply.putArray("orderedItems").addObject().put("assetId",prep.path("assetId").asText()).put("rightsEvidence","synthetic-rights");
        mvc.perform(write(put(f.detail()+"/photos"),f.cookies()).content(apply.toString())).andExpect(status().isOk());return UUID.fromString(prep.path("assetId").asText());
    }
    @Test void exactGrossCapFundsPeriodAndDuplicateEventsCannotIncreaseTheFixedFee()throws Exception {
        var f=fixture(10000,11000);sign(f);approve(f);visible(f);
        var request=invoiceRequest(f);var i=data(mvc.perform(write(post(f.base()+"/invoices"),f.cookies()).content(request.toString())).andExpect(status().isCreated()).andReturn());
        mvc.perform(write(post(f.base()+"/invoices"),f.cookies()).content(request.toString())).andExpect(status().isCreated()).andExpect(jsonPath("$.data.id").value(i.path("id").asText()));
        mvc.perform(write(post(f.base()+"/invoices"),f.cookies()).content(invoiceRequest(f).toString())).andExpect(status().isConflict());
        var performance=performance();long member=member();
        var event=new AdPerformanceRequest(UUID.randomUUID(),MetricType.AD_IMPRESSION,InquiryKind.PRESALE,f.campaign(),"MAP",clock.instant().minusSeconds(2),1000,50);
        var tx=new TransactionTemplate(transactions);assertThat(tx.execute(s->performance.record(member,event)).recorded()).isTrue();
        assertThat(tx.execute(s->performance.record(member,event)).recorded()).isFalse();
        tx.execute(s->performance.record(member,new AdPerformanceRequest(UUID.randomUUID(),MetricType.AD_IMPRESSION,InquiryKind.PRESALE,f.campaign(),"MAP",clock.instant().minusSeconds(1),1000,50)));
        i=action(f,i,"ISSUE");assertThat(i.path("quantity").asLong()).isEqualTo(1);assertThat(i.path("total").asLong()).isEqualTo(11000);visible(f);
    }
    @Test void overGrossCapCannotSignOrCreateAnInvoice()throws Exception {
        var f=fixture(10000,10500);
        mvc.perform(write(post(f.base()+"/contracts/"+f.contract()+"/sign"),f.cookies()).content(operation().put("evidenceReference","signature").toString()))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BILLING_BUDGET_EXCEEDED"));
        mvc.perform(write(post(f.base()+"/invoices"),f.cookies()).content(invoiceRequest(f).toString())).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_invoice WHERE business_id=?",Long.class,f.business())).isZero();absent(f);
    }
    @Test void positiveAdjustmentIsCappedButManualOutageCreditPreservesOriginalEvidence()throws Exception {
        var f=fixture(10000,11000);sign(f);approve(f);var i=action(f,invoice(f),"ISSUE");String id=i.path("id").asText();
        var r=operation().put("version",i.path("version").asLong()).put("netDelta",1).put("reason","CORRECTION").put("evidenceReference","synthetic-correction");
        mvc.perform(write(post(f.base()+"/invoices/"+id+"/adjustments"),f.cookies()).content(r.toString())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BILLING_BUDGET_EXCEEDED"));
        r=operation().put("version",i.path("version").asLong()).put("netDelta",-2000).put("reason","OUTAGE").put("evidenceReference","synthetic-outage");
        mvc.perform(write(post(f.base()+"/invoices/"+id+"/adjustments"),f.cookies()).content(r.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.originalNet").value(10000)).andExpect(jsonPath("$.data.total").value(8800));
        mvc.perform(get(f.base()+"/invoices/"+id+"/presale-reconciliation").secure(true).cookie(f.cookies().session())).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.budgetBasis").value("GROSS_CONTRACT_TOTAL")).andExpect(jsonPath("$.data.adjustmentPolicy").value("ADMIN_EVIDENCED_MANUAL"))
            .andExpect(jsonPath("$.data.history.items[2].action").value("ADJUST"));visible(f);
    }
    @Test void suspensionStopsAppPhotosNewEventsAndFurtherCollectionWithoutErasingFee()throws Exception {
        var f=fixture(10000,11000);sign(f);var asset=photo(f);approve(f);var i=action(f,invoice(f),"ISSUE");visible(f);
        var p=performance();long member=member();var tx=new TransactionTemplate(transactions);
        var event=new AdPerformanceRequest(UUID.randomUUID(),MetricType.AD_IMPRESSION,InquiryKind.PRESALE,f.campaign(),"MAP",clock.instant(),1000,50);
        tx.execute(s->p.record(member,event));long version=admin(f).path("version").asLong();
        mvc.perform(write(patch(f.detail()+"/status"),f.cookies()).content(mapper.createObjectNode().put("version",version).put("status","SUSPENDED").put("reason","운영 중지").toString())).andExpect(status().isOk());
        absent(f);mvc.perform(get(APP+"/"+f.campaign()+"/photos/"+asset+"/content").header("Authorization","Bearer test-app-user")).andExpect(status().isNotFound());
        assertThatThrownBy(()->tx.execute(s->p.record(member,new AdPerformanceRequest(UUID.randomUUID(),MetricType.AD_IMPRESSION,InquiryKind.PRESALE,f.campaign(),"MAP",clock.instant(),1000,50)))).isInstanceOf(com.ssafy.ssabangpalbang.global.error.BusinessException.class);
        assertThat(tx.execute(s->p.record(member,event)).recorded()).isFalse();
        var pay=operation().put("version",i.path("version").asLong()).put("amount",1).put("receivedAt",clock.instant().toString()).put("evidenceReference","synthetic-receipt");
        mvc.perform(write(post(f.base()+"/invoices/"+i.path("id").asText()+"/payments"),f.cookies()).content(pay.toString())).andExpect(status().isConflict());
        mvc.perform(get(f.base()+"/invoices/"+i.path("id").asText()).secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(11000)).andExpect(jsonPath("$.data.paid").value(0));
    }
    @Test void normalExpiryStopsDisplayButDoesNotCreateRenewalOrEraseOriginalSettlement()throws Exception {
        var f=fixture(10000,11000);sign(f);approve(f);var i=invoice(f);visible(f);clock.advance(Duration.ofHours(12));absent(f);
        // The business date moved beyond the real administrator session TTL. Re-authenticate,
        // rather than treating an expired cookie as a billing/expiry failure.
        f=new Fixture(login(accounts.findById(adminId).orElseThrow().getLoginId(),PASSWORD),f.business(),f.campaign(),f.contract());
        mvc.perform(write(patch(f.detail()+"/status"),f.cookies()).content(mapper.createObjectNode().put("version",admin(f).path("version").asLong()).put("status","EXPIRED").put("reason","계약 기간 정상 종료").toString())).andExpect(status().isOk());
        i=action(f,i,"ISSUE");assertThat(i.path("total").asLong()).isEqualTo(11000);
        mvc.perform(write(post(f.base()+"/invoices"),f.cookies()).content(invoiceRequest(f).toString())).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_invoice WHERE business_id=?",Long.class,f.business())).isEqualTo(1);
    }
    @Test void heldInvoiceSuppressesBudgetedDeliveryUntilExplicitRelease()throws Exception {
        var f=fixture(10000,11000);sign(f);approve(f);var i=invoice(f);visible(f);
        i=action(f,i,"HOLD");absent(f);action(f,i,"RELEASE");visible(f);
    }
    @Test void legacyBudgetOverrunDuringStorageReadSuppressesPhotoBytes()throws Exception {
        var f=fixture(10000,11000);sign(f);var asset=photo(f);approve(f);var i=invoice(f);visible(f);
        storage.afterRead=()->jdbc.update("INSERT INTO bm_billing_adjustment(id,invoice_id,net_delta,tax_delta,reason,evidence_reference,created_by_admin_id,created_at) VALUES (?,?,1,0,'CORRECTION','legacy-fixture',?,CURRENT_TIMESTAMP)",UUID.randomUUID(),UUID.fromString(i.path("id").asText()),adminId);
        mvc.perform(get(APP+"/"+f.campaign()+"/photos/"+asset+"/content").header("Authorization","Bearer test-app-user")).andExpect(status().isNotFound());
        absent(f);
    }
    @Test void anotherBusinessSignedContractCannotFundThisCampaign()throws Exception {
        var funded=fixture(10000,11000);sign(funded);approve(funded);var other=fixture(10000,11000);
        var row=admin(other);mvc.perform(write(patch(other.detail()+"/status"),other.cookies()).content(mapper.createObjectNode().put("version",row.path("version").asLong()).put("status","PENDING_REVIEW").put("reason","검토").toString())).andExpect(status().isConflict());
        absent(other);visible(funded);
    }
    @Test void zeroBudgetOnlyPermitsAnExplicitlyFreePeriodContract()throws Exception {
        var free=fixture(0,0);sign(free);approve(free);visible(free);
        assertThat(action(free,invoice(free),"ISSUE").path("total").asLong()).isZero();
        var paid=fixture(1,0);
        mvc.perform(write(post(paid.base()+"/contracts/"+paid.contract()+"/sign"),paid.cookies()).content(operation().put("evidenceReference","signature").toString()))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BILLING_BUDGET_EXCEEDED"));absent(paid);
    }
    @Test void unreviewedAndMateriallyEditedCampaignCannotCollect()throws Exception {
        var f=fixture(10000,11000);sign(f);var draft=invoice(f);
        var issue=operation().put("version",0).put("action","ISSUE").put("evidenceReference","signature");
        mvc.perform(write(post(f.base()+"/invoices/"+draft.path("id").asText()+"/actions"),f.cookies()).content(issue.toString())).andExpect(status().isConflict());
        approve(f);var issued=action(f,draft,"ISSUE");var row=admin(f);
        var edit=mapper.createObjectNode().put("version",row.path("version").asLong()).put("reason","광고 문구 변경");
        edit.set("details",row.path("details").deepCopy());((ObjectNode)edit.path("details")).put("title","검수 전 새 광고");
        mvc.perform(write(put(f.detail()),f.cookies()).content(edit.toString())).andExpect(status().isOk());absent(f);
        var pay=operation().put("version",issued.path("version").asLong()).put("amount",1).put("receivedAt",clock.instant().toString()).put("evidenceReference","receipt");
        mvc.perform(write(post(f.base()+"/invoices/"+issued.path("id").asText()+"/payments"),f.cookies()).content(pay.toString())).andExpect(status().isConflict());
    }
    @Test void mismatchedReferenceAndUncoveredDeliveryDatesCannotBeSigned()throws Exception {
        var f=fixture(10000,11000);
        var original=data(mvc.perform(get(f.base()+"/contracts/"+f.contract()).secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andReturn());
        for(boolean wrongReference:List.of(true,false)) {
            var r=operation();var terms=(ObjectNode)original.path("terms").deepCopy();
            if(wrongReference)terms.put("reference","other-contract");
            else {
                var row=admin(f);var edit=mapper.createObjectNode().put("version",row.path("version").asLong()).put("reason","기간 검증용 계약판 연결");
                edit.set("details",row.path("details").deepCopy());((ObjectNode)edit.path("details").path("contract")).put("version","outside-period");
                mvc.perform(write(put(f.detail()),f.cookies()).content(edit.toString())).andExpect(status().isOk());
                // Reference/version now match; only date coverage is invalid.
                terms.put("version","outside-period").put("startsOn","2026-10-24").put("endsOn","2026-10-25");
            }
            r.set("terms",terms);
            String id=data(mvc.perform(write(post(f.base()+"/contracts"),f.cookies()).content(r.toString())).andExpect(status().isCreated()).andReturn()).path("id").asText();
            mvc.perform(write(post(f.base()+"/contracts/"+id+"/sign"),f.cookies()).content(operation().put("evidenceReference","signature").toString())).andExpect(status().isConflict());
        }
    }
    @Test void concurrentDifferentRequestsCreateOnlyOnePeriodInvoice()throws Exception {
        var f=fixture(10000,11000);sign(f);approve(f);
        var otherAccount=newAccount(com.ssafy.ssabangpalbang.admin.domain.AdminPermission.BM);var other=login(otherAccount.getLoginId(),PASSWORD);
        var ready=new java.util.concurrent.CountDownLatch(2);var go=new java.util.concurrent.CountDownLatch(1);
        var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.List<java.util.concurrent.Future<Integer>> results=new java.util.ArrayList<>();
            for(var cookies:List.of(f.cookies(),other))results.add(pool.submit(()->{
                ready.countDown();if(!go.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("start gate timeout");
                return mvc.perform(write(post(f.base()+"/invoices"),cookies).content(invoiceRequest(f).toString())).andReturn().getResponse().getStatus();
            }));
            assertThat(ready.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();go.countDown();
            assertThat(List.of(results.get(0).get(20,java.util.concurrent.TimeUnit.SECONDS),results.get(1).get(20,java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(201,409);
        } finally {go.countDown();pool.shutdownNow();}
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_invoice WHERE business_id=?",Long.class,f.business())).isEqualTo(1);
    }
    @Test void manuallyExpiredBeforeActualEndCannotIssueOrReceivePayment()throws Exception {
        for(boolean issued:List.of(false,true)) {
            var f=fixture(10000,11000);sign(f);approve(f);var i=invoice(f);if(issued)i=action(f,i,"ISSUE");
            mvc.perform(write(patch(f.detail()+"/status"),f.cookies()).content(mapper.createObjectNode().put("version",admin(f).path("version").asLong()).put("status","EXPIRED").put("reason","기간 전 운영 종료").toString())).andExpect(status().isOk());absent(f);
            if(issued) {
                var pay=operation().put("version",i.path("version").asLong()).put("amount",1).put("receivedAt",clock.instant().toString()).put("evidenceReference","receipt");
                mvc.perform(write(post(f.base()+"/invoices/"+i.path("id").asText()+"/payments"),f.cookies()).content(pay.toString())).andExpect(status().isConflict());
            } else {
                var issue=operation().put("version",i.path("version").asLong()).put("action","ISSUE").put("evidenceReference","issue");
                mvc.perform(write(post(f.base()+"/invoices/"+i.path("id").asText()+"/actions"),f.cookies()).content(issue.toString())).andExpect(status().isConflict());
            }
        }
    }
    @Test void concurrentAdjustmentReturnsRetryConflictInsteadOfMixedPrincipalAndHistory()throws Exception {
        var f=fixture(10000,11000);sign(f);approve(f);var i=invoice(f);String id=i.path("id").asText();
        var readerAccount=newAccount(com.ssafy.ssabangpalbang.admin.domain.AdminPermission.BM);var reader=login(readerAccount.getLoginId(),PASSWORD);
        String url=f.base()+"/invoices/"+id+"/presale-reconciliation";
        var pool=java.util.concurrent.Executors.newSingleThreadExecutor();
        var pending=new java.util.concurrent.atomic.AtomicReference<java.util.concurrent.Future<org.springframework.test.web.servlet.MvcResult>>();
        try {
            new TransactionTemplate(transactions).executeWithoutResult(s->{
                // Deterministic test gate only: hold the business before starting the reader;
                // the real adjustment endpoint still performs all normal authorization/audit.
                jdbc.queryForObject("SELECT id FROM business_account WHERE id=? FOR UPDATE",Long.class,f.business());
                pending.set(pool.submit(()->mvc.perform(get(url).secure(true).cookie(reader.session())).andReturn()));
                long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);boolean waiting=false;
                while(System.nanoTime()<until) {
                    jdbc.execute("SELECT pg_stat_clear_snapshot()");
                    waiting=Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM pg_stat_activity WHERE pid<>pg_backend_pid() AND wait_event_type='Lock' AND query LIKE 'SELECT id FROM business_account WHERE id=%')",Boolean.class));
                    if(waiting)break;java.util.concurrent.locks.LockSupport.parkNanos(java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(20));
                }
                assertThat(waiting).as("report waits at business lock; done=%s, activity=%s",pending.get().isDone(),
                    jdbc.queryForList("SELECT state,wait_event_type,wait_event,query FROM pg_stat_activity WHERE datname=current_database() AND pid<>pg_backend_pid()")).isTrue();
                try {
                    var r=operation().put("version",0).put("netDelta",-2000).put("reason","OUTAGE").put("evidenceReference","concurrent-outage");
                    mvc.perform(write(post(f.base()+"/invoices/"+id+"/adjustments"),f.cookies()).content(r.toString())).andExpect(status().isOk());
                }catch(Exception e){throw new IllegalStateException(e);}
            });
            var conflicted=pending.get().get(20,java.util.concurrent.TimeUnit.SECONDS);
            assertThat(conflicted.getResponse().getStatus()).isEqualTo(409);
            assertThat(mapper.readTree(conflicted.getResponse().getContentAsString()).path("code").asText()).isEqualTo("BILLING_CONFLICT");
            mvc.perform(get(url).secure(true).cookie(reader.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.invoice.total").value(8800)).andExpect(jsonPath("$.data.history.items[1].after.total").value(8800))
                .andExpect(jsonPath("$.data.invoice.originalNet").value(10000));
        } finally {pool.shutdownNow();}
    }
    BusinessPerformanceService performance() {
        var target=new CurrentPerformanceTargetResolver(jdbc,new CurrentInquiryRecipientAccess(jdbc,app,listings,partners));
        return new BusinessPerformanceService(jdbc,clock,new MetricsPolicy(true,7,"synthetic-consent",true),new PerformancePolicy(true,1000,50,3600,600,Set.of()),target,access,new InquiryPolicy(false,0,null,null,null,false));
    }
    long member(){
        long id=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        jdbc.update("INSERT INTO service_metric_consent(member_id,version,agreed_at) VALUES (?,'synthetic-consent',?)",id,java.sql.Timestamp.from(clock.instant().minusSeconds(3600)));return id;
    }
}
