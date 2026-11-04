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
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("postgres") @Testcontainers
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
    "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true","app.billing.enabled=true"})
@Import({BillingService.class,BillingSourceService.class,BillingPolicy.Registration.class,InquiryPolicy.Registration.class,AdminBillingController.class})
class BillingHttpPostgresTest extends BmAdminIntegrationTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    record Fixture(AdminCookies cookies,long business,long campaign) {String base(){return BUSINESSES+"/"+business+"/billing";}}
    Fixture fixture()throws Exception {
        var c=loginBm();var r=businessRequest();((ObjectNode)r.get("details")).put("businessType","DEVELOPER_ADVERTISER");
        long b=data(mvc.perform(write(post(BUSINESSES),c).content(r.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,b,0,"PENDING_REVIEW");businessState(c,b,1,"ACTIVE");
        var details=(ObjectNode)mapper.valueToTree(completeCampaign());
        details.put("startsAt","2026-09-30T15:00:00Z").put("endsAt","2026-10-31T15:00:00Z");
        details.putObject("contract").put("reference","synthetic-contract").put("version","v1")
            .put("startsAt","2026-09-30T15:00:00Z").put("endsAt","2026-10-31T15:00:00Z");
        var ad=mapper.createObjectNode().put("businessId",b).put("clientRequestId",UUID.randomUUID().toString());ad.set("details",details);
        long campaign=data(mvc.perform(write(post(CAMPAIGNS),c).content(ad.toString())).andExpect(status().isCreated()).andReturn()).path("campaignId").asLong();
        mvc.perform(write(patch(CAMPAIGNS+"/"+campaign+"/status"),c).content(mapper.createObjectNode().put("version",0).put("status","PENDING_REVIEW").put("reason","계약 자료 검토").toString())).andExpect(status().isOk());
        var review=mapper.createObjectNode().put("version",1).put("revision",1).put("decision","APPROVE").put("reason","계약 확인");
        review.putObject("checks").put("contract",true).put("rights",true).put("source",true).put("claims",true);review.putArray("evidenceReferences").add("synthetic-review");
        mvc.perform(write(post(CAMPAIGNS+"/"+campaign+"/reviews"),c).content(review.toString())).andExpect(status().isOk());
        return new Fixture(c,b,campaign);
    }
    ObjectNode contract(Fixture f) {
        var r=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true);
        r.putObject("terms").put("kind","PRESALE").put("resourceId",f.campaign()).put("reference","synthetic-contract").put("version","v1")
            .put("startsOn","2026-10-01").put("endsOn","2026-11-01").put("unitPriceKrw",10000).put("vatBps",1000).put("taxRounding","DOWN")
            .put("scopeReference","synthetic-scope").put("billingCycleReference","synthetic-cycle").put("duplicatePolicyReference","synthetic-duplicate")
            .put("objectionPolicyReference","synthetic-objection").put("adjustmentPolicyReference","synthetic-adjustment").put("evidenceReference","synthetic-evidence");return r;
    }
    String createdContract(Fixture f)throws Exception {return data(mvc.perform(write(post(f.base()+"/contracts"),f.cookies()).content(contract(f).toString())).andExpect(status().isCreated()).andReturn()).path("id").asText();}
    @Test void appTokensAnonymousAndNonBmAdminCannotReadFinancialRecords()throws Exception {
        var f=fixture();long before=count("bm_billing_contract");when(appTokens.parseAccessToken("synthetic-app")).thenReturn(1L);
        mvc.perform(get(f.base()+"/contracts").secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(f.base()+"/contracts").secure(true).header("Authorization","Bearer synthetic-app")).andExpect(status().isUnauthorized());
        var other=newAccount(AdminPermission.COMMUNITY);var c=login(other.getLoginId(),PASSWORD);
        mvc.perform(get(f.base()+"/contracts").secure(true).cookie(c.session())).andExpect(status().isForbidden());
        assertThat(count("bm_billing_contract")).isEqualTo(before);
    }
    @Test void csrfAndPermissionRevocationProtectEveryWrite()throws Exception {
        var f=fixture();String body=contract(f).toString();
        mvc.perform(post(f.base()+"/contracts").secure(true).cookie(f.cookies().session()).contentType("application/json").content(body)).andExpect(status().isForbidden());
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",adminId);
        mvc.perform(write(post(f.base()+"/contracts"),f.cookies()).content(body)).andExpect(status().isForbidden());
    }
    @Test void administratorCanSimulateContractInvoicePartialBankReconciliationAndCsv()throws Exception {
        var f=fixture();String id=createdContract(f);
        var sign=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("evidenceReference","synthetic-signature");
        mvc.perform(write(post(f.base()+"/contracts/"+id+"/sign"),f.cookies()).content(sign.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.signedAt").isNotEmpty());
        mvc.perform(get(f.base()+"/contracts/"+id+"/estimate?from=2026-10-01&to=2026-11-01").secure(true).cookie(f.cookies().session()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.amounts.total").value(11000));
        var draft=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("contractId",id).put("from","2026-10-01").put("to","2026-11-01");
        String invoice=data(mvc.perform(write(post(f.base()+"/invoices"),f.cookies()).content(draft.toString())).andExpect(status().isCreated()).andReturn()).path("id").asText();
        var issue=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("version",0).put("testOnly",true).put("action","ISSUE").put("evidenceReference","synthetic-issued");
        mvc.perform(write(post(f.base()+"/invoices/"+invoice+"/actions"),f.cookies()).content(issue.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.state").value("ISSUED"));
        var payment=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("version",1).put("testOnly",true).put("amount",5000).put("receivedAt",clock.instant().toString()).put("evidenceReference","synthetic-bank");
        mvc.perform(write(post(f.base()+"/invoices/"+invoice+"/payments"),f.cookies()).content(payment.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.paid").value(5000)).andExpect(jsonPath("$.data.balance").value(6000));
        mvc.perform(get(f.base()+"/invoices.csv?from=2026-10-01&to=2026-11-01").secure(true).cookie(f.cookies().session()))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(content().string(org.hamcrest.Matchers.containsString("TEST_ONLY")));
        assertThat(jdbc.queryForObject("SELECT actor_admin_id FROM bm_billing_operation WHERE action='PAYMENT'",Long.class)).isEqualTo(adminId);
    }
    @Test void resourceOwnershipAndBusinessScopedReadCannotBeBypassed()throws Exception {
        var f=fixture();String id=createdContract(f);var other=fixture();
        mvc.perform(get(other.base()+"/contracts/"+id).secure(true).cookie(other.cookies().session())).andExpect(status().isNotFound());
        var r=contract(other);((ObjectNode)r.get("terms")).put("resourceId",f.campaign());
        mvc.perform(write(post(other.base()+"/contracts"),other.cookies()).content(r.toString())).andExpect(status().isConflict());
    }
    @Test void productionFlagIsRejectedAndSameUuidCannotChangeContractTerms()throws Exception {
        var f=fixture();var r=contract(f);r.put("testOnly",false);
        mvc.perform(write(post(f.base()+"/contracts"),f.cookies()).content(r.toString())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BILLING_TEST_ONLY"));
        r.put("testOnly",true);mvc.perform(write(post(f.base()+"/contracts"),f.cookies()).content(r.toString())).andExpect(status().isCreated());
        ((ObjectNode)r.get("terms")).put("unitPriceKrw",20000);
        mvc.perform(write(post(f.base()+"/contracts"),f.cookies()).content(r.toString())).andExpect(status().isConflict());
    }
    @Test void auditHistoryIsBusinessScopedAndCursorPagedWithBeforeAfterEvidence()throws Exception {
        var f=fixture();String id=createdContract(f);
        var result=mvc.perform(get(f.base()+"/contracts/"+id+"/history?after=0&size=1").secure(true).cookie(f.cookies().session()))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data[0].action").value("CONTRACT"))
            .andExpect(jsonPath("$.data[0].after.testOnly").value(true)).andReturn();
        long cursor=data(result).get(0).path("id").asLong();
        mvc.perform(get(f.base()+"/contracts/"+id+"/history?after="+cursor+"&size=1").secure(true).cookie(f.cookies().session()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data").isEmpty());
        var other=fixture();mvc.perform(get(other.base()+"/contracts/"+id+"/history").secure(true).cookie(other.cookies().session())).andExpect(status().isNotFound());
    }
    @Test void fractionalWonIsRejectedRatherThanSilentlyTruncated()throws Exception {
        var f=fixture();var r=contract(f);((ObjectNode)r.get("terms")).put("unitPriceKrw",10000.5);
        mvc.perform(write(post(f.base()+"/contracts"),f.cookies()).content(r.toString())).andExpect(status().isBadRequest());
    }
    @Test void fractionalVatBasisPointsAreRejectedRatherThanSilentlyTruncated()throws Exception {
        var f=fixture();var r=contract(f);((ObjectNode)r.get("terms")).put("vatBps",1000.5);
        mvc.perform(write(post(f.base()+"/contracts"),f.cookies()).content(r.toString())).andExpect(status().isBadRequest());
    }
}
