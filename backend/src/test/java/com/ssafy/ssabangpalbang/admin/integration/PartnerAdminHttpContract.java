package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import java.time.Duration;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

abstract class PartnerAdminHttpContract extends BmAdminIntegrationTestSupport {
    static final String PARTNERS="/api/v1/admin/bm/partners";
    ObjectNode request(AdminCookies c,String type,String region) throws Exception {
        var b=businessRequest();((ObjectNode)b.get("details")).put("businessType",type);
        long bid=data(mvc.perform(write(post(BUSINESSES),c).content(b.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,bid,0,"PENDING_REVIEW");businessState(c,bid,1,"ACTIVE");
        var r=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("businessId",bid);
        var d=r.putObject("details").put("serviceType",type);d.putArray("serviceRegionCodes").add(region);
        var content=d.putObject("content").put("displayName","가상 제휴 서비스").put("introduction","소개\n현장 견적 필요").put("publicContact","02-1234-5678");
        content.putObject("contract").put("reference","private-contract").put("version","v1")
                .put("startsAt",clock.instant().minusSeconds(60).toString()).put("endsAt",clock.instant().plusSeconds(60).toString());
        return r;
    }
    long createPartner(AdminCookies c,ObjectNode r) throws Exception {
        return data(mvc.perform(write(post(PARTNERS),c).content(r.toString())).andExpect(status().isCreated()).andReturn()).path("partnerId").asLong();
    }
    ObjectNode review(long version) {
        var r=mapper.createObjectNode().put("version",version).put("businessVersion",2).put("decision","APPROVE").put("reason","계약 및 자료 검수");
        r.putArray("evidenceReferences").add("private-evidence");r.putObject("checks").put("contract",true).put("rights",true).put("contact",true).put("priceGuidance",true);return r;
    }
    @Test void createsReplaysAndReturnsUnknownPriceNoReviewsAndSafeFilters() throws Exception {
        var c=loginBm();var r=request(c,"MOVING_PARTNER","11680");long id=createPartner(c,r);
        mvc.perform(write(post(PARTNERS),c).content(r.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.partnerId").value(id))
                .andExpect(jsonPath("$.data.details.content.priceGuidance.mode").value("UNKNOWN"))
                .andExpect(jsonPath("$.data.reviewSummary.status").value("NONE")).andExpect(jsonPath("$.data.reviewSummary.count").value(0))
                .andExpect(jsonPath("$.data.reviewSummary.averageRating").isEmpty()).andExpect(jsonPath("$.data.quoteGuaranteed").value(false))
                .andExpect(jsonPath("$.data.externalDisplayEnabled").value(false)).andExpect(jsonPath("$.data.inquiryEnabled").value(false));
        mvc.perform(get(PARTNERS+"?type=MOVING_PARTNER&regionCode=11680").secure(true).cookie(c.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].partnerId").value(id));
        mvc.perform(get(PARTNERS+"/"+id+"/audits").secure(true).cookie(c.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].actorAdminId").value(adminId));
    }
    @Test void approvalEditsSameDraftAndDeleteAreVersionedWithPreservedHistory() throws Exception {
        var c=loginBm();var r=request(c,"INTERIOR_PARTNER","11");long id=createPartner(c,r);
        mvc.perform(write(patch(PARTNERS+"/"+id+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"검토\"}")).andExpect(status().isOk());
        mvc.perform(write(post(PARTNERS+"/"+id+"/reviews"),c).content(review(1).put("businessVersion",1).toString())).andExpect(status().isConflict());
        mvc.perform(write(post(PARTNERS+"/"+id+"/reviews"),c).content(review(1).toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE")).andExpect(jsonPath("$.data.readiness.candidateEligible").value(true));
        var update=mapper.createObjectNode().put("version",2).put("reason","자료 재확인");update.set("details",r.get("details"));
        mvc.perform(write(put(PARTNERS+"/"+id),c).content(update.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DRAFT"));
        mvc.perform(write(put(PARTNERS+"/"+id),c).content(update.toString())).andExpect(status().isConflict());
        update.put("version",3);
        mvc.perform(write(put(PARTNERS+"/"+id),c).content(update.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(4));
        mvc.perform(write(delete(PARTNERS+"/"+id),c).content("{\"version\":4,\"reason\":\"제휴 종료\"}")).andExpect(status().isOk());
        mvc.perform(get(PARTNERS+"/"+id).secure(true).cookie(c.session())).andExpect(status().isNotFound());
        mvc.perform(get(PARTNERS+"/"+id+"/audits").secure(true).cookie(c.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(6));
    }
    @Test void generalAppOtherPermissionsAndMissingCsrfCannotReadOrWrite() throws Exception {
        mvc.perform(get(PARTNERS)).andExpect(status().isUnauthorized());
        mvc.perform(get(PARTNERS).header("Authorization","Bearer app-token").header("X-Admin","true")).andExpect(status().isUnauthorized());
        var c=loginBm();var r=request(c,"MOVING_PARTNER","11");long id=createPartner(c,r);
        var other=newAccount(AdminPermission.REVIEW);var denied=login(other.getLoginId(),PASSWORD);
        for(String path:new String[]{PARTNERS,PARTNERS+"/"+id,PARTNERS+"/"+id+"/audits"})
            mvc.perform(get(path).secure(true).cookie(denied.session())).andExpect(status().isForbidden());
        mvc.perform(write(post(PARTNERS),denied).content(r.toString())).andExpect(status().isForbidden());
        mvc.perform(post(PARTNERS).secure(true).cookie(c.session()).contentType(MediaType.APPLICATION_JSON).content(r.toString())).andExpect(status().isForbidden());
        mvc.perform(post(PARTNERS).secure(true).cookie(c.session(),c.csrf()).header("X-XSRF-TOKEN","wrong").contentType(MediaType.APPLICATION_JSON).content(r.toString())).andExpect(status().isForbidden());
    }
    @Test void invalidRegionsRightsPricePaginationAndDirectActiveAreRejected() throws Exception {
        var c=loginBm();var r=request(c,"MOVING_PARTNER","26");
        mvc.perform(write(post(PARTNERS),c).content(r.toString())).andExpect(status().isBadRequest());
        ((ObjectNode)r.get("details")).putArray("serviceRegionCodes").add("11");
        var content=(ObjectNode)r.path("details").path("content");
        content.putArray("workCases").addObject().put("title","사례").put("description","설명").put("materialReference","private-image");
        mvc.perform(write(post(PARTNERS),c).content(r.toString())).andExpect(status().isBadRequest());
        content.remove("workCases");long id=createPartner(c,r);
        mvc.perform(write(patch(PARTNERS+"/"+id+"/status"),c).content("{\"version\":0,\"status\":\"ACTIVE\",\"reason\":\"우회\"}")).andExpect(status().isConflict());
        for(String query:new String[]{"?type=REAL_ESTATE_BROKER","?regionCode=26","?page=-1","?size=101","?page=2147483647&size=100"})
            mvc.perform(get(PARTNERS+query).secure(true).cookie(c.session())).andExpect(status().isBadRequest());
        content.putObject("priceGuidance").put("mode","FROM").put("minWon",100000);
        var update=mapper.createObjectNode().put("version",0).put("reason","근거 없는 가격");update.set("details",r.get("details"));
        mvc.perform(write(put(PARTNERS+"/"+id),c).content(update.toString())).andExpect(status().isBadRequest());
    }
    @Test void revokedGrantCannotUseExistingCookieAndDoesNotDeletePartner() throws Exception {
        var c=loginBm();var r=request(c,"MOVING_PARTNER","11");long id=createPartner(c,r);
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",adminId);
        mvc.perform(get(PARTNERS+"/"+id).secure(true).cookie(c.session())).andExpect(status().isForbidden());
        mvc.perform(write(delete(PARTNERS+"/"+id),c).content("{\"version\":0,\"reason\":\"거부\"}")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM partner_profile WHERE id=?",Boolean.class,id)).isTrue();
    }
    @Test void supportedPriceGuidanceAndRightsEvidenceRoundTripWithoutGuaranteeingQuote() throws Exception {
        var c=loginBm();var r=request(c,"INTERIOR_PARTNER","11680");var content=(ObjectNode)r.path("details").path("content");
        content.putArray("workCases").addObject().put("title","가상 작업 사례").put("description","권리 확인된 설명")
                .put("materialReference","private-material").put("rightsEvidence","private-rights");
        var price=content.putObject("priceGuidance").put("mode","FROM").put("minWon",100000).put("basis","예시 작업 범위")
                .put("asOf",clock.instant().atZone(java.time.ZoneId.of("Asia/Seoul")).toLocalDate().toString()).put("source","operator-source");
        long id=createPartner(c,r);price.put("mode","RANGE").put("maxWon",200000);
        var update=mapper.createObjectNode().put("version",0).put("reason","금액 안내 범위 보완");update.set("details",r.get("details"));
        mvc.perform(write(put(PARTNERS+"/"+id),c).content(update.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.details.content.priceGuidance.minWon").value(100000))
                .andExpect(jsonPath("$.data.details.content.priceGuidance.maxWon").value(200000)).andExpect(jsonPath("$.data.quoteGuaranteed").value(false));
        mvc.perform(get(PARTNERS+"/"+id).secure(true).cookie(c.session())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.details.content.workCases[0].rightsEvidence").value("private-rights"));
    }
    @Test void contractEndBoundaryImmediatelyExcludesCandidateButNeverEnablesPublicDisplay() throws Exception {
        var c=loginBm();var r=request(c,"MOVING_PARTNER","11");long id=createPartner(c,r);
        mvc.perform(write(patch(PARTNERS+"/"+id+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"검토\"}")).andExpect(status().isOk());
        mvc.perform(write(post(PARTNERS+"/"+id+"/reviews"),c).content(review(1).toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.readiness.candidateEligible").value(true));
        clock.advance(Duration.ofSeconds(60));
        mvc.perform(get(PARTNERS+"/"+id).secure(true).cookie(c.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.readiness.candidateEligible").value(false))
                .andExpect(jsonPath("$.data.readiness.blockers[0]").value("CONTRACT_EXPIRED")).andExpect(jsonPath("$.data.externalDisplayEnabled").value(false))
                .andExpect(jsonPath("$.data.inquiryEnabled").value(false));
    }
}
