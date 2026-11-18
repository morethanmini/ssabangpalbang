package com.ssafy.ssabangpalbang.business;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.security.AdminWebSessionVerifier;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import com.ssafy.ssabangpalbang.business.service.AdminBusinessService;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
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
import org.junit.jupiter.params.provider.CsvSource;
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
    @Autowired AdminBusinessService service;
    @MockitoBean JwtTokenProvider tokens;
    @MockitoBean AdminWebSessionVerifier adminSessions;
    @MockitoSpyBean BusinessAuditLogRepository audits;
    private Long memberId;
    private static final String PATH = "/api/v1/admin/bm/businesses";

    @BeforeEach
    void member() {
        memberId = newMember();
        when(tokens.parseAccessToken("valid")).thenReturn(memberId);
        when(adminSessions.requireVerifiedAdminId()).thenReturn(memberId);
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
                .andExpect(jsonPath("$.data.createdByAdminId").value(memberId))
                .andExpect(jsonPath("$.data.applicationId").doesNotExist())
                .andExpect(jsonPath("$.data.applicationStatus").doesNotExist()));
        long id = data.path("businessId").asLong();
        assertThat(jdbc.queryForObject("SELECT created_by_admin_id FROM business_account WHERE id = ?",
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
        when(adminSessions.requireVerifiedAdminId()).thenReturn(other);
        JsonNode second = data(create(body("MOVING_PARTNER", key)).andExpect(status().isCreated()));
        assertThat(second.path("businessId")).isNotEqualTo(first.path("businessId"));
        assertThat(second.path("createdByAdminId").asLong()).isEqualTo(other);
    }

    @Test
    void anotherAdminCanReadAndUpdateWithoutBecomingCompanyOwner() throws Exception {
        grant(memberId);
        JsonNode first = data(create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isCreated()));
        long id = first.path("businessId").asLong();
        long other = newMember();
        grant(other);
        when(tokens.parseAccessToken("valid")).thenReturn(other);
        when(adminSessions.requireVerifiedAdminId()).thenReturn(other);
        mvc.perform(get(PATH + "/" + id).header("Authorization", "Bearer valid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.createdByAdminId").value(memberId));
        ObjectNode changed = details("MOVING_PARTNER").put("businessName", "수정 업체");
        JsonNode updated = data(mvc.perform(put(PATH + "/" + id).header("Authorization", "Bearer valid")
                .contentType(MediaType.APPLICATION_JSON).content(updateBody(0, changed)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("BUSINESS_UPDATED")));
        assertThat(updated.path("details").path("businessName").asText()).isEqualTo("수정 업체");
        assertThat(updated.path("version").asLong()).isEqualTo(1);
        assertThat(updated.path("createdByAdminId").asLong()).isEqualTo(memberId);
        assertThat(updated.path("updatedByAdminId").asLong()).isEqualTo(other);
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
        request.put("createdByAdminId", 999999).put("ownerMemberId", 999999)
                .put("approved", true).put("published", true);
        create(request).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.createdByAdminId").value(memberId))
                .andExpect(jsonPath("$.data.approved").doesNotExist())
                .andExpect(jsonPath("$.data.published").doesNotExist());
    }

    @Test
    void revokedOrDisabledAdminCannotUseExistingSession() throws Exception {
        grant(memberId);
        ObjectNode original = body("MOVING_PARTNER", UUID.randomUUID());
        create(original).andExpect(status().isCreated());
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id = ?", memberId);
        create(original).andExpect(status().isForbidden());
        grant(memberId);
        jdbc.update("UPDATE admin_account SET status = 'DISABLED' WHERE id = ?", memberId);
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
                    created_at, updated_at, row_version, status)
                VALUES (?, 'MOVING_PARTNER', ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0, 'DRAFT')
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

    @Test
    void lifecycleRequiresReviewBeforeActivationAndReactivation() throws Exception {
        grant(memberId);
        long id = data(create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isCreated()))
                .path("businessId").asLong();
        changeStatus(id, 0, "ACTIVE", "바로 활성화").andExpect(status().isConflict());
        changeStatus(id, 0, "PENDING_REVIEW", "계약 확인 요청").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.data.displayEligible").value(false));
        changeStatus(id, 1, "ACTIVE", "검토 완료").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayEligible").value(true));
        changeStatus(id, 2, "SUSPENDED", "운영 중지 요청").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayEligible").value(false));
        changeStatus(id, 3, "ACTIVE", "검토 생략").andExpect(status().isConflict());
        changeStatus(id, 3, "PENDING_REVIEW", "재검토").andExpect(status().isOk());
        changeStatus(id, 4, "ACTIVE", "재검토 완료").andExpect(status().isOk());
        changeStatus(id, 5, "EXPIRED", "계약 만료 확인").andExpect(status().isOk());
        changeStatus(id, 6, "ACTIVE", "직접 복원").andExpect(status().isConflict());
        changeStatus(id, 6, "PENDING_REVIEW", "갱신 검토").andExpect(status().isOk());
        assertThat(auditCount(id)).isEqualTo(8);
        var last = jdbc.queryForMap("""
                SELECT from_status, to_status, reason, actor_admin_id, business_version
                FROM business_audit_log WHERE business_id = ? ORDER BY id DESC LIMIT 1
                """, id);
        assertThat(last.get("from_status")).isEqualTo("EXPIRED");
        assertThat(last.get("to_status")).isEqualTo("PENDING_REVIEW");
        assertThat(last.get("reason")).isEqualTo("갱신 검토");
        assertThat(((Number) last.get("actor_admin_id")).longValue()).isEqualTo(memberId);
        assertThat(((Number) last.get("business_version")).longValue()).isEqualTo(7);
    }

    @Test
    void nullSessionIdentityCannotUseAdminGrant() throws Exception {
        grant(memberId);
        when(adminSessions.requireVerifiedAdminId()).thenReturn(null);
        create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_SESSION_REQUIRED"));
        mvc.perform(get(PATH).header("Authorization", "Bearer valid")).andExpect(status().isForbidden());
        AdminBusinessSessionGateTest.assertAllServiceOperationsDenied(service, 1L, ErrorCode.ADMIN_SESSION_REQUIRED);
    }

    @Test
    void revokedGrantBlocksAllDirectServiceOperationsAndNewHttpMutations() throws Exception {
        grant(memberId);
        long id = data(create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isCreated()))
                .path("businessId").asLong();
        long before = count("business_account");
        jdbc.update("DELETE FROM admin_account_permission WHERE admin_account_id = ?", memberId);
        AdminBusinessSessionGateTest.assertAllServiceOperationsDenied(service, id, ErrorCode.ADMIN_ACCESS_DENIED);
        changeStatus(id, 0, "PENDING_REVIEW", "권한 회수 후").andExpect(status().isForbidden());
        deleteBusiness(id, 0, "권한 회수 후").andExpect(status().isForbidden());
        assertThat(count("business_account")).isEqualTo(before);
        assertThat(auditCount(id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT row_version FROM business_account WHERE id = ?", Long.class, id)).isZero();
    }

    @Test
    void auditActorComesFromVerifiedAdminSessionNotAppPrincipalOrPayload() throws Exception {
        long verifiedAdmin = newMember();
        grant(verifiedAdmin);
        when(adminSessions.requireVerifiedAdminId()).thenReturn(verifiedAdmin);
        create(body("MOVING_PARTNER", UUID.randomUUID()).put("createdByAdminId", memberId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.createdByAdminId").value(verifiedAdmin));
    }

    @Test
    void statusChangeValidatesReasonVersionAndDoesNotOverwriteNewerData() throws Exception {
        grant(memberId);
        long id = data(create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isCreated()))
                .path("businessId").asLong();
        changeStatus(id, 0, "PENDING_REVIEW", "  ").andExpect(status().isBadRequest());
        changeStatus(id, 0, "PENDING_REVIEW", "x".repeat(501)).andExpect(status().isBadRequest());
        changeStatus(id, -1, "PENDING_REVIEW", "사유").andExpect(status().isBadRequest());
        changeStatus(id, 0, "UNKNOWN", "사유").andExpect(status().isBadRequest());
        changeStatus(id, 0, "DRAFT", "동일 상태").andExpect(status().isConflict());
        update(id, 0, details("MOVING_PARTNER").put("businessName", "최근 수정")).andExpect(status().isOk());
        changeStatus(id, 0, "PENDING_REVIEW", "오래된 화면").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BUSINESS_VERSION_CONFLICT"));
        changeStatus(id, 1, "PENDING_REVIEW", "  확인 요청  ").andExpect(status().isOk());
        changeStatus(id, 2, "DRAFT", "보완 필요").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT business_name FROM business_account WHERE id = ?", String.class, id))
                .isEqualTo("최근 수정");
        assertThat(auditCount(id)).isEqualTo(4);
    }

    @ParameterizedTest
    @CsvSource({
            "DRAFT,DRAFT,409", "DRAFT,PENDING_REVIEW,200", "DRAFT,ACTIVE,409", "DRAFT,SUSPENDED,409", "DRAFT,EXPIRED,409",
            "PENDING_REVIEW,DRAFT,200", "PENDING_REVIEW,PENDING_REVIEW,409", "PENDING_REVIEW,ACTIVE,200",
            "PENDING_REVIEW,SUSPENDED,409", "PENDING_REVIEW,EXPIRED,409",
            "ACTIVE,DRAFT,409", "ACTIVE,PENDING_REVIEW,409", "ACTIVE,ACTIVE,409", "ACTIVE,SUSPENDED,200", "ACTIVE,EXPIRED,200",
            "SUSPENDED,DRAFT,409", "SUSPENDED,PENDING_REVIEW,200", "SUSPENDED,ACTIVE,409", "SUSPENDED,SUSPENDED,409", "SUSPENDED,EXPIRED,409",
            "EXPIRED,DRAFT,409", "EXPIRED,PENDING_REVIEW,200", "EXPIRED,ACTIVE,409", "EXPIRED,SUSPENDED,409", "EXPIRED,EXPIRED,409"
    })
    void enforcesEntireTransitionTable(String from, String to, int expectedHttp) throws Exception {
        grant(memberId);
        long id = data(create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isCreated()))
                .path("businessId").asLong();
        jdbc.update("UPDATE business_account SET status = ? WHERE id = ?", from, id);
        changeStatus(id, 0, to, "상태 검증").andExpect(status().is(expectedHttp));
        assertThat(jdbc.queryForObject("SELECT status FROM business_account WHERE id = ?", String.class, id))
                .isEqualTo(expectedHttp == 200 ? to : from);
        assertThat(auditCount(id)).isEqualTo(expectedHttp == 200 ? 2 : 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DRAFT", "PENDING_REVIEW", "ACTIVE", "SUSPENDED", "EXPIRED"})
    void canSoftDeleteAnyStateWithoutChangingHistoricalStatus(String state) throws Exception {
        grant(memberId);
        long id = data(create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isCreated()))
                .path("businessId").asLong();
        jdbc.update("UPDATE business_account SET status = ? WHERE id = ?", state, id);
        deleteBusiness(id, 0, "운영 삭제").andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT status FROM business_account WHERE id = ?", String.class, id)).isEqualTo(state);
        assertThat(jdbc.queryForObject("SELECT from_status FROM business_audit_log WHERE business_id = ? AND action = 'DELETE_BUSINESS'",
                String.class, id)).isEqualTo(state);
    }

    @Test
    void softDeleteKeepsHistoryButHidesCompanyAndCannotBeRecreatedByRetry() throws Exception {
        grant(memberId);
        ObjectNode original = body("MOVING_PARTNER", UUID.randomUUID());
        long id = data(create(original).andExpect(status().isCreated())).path("businessId").asLong();
        deleteBusiness(id, 0, "  계약 종료  ").andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("BUSINESS_DELETED"));
        mvc.perform(get(PATH + "/" + id).header("Authorization", "Bearer valid")).andExpect(status().isNotFound());
        update(id, 1, details("MOVING_PARTNER")).andExpect(status().isNotFound());
        changeStatus(id, 1, "PENDING_REVIEW", "복구 시도").andExpect(status().isNotFound());
        deleteBusiness(id, 1, "재삭제").andExpect(status().isNotFound());
        create(original).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("BUSINESS_DELETED"));
        JsonNode listed = data(mvc.perform(get(PATH + "?size=100").header("Authorization", "Bearer valid"))
                .andExpect(status().isOk()));
        for (JsonNode item : listed.path("items")) assertThat(item.path("businessId").asLong()).isNotEqualTo(id);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_account WHERE id = ? AND deleted_at IS NOT NULL AND deleted_by_admin_id = ?",
                Long.class, id, memberId)).isEqualTo(1);
        assertThat(auditCount(id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT reason FROM business_audit_log WHERE business_id = ? AND action = 'DELETE_BUSINESS'",
                String.class, id)).isEqualTo("계약 종료");
    }

    @Test
    void staleOrInvalidDeleteDoesNotHideCompany() throws Exception {
        grant(memberId);
        long id = data(create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isCreated()))
                .path("businessId").asLong();
        deleteBusiness(id, 0, "").andExpect(status().isBadRequest());
        deleteBusiness(id, -1, "사유").andExpect(status().isBadRequest());
        deleteBusiness(id, 1, "오래된 버전").andExpect(status().isConflict());
        mvc.perform(get(PATH + "/" + id).header("Authorization", "Bearer valid")).andExpect(status().isOk());
        assertThat(auditCount(id)).isEqualTo(1);
    }

    @Test
    void auditFailureRollsBackStatusAndSoftDelete() throws Exception {
        grant(memberId);
        long id = data(create(body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isCreated()))
                .path("businessId").asLong();
        doThrow(new IllegalStateException("simulated audit failure")).when(audits).save(any(BusinessAuditLog.class));
        changeStatus(id, 0, "PENDING_REVIEW", "검토 요청").andExpect(status().isInternalServerError());
        deleteBusiness(id, 0, "삭제 요청").andExpect(status().isInternalServerError());
        mvc.perform(get(PATH + "/" + id).header("Authorization", "Bearer valid"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("DRAFT"))
                .andExpect(jsonPath("$.data.version").value(0));
        assertThat(auditCount(id)).isEqualTo(1);
    }

    private ResultActions changeStatus(long id, long version, String status, String reason) throws Exception {
        return mvc.perform(patch(PATH + "/" + id + "/status").header("Authorization", "Bearer valid")
                .contentType(MediaType.APPLICATION_JSON).content(mapper.createObjectNode()
                        .put("version", version).put("status", status).put("reason", reason).toString()));
    }

    private ResultActions deleteBusiness(long id, long version, String reason) throws Exception {
        return mvc.perform(delete(PATH + "/" + id).header("Authorization", "Bearer valid")
                .contentType(MediaType.APPLICATION_JSON).content(mapper.createObjectNode()
                        .put("version", version).put("reason", reason).toString()));
    }

    private Long newMember() {
        String suffix = UUID.randomUUID().toString();
        long id = members.saveAndFlush(new Member(suffix + "@example.com", "unused", suffix)).getId();
        jdbc.update("INSERT INTO admin_account(id,login_id,password_hash,name,status,created_at,updated_at) VALUES (?,?,\'unused\',\'test\',\'ACTIVE\',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", id, suffix);
        return id;
    }
    private void grant(long id) {
        jdbc.update("INSERT INTO admin_account_permission(admin_account_id,permission) VALUES (?, 'BM')", id);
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
    @ComponentScan({"com.ssafy.ssabangpalbang.business.controller", "com.ssafy.ssabangpalbang.business.service"})
    @EntityScan({"com.ssafy.ssabangpalbang.member", "com.ssafy.ssabangpalbang.business.domain",
            "com.ssafy.ssabangpalbang.admin.domain"})
    @EnableJpaRepositories({"com.ssafy.ssabangpalbang.member.repository", "com.ssafy.ssabangpalbang.business.repository",
            "com.ssafy.ssabangpalbang.admin.repository"})
    @Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class, AdminBmAccessService.class,
            com.ssafy.ssabangpalbang.admin.security.SecurityContextAdminWebSessionVerifier.class})
    static class TestApplication {
        @Bean Clock clock() { return Clock.fixed(Instant.parse("2026-10-20T04:00:00.123456789Z"), ZoneOffset.UTC); }
    }
}
