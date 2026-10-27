package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentWebMvcTestSupport;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeyCompare;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet.MatchKeyValue;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.TransactionRecollectRequest;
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
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
}
