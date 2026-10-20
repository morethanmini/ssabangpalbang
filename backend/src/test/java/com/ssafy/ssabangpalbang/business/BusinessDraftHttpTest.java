package com.ssafy.ssabangpalbang.business;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.business.domain.BusinessAuditLog;
import com.ssafy.ssabangpalbang.business.repository.BusinessAuditLogRepository;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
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
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = BusinessDraftHttpTest.TestApplication.class, properties = {
        "spring.datasource.url=jdbc:h2:mem:business_draft_http;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false"
})
@AutoConfigureMockMvc
class BusinessDraftHttpTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired MemberRepository members;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean JwtTokenProvider tokens;
    @MockitoSpyBean BusinessAuditLogRepository auditLogs;
    private Long memberId;

    @BeforeEach
    void createMember() {
        String suffix = UUID.randomUUID().toString();
        memberId = members.saveAndFlush(new Member(suffix + "@example.com", "unused", suffix)).getId();
        when(tokens.parseAccessToken("valid")).thenReturn(memberId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DEVELOPER_ADVERTISER", "MOVING_PARTNER", "INTERIOR_PARTNER", "REAL_ESTATE_BROKER"})
    void createsDraftForEachType(String type) throws Exception {
        JsonNode data = resultData(create("valid", body(type, UUID.randomUUID()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("BUSINESS_DRAFT_CREATED"))
                .andExpect(jsonPath("$.data.businessType").value(type))
                .andExpect(jsonPath("$.data.applicationStatus").value("DRAFT"))
                .andExpect(jsonPath("$.data.applicationVersion").value(1))
                .andExpect(jsonPath("$.data.createdAt").value("2026-10-20T10:02:03.123456+09:00")));
        assertThat(jdbc.queryForObject("SELECT owner_member_id FROM business_account WHERE id = ?", Long.class,
                data.path("businessId").asLong())).isEqualTo(memberId);
        assertThat(jdbc.queryForObject("SELECT status FROM business_application WHERE id = ?", String.class,
                data.path("applicationId").asLong())).isEqualTo("DRAFT");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_audit_log WHERE business_id = ? AND action = 'CREATE_DRAFT' AND actor_member_id = ?",
                Long.class, data.path("businessId").asLong(), memberId)).isEqualTo(1L);
    }

    @Test
    void replayReturnsSameIdsAndTimestampWithoutDuplicateRows() throws Exception {
        String request = body("MOVING_PARTNER", UUID.randomUUID());
        JsonNode first = resultData(create("valid", request).andExpect(status().isCreated()));
        JsonNode second = resultData(create("valid", request).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("BUSINESS_DRAFT_ALREADY_CREATED")));
        assertThat(second).isEqualTo(first);
        assertThat(countOwnAccounts()).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_application WHERE business_id = ?", Long.class,
                first.path("businessId").asLong())).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_audit_log WHERE business_id = ?", Long.class,
                first.path("businessId").asLong())).isEqualTo(1L);
    }

    @Test
    void sameRequestWithChangedTypeIsConflict() throws Exception {
        UUID requestId = UUID.randomUUID();
        JsonNode first = resultData(create("valid", body("MOVING_PARTNER", requestId)).andExpect(status().isCreated()));
        create("valid", body("INTERIOR_PARTNER", requestId)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BUSINESS_DRAFT_REQUEST_CONFLICT"));
        assertThat(countOwnAccounts()).isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT business_type FROM business_account WHERE id = ?", String.class,
                first.path("businessId").asLong())).isEqualTo("MOVING_PARTNER");
    }

    @Test
    void anotherMemberCannotRecoverOthersDraftUsingSameRequestId() throws Exception {
        UUID requestId = UUID.randomUUID();
        JsonNode first = resultData(create("valid", body("MOVING_PARTNER", requestId)).andExpect(status().isCreated()));
        String suffix = UUID.randomUUID().toString();
        Long otherId = members.saveAndFlush(new Member(suffix + "@example.com", "unused", suffix)).getId();
        when(tokens.parseAccessToken("other")).thenReturn(otherId);
        JsonNode second = resultData(create("other", body("MOVING_PARTNER", requestId)).andExpect(status().isCreated()));
        assertThat(second.path("businessId")).isNotEqualTo(first.path("businessId"));
        assertThat(jdbc.queryForObject("SELECT owner_member_id FROM business_account WHERE id = ?", Long.class,
                second.path("businessId").asLong())).isEqualTo(otherId);
    }

    @Test
    void suppliedOwnerAndApprovalCannotOverrideServerState() throws Exception {
        String request = "{\"businessType\":\"MOVING_PARTNER\",\"clientRequestId\":\"" + UUID.randomUUID()
                + "\",\"ownerMemberId\":999999,\"applicationStatus\":\"APPROVED\",\"applicationVersion\":99}";
        JsonNode data = resultData(create("valid", request).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.applicationStatus").value("DRAFT"))
                .andExpect(jsonPath("$.data.applicationVersion").value(1)));
        assertThat(jdbc.queryForObject("SELECT owner_member_id FROM business_account WHERE id = ?", Long.class,
                data.path("businessId").asLong())).isEqualTo(memberId);
    }

    @Test
    void noTokenOrInvalidTokenCannotCreateDraft() throws Exception {
        String request = body("MOVING_PARTNER", UUID.randomUUID());
        mvc.perform(post("/api/v1/businesses").contentType(MediaType.APPLICATION_JSON).content(request))
                .andExpect(status().isUnauthorized());
        when(tokens.parseAccessToken("bad")).thenThrow(new BusinessException(ErrorCode.UNAUTHORIZED));
        create("bad", request).andExpect(status().isUnauthorized());
        assertThat(countOwnAccounts()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}", "null", "{", "{\"businessType\":null,\"clientRequestId\":\"09e6346d-0a68-45f0-986f-f8839a749687\"}",
            "{\"businessType\":\"MOVING_PARTNER\"}",
            "{\"businessType\":\"OTHER\",\"clientRequestId\":\"09e6346d-0a68-45f0-986f-f8839a749687\"}",
            "{\"businessType\":0,\"clientRequestId\":\"09e6346d-0a68-45f0-986f-f8839a749687\"}",
            "{\"businessType\":\"MOVING_PARTNER\",\"clientRequestId\":\"bad\"}",
            "{\"businessType\":\"MOVING_PARTNER\",\"clientRequestId\":\"1-1-1-1-1\"}",
            "{\"businessType\":\"MOVING_PARTNER\",\"clientRequestId\":\"AAAAAAAAAAAAAAAAAAAAAA==\"}"
    })
    void invalidInputDoesNotWrite(String request) throws Exception {
        create("valid", request).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
        assertThat(countOwnAccounts()).isZero();
    }

    @Test
    void withdrawnMemberCannotCreateOrReplayEvenWithValidToken() throws Exception {
        String request = body("MOVING_PARTNER", UUID.randomUUID());
        create("valid", request).andExpect(status().isCreated());
        jdbc.update("UPDATE member SET status = 'WITHDRAWN', deleted_at = CURRENT_TIMESTAMP WHERE id = ?", memberId);
        create("valid", request).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("AUTH_MEMBER_WITHDRAWN"));
        create("valid", body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isForbidden());
        assertThat(countOwnAccounts()).isEqualTo(1L);
    }

    @Test
    void deletedActiveMemberCannotCreate() throws Exception {
        jdbc.update("UPDATE member SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?", memberId);
        create("valid", body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isForbidden());
        assertThat(countOwnAccounts()).isZero();
    }

    @Test
    void missingMemberCannotCreate() throws Exception {
        when(tokens.parseAccessToken("missing")).thenReturn(Long.MAX_VALUE);
        create("missing", body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));
        assertThat(countOwnAccounts()).isZero();
    }

    @Test
    void auditFailureRollsBackAccountAndApplication() throws Exception {
        Long applicationsBefore = jdbc.queryForObject("SELECT COUNT(*) FROM business_application", Long.class);
        Long auditsBefore = jdbc.queryForObject("SELECT COUNT(*) FROM business_audit_log", Long.class);
        doThrow(new IllegalStateException("simulated audit persistence failure"))
                .when(auditLogs).save(any(BusinessAuditLog.class));
        create("valid", body("MOVING_PARTNER", UUID.randomUUID())).andExpect(status().isInternalServerError());
        assertThat(countOwnAccounts()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_application", Long.class))
                .isEqualTo(applicationsBefore);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_audit_log", Long.class))
                .isEqualTo(auditsBefore);
    }

    private ResultActions create(String token, String request) throws Exception {
        return mvc.perform(post("/api/v1/businesses").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(request));
    }

    private String body(String type, UUID requestId) {
        return "{\"businessType\":\"" + type + "\",\"clientRequestId\":\"" + requestId + "\"}";
    }

    private JsonNode resultData(ResultActions result) throws Exception {
        return mapper.readTree(result.andReturn().getResponse().getContentAsString()).path("data");
    }

    private long countOwnAccounts() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM business_account WHERE owner_member_id = ?", Long.class, memberId);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @ComponentScan({"com.ssafy.ssabangpalbang.business.controller", "com.ssafy.ssabangpalbang.business.service"})
    @EntityScan({"com.ssafy.ssabangpalbang.member", "com.ssafy.ssabangpalbang.business.domain"})
    @EnableJpaRepositories({"com.ssafy.ssabangpalbang.member.repository", "com.ssafy.ssabangpalbang.business.repository"})
    @Import({AuthSecurityConfiguration.class, GlobalExceptionHandler.class})
    static class TestApplication {
        @Bean Clock clock() {
            return Clock.fixed(Instant.parse("2026-10-20T01:02:03.123456789Z"), ZoneOffset.UTC);
        }
    }
}
