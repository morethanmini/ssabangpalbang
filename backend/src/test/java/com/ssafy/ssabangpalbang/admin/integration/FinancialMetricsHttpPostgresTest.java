package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.billing.*;
import com.ssafy.ssabangpalbang.inquiry.workflow.InquiryPolicy;
import com.ssafy.ssabangpalbang.metrics.FinancialMetricsService;
import com.ssafy.ssabangpalbang.metrics.AdminFinancialMetricsController;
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
@Import({AdminFinancialMetricsController.class,FinancialMetricsService.class,BillingService.class,BillingSourceService.class,
    BillingPolicy.Registration.class,InquiryPolicy.Registration.class,AdminBillingController.class})
class FinancialMetricsHttpPostgresTest extends BmAdminIntegrationTestSupport {
    static final String URL="/api/v1/admin/bm/metrics/financial?from=2026-11-01&to=2026-11-04";
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    @BeforeEach void reportDate() { clock.advance(java.time.Duration.ofDays(10)); }
    @Test void realBmCookieCanReadExplicitTestFactsButDefaultNeverClaimsProductionZero()throws Exception {
        var c=loginBm();var b=businessRequest();((ObjectNode)b.get("details")).put("businessType","DEVELOPER_ADVERTISER");
        long business=data(mvc.perform(write(post(BUSINESSES),c).content(b.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,business,0,"PENDING_REVIEW");businessState(c,business,1,"ACTIVE");
        var ad=mapper.createObjectNode().put("businessId",business).put("clientRequestId",UUID.randomUUID().toString());ad.set("details",mapper.valueToTree(completeCampaign()));
        long campaign=data(mvc.perform(write(post(CAMPAIGNS),c).content(ad.toString())).andExpect(status().isCreated()).andReturn()).path("campaignId").asLong();
        String base=BUSINESSES+"/"+business+"/billing/contracts";
        var r=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true);
        r.putObject("terms").put("kind","PRESALE").put("resourceId",campaign).put("reference","synthetic-contract").put("version","v1")
            .put("startsOn","2026-10-01").put("endsOn","2026-11-01").put("unitPriceKrw",10000).put("vatBps",1000).put("taxRounding","DOWN")
            .put("scopeReference","s").put("billingCycleReference","c").put("duplicatePolicyReference","d")
            .put("objectionPolicyReference","o").put("adjustmentPolicyReference","a").put("evidenceReference","e");
        String id=data(mvc.perform(write(post(base),c).content(r.toString())).andExpect(status().isCreated()).andReturn()).path("id").asText();
        var sign=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("testOnly",true).put("evidenceReference","synthetic-signature");
        mvc.perform(write(post(base+"/"+id+"/sign"),c).content(sign.toString())).andExpect(status().isOk());
        mvc.perform(get(URL+"&businessId="+business).secure(true).cookie(c.session())).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.data.mode").value("PRODUCTION"))
            .andExpect(jsonPath("$.data.available").value(false)).andExpect(jsonPath("$.data.cash").doesNotExist()).andExpect(jsonPath("$.data.rows").isEmpty());
        var result=mvc.perform(get(URL+"&businessId="+business+"&mode=TEST_ONLY").secure(true).cookie(c.session()))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data.available").value(true)).andExpect(jsonPath("$.data.rows[0].events").value(1))
            .andExpect(jsonPath("$.data.rows[0].eventType").value("CONTRACT_SIGNED"))
            .andExpect(jsonPath("$.data.cash.netReceivedKrw").value("0")).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("memberId","actorAdminId","synthetic-signature","01012345678");
    }
    @Test void anonymousAppTokenAndNonBmCookieAreDenied()throws Exception {
        when(appTokens.parseAccessToken("synthetic-app")).thenReturn(1L);
        mvc.perform(get(URL).secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get(URL).secure(true).header("Authorization","Bearer synthetic-app")).andExpect(status().isUnauthorized());
        var other=newAccount(AdminPermission.COMMUNITY);var c=login(other.getLoginId(),PASSWORD);
        mvc.perform(get(URL).secure(true).cookie(c.session())).andExpect(status().isForbidden());
    }
    @Test void revokedPermissionIsRecheckedOnTheNextRead()throws Exception {
        var c=loginBm();
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",adminId);
        mvc.perform(get(URL).secure(true).cookie(c.session())).andExpect(status().isForbidden());
    }
    @Test void inputValidationAndEmptyTestReportAreExplicit()throws Exception {
        var c=loginBm();
        mvc.perform(get("/api/v1/admin/bm/metrics/financial?from=2026-11-02&to=2026-11-01").secure(true).cookie(c.session())).andExpect(status().isBadRequest());
        mvc.perform(get(URL+"&mode=LIVE").secure(true).cookie(c.session())).andExpect(status().isBadRequest());
        mvc.perform(get(URL+"&businessId=-1").secure(true).cookie(c.session())).andExpect(status().isBadRequest());
        mvc.perform(get(URL+"&businessId=9223372036854775807").secure(true).cookie(c.session())).andExpect(status().isNotFound());
        mvc.perform(get(URL+"&mode=TEST_ONLY").secure(true).cookie(c.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.available").value(true));
    }
}
