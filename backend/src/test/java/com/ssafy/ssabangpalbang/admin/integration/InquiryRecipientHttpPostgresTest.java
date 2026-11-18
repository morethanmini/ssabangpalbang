package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import org.junit.jupiter.api.*;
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
    "app.inquiry.enabled=true","app.inquiry.cleanup-enabled=true","app.inquiry.evidence-retention-days=30",
    "app.inquiry.consent-version=synthetic-v1","app.inquiry.consent-notice=synthetic notice",
    "app.inquiry.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
    "app.inquiry.qualification-enabled=true","app.inquiry.qualification-policy-version=synthetic-q1",
    "app.metrics.enabled=true","app.metrics.cleanup-enabled=true","app.metrics.retention-days=7","app.metrics.consent-version=synthetic-v1",
    "app.metrics.consent-notice=synthetic approved metrics notice",
    "app.business-metrics.enabled=true","app.business-metrics.minimum-visible-millis=1000","app.business-metrics.minimum-visible-percent=50",
    "app.business-metrics.attribution-seconds=3600","app.business-metrics.dedup-seconds=600"})
@Import({InquiryWorkflowService.class,InquiryMetricRecorder.class,InquiryCipher.class,CurrentInquiryRecipientAccess.class,
    InquiryWorkflowController.class,AdminInquiryWorkflowController.class,InquiryPolicy.Registration.class,
    com.ssafy.ssabangpalbang.metrics.AdminServiceMetricsController.class,
    com.ssafy.ssabangpalbang.metrics.ServiceMetricsService.class,
    com.ssafy.ssabangpalbang.metrics.MetricsPolicy.Registration.class,
    com.ssafy.ssabangpalbang.metrics.ServiceMetricsController.class,
    com.ssafy.ssabangpalbang.businessmetrics.BusinessPerformanceService.class,
    com.ssafy.ssabangpalbang.businessmetrics.BusinessPerformanceController.class,
    com.ssafy.ssabangpalbang.businessmetrics.AdminBusinessPerformanceController.class,
    com.ssafy.ssabangpalbang.businessmetrics.CurrentPerformanceTargetResolver.class,
    com.ssafy.ssabangpalbang.businessmetrics.PerformancePolicy.Registration.class})
