package com.ssafy.ssabangpalbang.locationledger.controller;

import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.auth.token.JwtTokenProvider;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentSnapshot;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentState;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageOutcome;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsagePurpose;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationUsageRecord;
import com.ssafy.ssabangpalbang.locationledger.dto.response.LocationConsentResponse;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationLedgerViewAuditRepository;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationUsageRecordRepository;
import com.ssafy.ssabangpalbang.locationledger.service.LocationConsentService;
import com.ssafy.ssabangpalbang.locationledger.service.LocationLedgerAuditRecorder;
import com.ssafy.ssabangpalbang.locationledger.service.LocationUsageQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** BE-032 본인 열람·동의 API. 실제 회원 보안 체인과 조회 서비스를 쓰고 리포지토리만 가짜로 둔다. */
@WebMvcTest({LocationUsageController.class, LocationConsentController.class})
@Import({
        AuthSecurityConfiguration.class,
        GlobalExceptionHandler.class,
        LocationUsageQueryService.class,
        LocationLedgerAuditRecorder.class,
        LocationLedgerMemberHttpTest.Config.class
})
class LocationLedgerMemberHttpTest {

    private static final String TOKEN = "member-token";
    private static final Instant OCCURRED = Instant.parse("2026-11-04T01:00:00Z");

    @TestConfiguration
    @EnableConfigurationProperties(com.ssafy.ssabangpalbang.locationledger.config.LocationLedgerProperties.class)
    static class Config {
    }

    @Autowired MockMvc mockMvc;

    @MockitoBean JwtTokenProvider jwtTokenProvider;
    @MockitoBean LocationUsageRecordRepository recordRepository;
    @MockitoBean LocationLedgerViewAuditRepository viewAuditRepository;
    @MockitoBean LocationConsentService consentService;

    @BeforeEach
    void setUp() {
        when(jwtTokenProvider.parseAccessToken(TOKEN)).thenReturn(7L);
    }

    @Test
    void 토큰이_없으면_401이다() throws Exception {
        mockMvc.perform(get("/api/v1/members/me/location-usage"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/members/me/location-consent"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(recordRepository, consentService);
    }

    @Test
    void 본인_기록만_최신순으로_주고_좌표_관련_키가_없다() throws Exception {
        LocationUsageRecord record = record(31L, 7L);
        when(recordRepository.findByMemberId(eq(7L), any()))
                .thenReturn(new PageImpl<>(List.of(record), PageRequest.of(0, 20), 1));

        String body = mockMvc.perform(get("/api/v1/members/me/location-usage")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value("LOCATION_USAGE_RETRIEVED"))
                .andExpect(jsonPath("$.data.content[0].recordId").value(31))
                .andExpect(jsonPath("$.data.content[0].occurredAt").value("2026-11-04T10:00:00+09:00"))
                .andExpect(jsonPath("$.data.content[0].purpose").value("FIELD_VISIT_START_CHECK"))
                .andExpect(jsonPath("$.data.content[0].processingType").value("USE"))
                .andExpect(jsonPath("$.data.content[0].recipient").isEmpty())
                .andExpect(jsonPath("$.data.content[0].outcome").value("OUT_OF_RANGE"))
                .andExpect(jsonPath("$.data.content[0].studyId").value(5))
                .andExpect(jsonPath("$.data.content[0].consentState").value("NONE"))
                .andExpect(jsonPath("$.data.content[0].expiresAt").value("2027-05-03T10:00:00+09:00"))
                .andExpect(jsonPath("$.data.content[0].memberId").doesNotExist())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContainIgnoringCase("latitude")
                .doesNotContainIgnoringCase("longitude")
                .doesNotContainIgnoringCase("distance")
                .doesNotContainIgnoringCase("fingerprint");
        ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
        verify(recordRepository).findByMemberId(eq(7L), pageable.capture());
        assertThat(pageable.getValue().getSort()).isEqualTo(Sort.by(
                Sort.Order.desc("occurredAt"), Sort.Order.desc("id")));
    }

    @Test
    void 페이지_범위를_벗어나면_400이다() throws Exception {
        for (String query : new String[]{"page=-1", "size=0", "size=51"}) {
            mockMvc.perform(get("/api/v1/members/me/location-usage?" + query)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
        }
        verifyNoInteractions(recordRepository);
    }

    @Test
    void 동의_조회_동의_철회는_각자의_성공_코드를_준다() throws Exception {
        LocationConsentResponse agreed = new LocationConsentResponse(
                LocationConsentState.AGREED, "gps-location-v1",
                OffsetDateTime.parse("2026-11-04T10:00:00+09:00"));
        when(consentService.get(7L)).thenReturn(new LocationConsentResponse(LocationConsentState.NONE, null, null));
        when(consentService.agree(7L, "gps-location-v1")).thenReturn(agreed);
        when(consentService.withdraw(7L)).thenReturn(new LocationConsentResponse(
                LocationConsentState.WITHDRAWN, "gps-location-v1",
                OffsetDateTime.parse("2026-11-04T10:05:00+09:00")));

        mockMvc.perform(get("/api/v1/members/me/location-consent")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("LOCATION_CONSENT_RETRIEVED"))
                .andExpect(jsonPath("$.data.state").value("NONE"))
                .andExpect(jsonPath("$.data.noticeVersion").isEmpty())
                .andExpect(jsonPath("$.data.decidedAt").isEmpty());
        mockMvc.perform(put("/api/v1/members/me/location-consent")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"noticeVersion\":\"gps-location-v1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("LOCATION_CONSENT_AGREED"))
                .andExpect(jsonPath("$.data.state").value("AGREED"))
                .andExpect(jsonPath("$.data.decidedAt").value("2026-11-04T10:00:00+09:00"));
        mockMvc.perform(delete("/api/v1/members/me/location-consent")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("LOCATION_CONSENT_WITHDRAWN"))
                .andExpect(jsonPath("$.data.state").value("WITHDRAWN"))
                .andExpect(jsonPath("$.data.noticeVersion").value("gps-location-v1"));
    }

    @Test
    void 고지_버전_형식이_틀리면_400이다() throws Exception {
        for (String body : new String[]{
                "{}",
                "{\"noticeVersion\":\"\"}",
                "{\"noticeVersion\":\"gps location\"}",
                "{\"noticeVersion\":\"" + "a".repeat(41) + "\"}"
        }) {
            mockMvc.perform(put("/api/v1/members/me/location-consent")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
        }
        verifyNoInteractions(consentService);
    }

    private static LocationUsageRecord record(long id, long memberId) {
        LocationUsageRecord record = LocationUsageRecord.use(
                memberId,
                LocationUsagePurpose.FIELD_VISIT_START_CHECK,
                LocationUsageOutcome.OUT_OF_RANGE,
                5L,
                null,
                LocationConsentSnapshot.none(),
                OCCURRED
        );
        ReflectionTestUtils.setField(record, "id", id);
        return record;
    }
}
