package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentWebMvcTestSupport;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeyCompare;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet.MatchKeyValue;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.GeocodeRefreshRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.TransactionRecollectRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GapRecommendationResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.CandidateWarning;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionGapGroupItem;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionRecollectResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.TransactionSourceResponse;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.global.response.PageResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S15P31F104-207 결손 묶음·목록·원문 조회와 재수집 API 웹 계층: 파라미터 전달, 응답 형식, 재수집 202·400·409. 서비스는 mock이다.
 */
@WebMvcTest(AdminTransactionGapController.class)
@Import({
        AuthSecurityConfiguration.class,
        GlobalExceptionHandler.class,
        AdminSecurityConfiguration.class
})
class AdminTransactionGapControllerTest extends AdminApartmentWebMvcTestSupport {

    private static final String RECOLLECT = "/api/v1/admin/apartment/transactions/recollect";
    private static final String RECOLLECT_BODY = "{\"lawdCodes\": [\"11680\"], \"fromYm\": \"202107\", \"toYm\": \"202112\"}";

    @MockitoBean
    private AdminTransactionGapQueryService queryService;

    @MockitoBean
    private AdminTransactionRecollectService recollectService;

    @MockitoBean
    private GapRecommendationQueryService recommendationQueryService;

    @MockitoBean
    private AptSeqGeocodeService geocodeService;

