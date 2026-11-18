package com.ssafy.ssabangpalbang.admin.integration;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.partner.dto.*;
import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import java.time.Duration;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
        "spring.datasource.url=jdbc:h2:mem:bm_partner_feed_http;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop","spring.flyway.enabled=false"})
class BmPartnerFeedHttpTest extends BmAdminIntegrationTestSupport {
    static final String APP="/api/v1/advertising/partners";
    static final String PARTNERS="/api/v1/admin/bm/partners";
    static final String PREVIEW=PARTNERS+"/preview";
    long apartment;
    @BeforeEach void apartment() {
        String code="partner-feed-"+UUID.randomUUID();
        jdbc.update("INSERT INTO apartment(complex_code,name,district_code,longitude,latitude,created_at,updated_at) VALUES (?,'가상 단지','11680',127,37.5,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",code);
        apartment=jdbc.queryForObject("SELECT id FROM apartment WHERE complex_code=?",Long.class,code);
    }
    String query(){return "?apartmentId="+apartment;}

    @Test void appJwtGetsOnlyDisabledContractAndCannotEnableOrReadAdminPreview() throws Exception {
        when(appTokens.parseAccessToken("test-app-user")).thenReturn(999L);
        mvc.perform(get(APP+query()+"&preview=true&enabled=true&mode=ADMIN_PREVIEW").header("Authorization","Bearer test-app-user"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.code").value("PARTNER_FEED_SUCCESS"))
                .andExpect(jsonPath("$.data.mode").value("DISABLED"))
                .andExpect(jsonPath("$.data.displayEnabled").value(false))
                .andExpect(jsonPath("$.data.apartmentId").value(apartment))
                .andExpect(jsonPath("$.data.districtCode").value("11680"))
                .andExpect(jsonPath("$.data.items.length()").value(0))
                .andExpect(jsonPath("$.data.hasMore").value(false))
                .andExpect(jsonPath("$.data.nextCursor").isEmpty())
                .andExpect(jsonPath("$.data.policy.maxCount").isEmpty())
                .andExpect(jsonPath("$.data.policy.minRepeatMs").isEmpty());
        mvc.perform(get(PREVIEW+query()).header("Authorization","Bearer test-app-user").header("X-Admin-Id","1"))
                .andExpect(status().isUnauthorized());
    }
    @Test void anonymousAndAdminCookieCannotCrossIntoAppJwtRoute() throws Exception {
        mvc.perform(get(APP+query())).andExpect(status().isUnauthorized());
        mvc.perform(get(PREVIEW+query())).andExpect(status().isUnauthorized());
        var c=loginBm();
        mvc.perform(get(APP+query()).secure(true).cookie(c.session())).andExpect(status().isUnauthorized());
    }
    @Test void actualBmSessionGetsOnlySafeProjectionOnStaticPreviewRouteWithoutWriting() throws Exception {
        var c=loginBm();long id=approved(c);long audits=count("partner_profile_audit");
        var r=mvc.perform(get(PREVIEW+query()).secure(true).cookie(c.session()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.code").value("PARTNER_PREVIEW_SUCCESS"))
                .andExpect(jsonPath("$.data.mode").value("ADMIN_PREVIEW"))
                .andExpect(jsonPath("$.data.displayEnabled").value(false))
                .andExpect(jsonPath("$.data.items[?(@.partnerId == "+id+")].id").value("partner-"+id))
                .andExpect(jsonPath("$.data.items[?(@.partnerId == "+id+")].serviceType").value("MOVING_PARTNER"))
                .andExpect(jsonPath("$.data.items[?(@.partnerId == "+id+")].reviewSummary.status").value("NONE"))
                .andExpect(jsonPath("$.data.items[?(@.partnerId == "+id+")].quoteGuaranteed").value(false))
                .andReturn();
        assertThat(data(r).toString()).doesNotContain("private-contract","private-case","private-rights","private-review",
                "publicContact","contactPhone","businessId","createdByAdminId","evidenceReferences","materialReference");
        assertThat(count("partner_profile_audit")).isEqualTo(audits);
    }
    @Test void communityGrantDoesNotAuthorizePrivateBmCandidates() throws Exception {
        var a=newAccount(AdminPermission.COMMUNITY);var c=login(a.getLoginId(),PASSWORD);
        mvc.perform(get(PREVIEW+query()).secure(true).cookie(c.session())).andExpect(status().isForbidden());
    }
    @ParameterizedTest @ValueSource(strings={"REVOKED","DISABLED","EXPIRED"})
    void liveSessionRevocationAndIdleExpiryAreRechecked(String change) throws Exception {
        var c=loginBm();mvc.perform(get(PREVIEW+query()).secure(true).cookie(c.session())).andExpect(status().isOk());
        switch(change) {
            case "REVOKED"->jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",adminId);
            case "DISABLED"->jdbc.update("UPDATE admin_account SET status='DISABLED' WHERE id=?",adminId);
            default->clock.advance(Duration.ofMinutes(31));
        }
        mvc.perform(get(PREVIEW+query()).secure(true).cookie(c.session()))
                .andExpect(change.equals("REVOKED")?status().isForbidden():status().isUnauthorized());
    }
    @Test void malformedContextIsRejectedRatherThanSuccessfulEmptyCandidates() throws Exception {
        var c=loginBm();when(appTokens.parseAccessToken("test-app-user")).thenReturn(999L);
        for(String q:List.of("","?apartmentId=0","?apartmentId=-1","?apartmentId=word",query()+"&serviceType=REAL_ESTATE_BROKER",
                query()+"&serviceType=UNKNOWN",query()+"&size=0",query()+"&size=101",query()+"&beforeId=0")) {
            mvc.perform(get(PREVIEW+q).secure(true).cookie(c.session())).andExpect(status().isBadRequest());
            mvc.perform(get(APP+q).header("Authorization","Bearer test-app-user")).andExpect(status().isBadRequest());
        }
        jdbc.update("UPDATE apartment SET district_code='26110' WHERE id=?",apartment);
        mvc.perform(get(PREVIEW+query()).secure(true).cookie(c.session())).andExpect(status().isBadRequest());
        mvc.perform(get(APP+query()).header("Authorization","Bearer test-app-user")).andExpect(status().isBadRequest());
    }
    private long approved(AdminCookies c) throws Exception {
        long business=data(mvc.perform(write(post(BUSINESSES),c).content(businessRequest().toString()))
                .andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,business,0,"PENDING_REVIEW");businessState(c,business,1,"ACTIVE");
        var content=new PartnerContent("가상 이사","서비스 소개","02-1234-5678",
                List.of(new PartnerContent.WorkCase("사례","설명","private-case","private-rights")),null,
                new PartnerContent.Contract("private-contract","v1",clock.instant().minusSeconds(60),clock.instant().plusSeconds(3600)));
        var request=new PartnerRequests.Create(UUID.randomUUID(),business,new PartnerDetails(BusinessType.MOVING_PARTNER,Set.of("11680"),content));
        long id=data(mvc.perform(write(post(PARTNERS),c).content(mapper.writeValueAsString(request)))
                .andExpect(status().isCreated()).andReturn()).path("partnerId").asLong();
        mvc.perform(write(patch(PARTNERS+"/"+id+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"검토\"}"))
                .andExpect(status().isOk());
        var review=new PartnerRequests.Review(1L,2L,PartnerRequests.Decision.APPROVE,new PartnerRequests.Checks(true,true,true,true),List.of("private-review"),"검수");
        mvc.perform(write(post(PARTNERS+"/"+id+"/reviews"),c).content(mapper.writeValueAsString(review))).andExpect(status().isOk());
        return id;
    }
}
