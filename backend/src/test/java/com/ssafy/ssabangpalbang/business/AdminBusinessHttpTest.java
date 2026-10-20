package com.ssafy.ssabangpalbang.business;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.business.domain.BusinessAuditLog;
import com.ssafy.ssabangpalbang.business.repository.BusinessAuditLogRepository;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = AdminBusinessHttpTest.TestApplication.class, properties = {
        "spring.datasource.url=jdbc:h2:mem:admin_business;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.flyway.enabled=false"
})
@AutoConfigureMockMvc
class AdminBusinessHttpTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired MemberRepository members;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean JwtTokenProvider tokens;
    @MockitoSpyBean BusinessAuditLogRepository audits;
    private Long memberId;
    private static final String PATH = "/api/v1/admin/businesses";

    @BeforeEach
    void member() {
        memberId = newMember();
        when(tokens.parseAccessToken("valid")).thenReturn(memberId);
    }

    @Test
    void unregisteredMembersCannotCreateOrReadOrUpdateBusinesses() throws Exception {
        create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_ACCESS_DENIED"));
        mvc.perform(get(PATH).header("Authorization", "Bearer valid")).andExpect(status().isForbidden());
        mvc.perform(get(PATH + "/1").header("Authorization", "Bearer valid")).andExpect(status().isForbidden());
        mvc.perform(put(PATH + "/1").header("Authorization", "Bearer valid")
                .contentType(MediaType.APPLICATION_JSON).content(updateBody(0, details("MOVING_PARTNER"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void oldSelfServiceEndpointIsNoLongerAvailable() throws Exception {
        mvc.perform(post("/api/v1/businesses").header("Authorization", "Bearer valid")
                .contentType(MediaType.APPLICATION_JSON).content(
                        "{\"businessType\":\"MOVING_PARTNER\",\"clientRequestId\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {"DEVELOPER_ADVERTISER", "MOVING_PARTNER", "INTERIOR_PARTNER", "REAL_ESTATE_BROKER"})
    void adminCreatesCompanyWithoutCompanyMemberOrApplication(String type) throws Exception {
        grant(memberId);
        JsonNode data = data(create(body(type, UUID.randomUUID())).andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("BUSINESS_CREATED"))
                .andExpect(jsonPath("$.data.details.businessName").value("싸방 이사"))
                .andExpect(jsonPath("$.data.details.businessType").value(type))
                .andExpect(jsonPath("$.data.version").value(0))
                .andExpect(jsonPath("$.data.createdByMemberId").value(memberId))
                .andExpect(jsonPath("$.data.applicationId").doesNotExist())
                .andExpect(jsonPath("$.data.applicationStatus").doesNotExist()));
        long id = data.path("businessId").asLong();
        assertThat(jdbc.queryForObject("SELECT created_by_member_id FROM business_account WHERE id = ?",
                Long.class, id)).isEqualTo(memberId);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_audit_log WHERE business_id = ? AND action = 'CREATE_BUSINESS'",
                Long.class, id)).isEqualTo(1L);
    }

    @Test
    void retryIsIdempotentButChangedOriginalPayloadConflicts() throws Exception {
        grant(memberId);
        UUID key = UUID.randomUUID();
        ObjectNode request = body("MOVING_PARTNER", key);
        JsonNode first = data(create(request).andExpect(status().isCreated()));
        JsonNode replay = data(create(request).andExpect(status().isOk()));
        assertThat(replay).isEqualTo(first);
        ((ObjectNode) request.path("details")).put("contactPhone", "010-5555-6666");
        create(request).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BUSINESS_REQUEST_CONFLICT"));
        assertThat(auditCount(first.path("businessId").asLong())).isEqualTo(1);
    }

    @Test
    void differentAdminsUsingSameUuidCreateSeparateCompanies() throws Exception {
        grant(memberId);
        UUID key = UUID.randomUUID();
        JsonNode first = data(create(body("MOVING_PARTNER", key)).andExpect(status().isCreated()));
        long other = newMember();
        grant(other);
        when(tokens.parseAccessToken("valid")).thenReturn(other);
        JsonNode second = data(create(body("MOVING_PARTNER", key)).andExpect(status().isCreated()));
        assertThat(second.path("businessId")).isNotEqualTo(first.path("businessId"));
        assertThat(second.path("createdByMemberId").asLong()).isEqualTo(other);
    }

    @Test
    void anotherAdminCanReadAndUpdateWithoutBecomingCompanyOwner() throws Exception {
        grant(memberId);
        JsonNode first = data(create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isCreated()));
        long id = first.path("businessId").asLong();
        long other = newMember();
        grant(other);
        when(tokens.parseAccessToken("valid")).thenReturn(other);
        mvc.perform(get(PATH + "/" + id).header("Authorization", "Bearer valid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.createdByMemberId").value(memberId));
        ObjectNode changed = details("MOVING_PARTNER").put("businessName", "수정 업체");
        JsonNode updated = data(mvc.perform(put(PATH + "/" + id).header("Authorization", "Bearer valid")
                .contentType(MediaType.APPLICATION_JSON).content(updateBody(0, changed)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("BUSINESS_UPDATED")));
        assertThat(updated.path("details").path("businessName").asText()).isEqualTo("수정 업체");
        assertThat(updated.path("version").asLong()).isEqualTo(1);
        assertThat(updated.path("createdByMemberId").asLong()).isEqualTo(memberId);
        assertThat(updated.path("updatedByMemberId").asLong()).isEqualTo(other);
        assertThat(auditCount(id)).isEqualTo(2);
    }

    @Test
    void staleUpdateIsRejectedWithoutOverwritingOrAudit() throws Exception {
        grant(memberId);
        long id = data(create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isCreated()))
                .path("businessId").asLong();
        update(id, 0, details("MOVING_PARTNER").put("businessName", "먼저 저장"))
                .andExpect(status().isOk());
        update(id, 0, details("MOVING_PARTNER").put("businessName", "오래된 화면"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUSINESS_VERSION_CONFLICT"));
        assertThat(jdbc.queryForObject("SELECT business_name FROM business_account WHERE id = ?", String.class, id))
                .isEqualTo("먼저 저장");
        assertThat(auditCount(id)).isEqualTo(2);
    }

    @Test
    void replayAfterUpdateReturnsCurrentCompanyWithoutRevertingIt() throws Exception {
        grant(memberId);
        ObjectNode original = body("MOVING_PARTNER", UUID.randomUUID());
        JsonNode first = data(create(original).andExpect(status().isCreated()));
        long id = first.path("businessId").asLong();
        update(id, 0, details("INTERIOR_PARTNER").put("businessName", "현재 업체")).andExpect(status().isOk());
        create(original).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.details.businessName").value("현재 업체"))
                .andExpect(jsonPath("$.data.details.businessType").value("INTERIOR_PARTNER"))
                .andExpect(jsonPath("$.data.version").value(1));
        assertThat(auditCount(id)).isEqualTo(2);
    }

    @Test
    void clientCannotSpoofOperatorOrApprovalOrPublishingState() throws Exception {
        grant(memberId);
        ObjectNode request = body("MOVING_PARTNER", UUID.randomUUID());
        request.put("createdByMemberId", 999999).put("ownerMemberId", 999999)
                .put("approved", true).put("published", true);
        create(request).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.createdByMemberId").value(memberId))
                .andExpect(jsonPath("$.data.approved").doesNotExist())
                .andExpect(jsonPath("$.data.published").doesNotExist());
    }

    @Test
    void revokedOrWithdrawnAdminCannotUseExistingToken() throws Exception {
        grant(memberId);
        ObjectNode original = body("MOVING_PARTNER", UUID.randomUUID());
        create(original).andExpect(status().isCreated());
        jdbc.update("DELETE FROM admin_member WHERE member_id = ?", memberId);
        create(original).andExpect(status().isForbidden());
        grant(memberId);
        jdbc.update("UPDATE member SET status = 'WITHDRAWN', deleted_at = CURRENT_TIMESTAMP WHERE id = ?", memberId);
        create(original).andExpect(status().isForbidden());
        mvc.perform(get(PATH).header("Authorization", "Bearer valid")).andExpect(status().isForbidden());
    }

    @Test
    void listingIsPagedAndDoesNotExposeLegacyDrafts() throws Exception {
        grant(memberId);
        long id = data(create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isCreated()))
                .path("businessId").asLong();
        jdbc.update("""
                INSERT INTO business_account (created_by_member_id, business_type, client_request_id,
                    created_at, updated_at, row_version)
                VALUES (?, 'MOVING_PARTNER', ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0)
                """, memberId, UUID.randomUUID());
        Long legacy = jdbc.queryForObject("SELECT MAX(id) FROM business_account", Long.class);
        mvc.perform(get(PATH + "?page=0&size=1").header("Authorization", "Bearer valid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].businessId").value(id));
        mvc.perform(get(PATH + "/" + legacy).header("Authorization", "Bearer valid"))
                .andExpect(status().isNotFound());
        update(legacy, 0, details("MOVING_PARTNER")).andExpect(status().isNotFound());
        mvc.perform(get(PATH + "?size=101").header("Authorization", "Bearer valid")).andExpect(status().isBadRequest());
        mvc.perform(get(PATH + "?page=-1").header("Authorization", "Bearer valid")).andExpect(status().isBadRequest());
    }

    @Test
    void paginationRejectsOffsetsBeyondJpaLimit() throws Exception {
        grant(memberId);
        mvc.perform(get(PATH + "?page=2147483647&size=100").header("Authorization", "Bearer valid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
        mvc.perform(get(PATH + "?page=2147483647&size=1").header("Authorization", "Bearer valid"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(0));
    }

    @Test
    void invalidInputDoesNotCreateCompany() throws Exception {
        grant(memberId);
        long before = count("business_account");
        for (String field : new String[]{"businessType", "businessName", "contactName", "contactPhone"}) {
            ObjectNode request = body("MOVING_PARTNER", UUID.randomUUID());
            ((ObjectNode) request.path("details")).putNull(field);
            create(request).andExpect(status().isBadRequest());
        }
        for (String key : new String[]{"bad", "1-1-1-1-1", "AAAAAAAAAAAAAAAAAAAAAA=="}) {
            create(body("MOVING_PARTNER", UUID.randomUUID()).put("clientRequestId", key)).andExpect(status().isBadRequest());
        }
        create(body("MOVING_PARTNER", UUID.randomUUID()).putNull("details")).andExpect(status().isBadRequest());
        ObjectNode request = body("MOVING_PARTNER", UUID.randomUUID());
        ((ObjectNode) request.path("details")).put("contactEmail", "invalid");
        create(request).andExpect(status().isBadRequest());
        assertThat(count("business_account")).isEqualTo(before);
    }

    @Test
    void unauthenticatedCallsAreRejected() throws Exception {
        mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body("MOVING_PARTNER", UUID.randomUUID()).toString()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
    }

    @Test
    void auditFailureRollsBackCreateAndUpdate() throws Exception {
        grant(memberId);
        long id = data(create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isCreated()))
                .path("businessId").asLong();
        long before = count("business_account");
        doThrow(new IllegalStateException("simulated audit failure")).when(audits).save(any(BusinessAuditLog.class));
        create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isInternalServerError());
        assertThat(count("business_account")).isEqualTo(before);
        update(id, 0, details("MOVING_PARTNER").put("businessName", "저장되면 안 됨")).andExpect(status().isInternalServerError());
        assertThat(jdbc.queryForObject("SELECT business_name FROM business_account WHERE id = ?", String.class, id))
                .isEqualTo("싸방 이사");
        assertThat(jdbc.queryForObject("SELECT row_version FROM business_account WHERE id = ?", Long.class, id)).isZero();
        assertThat(auditCount(id)).isEqualTo(1);
    }

    private Long newMember() {
        String suffix = UUID.randomUUID().toString();
        return members.saveAndFlush(new Member(suffix + "@example.com", "unused", suffix)).getId();
    }
    private void grant(long id) {
        jdbc.update("INSERT INTO admin_member (member_id, created_at) VALUES (?, CURRENT_TIMESTAMP)", id);
    }
    private ObjectNode details(String type) {
        return mapper.createObjectNode().put("businessType", type).put("businessName", " 싸방 이사 ")
                .put("businessRegistrationNumber", "1234567890").put("contactName", "담당자")
                .put("contactPhone", "010-1234-5678").put("contactEmail", "contact@example.com");
    }
    private ObjectNode body(String type, UUID key) {
        ObjectNode result = mapper.createObjectNode().put("clientRequestId", key.toString());
        result.set("details", details(type));
        return result;
    }
    private String updateBody(long version, ObjectNode details) {
        ObjectNode result = mapper.createObjectNode().put("version", version);
        result.set("details", details);
        return result.toString();
    }
    private ResultActions create(ObjectNode request) throws Exception {
        return mvc.perform(post(PATH).header("Authorization", "Bearer valid").contentType(MediaType.APPLICATION_JSON).content(request.toString()));
    }
    private ResultActions update(long id, long version, ObjectNode details) throws Exception {
        return mvc.perform(put(PATH + "/" + id).header("Authorization", "Bearer valid")
                .contentType(MediaType.APPLICATION_JSON).content(updateBody(version, details)));
    }
    private JsonNode data(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString()).path("data");
    }
    private long count(String table) { return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class); }
    private long auditCount(long id) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM business_audit_log WHERE business_id = ?", Long.class, id);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @ComponentScan({"com.ssafy.ssabangpalbang.business.controller", "com.ssafy.ssabangpalbang.business.service",
            "com.ssafy.ssabangpalbang.admin.service"})
    @EntityScan({"com.ssafy.ssabangpalbang.member", "com.ssafy.ssabangpalbang.business.domain",
            "com.ssafy.ssabangpalbang.admin.domain"})
    @EnableJpaRepositories({"com.ssafy.ssabangpalbang.member.repository", "com.ssafy.ssabangpalbang.business.repository",
            "com.ssafy.ssabangpalbang.admin.repository"})
    @Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class})
    static class TestApplication {
        @Bean Clock clock() { return Clock.fixed(Instant.parse("2026-10-20T04:00:00.123456789Z"), ZoneOffset.UTC); }
    }
}