    @Test
    void 묶음_조회는_파라미터를_넘기고_페이지_형식으로_돌려준다() throws Exception {
        TransactionGapGroupItem group = new TransactionGapGroupItem(
                "11680-4220", 12, null, List.of("미등록"), List.of("11680"), List.of(), List.of(), List.of("77-1"),
                List.of("1999"), Map.of("101", 7, "102", 5), Map.of("202609", 12), Map.of("APARTMENT_NOT_FOUND", 12),
                List.of(501L),
                List.of(new CandidateWarning(501L, true, "개포자이아파트", "서울특별시 강남구 개포로109길 69", "2004-06",
                        List.of("ADDRESS_MISMATCH", "BUILD_YEAR_GAP"))),
                List.of(), 0, List.of(),
                new MatchKeyCompare(
                        new MatchKeySet(
                                new MatchKeyValue("11680|언주로|320|0", "강남구 언주로 320", "언주로 00320-00000"),
                                new MatchKeyValue("1168010100", "역삼동", "역삼동 (1168010100)"),
                                new MatchKeyValue("상지리츠빌", "상지리츠빌", "상지리츠빌")
                        ),
                        1, List.of(), List.of(),
                        new MatchKeyCompare.Verdict(false, null, null, "APARTMENT_NOT_FOUND", List.of())
                )
        );
        when(queryService.getGroups(null, "11680", "APARTMENT_NOT_FOUND", 0, 20))
                .thenReturn(new PageResponse<>(List.of(group), 1, 0, 20, 1));

        performAsAdmin(get("/api/v1/admin/apartment/transaction-gaps/groups")
                        .param("districtCode", "11680")
                        .param("reasonCode", "APARTMENT_NOT_FOUND")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_TRANSACTION_GAP_GROUPS_SUCCESS"))
                .andExpect(jsonPath("$.data.content[0].aptSeq").value("11680-4220"))
                .andExpect(jsonPath("$.data.content[0].countsByDong['101']").value(7))
                .andExpect(jsonPath("$.data.content[0].jibuns[0]").value("77-1"))
                .andExpect(jsonPath("$.data.content[0].candidateWarnings[0].apartmentId").value(501))
                .andExpect(jsonPath("$.data.content[0].candidateWarnings[0].warnings[1]").value("BUILD_YEAR_GAP"))
                .andExpect(jsonPath("$.data.content[0].matchKeyCompare.source.roadAddress.key").value("11680|언주로|320|0"))
                .andExpect(jsonPath("$.data.content[0].matchKeyCompare.source.legalDong.key").value("1168010100"))
                .andExpect(jsonPath("$.data.content[0].matchKeyCompare.source.name.key").value("상지리츠빌"))
                .andExpect(jsonPath("$.data.content[0].matchKeyCompare.sourceVariantCount").value(1))
                .andExpect(jsonPath("$.data.content[0].matchKeyCompare.sameRoadApartmentIds").isEmpty())
                .andExpect(jsonPath("$.data.content[0].matchKeyCompare.sameNameApartmentIds").isEmpty())
                .andExpect(jsonPath("$.data.content[0].matchKeyCompare.verdict.matched").value(false))
                .andExpect(jsonPath("$.data.content[0].matchKeyCompare.verdict.matchMethod").value(nullValue()))
                .andExpect(jsonPath("$.data.content[0].matchKeyCompare.verdict.reasonCode").value("APARTMENT_NOT_FOUND"))
                .andExpect(jsonPath("$.data.content[0].matchKeyCompare.verdict.candidateApartmentIds").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value(1));
    }

    @Test
    void 묶음_조회는_aptSeq를_다른_필터와_함께_넘기고_없으면_빈_페이지다() throws Exception {
        when(queryService.getGroups("11680-4220", "11680", "AMBIGUOUS_MATCH", null, null))
                .thenReturn(new PageResponse<>(List.of(), 0, 0, 20, 0));

        performAsAdmin(get("/api/v1/admin/apartment/transaction-gaps/groups")
                        .param("aptSeq", "11680-4220")
                        .param("districtCode", "11680")
                        .param("reasonCode", "AMBIGUOUS_MATCH"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_TRANSACTION_GAP_GROUPS_SUCCESS"))
                .andExpect(jsonPath("$.data.content").isEmpty())
                .andExpect(jsonPath("$.data.totalElements").value(0))
                .andExpect(jsonPath("$.data.totalPages").value(0));

        verify(queryService).getGroups("11680-4220", "11680", "AMBIGUOUS_MATCH", null, null);
    }

    @Test
    void 묶음_조회_aptSeq가_길면_400_COMMON_INVALID_REQUEST다() throws Exception {
        String tooLong = "1".repeat(21);
        when(queryService.getGroups(tooLong, null, null, null, null)).thenThrow(
                AdminTransactionQueryParameters.invalid("aptSeq", "aptSeq는 20자 이하여야 합니다.")
        );

        performAsAdmin(get("/api/v1/admin/apartment/transaction-gaps/groups").param("aptSeq", tooLong))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.data.field").value("aptSeq"));
    }

    @Test
    void 목록과_원문_조회는_파라미터를_그대로_넘긴다() throws Exception {
        when(queryService.getGaps("11680-4220", "101", "202107", "202112", null, null, null))
                .thenReturn(new PageResponse<>(List.of(), 0, 0, 20, 0));
        when(queryService.getSources("k", null)).thenReturn(new TransactionSourceResponse(
                "k", "DEDUP_KEY", false, null, List.of()
        ));

        performAsAdmin(get("/api/v1/admin/apartment/transaction-gaps")
                        .param("aptSeq", "11680-4220")
                        .param("aptDong", "101")
                        .param("fromYm", "202107")
                        .param("toYm", "202112"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_TRANSACTION_GAPS_SUCCESS"));
        performAsAdmin(get("/api/v1/admin/apartment/transaction-sources").param("dedupKey", "k"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_TRANSACTION_SOURCES_SUCCESS"))
                .andExpect(jsonPath("$.data.sourceAvailable").value(false))
                .andExpect(jsonPath("$.data.sources").isEmpty());

        verify(queryService).getSources("k", null);
    }

    @Test
    void 원문_payload는_JSON_객체로_나간다() throws Exception {
        when(queryService.getSources(null, "g")).thenReturn(new TransactionSourceResponse(
                "g", "GAP_KEY", true, null, List.of(new TransactionSourceResponse.SourceItem(
                        1L, "0".repeat(64), null, "g", "11680", "202609",
                        JsonNodeFactory.instance.objectNode().put("jibun", "123-4"),
                        "20261023_001", "20261023_002", null, null, 2
                ))
        ));

        performAsAdmin(get("/api/v1/admin/apartment/transaction-sources").param("gapKey", "g"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sources[0].payload.jibun").value("123-4"))
                .andExpect(jsonPath("$.data.sources[0].seenCount").value(2));
    }

    @Test
    void 재수집은_202와_runKey를_돌려준다() throws Exception {
        when(recollectService.recollect(any(TransactionRecollectRequest.class))).thenReturn(
                new TransactionRecollectResponse("20261023_004", 55L, List.of("11680"), "202107", "202112")
        );

        performAsAdmin(post(RECOLLECT).contentType(MediaType.APPLICATION_JSON).content(RECOLLECT_BODY))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.code").value("ADMIN_TRANSACTION_RECOLLECT_STARTED"))
                .andExpect(jsonPath("$.data.runKey").value("20261023_004"))
                .andExpect(jsonPath("$.data.jobExecutionId").value(55));
    }

    @Test
    void 재수집_본문_형식이_틀리면_400이고_실행_중이면_409다() throws Exception {
        performAsAdmin(post(RECOLLECT).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lawdCodes\": [], \"fromYm\": \"202107\", \"toYm\": \"202112\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("lawdCodes"));
        performAsAdmin(post(RECOLLECT).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lawdCodes\": [\"1168\"], \"fromYm\": \"202107\", \"toYm\": \"202112\"}"))
                .andExpect(status().isBadRequest());
        performAsAdmin(post(RECOLLECT).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lawdCodes\": [\"11680\"], \"fromYm\": \"2021-07\", \"toYm\": \"202112\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("fromYm"));
        verifyNoInteractions(recollectService);

        when(recollectService.recollect(any(TransactionRecollectRequest.class)))
                .thenThrow(new BusinessException(ErrorCode.ADMIN_TRANSACTION_INGEST_RUNNING));
        performAsAdmin(post(RECOLLECT).contentType(MediaType.APPLICATION_JSON).content(RECOLLECT_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_TRANSACTION_INGEST_RUNNING"));
    }

    // ---------------------------------------------------------------------
    // 거리 추천(spec-geo-candidate-recommend)
    // ---------------------------------------------------------------------

    private static final String RECOMMENDATIONS = "/api/v1/admin/apartment/transaction-gaps/groups/{aptSeq}/recommendations";
    private static final String GEOCODE = RECOMMENDATIONS + "/geocode";

    @Test
    void 거리_추천_조회는_계약_필드를_그대로_돌려준다() throws Exception {
        when(recommendationQueryService.getRecommendations("11500-54")).thenReturn(recommendation(false));

        performAsAdmin(get(RECOMMENDATIONS, "11500-54"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_TRANSACTION_GAP_RECOMMENDATIONS_SUCCESS"))
                .andExpect(jsonPath("$.data.aptSeq").value("11500-54"))
                .andExpect(jsonPath("$.data.status").value("GEOCODED"))
                .andExpect(jsonPath("$.data.stale").value(false))
                .andExpect(jsonPath("$.data.geocodeCalled").value(false))
                .andExpect(jsonPath("$.data.representative.addressKind").value("JIBUN"))
                .andExpect(jsonPath("$.data.representative.jibunAddress").value("서울특별시 강서구 등촌동 687"))
                .andExpect(jsonPath("$.data.representative.numericDongCount").value(117))
                .andExpect(jsonPath("$.data.geocode.buildingName").value("등촌주공1,2단지아파트"))
                .andExpect(jsonPath("$.data.candidates[0].rank").value(1))
                .andExpect(jsonPath("$.data.candidates[0].apartmentId").value(2058))
                .andExpect(jsonPath("$.data.candidates[0].distanceMeters").value(55))
                .andExpect(jsonPath("$.data.candidates[0].distanceTied").value(true))
                .andExpect(jsonPath("$.data.candidates[0].complexNumber").value(2))
                .andExpect(jsonPath("$.data.candidates[0].dongSeriesMatchCount").value(117))
                .andExpect(jsonPath("$.data.candidates[0].linkedTransactionCount").value(0))
                .andExpect(jsonPath("$.data.candidates[0].matcherCandidate").value(true))
                .andExpect(jsonPath("$.data.candidates[0].removedRule").value(false))
                .andExpect(jsonPath("$.data.candidates[0].buildYearDiff").value(nullValue()))
                .andExpect(jsonPath("$.data.candidates[1].dongSeriesMatchCount").value(0))
                .andExpect(jsonPath("$.data.emptyReason").value(nullValue()))
                .andExpect(jsonPath("$.data.nearestDistanceMeters").value(nullValue()))
                .andExpect(jsonPath("$.data.hiddenTiedCount").value(0))
                .andExpect(jsonPath("$.data.maxDistanceMeters").value(1000))
                .andExpect(jsonPath("$.data.failure").value(nullValue()))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("확률"))));
    }

    @Test
    void 거리_추천_aptSeq_형식_오류는_400이다() throws Exception {
        when(recommendationQueryService.getRecommendations(anyString())).thenThrow(
                AdminTransactionQueryParameters.invalid("aptSeq", "aptSeq는 20자 이하여야 합니다.")
        );

        performAsAdmin(get(RECOMMENDATIONS, "1".repeat(21)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.data.field").value("aptSeq"));
    }

    @Test
    void 지오코딩은_본문_없으면_force_false이고_force를_넘긴다() throws Exception {
        when(geocodeService.geocode("11500-54", new GeocodeRefreshRequest(false))).thenReturn(recommendation(true));
        when(geocodeService.geocode("11500-54", new GeocodeRefreshRequest(true))).thenReturn(recommendation(true));

        performAsAdmin(post(GEOCODE, "11500-54"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_TRANSACTION_GAP_RECOMMENDATIONS_GEOCODED"))
                .andExpect(jsonPath("$.data.geocodeCalled").value(true));
        performAsAdmin(post(GEOCODE, "11500-54").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        performAsAdmin(post(GEOCODE, "11500-54").contentType(MediaType.APPLICATION_JSON).content("{\"force\":null}"))
                .andExpect(status().isOk());
        performAsAdmin(post(GEOCODE, "11500-54").contentType(MediaType.APPLICATION_JSON).content("{\"force\":true}"))
                .andExpect(status().isOk());

        verify(geocodeService, org.mockito.Mockito.times(3)).geocode("11500-54", new GeocodeRefreshRequest(false));
        verify(geocodeService).geocode("11500-54", new GeocodeRefreshRequest(true));
    }

    @Test
    void 지오코딩_force가_불리언이_아니면_400_field_force다() throws Exception {
        for (String body : List.of("{\"force\":\"yes\"}", "{\"force\":1}", "[]")) {
            performAsAdmin(post(GEOCODE, "11500-54").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                    .andExpect(jsonPath("$.data.field").value("force"));
        }
        verifyNoInteractions(geocodeService);
    }

    @Test
    void 지오코딩_카카오_장애는_503이고_data는_null이다() throws Exception {
        when(geocodeService.geocode(any(), any())).thenThrow(new BusinessException(ErrorCode.APARTMENT_GEOCODING_UNAVAILABLE));

        performAsAdmin(post(GEOCODE, "11500-54"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("APARTMENT_GEOCODING_UNAVAILABLE"))
                .andExpect(jsonPath("$.data").value(nullValue()));
    }

    @Test
    void 거리_추천은_세션_없으면_401_권한_없으면_403_XSRF_없으면_403이고_서비스를_부르지_않는다() throws Exception {
        mockMvc.perform(get(RECOMMENDATIONS, "11500-54"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(GEOCODE, "11500-54").with(xsrfWithoutSession()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get(RECOMMENDATIONS, "11500-54").header(HttpHeaders.AUTHORIZATION, "Bearer app-access-token"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(GEOCODE, "11500-54").with(sessionWithoutXsrf()))
                .andExpect(status().isForbidden());

        signedIn(com.ssafy.ssabangpalbang.admin.domain.AdminPermission.BM);
        performAsAdmin(get(RECOMMENDATIONS, "11500-54")).andExpect(status().isForbidden());
        performAsAdmin(post(GEOCODE, "11500-54")).andExpect(status().isForbidden());

        verifyNoInteractions(recommendationQueryService, geocodeService);
    }

    private static GapRecommendationResponse recommendation(boolean geocodeCalled) {
        return new GapRecommendationResponse(
                "11500-54", "GEOCODED", false, geocodeCalled,
                new GapRecommendationResponse.Representative("JIBUN", "서울특별시 강서구 등촌동 687", 139, null, null, 139,
                        "1150010200", "등촌동", null, 117),
                new GapRecommendationResponse.Geocode(37.55, 126.86, "서울 강서구 등촌동 687", "등촌주공1,2단지아파트", null),
                List.of(
                        new GapRecommendationResponse.Candidate(1, 2058L, "등촌주공2단지", "서울특별시 강서구 가짜로 1", "KAPT",
                                "1150010200", "등촌동", "1994-12", 37.5505, 126.86, 55, true, null, 2, 117, 0, true, false),
                        new GapRecommendationResponse.Candidate(2, 4746L, "등촌주공1단지", "서울특별시 강서구 가짜로 1", "KAPT",
                                "1150010200", "등촌동", "1994-12", 37.5505, 126.86, 55, true, null, 1, 0, 0, true, false)
                ),
                null, null, 0, 1000, null
        );
    }
}