class InquiryRecipientHttpPostgresTest extends BmAdminIntegrationTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    static final String APP="/api/v1/advertising/inquiries", ADMIN="/api/v1/admin/bm/inquiries", PARTNERS="/api/v1/admin/bm/partners";
    record Fixture(AdminCookies cookies,long business,long profile,long member) {}
    Fixture fixture()throws Exception {
        var c=loginBm();var br=businessRequest();
        long business=data(mvc.perform(write(post(BUSINESSES),c).content(br.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,business,0,"PENDING_REVIEW");businessState(c,business,1,"ACTIVE");
        var r=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("businessId",business);
        var d=r.putObject("details").put("serviceType","MOVING_PARTNER");d.putArray("serviceRegionCodes").add("11680");
        d.putObject("content").put("displayName","synthetic").put("introduction","synthetic").put("publicContact","02-1234-5678")
            .putObject("contract").put("reference","synthetic-contract").put("version","v1")
            .put("startsAt",clock.instant().minusSeconds(60).toString()).put("endsAt",clock.instant().plusSeconds(60).toString());
        long profile=data(mvc.perform(write(post(PARTNERS),c).content(r.toString())).andExpect(status().isCreated()).andReturn()).path("partnerId").asLong();
        mvc.perform(write(patch(PARTNERS+"/"+profile+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"synthetic\"}")).andExpect(status().isOk());
        mvc.perform(write(post(PARTNERS+"/"+profile+"/reviews"),c).content("{\"version\":1,\"businessVersion\":2,\"decision\":\"APPROVE\",\"reason\":\"synthetic\",\"evidenceReferences\":[\"synthetic\"],\"checks\":{\"contract\":true,\"rights\":true,\"contact\":true,\"priceGuidance\":true}}")).andExpect(status().isOk());
        long member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid",UUID.randomUUID().toString());
        when(appTokens.parseAccessToken("synthetic-inquiry-user")).thenReturn(member);
        return new Fixture(c,business,profile,member);
    }
    ObjectNode body(Fixture f){return mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("kind","MOVING")
        .put("resourceId",f.profile()).put("recipientBusinessId",f.business()).put("consentVersion","synthetic-v1").put("agreed",true)
        .put("contactConfirmed",true).put("displayName","synthetic").put("phone","01000000000").put("desiredDistrict","11680");}
    String create(Fixture f)throws Exception{return data(mvc.perform(post(APP).header("Authorization","Bearer synthetic-inquiry-user").contentType("application/json").content(body(f).toString())).andExpect(status().isOk()).andReturn()).path("id").asText();}
    @Test void qualificationUsesRealBmSessionCsrfAndStoredRecipientThenDisputeHoldsCandidate()throws Exception {
        var f=fixture();String id=create(f);
        var a=mapper.createObjectNode().put("requestId",UUID.randomUUID().toString()).put("version",0)
            .put("action","CONTACT_REACHABLE").put("recipientBusinessId",f.business()).put("confirmed",true);
        mvc.perform(write(post(ADMIN+"/"+id+"/actions"),f.cookies()).content(a.toString())).andExpect(status().isOk());
        a.put("requestId",UUID.randomUUID().toString()).put("version",1).put("action","DELIVER");
        mvc.perform(write(post(ADMIN+"/"+id+"/actions"),f.cookies()).content(a.toString())).andExpect(status().isOk());
        a.put("requestId",UUID.randomUUID().toString()).put("version",2).put("action","RECIPIENT_ACCEPT");
        mvc.perform(post(ADMIN+"/"+id+"/actions").secure(true).cookie(f.cookies().session()).contentType("application/json").content(a.toString())).andExpect(status().isForbidden());
        mvc.perform(post(ADMIN+"/"+id+"/actions").header("Authorization","Bearer synthetic-inquiry-user").contentType("application/json").content(a.toString())).andExpect(status().isForbidden());
        mvc.perform(write(post(ADMIN+"/"+id+"/actions"),f.cookies()).content(a.toString()))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data.acceptanceStatus").value("ACCEPTED")).andExpect(jsonPath("$.data.billingCandidate").value(false));
        a.put("requestId",UUID.randomUUID().toString()).put("version",3).put("action","REVIEW_VALID")
            .put("policyVersion","synthetic-q1").put("duplicateChecked",true).put("exclusionsChecked",true);
        mvc.perform(write(post(ADMIN+"/"+id+"/actions"),f.cookies()).content(a.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.validityStatus").value("VALID")).andExpect(jsonPath("$.data.billingCandidate").value(true));
        mvc.perform(write(post(ADMIN+"/"+id+"/actions"),f.cookies()).content(a.toString())).andExpect(status().isOk());
        a.remove(java.util.List.of("policyVersion","duplicateChecked","exclusionsChecked"));
        a.put("requestId",UUID.randomUUID().toString()).put("version",4).put("action","DISPUTE");
        mvc.perform(write(post(ADMIN+"/"+id+"/actions"),f.cookies()).content(a.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.data.validityStatus").value("DISPUTED")).andExpect(jsonPath("$.data.billingCandidate").value(false));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry_action WHERE inquiry_id=CAST(? AS UUID) AND action='REVIEW_VALID'",Long.class,id)).isEqualTo(1);
    }
    @Test void realBmCookieCsrfAndRevocationProtectOriginalContact()throws Exception{
        var f=fixture();String id=create(f);
        mvc.perform(get("/api/v1/admin/bm/metrics?from=2026-10-23&to=2026-10-24").secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"));
        mvc.perform(get(ADMIN+"/"+id+"/contact").secure(true).cookie(f.cookies().session())).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.data.phone").value("01000000000"));
        var action="{\"requestId\":\""+UUID.randomUUID()+"\",\"version\":0,\"action\":\"CONTACT_REACHABLE\",\"recipientBusinessId\":"+f.business()+",\"confirmed\":true}";
        mvc.perform(post(ADMIN+"/"+id+"/actions").secure(true).cookie(f.cookies().session()).contentType("application/json").content(action)).andExpect(status().isForbidden());
        mvc.perform(write(post(ADMIN+"/"+id+"/actions"),f.cookies()).content(action)).andExpect(status().isOk());
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",adminId);
        mvc.perform(get(ADMIN+"/"+id+"/contact").secure(true).cookie(f.cookies().session())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/bm/metrics?from=2026-10-23&to=2026-10-24").secure(true).cookie(f.cookies().session())).andExpect(status().isForbidden());
    }
    @Test void realRecipientRejectsOtherBusinessChangedBusinessAndExpiredContract()throws Exception{
        var f=fixture();var other=fixture();var wrong=body(f).put("recipientBusinessId",other.business());
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-inquiry-user").contentType("application/json").content(wrong.toString())).andExpect(status().isConflict());
        clock.advance(Duration.ofSeconds(61));
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-inquiry-user").contentType("application/json").content(body(f).toString())).andExpect(status().isConflict());
        clock.reset();businessState(f.cookies(),f.business(),2,"SUSPENDED");
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-inquiry-user").contentType("application/json").content(body(f).toString())).andExpect(status().isConflict());
    }
    @Test void changingApprovedProfileAndClosedPublicationGateRejectNewInquiry()throws Exception{
        var f=fixture();
        mvc.perform(write(patch(PARTNERS+"/"+f.profile()+"/status"),f.cookies()).content("{\"version\":2,\"status\":\"SUSPENDED\",\"reason\":\"synthetic\"}")).andExpect(status().isOk());
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-inquiry-user").contentType("application/json").content(body(f).toString())).andExpect(status().isConflict());
        var presale=body(f).put("kind","PRESALE");presale.remove("desiredDistrict");
        mvc.perform(post(APP).header("Authorization","Bearer synthetic-inquiry-user").contentType("application/json").content(presale.toString())).andExpect(status().isNotFound());
    }
    @Test void actualAdSourceConsentAndExplicitBusinessViewerGrantControlPerformance()throws Exception{
        var f=fixture();
        mvc.perform(put("/api/v1/metrics/consent").header("Authorization","Bearer synthetic-inquiry-user").contentType("application/json").content("{\"version\":\"synthetic-v1\"}")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/metrics/consent").header("Authorization","Bearer synthetic-inquiry-user"))
            .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
            .andExpect(jsonPath("$.data.consented").value(true)).andExpect(jsonPath("$.data.advertisingEnabled").value(true));
        var event=mapper.createObjectNode().put("eventId",UUID.randomUUID().toString()).put("type","AD_IMPRESSION")
            .put("kind","MOVING").put("resourceId",f.profile()).put("placement","DETAIL").put("occurredAt",clock.instant().toString()).put("visibleMillis",1000).put("visiblePercent",50);
        mvc.perform(post("/api/v1/metrics/ad-events").header("Authorization","Bearer synthetic-inquiry-user").contentType("application/json").content(event.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.quality").value("QUALIFIED"));
        String report="/api/v1/business/performance?businessId="+f.business()+"&from=2026-10-23&to=2026-10-24";
        mvc.perform(get(report).header("Authorization","Bearer synthetic-inquiry-user")).andExpect(status().isForbidden());
        String grant="/api/v1/admin/bm/businesses/"+f.business()+"/metric-viewers/"+f.member();
        mvc.perform(write(put(grant),f.cookies())).andExpect(status().isOk());
        mvc.perform(get(report).header("Authorization","Bearer synthetic-inquiry-user")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andExpect(jsonPath("$.data.ads[0].qualifiedImpressions").value(1));
        event.put("eventId",UUID.randomUUID().toString()).put("type","AD_CLICK");
        mvc.perform(post("/api/v1/metrics/ad-events").header("Authorization","Bearer synthetic-inquiry-user").contentType("application/json").content(event.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.exclusionReason").value("SELF"));
        mvc.perform(write(delete(grant),f.cookies())).andExpect(status().isOk());
        mvc.perform(get(report).header("Authorization","Bearer synthetic-inquiry-user")).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/metrics/consent").header("Authorization","Bearer synthetic-inquiry-user")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM business_performance_event WHERE member_id=?",Long.class,f.member())).isZero();
    }
}
