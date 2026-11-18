package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.billing.*;
import com.ssafy.ssabangpalbang.inquiry.workflow.InquiryPolicy;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("postgres") @Testcontainers
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
    "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true","app.billing.enabled=true"})
@Import({BillingService.class,BillingSourceService.class,BillingPolicy.Registration.class,InquiryPolicy.Registration.class,
    AdminBillingController.class,PresaleReconciliationService.class,AdminPresaleReconciliationController.class,
    BrokerReconciliationService.class,AdminBrokerReconciliationController.class})
class PresaleReconciliationHttpPostgresTest extends BmAdminIntegrationTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p) {
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    record Fixture(AdminCookies cookies,long admin,long business,long campaign,String contract,String invoice) {
        String billing(){return BUSINESSES+"/"+business+"/billing";}
        String report(){return billing()+"/invoices/"+invoice+"/presale-reconciliation";}
    }
    Fixture fixture()throws Exception {
        var c=loginBm();long actor=adminId;var business=businessRequest();((ObjectNode)business.get("details")).put("businessType","DEVELOPER_ADVERTISER");
        long b=data(mvc.perform(write(post(BUSINESSES),c).content(business.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,b,0,"PENDING_REVIEW");businessState(c,b,1,"ACTIVE");
        var ad=mapper.createObjectNode().put("businessId",b).put("clientRequestId",UUID.randomUUID().toString());
        var details=mapper.valueToTree(completeCampaign());
        ((ObjectNode)details).put("startsAt","2026-10-21T15:00:00Z").put("endsAt","2026-10-22T15:00:00Z").put("budgetWon",11000);
        ((ObjectNode)details.get("contract")).put("reference","synthetic-contract").put("version","v1")
            .put("startsAt","2026-10-21T15:00:00Z").put("endsAt","2026-10-22T15:00:00Z");ad.set("details",details);
        long campaign=data(mvc.perform(write(post(CAMPAIGNS),c).content(ad.toString())).andExpect(status().isCreated()).andReturn()).path("campaignId").asLong();
        var r=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true);
        r.putObject("terms").put("kind","PRESALE").put("resourceId",campaign).put("reference","synthetic-contract").put("version","v1")
            .put("startsOn","2026-10-22").put("endsOn","2026-10-23").put("unitPriceKrw",10000).put("vatBps",1000).put("taxRounding","DOWN")
            .put("scopeReference","synthetic-scope").put("billingCycleReference","synthetic-cycle").put("duplicatePolicyReference","synthetic-duplicate")
            .put("objectionPolicyReference","synthetic-objection").put("adjustmentPolicyReference","synthetic-adjustment").put("evidenceReference","synthetic-evidence");
        String base=BUSINESSES+"/"+b+"/billing";
        String contract=data(mvc.perform(write(post(base+"/contracts"),c).content(r.toString())).andExpect(status().isCreated()).andReturn()).path("id").asText();
        var sign=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("evidenceReference","synthetic-sign");
        mvc.perform(write(post(base+"/contracts/"+contract+"/sign"),c).content(sign.toString())).andExpect(status().isOk());
        var draft=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("contractId",contract).put("from","2026-10-22").put("to","2026-10-23");
        String invoice=data(mvc.perform(write(post(base+"/invoices"),c).content(draft.toString())).andExpect(status().isCreated()).andReturn()).path("id").asText();
        return new Fixture(c,actor,b,campaign,contract,invoice);
    }
    org.springframework.test.web.servlet.ResultActions report(Fixture f)throws Exception {
        return mvc.perform(get(f.report()).secure(true).cookie(f.cookies().session()));
    }
    void event(Fixture f,long resource,Instant at,String type,String quality,String reason,Instant expiry) {
        long member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        jdbc.update("INSERT INTO business_performance_event(event_id,member_id,business_id,kind,resource_id,placement,event_type,quality,exclusion_reason,fingerprint,occurred_at,received_at,expires_at) VALUES (?,?,?,'PRESALE',?,'MAP',?,?,?,repeat('a',64),?,?,?)",
            UUID.randomUUID(),member,f.business(),resource,type,quality,reason,Timestamp.from(at),Timestamp.from(clock.instant()),Timestamp.from(expiry));
    }
    @Test void retainedPerformanceIsCampaignScopedAndUsesHalfOpenKstInvoiceDates()throws Exception {
        var f=fixture();var start=Instant.parse("2026-10-21T15:00:00Z");var end=Instant.parse("2026-10-22T15:00:00Z");var expiry=clock.instant().plusSeconds(86400);
        event(f,f.campaign(),start,"AD_IMPRESSION","QUALIFIED",null,expiry);
        event(f,f.campaign(),start.plusSeconds(1),"AD_CLICK","EXCLUDED","DUPLICATE",expiry);
        event(f,f.campaign(),start.minusSeconds(1),"AD_IMPRESSION","QUALIFIED",null,expiry);
        event(f,f.campaign(),end,"AD_IMPRESSION","QUALIFIED",null,expiry);
        event(f,f.campaign()+999,start,"AD_IMPRESSION","QUALIFIED",null,expiry);
        event(f,f.campaign(),start.plusSeconds(2),"AD_IMPRESSION","QUALIFIED",null,clock.instant());
        report(f).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data.mode").value("TEST_ONLY")).andExpect(jsonPath("$.data.liveBillingEnabled").value(false))
            .andExpect(jsonPath("$.data.checks.mismatches").isEmpty()).andExpect(jsonPath("$.data.checks.budgetStatus").value("WITHIN_LIMIT"))
            .andExpect(jsonPath("$.data.campaign.contractStartsAt").value("2026-10-21T15:00:00Z"))
            .andExpect(jsonPath("$.data.campaign.contractEndsAt").value("2026-10-22T15:00:00Z"))
            .andExpect(jsonPath("$.data.performance.observedImpressions").value(1)).andExpect(jsonPath("$.data.performance.qualifiedImpressions").value(1))
            .andExpect(jsonPath("$.data.performance.observedClicks").value(1)).andExpect(jsonPath("$.data.performance.qualifiedClicks").value(0))
            .andExpect(jsonPath("$.data.performance.excludedEvents").value(1)).andExpect(jsonPath("$.data.performance.retentionLimited").value(true))
            .andExpect(jsonPath("$.data.invoice.originalNet").value(10000)).andExpect(jsonPath("$.data.invoice.total").value(11000));
    }
    @Test void zeroRetainedEventsAndPausedCampaignRequireReviewWithoutAutomaticCredit()throws Exception {
        var f=fixture();jdbc.update("UPDATE presale_campaign SET status='SUSPENDED' WHERE id=?",f.campaign());
        report(f).andExpect(status().isOk()).andExpect(jsonPath("$.data.reviewReasons",org.hamcrest.Matchers.hasItems("NO_RETAINED_IMPRESSIONS","CAMPAIGN_NOT_APPROVED","MANUAL_ADJUSTMENT_REVIEW_REQUIRED")))
            .andExpect(jsonPath("$.data.invoice.total").value(11000)).andExpect(jsonPath("$.data.invoice.state").value("DRAFT"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_billing_adjustment WHERE invoice_id=?",Long.class,UUID.fromString(f.invoice()))).isZero();
    }
    @Test void manualOutageCreditPreservesOriginalAmountAndPagedBeforeAfterEvidence()throws Exception {
        var f=fixture();var r=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("version",0)
            .put("netDelta",-2000).put("reason","OUTAGE").put("evidenceReference","synthetic-outage");
        mvc.perform(write(post(f.billing()+"/invoices/"+f.invoice()+"/adjustments"),f.cookies()).content(r.toString())).andExpect(status().isOk());
        report(f).andExpect(status().isOk()).andExpect(jsonPath("$.data.checks.mismatches").isEmpty())
            .andExpect(jsonPath("$.data.checks.expectedOriginal.total").value(11000)).andExpect(jsonPath("$.data.invoice.total").value(8800))
            .andExpect(jsonPath("$.data.history.items[1].action").value("ADJUST"))
            .andExpect(jsonPath("$.data.history.items[1].before.total").value(11000)).andExpect(jsonPath("$.data.history.items[1].after.total").value(8800));
        var payload=data(report(f).andReturn());long cursor=payload.path("history").path("items").get(1).path("id").asLong();
        mvc.perform(get(f.report()+"?after="+cursor).secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.history.items").isEmpty());
    }
    @Test void reportIsReadOnlyAndReplayCannotDoubleBillThePeriod()throws Exception {
        var f=fixture();long invoices=count("bm_billing_invoice"),operations=count("bm_billing_operation");
        report(f).andExpect(status().isOk());report(f).andExpect(status().isOk());
        assertThat(count("bm_billing_invoice")).isEqualTo(invoices);assertThat(count("bm_billing_operation")).isEqualTo(operations);
        var r=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("contractId",f.contract()).put("from","2026-10-22").put("to","2026-10-23");
        mvc.perform(write(post(f.billing()+"/invoices"),f.cookies()).content(r.toString())).andExpect(status().isConflict());
    }
    @Test void financialEvidenceIsNotAvailableToAnonymousAppTokensOrOtherAdminRoles()throws Exception {
        var f=fixture();when(appTokens.parseAccessToken("synthetic-app")).thenReturn(1L);
        mvc.perform(get(f.report()).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(f.report()).secure(true).header("Authorization","Bearer synthetic-app")).andExpect(status().isUnauthorized());
        var account=newAccount(AdminPermission.COMMUNITY);var other=login(account.getLoginId(),PASSWORD);
        mvc.perform(get(f.report()).secure(true).cookie(other.session())).andExpect(status().isForbidden());
    }
    @Test void crossBusinessAndRevokedBmPermissionAreRejected()throws Exception {
        var f=fixture();var other=fixture();
        mvc.perform(get(other.billing()+"/invoices/"+f.invoice()+"/presale-reconciliation").secure(true).cookie(other.cookies().session())).andExpect(status().isNotFound());
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",f.admin());
        report(f).andExpect(status().isForbidden());
    }
    @Test void taxInclusiveOverrunIsVisibleRatherThanTreatedAsAnUnknownPolicy()throws Exception {
        var f=fixture();jdbc.update("UPDATE presale_campaign_revision SET details=jsonb_set(details,'{budgetWon}','10500'::jsonb) WHERE campaign_id=? AND revision=1",f.campaign());
        report(f).andExpect(status().isOk()).andExpect(jsonPath("$.data.checks.budgetStatus").value("EXCEEDED"))
            .andExpect(jsonPath("$.data.reviewReasons",org.hamcrest.Matchers.hasItem("BUDGET_EXCEEDED")));
    }
    @Test void negativeCursorAndDeletedCampaignCannotBePresentedAsClearEvidence()throws Exception {
        var f=fixture();
        mvc.perform(get(f.report()+"?after=-1").secure(true).cookie(f.cookies().session())).andExpect(status().isBadRequest());
        jdbc.update("UPDATE presale_campaign SET deleted_at=?,deleted_by_admin_id=? WHERE id=?",Timestamp.from(clock.instant()),f.admin(),f.campaign());
        report(f).andExpect(status().isOk()).andExpect(jsonPath("$.data.reviewReasons",org.hamcrest.Matchers.hasItems("CAMPAIGN_DELETED","SOURCE_CHANGED")))
            .andExpect(jsonPath("$.data.invoice.originalNet").value(10000));
    }
    @Test void historyBeyondOneHundredRecordsHasAnExplicitNextCursor()throws Exception {
        var f=fixture();
        // Controlled history fixtures exercise cursor bounds, not the mutation APIs (covered separately).
        for(int n=0;n<100;n++)jdbc.update("INSERT INTO bm_billing_operation(business_id,request_id,fingerprint,action,entity_id,actor_admin_id,after_state,evidence_reference,created_at) VALUES (?,?,repeat('a',64),'HOLD',?,?,CAST(? AS jsonb),'synthetic-page',?)",
            f.business(),UUID.randomUUID(),UUID.fromString(f.invoice()),f.admin(),"{\"testOnly\":true}",Timestamp.from(clock.instant()));
        var first=data(report(f).andExpect(status().isOk()).andExpect(jsonPath("$.data.history.items.length()").value(100)).andReturn());
        long cursor=first.path("history").path("nextAfter").asLong();assertThat(cursor).isPositive();
        mvc.perform(get(f.report()+"?after="+cursor).secure(true).cookie(f.cookies().session())).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.history.items.length()").value(1)).andExpect(jsonPath("$.data.history.nextAfter").isEmpty());
    }
    @Test void shorterDeliveryPeriodRequiresReviewButNeverAutomaticallyProrates()throws Exception {
        var f=fixture();
        jdbc.update("UPDATE presale_campaign_revision SET details=jsonb_set(details,'{startsAt}','\"2026-10-21T15:00:01Z\"'::jsonb) WHERE campaign_id=? AND revision=1",f.campaign());
        report(f).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.reviewReasons",org.hamcrest.Matchers.hasItem("CAMPAIGN_DELIVERY_PERIOD_REVIEW_REQUIRED")))
            .andExpect(jsonPath("$.data.checks.expectedOriginal.total").value(11000))
            .andExpect(jsonPath("$.data.invoice.total").value(11000));
    }
    @Test void presaleInvoiceCannotBePresentedAsBrokerMonthlyEvidence()throws Exception {
        var f=fixture();
        mvc.perform(get(f.billing()+"/invoices/"+f.invoice()+"/broker-reconciliation").secure(true).cookie(f.cookies().session()))
            .andExpect(status().isBadRequest());
    }
}
