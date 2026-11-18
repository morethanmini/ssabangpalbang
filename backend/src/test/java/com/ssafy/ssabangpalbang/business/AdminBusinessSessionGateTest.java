package com.ssafy.ssabangpalbang.business;

import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.member.domain.Member;
import com.ssafy.ssabangpalbang.member.repository.MemberRepository;
import com.ssafy.ssabangpalbang.business.service.AdminBusinessService;
import com.ssafy.ssabangpalbang.business.domain.BusinessStatus;
import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessCreateRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessUpdateRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessStatusChangeRequest;
import com.ssafy.ssabangpalbang.business.dto.request.BusinessDeleteRequest;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

// Real identity adapter: an ordinary app principal can never impersonate an admin-web principal.
@SpringBootTest(classes = AdminBusinessHttpTest.TestApplication.class, properties = {
        "spring.datasource.url=jdbc:h2:mem:business_session_gate;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop", "spring.flyway.enabled=false"
})
@AutoConfigureMockMvc
class AdminBusinessSessionGateTest {
    @Autowired MockMvc mvc;
    @Autowired MemberRepository members;
    @Autowired JdbcTemplate jdbc;
    @Autowired AdminBusinessService service;
    @MockitoBean JwtTokenProvider tokens;
    private static final String PATH = "/api/v1/admin/bm/businesses";

    @Test
    void appTokenAndAdminGrantCannotReplaceAdminWebSession() throws Exception {
        String unique = UUID.randomUUID().toString();
        long member = members.saveAndFlush(new Member(unique + "@example.com", "unused", unique)).getId();
        jdbc.update("INSERT INTO admin_member (member_id, created_at) VALUES (?, CURRENT_TIMESTAMP)", member);
        when(tokens.parseAccessToken("app-token")).thenReturn(member);
        long before = jdbc.queryForObject("SELECT COUNT(*) FROM business_account", Long.class);
        String details = """
                {"businessType":"MOVING_PARTNER","businessName":"테스트",
                 "contactName":"담당자","contactPhone":"010-1234-5678"}
                """;
        var create = post(PATH).contentType(MediaType.APPLICATION_JSON).content(
                "{\"clientRequestId\":\"" + UUID.randomUUID() + "\",\"details\":" + details + "}");
        var update = put(PATH + "/1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"details\":" + details + "}");
        var transition = patch(PATH + "/1/status").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"status\":\"PENDING_REVIEW\",\"reason\":\"검토\"}");
        var remove = delete(PATH + "/1").contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"reason\":\"삭제\"}");
        for (var request : java.util.List.of(create, get(PATH), get(PATH + "/1"), update, transition, remove)) {
            mvc.perform(request.header("Authorization", "Bearer app-token").header("X-Admin", "true"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ADMIN_SESSION_REQUIRED"));
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM business_account", Long.class)).isEqualTo(before);
        assertAllServiceOperationsDenied(service, 1L, ErrorCode.ADMIN_SESSION_REQUIRED);
    }

    static void assertAllServiceOperationsDenied(AdminBusinessService service, long id, ErrorCode expected) {
        var profile = new BusinessDetails(BusinessType.MOVING_PARTNER, "업체", null, "담당자", "01012345678", null);
        org.assertj.core.api.ThrowableAssert.ThrowingCallable[] operations = {
                () -> service.create(new BusinessCreateRequest(UUID.randomUUID(), profile)),
                () -> service.list(null, 0, 20),
                () -> service.get(id),
                () -> service.update(id, new BusinessUpdateRequest(0L, profile)),
                () -> service.changeStatus(id, new BusinessStatusChangeRequest(0L, BusinessStatus.PENDING_REVIEW, "검토")),
                () -> service.delete(id, new BusinessDeleteRequest(0L, "삭제"))
        };
        for (var operation : operations) {
            assertThatThrownBy(operation).isInstanceOfSatisfying(BusinessException.class,
                    error -> assertThat(error.getErrorCode()).isEqualTo(expected));
        }
    }
}
