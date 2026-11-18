package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import com.ssafy.ssabangpalbang.metrics.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.time.Duration;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("postgres") @Testcontainers
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
    "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true",
    "ssabangpalbang.advertising.presale.delivery-enabled=true",
    "app.inquiry.enabled=true","app.inquiry.cleanup-enabled=true","app.inquiry.evidence-retention-days=30",
    "app.inquiry.consent-version=synthetic-v1","app.inquiry.consent-notice=synthetic approved notice",
    "app.inquiry.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@Import({InquiryWorkflowService.class,InquiryMetricRecorder.class,InquiryCipher.class,CurrentInquiryRecipientAccess.class,
    InquiryWorkflowController.class,InquiryPolicy.Registration.class,ServiceMetricsService.class,MetricsPolicy.Registration.class})
class PresaleInquiryHttpPostgresTest extends BmAdminIntegrationTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    static final String APP="/api/v1/advertising/inquiries";
    @BeforeEach void date(){clock.advance(Duration.ofDays(10));}
    record Fixture(AdminCookies cookie,long business,long campaign,long member) {String terms(){return APP+"/presale/"+campaign+"/terms";}}
    Fixture fixture(boolean approved)throws Exception {
        var c=loginBm();var b=businessRequest();((ObjectNode)b.path("details")).put("businessType","DEVELOPER_ADVERTISER");
        long business=data(mvc.perform(write(post(BUSINESSES),c).content(b.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,business,0,"PENDING_REVIEW");businessState(c,business,1,"ACTIVE");
        var r=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("businessId",business);
        ObjectNode d=mapper.valueToTree(completeCampaign());d.put("startsAt",clock.instant().minusSeconds(60).toString()).put("endsAt",clock.instant().plusSeconds(600).toString());r.set("details",d);
        long campaign=data(mvc.perform(write(post(CAMPAIGNS),c).content(r.toString())).andExpect(status().isCreated()).andReturn()).path("campaignId").asLong();
        if(approved){
            mvc.perform(write(patch(CAMPAIGNS+"/"+campaign+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"synthetic\"}")).andExpect(status().isOk());
            mvc.perform(write(post(CAMPAIGNS+"/"+campaign+"/reviews"),c).content("{\"version\":1,\"revision\":1,\"decision\":\"APPROVE\",\"reason\":\"synthetic\",\"checks\":{\"contract\":true,\"rights\":true,\"source\":true,\"claims\":true},\"evidenceReferences\":[\"synthetic\"]}")).andExpect(status().isOk());
        }
        long member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        when(appTokens.parseAccessToken("synthetic-presale-user")).thenReturn(member);
        return new Fixture(c,business,campaign,member);
    }
    JsonNode terms(Fixture f)throws Exception {return data(mvc.perform(get(f.terms()).header("Authorization","Bearer synthetic-presale-user"))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn());}
    ObjectNode request(Fixture f,JsonNode terms) {
        return mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("kind","PRESALE").put("resourceId",f.campaign())
            .put("recipientBusinessId",terms.path("recipientBusinessId").asLong()).put("consentVersion",terms.path("version").asText())
            .put("agreed",true).put("contactConfirmed",true).put("displayName","synthetic").put("phone","01000000000");
    }
    @Test void campaignResolvesActualRecipientWithoutAClientSuppliedBusinessId()throws Exception {
        var f=fixture(true);var t=terms(f);
        assertThat(t.path("recipientBusinessId").asLong()).isEqualTo(f.business());assertThat(t.path("resourceId").asLong()).isEqualTo(f.campaign());
        assertThat(t.path("kind").asText()).isEqualTo("PRESALE");assertThat(t.path("version").asText()).isEqualTo("synthetic-v1");
        assertThat(t.toString()).doesNotContain("contactPhone","contactName","encryptionKey","01012345678");
        mvc.perform(get(f.terms()+"?recipientBusinessId=9223372036854775807").header("Authorization","Bearer synthetic-presale-user"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.recipientBusinessId").value(f.business()));
    }
    @Test void verifiedTermsBindSubmissionAndReplayToOneOwnedInquiry()throws Exception {
        var f=fixture(true);var r=request(f,terms(f));
        var first=data(mvc.perform(post(APP).header("Authorization","Bearer synthetic-presale-user").contentType("application/json").content(r.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.deliveryStatus").value("NOT_DELIVERED")).andReturn());
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-presale-user").contentType("application/json").content(r.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(first.path("id").asText()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry WHERE member_id=? AND request_id=?",Long.class,f.member(),UUID.fromString(r.path("requestId").asText()))).isEqualTo(1);
        assertThat(first.toString()).doesNotContain("01000000000","synthetic approved notice","contactCiphertext");
    }
    @ParameterizedTest @ValueSource(strings={"DRAFT","EXPIRED","SUSPENDED"})
    void ineligibleTargetsNeverReturnConsentTerms(String state)throws Exception {
        var f=fixture(!state.equals("DRAFT"));
        if(state.equals("EXPIRED"))clock.advance(Duration.ofSeconds(600));
        if(state.equals("SUSPENDED"))mvc.perform(write(patch(CAMPAIGNS+"/"+f.campaign()+"/status"),f.cookie()).content("{\"version\":2,\"status\":\"SUSPENDED\",\"reason\":\"synthetic\"}")).andExpect(status().isOk());
        mvc.perform(get(f.terms()).header("Authorization","Bearer synthetic-presale-user")).andExpect(status().isNotFound());
    }
    @Test void targetSuspendedAfterConsentCannotAcceptANewInquiry()throws Exception {
        var f=fixture(true);var r=request(f,terms(f));
        mvc.perform(write(patch(CAMPAIGNS+"/"+f.campaign()+"/status"),f.cookie()).content("{\"version\":2,\"status\":\"SUSPENDED\",\"reason\":\"synthetic\"}")).andExpect(status().isOk());
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-presale-user").contentType("application/json").content(r.toString())).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry WHERE request_id=?",Long.class,UUID.fromString(r.path("requestId").asText()))).isZero();
    }
    @Test void forgedRecipientAndConsentRefusalCannotBeSubmitted()throws Exception {
        var f=fixture(true);var r=request(f,terms(f));
        var other=fixture(true);r.put("recipientBusinessId",other.business());
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-presale-user").contentType("application/json").content(r.toString())).andExpect(status().isConflict());
        r.put("recipientBusinessId",f.business()).put("agreed",false);
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-presale-user").contentType("application/json").content(r.toString())).andExpect(status().isBadRequest());
    }
    @Test void appJwtAndValidPositiveCampaignAreRequired()throws Exception {
        var f=fixture(true);
        mvc.perform(get(f.terms())).andExpect(status().isUnauthorized());
        mvc.perform(get(f.terms()).secure(true).cookie(f.cookie().session())).andExpect(status().isUnauthorized());
        mvc.perform(get(APP+"/presale/0/terms").header("Authorization","Bearer synthetic-presale-user")).andExpect(status().isBadRequest());
        mvc.perform(get(APP+"/presale/9223372036854775807/terms").header("Authorization","Bearer synthetic-presale-user")).andExpect(status().isNotFound());
    }
}
