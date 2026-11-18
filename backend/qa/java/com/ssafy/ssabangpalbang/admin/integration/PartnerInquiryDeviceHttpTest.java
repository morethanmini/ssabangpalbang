package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import com.ssafy.ssabangpalbang.inquiry.workflow.*;
import com.ssafy.ssabangpalbang.metrics.*;
import com.ssafy.ssabangpalbang.quality.Be033PostgresContainerFactory;
import io.jsonwebtoken.JwtException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.*;
import org.springframework.web.bind.annotation.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doReturn;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Explicitly opt-in, loopback-only device QA; never a production application or normal CI test.
 * Load backend/qa/partner-inquiry-device.init.gradle and select this class explicitly.
 * A fresh output directory receives readiness/boolean-only verification markers. The operator
 * uses synthetic data in the native UI, then creates finish.flag after withdrawal. The server
 * shuts down after the test and fails rather than silently passing after a 240-minute timeout.
 */
@Tag("postgres") @Testcontainers
@EnabledIfSystemProperty(named="fe025.device",matches="true")
@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,
    webEnvironment=SpringBootTest.WebEnvironment.DEFINED_PORT,properties={
    "server.address=127.0.0.1","server.port=19025","spring.jpa.hibernate.ddl-auto=validate","spring.flyway.enabled=true",
    "app.inquiry.enabled=true","app.inquiry.cleanup-enabled=true","app.inquiry.evidence-retention-days=30",
    "app.inquiry.consent-version=synthetic-device-v1","app.inquiry.consent-notice=Local synthetic device test only",
    "app.inquiry.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@Import({InquiryWorkflowService.class,InquiryMetricRecorder.class,InquiryCipher.class,CurrentInquiryRecipientAccess.class,
    InquiryWorkflowController.class,AdminInquiryWorkflowController.class,InquiryPolicy.Registration.class,
    ServiceMetricsService.class,MetricsPolicy.Registration.class,PartnerInquiryDeviceHttpTest.Cards.class})
class PartnerInquiryDeviceHttpTest extends BmAdminIntegrationTestSupport {
    @Container static final PostgreSQLContainer<?> PG=Be033PostgresContainerFactory.create();
    @DynamicPropertySource static void database(DynamicPropertyRegistry p){
        p.add("spring.datasource.url",PG::getJdbcUrl);p.add("spring.datasource.username",PG::getUsername);
        p.add("spring.datasource.password",PG::getPassword);p.add("spring.datasource.driver-class-name",()->"org.postgresql.Driver");
    }
    static final String APP="/api/v1/advertising/inquiries",PARTNERS="/api/v1/admin/bm/partners";
    // Public, disposable fixture bearer accepted only by this test context's JWT double.
    static final String TOKEN="fe025-native-local-test";
    record Partner(long business,long profile,String kind,String type){}
    static volatile List<Partner> partners=List.of();
    @Autowired CurrentInquiryRecipientAccess recipients;

