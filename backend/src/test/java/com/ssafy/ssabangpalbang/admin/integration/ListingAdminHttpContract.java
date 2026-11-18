package com.ssafy.ssabangpalbang.admin.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import java.time.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

abstract class ListingAdminHttpContract extends BmAdminIntegrationTestSupport {
    static final String LISTINGS="/api/v1/admin/bm/listings",OFFICES="/api/v1/admin/bm/broker-offices";
    long apartment(String district) {
        jdbc.update("INSERT INTO apartment(complex_code,name,address,district_code,longitude,latitude,created_at,updated_at) VALUES (?,'가상 단지','서울특별시 테스트로 1',?,127.0,37.5,now(),now())",UUID.randomUUID().toString(),district);
        return jdbc.queryForObject("SELECT MAX(id) FROM apartment",Long.class);
    }
    ObjectNode request(AdminCookies c) throws Exception {
        var b=businessRequest();((ObjectNode)b.path("details")).put("businessType","REAL_ESTATE_BROKER");
        long bid=data(mvc.perform(write(post(BUSINESSES),c).content(b.toString())).andExpect(status().isCreated()).andReturn()).path("businessId").asLong();
        businessState(c,bid,0,"PENDING_REVIEW");businessState(c,bid,1,"ACTIVE");
        var office=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("businessId",bid);
        office.putObject("details").put("officeName","가상 중개사무소").put("address","서울특별시 테스트로 1")
                .put("registrationNumber","11680-TEST").put("representativeName","대표").put("contactName","담당").put("contactPhone","02-1234-5678")
                .putArray("serviceRegionCodes").add("11680");
        long oid=data(mvc.perform(write(post(OFFICES),c).content(office.toString())).andExpect(status().isCreated()).andReturn()).path("officeId").asLong();
        mvc.perform(write(patch(OFFICES+"/"+oid+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"검수\"}")).andExpect(status().isOk());
        var verification=mapper.createObjectNode().put("version",1).put("businessVersion",2).put("decision","CONFIRM").put("method","직접 자료 확인")
                .put("checkedAt",clock.instant().minusSeconds(60).toString()).put("validUntil",clock.instant().plusSeconds(60).toString()).put("reason","확인");
        verification.putArray("evidenceReferences").add("private-office-evidence");verification.putObject("checks").put("registration",true).put("officeIdentity",true).put("representative",true).put("operatingStatus",true);
        mvc.perform(write(post(OFFICES+"/"+oid+"/reviews"),c).content(verification.toString())).andExpect(status().isOk());
        var r=mapper.createObjectNode().put("clientRequestId",UUID.randomUUID().toString()).put("officeId",oid).put("sourceReference",UUID.randomUUID().toString());
        var d=r.putObject("details").put("apartmentId",apartment("11680"));
        var content=d.putObject("content").put("title","가상 매물").put("tradeType","SALE").put("exclusiveArea",84.95)
                .put("floorDescription","10층/20층").put("moveInDescription","협의").put("confirmedOn",date().toString())
                .put("publicContact","02-1234-5678").put("sourceEvidence","private-source").put("advertisingInformation","제공 광고 정보");
        content.putObject("price").put("saleWon",900000000);
        content.putArray("photos").addObject().put("materialReference","private-photo").put("rightsEvidence","private-rights");return r;
    }
    LocalDate date() {return clock.instant().atZone(ZoneId.of("Asia/Seoul")).toLocalDate();}
    JsonNode create(AdminCookies c,ObjectNode r) throws Exception {return data(mvc.perform(write(post(LISTINGS),c).content(r.toString())).andExpect(status().isCreated()).andReturn());}
    JsonNode pending(AdminCookies c,long id) throws Exception {
        return data(mvc.perform(write(patch(LISTINGS+"/"+id+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"검수 요청\"}")).andExpect(status().isOk()).andReturn());
    }
    ObjectNode review(JsonNode l) {
        var r=mapper.createObjectNode().put("version",l.path("version").asLong()).put("businessVersion",l.path("businessVersion").asLong())
                .put("officeVersion",l.path("officeVersion").asLong()).put("apartmentFingerprint",l.path("apartment").path("fingerprint").asText())
                .put("decision","APPROVE").put("reason","원본·단지·호가·권리·광고 정보 검수");
        r.putArray("evidenceReferences").add("private-review");r.putObject("checks").put("source",true).put("apartmentMapping",true)
                .put("rights",true).put("pricing",true).put("requiredInformation",true).put("publicContact",true);return r;
    }
    @Test void createReplayDuplicateAndFilteredListKeepAskingPricePrivate() throws Exception {
        var c=loginBm();var r=request(c);var l=create(c,r);long id=l.path("listingId").asLong();
        mvc.perform(write(post(LISTINGS),c).content(r.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.listingId").value(id))
                .andExpect(jsonPath("$.data.priceType").value("ASKING")).andExpect(jsonPath("$.data.externalDisplayEnabled").value(false)).andExpect(jsonPath("$.data.inquiryEnabled").value(false));
        r.put("clientRequestId",UUID.randomUUID().toString());mvc.perform(write(post(LISTINGS),c).content(r.toString())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LISTING_DUPLICATE_REFERENCE"));
        mvc.perform(get(LISTINGS+"?officeId="+l.path("officeId").asLong()+"&apartmentId="+r.path("details").path("apartmentId").asLong()+"&tradeType=SALE&status=DRAFT").secure(true).cookie(c.session()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].listingId").value(id)).andExpect(jsonPath("$.data.totalElements").value(1));
        mvc.perform(get(LISTINGS+"/"+id+"/audits").secure(true).cookie(c.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].actorAdminId").value(adminId));
    }
    @Test void reviewRemapAndDeletePreserveOldApartmentAndDetailHistory() throws Exception {
        var c=loginBm();var r=request(c);long id=create(c,r).path("listingId").asLong();var p=pending(c,id);var approval=review(p);
        ((ObjectNode)approval.get("checks")).put("rights",false);
        mvc.perform(write(post(LISTINGS+"/"+id+"/reviews"),c).content(approval.toString())).andExpect(status().isBadRequest());
        ((ObjectNode)approval.get("checks")).put("rights",true);approval.put("officeVersion",99);
        mvc.perform(write(post(LISTINGS+"/"+id+"/reviews"),c).content(approval.toString())).andExpect(status().isConflict());
        approval=review(p);mvc.perform(write(post(LISTINGS+"/"+id+"/reviews"),c).content(approval.toString())).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.readiness.candidateEligible").value(true));
        long old=r.path("details").path("apartmentId").asLong(),replacement=apartment("11680");((ObjectNode)r.get("details")).put("apartmentId",replacement);
        var update=mapper.createObjectNode().put("version",2).put("reason","단지 연결 수정");update.set("details",r.get("details"));
        mvc.perform(write(put(LISTINGS+"/"+id),c).content(update.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.approvedDetailsRevision").isEmpty()).andExpect(jsonPath("$.data.detailsRevision").value(2));
        mvc.perform(write(put(LISTINGS+"/"+id),c).content(update.toString())).andExpect(status().isConflict());
        mvc.perform(get(LISTINGS+"/"+id+"/revisions/1").secure(true).cookie(c.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.details.apartmentId").value(old));
        var links=BUSINESSES+"/"+jdbc.queryForObject("SELECT o.business_id FROM property_listing l JOIN broker_office o ON o.id=l.office_id WHERE l.id=?",Long.class,id)+"/links";
        mvc.perform(get(links).secure(true).cookie(c.session())).andExpect(jsonPath("$.data.brokerOffices").value(1)).andExpect(jsonPath("$.data.listings").value(1));
        mvc.perform(write(delete(LISTINGS+"/"+id),c).content("{\"version\":3,\"reason\":\"광고 종료\"}")).andExpect(status().isOk());
        mvc.perform(get(links).secure(true).cookie(c.session())).andExpect(jsonPath("$.data.listings").value(0));
        mvc.perform(get(LISTINGS+"/"+id).secure(true).cookie(c.session())).andExpect(status().isNotFound());
        mvc.perform(get(LISTINGS+"/"+id+"/revisions/2").secure(true).cookie(c.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.details.apartmentId").value(replacement));
        mvc.perform(get(LISTINGS+"/"+id+"/audits").secure(true).cookie(c.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(5));
    }
    @Test void anonymousAppJwtOtherRolesAndMissingCsrfCannotAccessOrMutate() throws Exception {
        mvc.perform(get(LISTINGS)).andExpect(status().isUnauthorized());
        mvc.perform(get(LISTINGS).header("Authorization","Bearer app-token").header("X-Admin","true")).andExpect(status().isUnauthorized());
        var c=loginBm();var r=request(c);long id=create(c,r).path("listingId").asLong();long before=count("property_listing");
        var account=newAccount(AdminPermission.REVIEW);var other=login(account.getLoginId(),PASSWORD);
        for(String path:List.of(LISTINGS,LISTINGS+"/"+id,LISTINGS+"/"+id+"/audits",LISTINGS+"/"+id+"/revisions/1"))
            mvc.perform(get(path).secure(true).cookie(other.session())).andExpect(status().isForbidden());
        mvc.perform(write(post(LISTINGS),other).content(r.toString())).andExpect(status().isForbidden());
        mvc.perform(post(LISTINGS).secure(true).cookie(c.session()).contentType(MediaType.APPLICATION_JSON).content(r.toString())).andExpect(status().isForbidden());
        mvc.perform(post(LISTINGS).secure(true).cookie(c.session(),c.csrf()).header("X-XSRF-TOKEN","wrong").contentType(MediaType.APPLICATION_JSON).content(r.toString())).andExpect(status().isForbidden());
        assertThat(count("property_listing")).isEqualTo(before);
    }
    @Test void revokedGrantCannotReadOrDeleteWithPreviouslyIssuedCookie() throws Exception {
        var c=loginBm();long id=create(c,request(c)).path("listingId").asLong();
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id=? AND permission='BM'",adminId);
        mvc.perform(get(LISTINGS+"/"+id).secure(true).cookie(c.session())).andExpect(status().isForbidden());
        mvc.perform(write(delete(LISTINGS+"/"+id),c).content("{\"version\":0,\"reason\":\"거부\"}")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NULL FROM property_listing WHERE id=?",Boolean.class,id)).isTrue();
    }
    @Test void malformedInputDirectActivationAndUnsupportedFiltersAreRejected() throws Exception {
        var c=loginBm();var r=request(c);long id=create(c,r).path("listingId").asLong();
        mvc.perform(write(patch(LISTINGS+"/"+id+"/status"),c).content("{\"version\":0,\"status\":\"ACTIVE\",\"reason\":\"우회\"}")).andExpect(status().isConflict());
        for(String q:List.of("?page=-1","?size=0","?size=101","?page=2147483647&size=100","?officeId=-1","?apartmentId=0","?tradeType=OTHER","?status=EXPIRED"))
            mvc.perform(get(LISTINGS+q).secure(true).cookie(c.session())).andExpect(status().isBadRequest());
        mvc.perform(write(post(LISTINGS),c).content("{}")).andExpect(status().isBadRequest());
        mvc.perform(write(put(LISTINGS+"/"+id),c).content("{\"version\":-1,\"reason\":\"음수\"}")).andExpect(status().isBadRequest());
        mvc.perform(get(LISTINGS+"/9223372036854775807").secure(true).cookie(c.session())).andExpect(status().isNotFound());
        mvc.perform(get(LISTINGS+"/"+id+"/revisions/99").secure(true).cookie(c.session())).andExpect(status().isNotFound());
    }
    @Test void invalidPhotoFutureDateAndMoneyAreBadRequestsButValidRentAndJeonseWork() throws Exception {
        var c=loginBm();var r=request(c);var content=(ObjectNode)r.path("details").path("content");
        content.put("confirmedOn",date().plusDays(1).toString());mvc.perform(write(post(LISTINGS),c).content(r.toString())).andExpect(status().isBadRequest());
        content.put("confirmedOn",date().toString());content.putArray("photos").addNull();mvc.perform(write(post(LISTINGS),c).content(r.toString())).andExpect(status().isBadRequest());
        content.putArray("photos").addObject().put("materialReference","photo").put("rightsEvidence","rights");
        for(String price:List.of("{\"saleWon\":0}","{\"saleWon\":1.5}","{\"saleWon\":100,\"depositWon\":10}","{\"saleWon\":1000000000000000000}")) {
            content.set("price",mapper.readTree(price));mvc.perform(write(post(LISTINGS),c).content(r.toString())).andExpect(status().isBadRequest());
        }
        content.put("tradeType","MONTHLY_RENT");content.putObject("price").put("depositWon",0).put("monthlyRentWon",1000000);
        var l=create(c,r);assertThat(l.path("details").path("content").path("price").path("depositWon").asInt()).isZero();
        r.put("clientRequestId",UUID.randomUUID().toString()).put("sourceReference","jeonse-"+UUID.randomUUID());
        content.put("tradeType","JEONSE");content.putObject("price").put("depositWon",500000000);create(c,r);
    }
    @Test void officeDeadlineAndRegionMismatchBlockCandidatesWithoutEnablingExternalDisplay() throws Exception {
        var c=loginBm();var r=request(c);long id=create(c,r).path("listingId").asLong();var p=pending(c,id);
        mvc.perform(write(post(LISTINGS+"/"+id+"/reviews"),c).content(review(p).toString())).andExpect(status().isOk()).andExpect(jsonPath("$.data.readiness.candidateEligible").value(true));
        clock.advance(Duration.ofSeconds(60));
        mvc.perform(get(LISTINGS+"/"+id).secure(true).cookie(c.session())).andExpect(status().isOk()).andExpect(jsonPath("$.data.readiness.candidateEligible").value(false))
                .andExpect(jsonPath("$.data.externalDisplayEnabled").value(false)).andExpect(jsonPath("$.data.inquiryEnabled").value(false));
        clock.reset();r.put("clientRequestId",UUID.randomUUID().toString()).put("sourceReference","mismatch-"+UUID.randomUUID());((ObjectNode)r.get("details")).put("apartmentId",apartment("11650"));
        long other=create(c,r).path("listingId").asLong();
        mvc.perform(write(patch(LISTINGS+"/"+other+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"지역 불일치\"}")).andExpect(status().isConflict());
    }
    @Test void incompleteDraftCanBeSavedButNotSubmittedAndReplayCannotChangePayload() throws Exception {
        var c=loginBm();var r=request(c);var content=(ObjectNode)r.path("details").path("content");
        content.remove(List.of("price","tradeType","exclusiveArea","floorDescription","moveInDescription","confirmedOn","publicContact","photos","sourceEvidence","advertisingInformation"));
        long id=create(c,r).path("listingId").asLong();
        mvc.perform(write(patch(LISTINGS+"/"+id+"/status"),c).content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"미완성\"}")).andExpect(status().isBadRequest());
        content.put("title","다른 본문");mvc.perform(write(post(LISTINGS),c).content(r.toString())).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LISTING_REQUEST_CONFLICT"));
    }
}
