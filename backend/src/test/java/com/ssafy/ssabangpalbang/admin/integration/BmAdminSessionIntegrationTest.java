package com.ssafy.ssabangpalbang.admin.integration;

import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes=BmAdminIntegrationTestSupport.TestApplication.class,properties={
        "spring.datasource.url=jdbc:h2:mem:bm_admin_session;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop","spring.flyway.enabled=false"})
class BmAdminSessionIntegrationTest extends BmAdminIntegrationTestSupport {
    @Test void businessListFiltersByTypeAndApartmentSearchNeedsOnlyBmPermission() throws Exception {
        var cookies=loginBm();
        mvc.perform(write(post(BUSINESSES),cookies).content(businessRequest().toString())).andExpect(status().isCreated());
        var broker=businessRequest();((com.fasterxml.jackson.databind.node.ObjectNode)broker.get("details")).put("businessType","REAL_ESTATE_BROKER");
        mvc.perform(write(post(BUSINESSES),cookies).content(broker.toString())).andExpect(status().isCreated());
        mvc.perform(get(BUSINESSES).param("type","REAL_ESTATE_BROKER").secure(true).cookie(cookies.session()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[?(@.details.businessType != 'REAL_ESTATE_BROKER')]").isEmpty())
                .andExpect(jsonPath("$.data.items[?(@.details.businessType == 'REAL_ESTATE_BROKER')]").isNotEmpty());
        mvc.perform(get(BUSINESSES).param("type","MOVING_PARTNER").param("type","REAL_ESTATE_BROKER").secure(true).cookie(cookies.session()))
                .andExpect(jsonPath("$.data.items[?(@.details.businessType == 'MOVING_PARTNER')]").isNotEmpty())
                .andExpect(jsonPath("$.data.items[?(@.details.businessType == 'REAL_ESTATE_BROKER')]").isNotEmpty());
        mvc.perform(get(BUSINESSES).param("type","UNKNOWN").secure(true).cookie(cookies.session())).andExpect(status().isBadRequest());

        jdbc.update("INSERT INTO apartment(complex_code,name,address,district_code,district_name,longitude,latitude,created_at,updated_at) VALUES (?,?,?,?,?,127,37.5,now(),now())",
                "BM-S1","가상래미안 100%","서울 강남구 1","11680","강남구");
        jdbc.update("INSERT INTO apartment(complex_code,name,address,district_code,district_name,longitude,latitude,created_at,updated_at) VALUES (?,?,?,?,?,127,37.5,now(),now())",
                "BM-O1","가상래미안 경기","경기 성남시 1","41135","분당구");
        var apartments="/api/v1/admin/bm/listings/apartments";
        mvc.perform(get(apartments).param("keyword","가상래미안").secure(true).cookie(cookies.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].name").value("가상래미안 100%"))
                .andExpect(jsonPath("$.data[0].complexCode").doesNotExist());
        // 검색어의 %는 글자 그대로 찾는다.
        mvc.perform(get(apartments).param("keyword","%").secure(true).cookie(cookies.session()))
                .andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(get(apartments).param("keyword","없%단지").secure(true).cookie(cookies.session()))
                .andExpect(jsonPath("$.data.length()").value(0));
        var community=login(newAccount(AdminPermission.COMMUNITY).getLoginId(),PASSWORD);
        mvc.perform(get(apartments).secure(true).cookie(community.session())).andExpect(status().isForbidden());
    }

    @Test void realLoginCookieAndCsrfCanManageBusinessWithoutAnyAppMember() throws Exception {
        long membersBefore=count("member");
        var cookies=loginBm();
        var request=businessRequest();
        var created=data(mvc.perform(write(post(BUSINESSES),cookies).content(request.toString()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.createdByAdminId").value(adminId))
                .andExpect(jsonPath("$.data.legacyActorHistory").value(false))
                .andExpect(jsonPath("$.data.createdByMemberId").doesNotExist()).andReturn());
        long id=created.path("businessId").asLong();
        mvc.perform(write(post(BUSINESSES),cookies).content(request.toString())).andExpect(status().isOk());
        mvc.perform(get(BUSINESSES).secure(true).cookie(cookies.session())).andExpect(status().isOk());
        var changedDetails=request.get("details").deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode)changedDetails).put("businessName","수정한 가상 업체");
        var update=mapper.createObjectNode().put("version",0);update.set("details",changedDetails);
        mvc.perform(write(put(BUSINESSES+"/"+id),cookies).content(update.toString())).andExpect(status().isOk());
        mvc.perform(write(put(BUSINESSES+"/"+id),cookies).content(update.toString())).andExpect(status().isConflict());
        businessState(cookies,id,1,"PENDING_REVIEW");businessState(cookies,id,2,"ACTIVE");
        businessState(cookies,id,3,"SUSPENDED");
        mvc.perform(get(BUSINESSES+"/"+id+"/links").secure(true).cookie(cookies.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.campaigns").value(0)).andExpect(jsonPath("$.data.listings").value(0));
        mvc.perform(write(delete(BUSINESSES+"/"+id),cookies).content("{\"version\":4,\"reason\":\"테스트 종료\"}"))
                .andExpect(status().isOk());
        mvc.perform(get(BUSINESSES+"/"+id+"/audits").secure(true).cookie(cookies.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(6))
                .andExpect(jsonPath("$.data.items[0].action").value("DELETE_BUSINESS"))
                .andExpect(jsonPath("$.data.items[0].reason").value("테스트 종료"))
                .andExpect(jsonPath("$.data.items[0].actorAdminId").value(adminId))
                .andExpect(jsonPath("$.data.items[0].actorMemberId").doesNotExist());
        mvc.perform(get(BUSINESSES+"/"+id+"/links").secure(true).cookie(cookies.session())).andExpect(status().isNotFound());
        mvc.perform(get(BUSINESSES+"/999999/audits").secure(true).cookie(cookies.session())).andExpect(status().isNotFound());
        mvc.perform(get(BUSINESSES+"/"+id).secure(true).cookie(cookies.session())).andExpect(status().isNotFound());
        assertThat(count("member")).isEqualTo(membersBefore);
        assertThat(jdbc.queryForObject("SELECT created_by_admin_id FROM business_account WHERE id=?",Long.class,id)).isEqualTo(adminId);
        assertThat(jdbc.queryForObject("SELECT created_by_member_id FROM business_account WHERE id=?",Long.class,id)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_audit_log WHERE business_id=? AND actor_admin_id=? AND actor_member_id IS NULL",Long.class,id,adminId)).isEqualTo(6);
    }

    @Test void actualCookieFlowReviewsCampaignButNeverEnablesExternalDisplay() throws Exception {
        var cookies=loginBm();
        var business=businessRequest();((com.fasterxml.jackson.databind.node.ObjectNode)business.get("details")).put("businessType","DEVELOPER_ADVERTISER");
        long bid=data(mvc.perform(write(post(BUSINESSES),cookies).content(business.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(cookies,bid,0,"PENDING_REVIEW");businessState(cookies,bid,1,"ACTIVE");
        var request=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("businessId",bid);
        request.set("details",mapper.valueToTree(completeCampaign()));
        long cid=data(mvc.perform(write(post(CAMPAIGNS),cookies).content(request.toString())).andExpect(status().isCreated()).andReturn()).path("campaignId").asLong();
        mvc.perform(write(patch(CAMPAIGNS+"/"+cid+"/status"),cookies).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"검토\"}"))
                .andExpect(status().isOk());
        mvc.perform(write(post(CAMPAIGNS+"/"+cid+"/reviews"),cookies).content("""
                {"version":1,"revision":1,"decision":"APPROVE","checks":{"contract":true,"rights":true,"source":true,"claims":true},
                 "evidenceReferences":["test-evidence"],"reason":"근거 확인"}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("APPROVED"))
                .andExpect(jsonPath("$.data.externalDisplayEnabled").value(false)).andExpect(jsonPath("$.data.eligibility.displayEligible").value(false));
        var update=mapper.createObjectNode().put("version",2).put("reason","소재 수정");update.set("details",request.get("details"));
        mvc.perform(write(put(CAMPAIGNS+"/"+cid),cookies).content(update.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DRAFT")).andExpect(jsonPath("$.data.revision").value(2));
        mvc.perform(get(BUSINESSES+"/"+bid+"/links").secure(true).cookie(cookies.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.campaigns").value(1));
        mvc.perform(write(delete(CAMPAIGNS+"/"+cid),cookies).content("{\"version\":3,\"reason\":\"정리\"}")).andExpect(status().isOk());
        mvc.perform(get(CAMPAIGNS+"/"+cid+"/audits").secure(true).cookie(cookies.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(5))
                .andExpect(jsonPath("$.data.items[0].action").value("DELETE_CAMPAIGN"))
                .andExpect(jsonPath("$.data.items[2].decision").value("APPROVE"))
                .andExpect(jsonPath("$.data.items[2].revision").value(1));
        mvc.perform(get(BUSINESSES+"/"+bid+"/links").secure(true).cookie(cookies.session()))
                .andExpect(jsonPath("$.data.campaigns").value(0));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign_audit WHERE campaign_id=? AND actor_admin_id=? AND actor_member_id IS NULL",Long.class,cid,adminId)).isEqualTo(5);
    }

    @Test void appTokenSpoofedBodyCsrfAndOldPathCannotBypassAdminSecurity() throws Exception {
        long before=count("business_account");
        mvc.perform(get(BUSINESSES).header("Authorization","Bearer app-token").header("X-Admin","true"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(BUSINESSES).contentType(MediaType.APPLICATION_JSON).content(businessRequest().put("actorId",1).toString()))
                .andExpect(status().isForbidden());
        var cookies=loginBm();
        mvc.perform(post(BUSINESSES).secure(true).cookie(cookies.session()).contentType(MediaType.APPLICATION_JSON).content(businessRequest().toString()))
                .andExpect(status().isForbidden());
        mvc.perform(post(BUSINESSES).secure(true).cookie(cookies.session(),cookies.csrf()).header("X-XSRF-TOKEN","wrong")
                .contentType(MediaType.APPLICATION_JSON).content(businessRequest().toString())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/businesses").secure(true).cookie(cookies.session())).andExpect(status().isForbidden());
        assertThat(count("business_account")).isEqualTo(before);
        mvc.perform(write(post(BUSINESSES),cookies).content(businessRequest().put("createdByAdminId",999999).toString()))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.createdByAdminId").value(adminId));
    }

    @Test void wrongPermissionDisabledAccountAndRevokedGrantCannotMutate() throws Exception {
        var other=newAccount(AdminPermission.COMMUNITY);
        var community=login(other.getLoginId(),PASSWORD);
        long before=count("business_account");
        mvc.perform(write(post(BUSINESSES),community).content(businessRequest().toString())).andExpect(status().isForbidden());
        var cookies=loginBm();
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",adminId);
        mvc.perform(write(post(BUSINESSES),cookies).content(businessRequest().toString())).andExpect(status().isForbidden());
        jdbc.update("UPDATE admin_account SET status='DISABLED' WHERE id=?",adminId);
        mvc.perform(get(BUSINESSES).secure(true).cookie(cookies.session())).andExpect(status().isUnauthorized());
        assertThat(count("business_account")).isEqualTo(before);
    }

    @Test void logoutDeletesActualSessionAndCannotBeReplayed() throws Exception {
        var cookies=loginBm();
        mvc.perform(write(post("/api/v1/admin/auth/logout"),cookies)).andExpect(status().isOk());
        mvc.perform(get(BUSINESSES).secure(true).cookie(cookies.session())).andExpect(status().isUnauthorized());
    }
    @Test void actualRedisTtlExpiresIdleSessionAtThirtyMinutes() throws Exception {
        var cookies=loginBm();clock.advance(Duration.ofMinutes(30));
        mvc.perform(get(BUSINESSES).secure(true).cookie(cookies.session())).andExpect(status().isUnauthorized());
    }
    @Test void touchesExtendIdleButCannotExtendAbsoluteEightHours() throws Exception {
        var cookies=loginBm();
        for(int i=0;i<47;i++) {clock.advance(Duration.ofMinutes(10));
            mvc.perform(get(BUSINESSES).secure(true).cookie(cookies.session())).andExpect(status().isOk());}
        clock.advance(Duration.ofMinutes(10));
        mvc.perform(get(BUSINESSES).secure(true).cookie(cookies.session())).andExpect(status().isUnauthorized());
    }
}
