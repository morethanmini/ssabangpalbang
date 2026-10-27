package com.ssafy.ssabangpalbang.fieldvisit.admin;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import com.ssafy.ssabangpalbang.admin.domain.AdminAccountStatus;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.admin.repository.AdminAccountRepository;
import com.ssafy.ssabangpalbang.admin.security.AdminSessionStore;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse;
import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse.Counts;
import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse.Item;
import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse.Marker;
import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse.State;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static com.ssafy.ssabangpalbang.admin.security.AdminSessionAuthenticationFilter.SESSION_COOKIE_NAME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** MENTOR-11 — 관리자 임장 현황 API: 권한 경로 규칙·입력 검증·응답에 회원 정보가 없음. */
@WebMvcTest(controllers = FieldVisitOverviewController.class, properties = "admin.field-visit-overview.enabled=true")
@Import({AuthSecurityConfiguration.class, AdminSecurityConfiguration.class, GlobalExceptionHandler.class})
class FieldVisitOverviewControllerTest {

    private static final String SESSION = "session-token";
    private static final String URI = "/api/v1/admin/apartment/field-visits/overview";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private FieldVisitOverviewService service;

    @MockitoBean
    private JwtTokenProvider jwtTokenProvider;

    @MockitoBean
    private AdminSessionStore sessionStore;

    @MockitoBean
    private AdminAccountRepository adminAccountRepository;

    @BeforeEach
    void loginAs() {
        when(sessionStore.touch(SESSION)).thenReturn(Optional.of(7L));
    }

    private void admin(AdminPermission... permissions) {
        AdminAccount account = AdminAccount.create(
                "admin", "hash", "운영자", Set.copyOf(EnumSet.of(permissions[0], permissions)));
        ReflectionTestUtils.setField(account, "id", 7L);
        ReflectionTestUtils.setField(account, "status", AdminAccountStatus.ACTIVE);
        when(adminAccountRepository.findById(7L)).thenReturn(Optional.of(account));
    }

    private static Cookie cookie() {
        return new Cookie(SESSION_COOKIE_NAME, SESSION);
    }

    @Test
    void 세션이_없으면_401이고_서비스는_호출되지_않는다() throws Exception {
        mockMvc.perform(get(URI)).andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void APARTMENT_권한이_없는_관리자는_403이다() throws Exception {
        admin(AdminPermission.BM);

        mockMvc.perform(get(URI).cookie(cookie())).andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void APARTMENT_관리자는_현황을_조회하고_응답에_회원_정보가_없다() throws Exception {
        admin(AdminPermission.APARTMENT);
        OffsetDateTime start = OffsetDateTime.parse("2026-10-27T01:00:00Z");
        FieldVisitOverviewResponse response = new FieldVisitOverviewResponse(
                LocalDate.of(2026, 10, 27), OffsetDateTime.parse("2026-10-27T05:00:00Z"),
                new Counts(0, 1, 0, 0),
                List.of(new Item(11L, "옥수 임장", State.IN_PROGRESS, start, start, null,
                        5L, "옥수 파크힐스", "성동구", 2, false)),
                List.of(new Marker(5L, "옥수 파크힐스", true, 37.54, 127.02, new Counts(0, 1, 0, 0))));
        when(service.overview(LocalDate.of(2026, 10, 27))).thenReturn(response);

        mockMvc.perform(get(URI).param("date", "2026-10-27").cookie(cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("FIELD_VISIT_OVERVIEW_SUCCESS"))
                .andExpect(jsonPath("$.data.counts.inProgress").value(1))
                .andExpect(jsonPath("$.data.items[0].state").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.data.items[0].activeParticipantCount").value(2))
                .andExpect(jsonPath("$.data.items[0].memberId").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].leaderId").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].participants").doesNotExist())
                .andExpect(jsonPath("$.data.markers[0].latitude").value(37.54))
                .andExpect(jsonPath("$.data.markers[0].counts.inProgress").value(1));
    }

    @Test
    void 날짜를_생략하면_서비스에_null을_넘긴다() throws Exception {
        admin(AdminPermission.APARTMENT);
        when(service.overview(any())).thenReturn(new FieldVisitOverviewResponse(
                LocalDate.of(2026, 10, 27), OffsetDateTime.parse("2026-10-27T05:00:00Z"),
                new Counts(0, 0, 0, 0), List.of(), List.of()));

        mockMvc.perform(get(URI).cookie(cookie()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isEmpty());

        verify(service).overview(null);
    }

    @Test
    void 날짜_형식이_틀리면_400이다() throws Exception {
        admin(AdminPermission.APARTMENT);

        mockMvc.perform(get(URI).param("date", "어제").cookie(cookie())).andExpect(status().isBadRequest());
        mockMvc.perform(get(URI).param("date", "2026-13-40").cookie(cookie())).andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void 허용_범위_밖_날짜는_서비스가_400으로_거절한다() throws Exception {
        admin(AdminPermission.APARTMENT);
        when(service.overview(LocalDate.of(2030, 1, 1)))
                .thenThrow(new BusinessException(ErrorCode.INVALID_INPUT_VALUE));

        mockMvc.perform(get(URI).param("date", "2030-01-01").cookie(cookie()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    }

    @Test
    void 기능_플래그가_꺼져_있으면_빈이_만들어지지_않아_경로가_없다() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of())
                .withUserConfiguration(FieldVisitOverviewController.class)
                .withBean(FieldVisitOverviewService.class, () -> org.mockito.Mockito.mock(FieldVisitOverviewService.class))
                .run(context -> assertThat(context).doesNotHaveBean(FieldVisitOverviewController.class));
        new ApplicationContextRunner()
                .withUserConfiguration(FieldVisitOverviewController.class)
                .withBean(FieldVisitOverviewService.class, () -> org.mockito.Mockito.mock(FieldVisitOverviewService.class))
                .withPropertyValues("admin.field-visit-overview.enabled=true")
                .run(context -> assertThat(context).hasSingleBean(FieldVisitOverviewController.class));
    }
}
