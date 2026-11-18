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

/** FE-025: real cookie/JWT filters/controllers, migrated PostgreSQL and recipient eligibility. */
@Tag("postgres") @Testcontainers
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
    "spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true",
    "app.inquiry.enabled=true","app.inquiry.cleanup-enabled=true","app.inquiry.evidence-retention-days=30",
    "app.inquiry.consent-version=synthetic-v1","app.inquiry.consent-notice=synthetic approved notice",
    "app.inquiry.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@Import({InquiryWorkflowService.class,InquiryMetricRecorder.class,InquiryCipher.class,CurrentInquiryRecipientAccess.class,
    InquiryWorkflowController.class,AdminInquiryWorkflowController.class,InquiryPolicy.Registration.class,
    ServiceMetricsService.class,MetricsPolicy.Registration.class})
class PartnerInquiryHttpPostgresTest extends BmAdminIntegrationTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    static final String APP="/api/v1/advertising/inquiries", ADMIN="/api/v1/admin/bm/inquiries", PARTNERS="/api/v1/admin/bm/partners";
    record Fixture(AdminCookies cookies,long business,long profile,long member,String bearer,String name) {}
    Fixture fixture(String type)throws Exception {
        var c=loginBm();var br=businessRequest();String name="가상 업체 "+UUID.randomUUID();
        ((ObjectNode)br.path("details")).put("businessType",type).put("businessName",name);
        long business=data(mvc.perform(write(post(BUSINESSES),c).content(br.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,business,0,"PENDING_REVIEW");businessState(c,business,1,"ACTIVE");
        var r=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("businessId",business);
        var d=r.putObject("details").put("serviceType",type);d.putArray("serviceRegionCodes").add("11680");
        d.putObject("content").put("displayName","가상 제휴").put("introduction","가상 안내").put("publicContact","02-1234-5678")
            .putObject("contract").put("reference","synthetic-contract").put("version","v1")
            .put("startsAt",clock.instant().minusSeconds(60).toString()).put("endsAt",clock.instant().plusSeconds(3600).toString());
        long profile=data(mvc.perform(write(post(PARTNERS),c).content(r.toString())).andExpect(status().isCreated()).andReturn()).path("partnerId").asLong();
        mvc.perform(write(patch(PARTNERS+"/"+profile+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"synthetic\"}")).andExpect(status().isOk());
        mvc.perform(write(post(PARTNERS+"/"+profile+"/reviews"),c).content("{\"version\":1,\"businessVersion\":2,\"decision\":\"APPROVE\",\"reason\":\"synthetic\",\"evidenceReferences\":[\"synthetic\"],\"checks\":{\"contract\":true,\"rights\":true,\"contact\":true,\"priceGuidance\":true}}")).andExpect(status().isOk());
        long member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        String token=UUID.randomUUID().toString();when(appTokens.parseAccessToken(token)).thenReturn(member);
        return new Fixture(c,business,profile,member,"Bearer "+token,name);
    }
    ObjectNode body(Fixture f,String kind){return mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("kind",kind)
        .put("resourceId",f.profile()).put("recipientBusinessId",f.business()).put("consentVersion","synthetic-v1").put("agreed",true)
        .put("contactConfirmed",true).put("displayName","가상 신청자").put("phone","01000000000").put("desiredDistrict","11680");}
    JsonNode create(Fixture f,ObjectNode body)throws Exception{return data(mvc.perform(post(APP).header("Authorization",f.bearer())
        .contentType("application/json").content(body.toString())).andExpect(status().isOk()).andReturn());}

    @ParameterizedTest @ValueSource(strings={"MOVING","INTERIOR"})
    void serverResolvesOnePartnerKindRecipientAndCurrentServiceDistricts(String kind)throws Exception {
        var f=fixture(kind+"_PARTNER");
        mvc.perform(get(APP+"/partner/"+f.profile()+"/terms?recipientBusinessId=9223372036854775807&kind=PRESALE").header("Authorization",f.bearer()))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data.kind").value(kind)).andExpect(jsonPath("$.data.resourceId").value(f.profile()))
            .andExpect(jsonPath("$.data.recipientBusinessId").value(f.business())).andExpect(jsonPath("$.data.recipientName").value(f.name()))
            .andExpect(jsonPath("$.data.allowedDistrictCodes[0]").value("11680"));
    }
    @Test void optionalRequestDetailsAreEncryptedAuditedAndPurgedWithContact()throws Exception {
        var f=fixture("MOVING_PARTNER");var b=body(f,"MOVING").put("desiredDate","2026-10-24")
            .put("housingAreaSqm",84.50).put("requestNote","수납장 이동 문의\n일정은 상담 후 확인");
        var receipt=create(f,b);String id=receipt.path("id").asText();
        mvc.perform(get(ADMIN+"/"+id+"/contact").secure(true).cookie(f.cookies().session())).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.housingAreaSqm").value(84.5)).andExpect(jsonPath("$.data.requestNote").value("수납장 이동 문의\n일정은 상담 후 확인"));
        var cipher=jdbc.queryForObject("SELECT contact_ciphertext FROM bm_inquiry WHERE id=?",String.class,UUID.fromString(id));
        assertThat(cipher).doesNotContain("수납장","01000000000");
        mvc.perform(get(APP+"/"+id).header("Authorization",f.bearer())).andExpect(status().isOk())
            .andExpect(jsonPath("$.data.recipientName").value(f.name())).andExpect(jsonPath("$.data.housingAreaSqm").doesNotExist())
            .andExpect(jsonPath("$.data.requestNote").doesNotExist()).andExpect(jsonPath("$.data.phone").doesNotExist());
        var end=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("version",0).put("action","WITHDRAW")
            .put("recipientBusinessId",f.business()).put("confirmed",true);
        mvc.perform(post(APP+"/"+id+"/end").header("Authorization",f.bearer()).contentType("application/json").content(end.toString())).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT contact_ciphertext FROM bm_inquiry WHERE id=?",String.class,UUID.fromString(id))).isNull();
    }
    @ParameterizedTest @ValueSource(doubles={0,-1,1000.01,84.123})
    void rejectsInvalidAreaBeforeCreatingAnyInquiry(double area)throws Exception {
        var f=fixture("MOVING_PARTNER");var b=body(f,"MOVING").put("housingAreaSqm",area);
        mvc.perform(post(APP).header("Authorization",f.bearer()).contentType("application/json").content(b.toString())).andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry WHERE member_id=?",Long.class,f.member())).isZero();
    }
    @Test void unsupportedDistrictAndOversizeOrControlTextNeverCreateLead()throws Exception {
        var f=fixture("INTERIOR_PARTNER");var b=body(f,"INTERIOR").put("desiredDistrict","11710");
        mvc.perform(post(APP).header("Authorization",f.bearer()).contentType("application/json").content(b.toString())).andExpect(status().isConflict());
        b.put("desiredDistrict","11680").put("requestNote","x".repeat(501));
        mvc.perform(post(APP).header("Authorization",f.bearer()).contentType("application/json").content(b.toString())).andExpect(status().isBadRequest());
        b.put("requestNote","bad\u0001text");
        mvc.perform(post(APP).header("Authorization",f.bearer()).contentType("application/json").content(b.toString())).andExpect(status().isBadRequest());
    }
    @Test void optionalDetailsParticipateInIdempotencyWithoutBreakingLegacyFourFieldPayload()throws Exception {
        var f=fixture("MOVING_PARTNER");var old=body(f,"MOVING");var legacy=create(f,old);
        assertThat(create(f,old).path("id").asText()).isEqualTo(legacy.path("id").asText());
        mvc.perform(get(ADMIN+"/"+legacy.path("id").asText()+"/contact").secure(true).cookie(f.cookies().session()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.phone").value("01000000000"));
        var detailed=body(f,"MOVING").put("requestNote","가상 요청").put("housingAreaSqm",50);
        var first=create(f,detailed);assertThat(create(f,detailed).path("id").asText()).isEqualTo(first.path("id").asText());
        detailed.put("requestNote","변경한 요청");
        mvc.perform(post(APP).header("Authorization",f.bearer()).contentType("application/json").content(detailed.toString())).andExpect(status().isConflict());
    }
    @Test void partnerOnlyHistoryIsOwnedMinimizedAndStillReadableAfterBusinessSuspension()throws Exception {
        var f=fixture("MOVING_PARTNER");String id=create(f,body(f,"MOVING")).path("id").asText();
        jdbc.update("""
            INSERT INTO bm_inquiry(id,member_id,request_id,recipient_business_id,kind,resource_id,consent_version,consented_at,received_at,updated_at,fingerprint,evidence_retention_days)
            VALUES (?,?,?,?,'PRESALE',999,'synthetic-v1',now(),now(),now(),repeat('a',64),30)
            """,UUID.randomUUID(),f.member(),UUID.randomUUID(),f.business());
        businessState(f.cookies(),f.business(),2,"SUSPENDED");
        mvc.perform(get(APP+"?partnerOnly=true").header("Authorization",f.bearer())).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.data.length()").value(1))
            .andExpect(jsonPath("$.data[0].id").value(id)).andExpect(jsonPath("$.data[0].recipientName").value(f.name()));
        var other=fixture("MOVING_PARTNER");
        mvc.perform(get(APP+"/"+id+"?memberId="+f.member()).header("Authorization",other.bearer())).andExpect(status().isNotFound());
        mvc.perform(get(APP+"/partner/"+f.profile()+"/terms").header("Authorization",f.bearer())).andExpect(status().isConflict());
    }
}
