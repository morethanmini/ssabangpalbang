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
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Tag("postgres") @Testcontainers
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
    "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true",
    "ssabangpalbang.advertising.listing.delivery-enabled=true",
    "app.inquiry.enabled=true","app.inquiry.cleanup-enabled=true","app.inquiry.evidence-retention-days=30",
    "app.inquiry.consent-version=synthetic-v1","app.inquiry.consent-notice=synthetic approved notice",
    "app.inquiry.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@Import({InquiryWorkflowService.class,InquiryMetricRecorder.class,InquiryCipher.class,CurrentInquiryRecipientAccess.class,
    InquiryWorkflowController.class,InquiryPolicy.Registration.class,ServiceMetricsService.class,MetricsPolicy.Registration.class})
class ListingInquiryHttpPostgresTest extends ListingAdminHttpContract {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    static final String APP="/api/v1/advertising/inquiries";
    record Fixture(AdminCookies cookie,long business,long listing,long member){String terms(){return APP+"/listing/"+listing+"/terms";}}
    Fixture fixture(boolean approved)throws Exception {
        var c=loginBm();var row=create(c,request(c));long id=row.path("listingId").asLong();
        if(approved){var pending=pending(c,id);mvc.perform(write(post(LISTINGS+"/"+id+"/reviews"),c).content(review(pending).toString())).andExpect(status().isOk());}
        long member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        when(appTokens.parseAccessToken("synthetic-listing-user")).thenReturn(member);
        return new Fixture(c,row.path("businessId").asLong(),id,member);
    }
    JsonNode terms(Fixture f)throws Exception{return data(mvc.perform(get(f.terms()).header("Authorization","Bearer synthetic-listing-user"))
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn());}
    ObjectNode inquiry(Fixture f,JsonNode t){return mapper.createObjectNode().put("requestId",UUID.randomUUID().toString())
        .put("kind","BROKER_LISTING").put("resourceId",f.listing()).put("recipientBusinessId",t.path("recipientBusinessId").asLong())
        .put("consentVersion",t.path("version").asText()).put("agreed",true).put("contactConfirmed",true).put("displayName","synthetic").put("phone","01000000000");}
    @Test void listingResolvesTheActualOfficeBusinessWithoutClientRecipient()throws Exception {
        var f=fixture(true);var t=terms(f);
        assertThat(t.path("kind").asText()).isEqualTo("BROKER_LISTING");assertThat(t.path("resourceId").asLong()).isEqualTo(f.listing());
        assertThat(t.path("recipientBusinessId").asLong()).isEqualTo(f.business());
        assertThat(t.toString()).doesNotContain("contactPhone","contactName","encryptionKey","02-1234-5678");
        mvc.perform(get(f.terms()+"?recipientBusinessId=99999").header("Authorization","Bearer synthetic-listing-user"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.recipientBusinessId").value(f.business()));
    }
    @Test void consentAndSameRequestReplayBindOneInquiryToTheListingOwner()throws Exception {
        var f=fixture(true);var r=inquiry(f,terms(f));
        var first=data(mvc.perform(post(APP).header("Authorization","Bearer synthetic-listing-user").contentType("application/json").content(r.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.deliveryStatus").value("NOT_DELIVERED")).andReturn());
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-listing-user").contentType("application/json").content(r.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value(first.path("id").asText()));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry WHERE member_id=? AND request_id=?",Long.class,f.member(),UUID.fromString(r.path("requestId").asText()))).isEqualTo(1);
        assertThat(first.toString()).doesNotContain("01000000000","contactCiphertext");
        long other=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        when(appTokens.parseAccessToken("other-listing-user")).thenReturn(other);
        mvc.perform(get(APP+"/"+first.path("id").asText()).header("Authorization","Bearer other-listing-user")).andExpect(status().isNotFound());
    }
    @ParameterizedTest @ValueSource(strings={"SUSPEND","COMPLETE"})
    void lifecycleStopAfterConsentRejectsTermsAndNewSubmission(String action)throws Exception {
        var f=fixture(true);var r=inquiry(f,terms(f));
        var command=mapper.createObjectNode().put("version",2).put("action",action).put("reason","synthetic stop");
        if(action.equals("COMPLETE"))command.put("evidenceReference","synthetic-completion");
        mvc.perform(write(post(LISTINGS+"/"+f.listing()+"/lifecycle"),f.cookie()).content(command.toString())).andExpect(status().isOk());
        mvc.perform(get(f.terms()).header("Authorization","Bearer synthetic-listing-user")).andExpect(status().isNotFound());
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-listing-user").contentType("application/json").content(r.toString())).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry WHERE request_id=?",Long.class,UUID.fromString(r.path("requestId").asText()))).isZero();
    }
    @Test void foreignRecipientAndMissingConsentCannotCreateInquiry()throws Exception {
        var f=fixture(true);var r=inquiry(f,terms(f));var other=fixture(true);
        r.put("recipientBusinessId",other.business());
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-listing-user").contentType("application/json").content(r.toString())).andExpect(status().isConflict());
        r.put("recipientBusinessId",f.business()).put("agreed",false);
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-listing-user").contentType("application/json").content(r.toString())).andExpect(status().isBadRequest());
    }
    @Test void appJwtPositiveIdAndApprovedListingAreRequired()throws Exception {
        var f=fixture(false);
        mvc.perform(get(f.terms())).andExpect(status().isUnauthorized());
        mvc.perform(get(f.terms()).secure(true).cookie(f.cookie().session())).andExpect(status().isUnauthorized());
        mvc.perform(get(f.terms()).header("Authorization","Bearer synthetic-listing-user")).andExpect(status().isNotFound());
        mvc.perform(get(APP+"/listing/0/terms").header("Authorization","Bearer synthetic-listing-user")).andExpect(status().isBadRequest());
        mvc.perform(get(APP+"/listing/9223372036854775807/terms").header("Authorization","Bearer synthetic-listing-user")).andExpect(status().isNotFound());
    }
}
