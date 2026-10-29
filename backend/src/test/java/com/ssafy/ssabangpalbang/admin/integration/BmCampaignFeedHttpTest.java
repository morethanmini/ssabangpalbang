package com.ssafy.ssabangpalbang.admin.integration;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import org.junit.jupiter.api.Test;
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
        "spring.datasource.url=jdbc:h2:mem:bm_feed_http;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop","spring.flyway.enabled=false"})
class BmCampaignFeedHttpTest extends BmAdminIntegrationTestSupport {
    static final String APP="/api/v1/advertising/presale-campaigns";
    static final String PREVIEW=CAMPAIGNS+"/preview";
    static final String QUERY="?placement=MAP&west=126.9&south=37.4&east=127.1&north=37.6";

    @Test void realBmLoginGetsSafePreviewButAppJwtCannotGetAdvertisingData() throws Exception {
        var cookies=loginBm();long id=approved(cookies);long audits=count("presale_campaign_audit");
        var result=mvc.perform(get(PREVIEW+QUERY).secure(true).cookie(cookies.session()))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.code").value("CAMPAIGN_PREVIEW_SUCCESS"))
                .andExpect(jsonPath("$.data.mode").value("ADMIN_PREVIEW"))
                .andExpect(jsonPath("$.data.items[?(@.campaignId == "+id+")].id").value("presale-"+id))
                .andExpect(jsonPath("$.data.displayEnabled").value(false)).andReturn();
        var payload=data(result).toString();
        assertThat(payload).doesNotContain("contract-test","rights-test","material-test","contactName","contactPhone",
                "clientRequestId","createdByAdminId","businessId","budgetWon","evidenceReferences");
        assertThat(count("presale_campaign_audit")).isEqualTo(audits);
        when(appTokens.parseAccessToken("test-app-user")).thenReturn(999L);
        mvc.perform(get(APP+QUERY+"&preview=true&enabled=true&mode=ADMIN_PREVIEW").header("Authorization","Bearer test-app-user"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.code").value("CAMPAIGN_FEED_SUCCESS"))
                .andExpect(jsonPath("$.data.items.length()").value(0)).andExpect(jsonPath("$.data.hasMore").value(false))
                .andExpect(jsonPath("$.data.mode").value("DISABLED")).andExpect(jsonPath("$.data.displayEnabled").value(false))
                .andExpect(jsonPath("$.data.nextCursor").isEmpty()).andExpect(jsonPath("$.data.policy.maxCount").isEmpty())
                .andExpect(jsonPath("$.data.policy.minRepeatMs").isEmpty()).andExpect(jsonPath("$.data.policy.listGap").isEmpty());
        mvc.perform(get(PREVIEW+QUERY).header("Authorization","Bearer test-app-user").header("X-Admin-Id",adminId))
                .andExpect(status().isUnauthorized());
    }
    @Test void anonymousAndAdminCookieOnAppRouteCannotCrossAuthenticationBoundary() throws Exception {
        mvc.perform(get(APP+QUERY)).andExpect(status().isUnauthorized());
        mvc.perform(get(PREVIEW+QUERY)).andExpect(status().isUnauthorized());
        var cookie=loginBm();
        mvc.perform(get(APP+QUERY).secure(true).cookie(cookie.session())).andExpect(status().isUnauthorized());
        mvc.perform(get(APP+"/1")).andExpect(status().isUnauthorized());
        mvc.perform(get(APP+"/1").secure(true).cookie(cookie.session())).andExpect(status().isUnauthorized());
    }
    @Test void approvedAndGuessedCampaignDetailsStayPrivateAndAreNotCached() throws Exception {
        var c=loginBm();long id=approved(c);long rows=count("presale_campaign"),audits=count("presale_campaign_audit");
        when(appTokens.parseAccessToken("test-app-user")).thenReturn(999L);
        for(long target:List.of(id,Long.MAX_VALUE)) {
            var response=mvc.perform(get(APP+"/"+target).header("Authorization","Bearer test-app-user"))
                    .andExpect(status().isNotFound())
                    .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")))
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_FOUND"))
                    .andExpect(jsonPath("$.data").isEmpty()).andReturn();
            assertThat(response.getResponse().getContentAsString()).doesNotContain("contract-test","rights-test","material-test","businessId");
        }
        assertThat(count("presale_campaign")).isEqualTo(rows);assertThat(count("presale_campaign_audit")).isEqualTo(audits);
    }
    @Test void defaultOffPhotoRouteDoesNotLookUpPrivatePhotoTablesOrAllowQueryActivation() throws Exception {
        // This H2 context intentionally has no BM photo tables/storage. An accidental read would fail, not return404.
        when(appTokens.parseAccessToken("test-app-user")).thenReturn(999L);
        String photo=APP+"/1/photos/"+UUID.randomUUID()+"/content";
        mvc.perform(get(photo).header("Authorization","Bearer test-app-user"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CAMPAIGN_NOT_FOUND"))
                .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")));
        mvc.perform(get(photo+"?enabled=true").header("Authorization","Bearer test-app-user"))
                .andExpect(status().isBadRequest());
    }
    @ParameterizedTest @ValueSource(strings={"0","-1","abc","9223372036854775808","1?enabled=true","1?preview=true","1?mode=ADMIN_PREVIEW","1?x=1&x=2"})
    void detailRejectsInvalidIdsAndAnyQueryInsteadOfTreatingThemAsActivation(String suffix) throws Exception {
        when(appTokens.parseAccessToken("test-app-user")).thenReturn(999L);
        mvc.perform(get(APP+"/"+suffix).header("Authorization","Bearer test-app-user"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    }
    @Test void communityPermissionDoesNotGrantBmPreview() throws Exception {
        var account=newAccount(AdminPermission.COMMUNITY);var c=login(account.getLoginId(),PASSWORD);
        mvc.perform(get(PREVIEW+QUERY).secure(true).cookie(c.session())).andExpect(status().isForbidden());
    }
    @ParameterizedTest @ValueSource(strings={"REVOKED","DISABLED","EXPIRED"})
    void existingAdminCookieCannotBypassRevocationDisablingOrExpiry(String reason) throws Exception {
        var c=loginBm();
        mvc.perform(get(PREVIEW+QUERY).secure(true).cookie(c.session())).andExpect(status().isOk());
        switch(reason) {
            case "REVOKED"->jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",adminId);
            case "DISABLED"->jdbc.update("UPDATE admin_account SET status='DISABLED' WHERE id=?",adminId);
            default->clock.advance(Duration.ofMinutes(31));
        }
        mvc.perform(get(PREVIEW+QUERY).secure(true).cookie(c.session()))
                .andExpect(reason.equals("REVOKED")?status().isForbidden():status().isUnauthorized());
    }
    @Test void invalidQueryReturns400OnBothRoutesInsteadOfPretendingNoAds() throws Exception {
        var c=loginBm();when(appTokens.parseAccessToken("test-app-user")).thenReturn(999L);
        for(String query:List.of("?placement=MAP",QUERY.replace("placement=MAP","placement=DETAIL"),
                QUERY.replace("placement=MAP","placement=INVALID"),QUERY.replace("west=126.9","west=NaN"),
                QUERY.replace("east=127.1","east=126.8"),QUERY.replace("north=37.6","north=91"),
                QUERY.replace("south=37.4","south=-91"),QUERY.replace("east=127.1","east=Infinity"),
                QUERY+"&beforeId=0",QUERY+"&size=0",QUERY+"&size=101",QUERY+"&size=no")) {
            mvc.perform(get(PREVIEW+query).secure(true).cookie(c.session())).andExpect(status().isBadRequest());
            mvc.perform(get(APP+query).header("Authorization","Bearer test-app-user")).andExpect(status().isBadRequest());
        }
    }
    private long approved(AdminCookies cookies) throws Exception {
        var b=businessRequest();((com.fasterxml.jackson.databind.node.ObjectNode)b.get("details")).put("businessType","DEVELOPER_ADVERTISER");
        long business=data(mvc.perform(write(post(BUSINESSES),cookies).content(b.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(cookies,business,0,"PENDING_REVIEW");businessState(cookies,business,1,"ACTIVE");
        var request=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("businessId",business);
        var details=(com.fasterxml.jackson.databind.node.ObjectNode)mapper.valueToTree(completeCampaign());
        details.put("startsAt",clock.instant().minusSeconds(60).toString());details.put("endsAt",clock.instant().plusSeconds(3600).toString());
        request.set("details",details);
        long id=data(mvc.perform(write(post(CAMPAIGNS),cookies).content(request.toString())).andExpect(status().isCreated()).andReturn()).path("campaignId").asLong();
        mvc.perform(write(patch(CAMPAIGNS+"/"+id+"/status"),cookies).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"검토\"}"))
                .andExpect(status().isOk());
        mvc.perform(write(post(CAMPAIGNS+"/"+id+"/reviews"),cookies).content("""
                {"version":1,"revision":1,"decision":"APPROVE","reason":"확인",
                "checks":{"contract":true,"rights":true,"source":true,"claims":true},"evidenceReferences":["test-evidence"]}
                """)).andExpect(status().isOk());
        return id;
    }
}