    Partner partner(AdminCookies c,String type)throws Exception{
        var br=businessRequest();((ObjectNode)br.path("details")).put("businessType",type)
            .put("businessName",type.equals("MOVING_PARTNER")?"QA Moving":"QA Interior");
        long business=data(mvc.perform(write(post(BUSINESSES),c).content(br.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,business,0,"PENDING_REVIEW");businessState(c,business,1,"ACTIVE");
        var request=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("businessId",business);
        var details=request.putObject("details").put("serviceType",type);details.putArray("serviceRegionCodes").add("11680").add("11710");
        details.putObject("content").put("displayName",type.equals("MOVING_PARTNER")?"QA Moving":"QA Interior")
            .put("introduction","Synthetic device QA").put("publicContact","02-0000-0000").putObject("contract")
            .put("reference","device-qa").put("version","v1").put("startsAt",clock.instant().minusSeconds(60).toString())
            .put("endsAt",clock.instant().plusSeconds(7200).toString());
        long id=data(mvc.perform(write(post(PARTNERS),c).content(request.toString())).andExpect(status().isCreated()).andReturn()).path("partnerId").asLong();
        mvc.perform(write(patch(PARTNERS+"/"+id+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"synthetic\"}")).andExpect(status().isOk());
        mvc.perform(write(post(PARTNERS+"/"+id+"/reviews"),c).content("{\"version\":1,\"businessVersion\":2,\"decision\":\"APPROVE\",\"reason\":\"synthetic\",\"evidenceReferences\":[\"synthetic\"],\"checks\":{\"contract\":true,\"rights\":true,\"contact\":true,\"priceGuidance\":true}}")).andExpect(status().isOk());
        return new Partner(business,id,type.equals("MOVING_PARTNER")?"MOVING":"INTERIOR",type);
    }

    @Test void nativeUiCreatesOneRequestThroughRealHttpThenWithdrawsAndPurgesIt()throws Exception{
        var dir=Path.of(System.getProperty("fe025.device.dir")).toAbsolutePath();Files.createDirectories(dir);
        var finish=dir.resolve("finish.flag");assertThat(Files.exists(finish)).as("Use a fresh QA run directory").isFalse();
        clock.advance(Duration.between(clock.instant(),Instant.now()));
        var admin=loginBm();partners=List.of(partner(admin,"MOVING_PARTNER"),partner(admin,"INTERIOR_PARTNER"));
        long member=jdbc.queryForObject("INSERT INTO member(email,nickname) VALUES (?,?) RETURNING id",Long.class,UUID.randomUUID()+"@test.invalid","device-"+UUID.randomUUID());
        when(appTokens.parseAccessToken(anyString())).thenThrow(new JwtException("Invalid isolated token"));
        doReturn(member).when(appTokens).parseAccessToken(TOKEN);
        for(var p:partners)recipients.requireEligible(InquiryKind.valueOf(p.kind()),p.profile(),p.business(),"11680");
        Files.writeString(dir.resolve("ready.json"),"{\"port\":19025,\"loopbackOnly\":true,\"synthetic\":true}");
        boolean inspected=false;long deadline=System.nanoTime()+Duration.ofMinutes(240).toNanos();
        while(!Files.exists(finish)&&System.nanoTime()<deadline){
            var ids=jdbc.query("SELECT id FROM bm_inquiry WHERE member_id=? AND lifecycle='ACTIVE'",(rs,n)->rs.getObject(1,UUID.class),member);
            if(!inspected&&!ids.isEmpty()){
                var id=ids.get(0);var contact=data(mvc.perform(get("/api/v1/admin/bm/inquiries/"+id+"/contact").secure(true).cookie(admin.session())).andExpect(status().isOk()).andReturn());
                assertThat(contact.path("housingAreaSqm").asDouble()).isEqualTo(84.5);
                assertThat(contact.path("requestNote").asText()).isEqualTo("QA moving");
                mvc.perform(get(APP+"/"+id).header("Authorization","Bearer "+TOKEN)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.phone").doesNotExist()).andExpect(jsonPath("$.data.requestNote").doesNotExist());
                inspected=true;Files.writeString(dir.resolve("observed.json"),"{\"encryptedDetailsVerified\":true,\"historyMinimized\":true}");
            }
            Thread.sleep(250);
        }
        assertThat(Files.exists(finish)).as("Device operator finishes native flow").isTrue();
        assertThat(inspected).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry WHERE member_id=?",Long.class,member)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bm_inquiry WHERE member_id=? AND lifecycle='WITHDRAWN' AND contact_ciphertext IS NULL",Long.class,member)).isEqualTo(1);
        Files.writeString(dir.resolve("verified.json"),"{\"singleRequest\":true,\"withdrawn\":true,\"contactPurged\":true}");
    }

    @RestController
    @ConditionalOnProperty(name="fe025.device",havingValue="true")
    static class Cards {
        private final CurrentInquiryRecipientAccess access;
        Cards(CurrentInquiryRecipientAccess access){this.access=access;}
        @GetMapping(APP+"/__qa_cards") List<Map<String,Object>> cards(){
            return partners.stream().map(p->{
                access.requireEligible(InquiryKind.valueOf(p.kind()),p.profile(),p.business(),"11680");
                var ad=new LinkedHashMap<String,Object>();ad.put("id","partner-"+p.profile());ad.put("partnerProfileId",p.profile());
                ad.put("category","SERVICE");ad.put("serviceType",p.type());ad.put("advertiserName",p.kind().equals("MOVING")?"QA Moving":"QA Interior");
                ad.put("title",p.kind().equals("MOVING")?"이사 상담 신청":"인테리어 상담 신청");ad.put("description","로컬 합성 업체");ad.put("actionLabel","상담 신청");
                ad.put("status","APPROVED");ad.put("businessActive",true);ad.put("startsAt","2026-01-01T00:00:00Z");ad.put("endsAt","2027-01-01T00:00:00Z");
                ad.put("placements",List.of("detail"));ad.put("regionCodes",List.of("11680","11710"));return (Map<String,Object>)ad;
            }).toList();
        }
    }
}
