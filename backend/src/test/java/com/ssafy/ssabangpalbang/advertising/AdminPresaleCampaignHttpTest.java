package com.ssafy.ssabangpalbang.advertising;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.advertising.dto.request.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.*;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.ActiveProfiles("campaign-test")
@SpringBootTest(classes=CampaignServiceTestSupport.TestApplication.class,properties={
        "spring.datasource.url=jdbc:h2:mem:campaign_http;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop","spring.flyway.enabled=false"})
@AutoConfigureMockMvc
class AdminPresaleCampaignHttpTest extends CampaignServiceTestSupport {
    static final String PATH="/api/v1/admin/bm/presale-campaigns";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @BeforeEach void token() {when(tokens.parseAccessToken("test-app")).thenReturn(adminId);}
    @Test void adminCrudReviewAndDeleteUseCurrentVersionAndNeverPublish() throws Exception {
        var req=body();
        var c=data(create(req).andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("CAMPAIGN_CREATED"))
                .andExpect(jsonPath("$.data.externalDisplayEnabled").value(false))
                .andExpect(jsonPath("$.data.details.publicContact").value("02-1234-5678")));
        long id=c.path("campaignId").asLong();
        String json=c.toString();
        assertThat(json).doesNotContain("internal@example.com","010-9999-8888","내부 계약 담당자","requestFingerprint","clientRequestId");
        create(req).andExpect(status().isOk()).andExpect(jsonPath("$.code").value("CAMPAIGN_ALREADY_CREATED"));
        mvc.perform(get(PATH+"?page=0&size=1").header("Authorization","Bearer test-app"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[0].campaignId").value(id));
        activateBusiness();
        mvc.perform(patch(PATH+"/"+id+"/status").header("Authorization","Bearer test-app")
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"version":0,"status":"PENDING_REVIEW","reason":"검토 제출"}
                        """)).andExpect(status().isOk());
        var pending=service.get(id);
        mvc.perform(post(PATH+"/"+id+"/reviews").header("Authorization","Bearer test-app")
                .contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsString(review(pending))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.approvedRevision").value(1))
                .andExpect(jsonPath("$.data.eligibility.phase").value("SCHEDULED"))
                .andExpect(jsonPath("$.data.eligibility.displayEligible").value(false));
        var edit=new CampaignUpdateRequest(2L,CampaignFixtures.details(b->b.title="수정 소재"),"표시 자료 변경");
        mvc.perform(put(PATH+"/"+id).header("Authorization","Bearer test-app").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(edit))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revision").value(2)).andExpect(jsonPath("$.data.status").value("DRAFT"));
        mvc.perform(put(PATH+"/"+id).header("Authorization","Bearer test-app").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(edit))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_VERSION_CONFLICT"));
        mvc.perform(delete(PATH+"/"+id).header("Authorization","Bearer test-app").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":3,\"reason\":\"운영 종료\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_DELETED"));
        mvc.perform(get(PATH+"/"+id).header("Authorization","Bearer test-app")).andExpect(status().isNotFound());
        create(req).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CAMPAIGN_DELETED"));
        assertThat(audits(id)).isEqualTo(5);
    }
    @Test void incompleteDraftIsAllowedButMalformedProvidedValuesAreNot() throws Exception {
        ObjectNode req=body();req.set("details",mapper.createObjectNode());
        create(req).andExpect(status().isCreated());
        for(String field:List.of("regionCode","landingUrl","publicContact")) {
            ObjectNode bad=body();
            ((ObjectNode)bad.path("details")).put(field,"invalid");
            create(bad).andExpect(status().isBadRequest());
        }
        ObjectNode bad=body();((ObjectNode)bad.path("details")).put("latitude",999);
        create(bad).andExpect(status().isBadRequest());
    }
    @Test void malformedUuidNullFieldsAndInvalidEnumsReturn400WithoutWrites() throws Exception {
        long before=jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign",Long.class);
        for(String key:List.of("bad","1-1-1-1-1","AAAAAAAAAAAAAAAAAAAAAA==")) {
            create(body().put("clientRequestId",key)).andExpect(status().isBadRequest());
        }
        for(String field:List.of("clientRequestId","businessId","details")) {
            ObjectNode bad=body();bad.putNull(field);create(bad).andExpect(status().isBadRequest());
        }
        create(body().put("businessId",0)).andExpect(status().isBadRequest());
        ObjectNode bad=body();((ObjectNode)bad.path("details")).put("type","INVALID");
        create(bad).andExpect(status().isBadRequest());
        for(String input:List.of("{}","null","{")) {
            mvc.perform(post(PATH).header("Authorization","Bearer test-app").contentType(MediaType.APPLICATION_JSON)
                    .content(input)).andExpect(status().isBadRequest());
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM presale_campaign",Long.class)).isEqualTo(before);
    }
    @Test void paginationAndPathBoundariesAreValidated() throws Exception {
        for(String query:List.of("?page=-1","?size=0","?size=101","?page=2147483647&size=100","?page=x")) {
            mvc.perform(get(PATH+query).header("Authorization","Bearer test-app")).andExpect(status().isBadRequest());
        }
        mvc.perform(get(PATH+"?page=2147483647&size=1").header("Authorization","Bearer test-app"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(0));
        for(String id:List.of("0","-1","not-a-number")) {
            mvc.perform(get(PATH+"/"+id).header("Authorization","Bearer test-app")).andExpect(status().isBadRequest());
        }
    }
    @Test void staleRevisionAndMissingReviewChecksNeverApprove() throws Exception {
        var c=pending();
        var r=(ObjectNode)mapper.valueToTree(review(c));
        r.put("revision",99);
        sendReview(c.campaignId(),r).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CAMPAIGN_REVISION_CONFLICT"));
        for(String field:List.of("contract","rights","source","claims")) {
            var bad=(ObjectNode)mapper.valueToTree(review(c));((ObjectNode)bad.path("checks")).remove(field);
            sendReview(c.campaignId(),bad).andExpect(status().isBadRequest());
        }
        r=(ObjectNode)mapper.valueToTree(review(c));r.put("decision","INVALID");
        sendReview(c.campaignId(),r).andExpect(status().isBadRequest());
        mvc.perform(patch(PATH+"/"+c.campaignId()+"/status").header("Authorization","Bearer test-app")
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1,\"status\":\"APPROVED\",\"reason\":\"우회\"}"))
                .andExpect(status().isConflict());
        mvc.perform(delete(PATH+"/"+c.campaignId()).header("Authorization","Bearer test-app")
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1,\"reason\":\" \"}"))
                .andExpect(status().isBadRequest());
        assertThat(audits(c.campaignId())).isEqualTo(2);
    }
    @Test void spoofedActorFieldsDoNotChangeVerifiedCreator() throws Exception {
        create(body().put("createdByMemberId",999999).put("approved",true).put("externalDisplayEnabled",true))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.createdByMemberId").value(adminId))
                .andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.externalDisplayEnabled").value(false));
    }
    private ObjectNode body() {return mapper.valueToTree(request());}
    private ResultActions create(ObjectNode body) throws Exception {
        return mvc.perform(post(PATH).header("Authorization","Bearer test-app").contentType(MediaType.APPLICATION_JSON).content(body.toString()));
    }
    private ResultActions sendReview(long id,ObjectNode body) throws Exception {
        return mvc.perform(post(PATH+"/"+id+"/reviews").header("Authorization","Bearer test-app")
                .contentType(MediaType.APPLICATION_JSON).content(body.toString()));
    }
    private JsonNode data(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString()).path("data");
    }
}
