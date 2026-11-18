package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

abstract class BrokerAdminHttpContract extends BmAdminIntegrationTestSupport {
    static final String OFFICES="/api/v1/admin/bm/broker-offices";
    ObjectNode request(AdminCookies c) throws Exception {
        var b=businessRequest();((ObjectNode)b.get("details")).put("businessType","REAL_ESTATE_BROKER");
        long bid=data(mvc.perform(write(post(BUSINESSES),c).content(b.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,bid,0,"PENDING_REVIEW");businessState(c,bid,1,"ACTIVE");
        var r=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("businessId",bid);
        var d=r.putObject("details").put("officeName","가상 중개사무소").put("address","서울특별시 강남구 테스트로 1")
                .put("registrationNumber","11680-TEST").put("representativeName","가상 대표").put("contactName","가상 담당").put("contactPhone","02-1234-5678");
        d.putArray("serviceRegionCodes").add("11680");return r;
    }
    JsonNode createOffice(AdminCookies c,ObjectNode r) throws Exception {
        return data(mvc.perform(write(post(OFFICES),c).content(r.toString())).andExpect(status().isCreated()).andReturn());
    }
    @Test void realBmSessionCreatesReplaysAndReadsPrivateOfficeAndHistory() throws Exception {
        var c=loginBm();var r=request(c);var o=createOffice(c,r);long id=o.path("officeId").asLong();
        assertThat(o.path("createdByAdminId").asLong()).isEqualTo(adminId);assertThat(o.path("status").asText()).isEqualTo("DRAFT");
        mvc.perform(write(post(OFFICES),c).content(r.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.officeId").value(id));
        mvc.perform(get(OFFICES+"/"+id).secure(true).cookie(c.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.externalDisplayEnabled").value(false));
        mvc.perform(get(OFFICES).secure(true).cookie(c.session())).andExpect(status().isOk());
        mvc.perform(get(OFFICES+"/"+id+"/audits").secure(true).cookie(c.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].actorAdminId").value(adminId)).andExpect(jsonPath("$.data.items[0].details.registrationNumber").value("11680-TEST"));
    }
    @Test void reviewEditStaleWriteAndLogicalDeletionUseVersionedContract() throws Exception {
        var c=loginBm();var r=request(c);long id=createOffice(c,r).path("officeId").asLong();
        mvc.perform(write(patch(OFFICES+"/"+id+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"검토\"}")).andExpect(status().isOk());
        var review=mapper.createObjectNode().put("version",1).put("businessVersion",2).put("decision","CONFIRM").put("method","가상 직접 확인")
                .put("checkedAt",clock.instant().minusSeconds(60).toString()).put("reason","등록 및 영업상태 확인");
        review.putArray("evidenceReferences").add("private-reference");review.putObject("checks").put("registration",true).put("officeIdentity",true).put("representative",true).put("operatingStatus",true);
        mvc.perform(write(post(OFFICES+"/"+id+"/reviews"),c).content(review.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.readiness.listingReady").value(true)).andExpect(jsonPath("$.data.externalDisplayEnabled").value(false));
        var update=mapper.createObjectNode().put("version",2).put("reason","사무소 정보 변경");update.set("details",r.get("details"));
        mvc.perform(write(put(OFFICES+"/"+id),c).content(update.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DRAFT"));
        mvc.perform(write(put(OFFICES+"/"+id),c).content(update.toString())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BROKER_VERSION_CONFLICT"));
        mvc.perform(write(delete(OFFICES+"/"+id),c).content("{\"version\":3,\"reason\":\"계약 종료\"}")).andExpect(status().isOk());
        mvc.perform(get(OFFICES+"/"+id).secure(true).cookie(c.session())).andExpect(status().isNotFound());
        mvc.perform(get(OFFICES+"/"+id+"/audits").secure(true).cookie(c.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(5));
    }
    @Test void noAppJwtAnonymousOrOtherAdminPermissionCanReadOrWrite() throws Exception {
        long before=count("broker_office");
        mvc.perform(get(OFFICES)).andExpect(status().isUnauthorized());
        mvc.perform(get(OFFICES).header("Authorization","Bearer app-token").header("X-Admin","true")).andExpect(status().isUnauthorized());
        var bm=loginBm();var r=request(bm);var office=createOffice(bm,r);long id=office.path("officeId").asLong();
        var other=newAccount(AdminPermission.COMMUNITY);var denied=login(other.getLoginId(),PASSWORD);
        for(String path:new String[]{OFFICES,OFFICES+"/"+id,OFFICES+"/"+id+"/audits"})
            mvc.perform(get(path).secure(true).cookie(denied.session())).andExpect(status().isForbidden());
        mvc.perform(write(post(OFFICES),denied).content(r.toString())).andExpect(status().isForbidden());
        mvc.perform(post(OFFICES).secure(true).cookie(bm.session()).contentType(MediaType.APPLICATION_JSON).content(r.toString())).andExpect(status().isForbidden());
        mvc.perform(post(OFFICES).secure(true).cookie(bm.session(),bm.csrf()).header("X-XSRF-TOKEN","wrong").contentType(MediaType.APPLICATION_JSON).content(r.toString())).andExpect(status().isForbidden());
        assertThat(count("broker_office")).isEqualTo(before+1);
    }
    @Test void malformedInputDirectConfirmationAndPaginationAreRejected() throws Exception {
        var c=loginBm();var r=request(c);
        ((ObjectNode)r.get("details")).putArray("serviceRegionCodes").add("26");
        mvc.perform(write(post(OFFICES),c).content(r.toString())).andExpect(status().isBadRequest());
        ((ObjectNode)r.get("details")).putArray("serviceRegionCodes").add("11680");
        long id=createOffice(c,r).path("officeId").asLong();
        mvc.perform(write(patch(OFFICES+"/"+id+"/status"),c).content("{\"version\":0,\"status\":\"VERIFIED\",\"reason\":\"우회\"}")).andExpect(status().isConflict());
        mvc.perform(write(put(OFFICES+"/"+id),c).content("{\"version\":-1,\"reason\":\"잘못된 입력\"}")).andExpect(status().isBadRequest());
        for(String query:new String[]{"?page=-1","?size=0","?size=101","?page=2147483647&size=100"})
            mvc.perform(get(OFFICES+query).secure(true).cookie(c.session())).andExpect(status().isBadRequest());
    }
    @Test void revokedBmGrantCannotUseExistingLoginCookie() throws Exception {
        var c=loginBm();var r=request(c);long id=createOffice(c,r).path("officeId").asLong();
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",adminId);
        mvc.perform(get(OFFICES+"/"+id).secure(true).cookie(c.session())).andExpect(status().isForbidden());
        mvc.perform(write(delete(OFFICES+"/"+id),c).content("{\"version\":0,\"reason\":\"거부\"}")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM broker_office WHERE id=?",Boolean.class,id)).isTrue();
    }
    @Test void savingUnchangedDraftStillAdvancesVersionAndRecordsTheReason() throws Exception {
        var c=loginBm();var r=request(c);long id=createOffice(c,r).path("officeId").asLong();
        var update=mapper.createObjectNode().put("version",0).put("reason","초안 재확인 저장");update.set("details",r.get("details"));
        mvc.perform(write(put(OFFICES+"/"+id),c).content(update.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(1));
        mvc.perform(get(OFFICES+"/"+id+"/audits").secure(true).cookie(c.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2)).andExpect(jsonPath("$.data.items[0].reason").value("초안 재확인 저장"));
    }
    @Test void suppliedConfirmationDeadlineIsExclusiveWithoutAutomaticPublicActivation() throws Exception {
        var c=loginBm();var r=request(c);long id=createOffice(c,r).path("officeId").asLong();
        mvc.perform(write(patch(OFFICES+"/"+id+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"검토\"}")).andExpect(status().isOk());
        var review=mapper.createObjectNode().put("version",1).put("businessVersion",2).put("decision","CONFIRM").put("method","가상 확인")
                .put("checkedAt",clock.instant().minusSeconds(60).toString()).put("validUntil",clock.instant().plusSeconds(60).toString()).put("reason","테스트 확인");
        review.putArray("evidenceReferences").add("test-only-reference");review.putObject("checks").put("registration",true).put("officeIdentity",true).put("representative",true).put("operatingStatus",true);
        mvc.perform(write(post(OFFICES+"/"+id+"/reviews"),c).content(review.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.readiness.listingReady").value(true));
        clock.advance(java.time.Duration.ofSeconds(60));
        mvc.perform(get(OFFICES+"/"+id).secure(true).cookie(c.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.readiness.listingReady").value(false)).andExpect(jsonPath("$.data.readiness.blockers[0]").value("VERIFICATION_EXPIRED"))
                .andExpect(jsonPath("$.data.externalDisplayEnabled").value(false));
    }
}
