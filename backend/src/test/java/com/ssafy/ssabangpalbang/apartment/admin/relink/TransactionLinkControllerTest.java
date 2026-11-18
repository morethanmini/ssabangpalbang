package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentWebMvcTestSupport;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet.MatchKeyValue;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.LinkReviewRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.LinkReviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.TransactionLinkItem;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S15P31F104-226 연결 검수 API 웹 계층: 목록 응답 형식(경고는 코드 목록, 확정 수치 없음), 필터 전달, 거래 조회, 검수 저장(관리자 계정
 * id, 404), 앱 토큰 거부(401), 본문 검증 400.
 */
@WebMvcTest(TransactionLinkController.class)
@Import({
        AuthSecurityConfiguration.class,
        GlobalExceptionHandler.class,
        AdminSecurityConfiguration.class
})
class TransactionLinkControllerTest extends AdminApartmentWebMvcTestSupport {

    private static final String BASE = "/api/v1/admin/apartment/transaction-links";

    @MockitoBean
    private TransactionReviewQueryService reviewQueryService;

    @MockitoBean
    private TransactionLinkReviewService linkReviewService;

    @Test
    void 목록은_원문_표본_아파트_경고_검수_상태를_돌려준다() throws Exception {
        TransactionLinkItem item = new TransactionLinkItem(
                "11680-9001", "",
                new TransactionLinkItem.Apartment(501L, "개포자이아파트", "서울특별시 강남구 개포로109길 69", "2004-06",
                        "1168010300", new MatchKeySet(
                        new MatchKeyValue("11680|개포로109길|69|0", "강남구 개포로109길 69", "서울특별시 강남구 개포로109길 69"),
                        new MatchKeyValue("1168010300", "개포동", "개포동 (1168010300)"),
                        new MatchKeyValue("자이", "자이", "개포자이아파트")
                )),
                20, List.of("NAME_PARTIAL"), List.of("match-v1"), true, 0,
                new TransactionLinkItem.SourceSample(77L, "11680-9001|2023-05-02|84.97|9|", "개포자이르네", "개포동",
                        "1168010300", "언주로7길 6", "1234", "2022", new MatchKeySet(
                        new MatchKeyValue("11680|언주로7길|6|0", "강남구 언주로7길 6", "언주로7길 00006-00000"),
                        new MatchKeyValue("1168010300", "개포동", "개포동 (1168010300)"),
                        new MatchKeyValue("개포자이르네", "개포자이르네", "개포자이르네")
                )),
                List.of("ADDRESS_MISMATCH", "BUILD_YEAR_GAP"), List.of(), "UNREVIEWED", null, null, null, null
        );
        when(reviewQueryService.getLinks("11680", null, 501L, "NAME_PARTIAL", null, "UNREVIEWED", "BUILD_YEAR_GAP",
                false, 0, 20)).thenReturn(new PageResponse<>(List.of(item), 1, 0, 20, 1));

        performAsAdmin(get(BASE)
                        .param("districtCode", "11680")
                        .param("apartmentId", "501")
                        .param("matchMethod", "NAME_PARTIAL")
                        .param("reviewStatus", "UNREVIEWED")
                        .param("warning", "BUILD_YEAR_GAP")
                        .param("sourceAvailable", "false")
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_TRANSACTION_LINKS_SUCCESS"))
                .andExpect(jsonPath("$.data.content[0].aptSeq").value("11680-9001"))
                .andExpect(jsonPath("$.data.content[0].apartment.name").value("개포자이아파트"))
                .andExpect(jsonPath("$.data.content[0].apartment.matchKeys.roadAddress.key").value("11680|개포로109길|69|0"))
                .andExpect(jsonPath("$.data.content[0].apartment.matchKeys.roadAddress.display")
                        .value("강남구 개포로109길 69"))
                .andExpect(jsonPath("$.data.content[0].apartment.matchKeys.roadAddress.raw")
                        .value("서울특별시 강남구 개포로109길 69"))
                .andExpect(jsonPath("$.data.content[0].apartment.matchKeys.legalDong.key").value("1168010300"))
                .andExpect(jsonPath("$.data.content[0].apartment.matchKeys.legalDong.display").value("개포동"))
                .andExpect(jsonPath("$.data.content[0].apartment.matchKeys.name.key").value("자이"))
                .andExpect(jsonPath("$.data.content[0].apartment.matchKeys.name.raw").value("개포자이아파트"))
                .andExpect(jsonPath("$.data.content[0].sourceSample.aptNm").value("개포자이르네"))
                .andExpect(jsonPath("$.data.content[0].sourceSample.buildYear").value("2022"))
                .andExpect(jsonPath("$.data.content[0].sourceSample.matchKeys.roadAddress.key").value("11680|언주로7길|6|0"))
                .andExpect(jsonPath("$.data.content[0].sourceSample.matchKeys.roadAddress.display")
                        .value("강남구 언주로7길 6"))
                .andExpect(jsonPath("$.data.content[0].sourceSample.matchKeys.roadAddress.raw")
                        .value("언주로7길 00006-00000"))
                .andExpect(jsonPath("$.data.content[0].sourceSample.matchKeys.legalDong.key").value("1168010300"))
                .andExpect(jsonPath("$.data.content[0].sourceSample.matchKeys.name.key").value("개포자이르네"))
                .andExpect(jsonPath("$.data.content[0].warnings[0]").value("ADDRESS_MISMATCH"))
                .andExpect(jsonPath("$.data.content[0].warnings[1]").value("BUILD_YEAR_GAP"))
                .andExpect(jsonPath("$.data.content[0].reviewStatus").value("UNREVIEWED"))
                .andExpect(jsonPath("$.data.content[0].mismatchCount").doesNotExist());
    }

    @Test
    void 목록의_apartmentId가_1_미만이거나_숫자가_아니면_400이다() throws Exception {
        when(reviewQueryService.getLinks(isNull(), isNull(), eq(0L), isNull(), isNull(), isNull(), isNull(), isNull(),
                isNull(), isNull())).thenAnswer(invocation -> RelinkQueryParameters.apartmentId(0L));

        performAsAdmin(get(BASE).param("apartmentId", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.data.field").value("apartmentId"));
        performAsAdmin(get(BASE).param("apartmentId", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.data.field").value("apartmentId"));
    }

    @Test
    void 거래_조회는_경로의_aptSeq와_필터를_넘긴다() throws Exception {
        when(reviewQueryService.getLinkTransactions("11680-9001", "101", 501L, null, null))
                .thenReturn(new PageResponse<>(List.of(), 0, 0, 20, 0));

        performAsAdmin(get(BASE + "/11680-9001/transactions").param("aptDong", "101").param("apartmentId", "501"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_TRANSACTION_LINK_TRANSACTIONS_SUCCESS"))
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void 검수_저장은_관리자_계정_id를_넘기고_근거를_돌려준다() throws Exception {
        when(linkReviewService.review(any(LinkReviewRequest.class), eq(ADMIN_ID))).thenReturn(new LinkReviewResponse(
                "11680-9001", "", 501L, "CONFIRMED", "ADMIN:7", null, "확인", "match-v2", 17L, 900L
        ));

        performAsAdmin(put(BASE + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"aptSeq": "11680-9001", "aptDong": "", "apartmentId": 501, "status": "CONFIRMED", "note": "확인"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_TRANSACTION_LINK_REVIEW_SUCCESS"))
                .andExpect(jsonPath("$.data.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.data.reviewedBy").value("ADMIN:7"))
                .andExpect(jsonPath("$.data.basisMatcherVersion").value("match-v2"))
                .andExpect(jsonPath("$.data.basisRuleId").value(17))
                .andExpect(jsonPath("$.data.basisSourceMaxId").value(900));
    }

    @Test
    void 연결이_없으면_404다() throws Exception {
        when(linkReviewService.review(any(LinkReviewRequest.class), eq(ADMIN_ID)))
                .thenThrow(new BusinessException(ErrorCode.TRANSACTION_LINK_NOT_FOUND, Map.of("aptSeq", "x")));

        performAsAdmin(put(BASE + "/review").contentType(MediaType.APPLICATION_JSON).content("""
                        {"aptSeq": "x", "apartmentId": 1, "status": "ON_HOLD"}
                        """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TRANSACTION_LINK_NOT_FOUND"));
    }

    @Test
    void 검수_본문_형식이_틀리면_서비스를_부르지_않고_400이다() throws Exception {
        performAsAdmin(put(BASE + "/review").contentType(MediaType.APPLICATION_JSON).content("""
                        {"aptDong": "", "apartmentId": 501, "status": "CONFIRMED"}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.data.field").value("aptSeq"));
        performAsAdmin(put(BASE + "/review").contentType(MediaType.APPLICATION_JSON).content("""
                        {"aptSeq": "11680-9001", "apartmentId": 0, "status": "CONFIRMED"}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("apartmentId"));
        performAsAdmin(put(BASE + "/review").contentType(MediaType.APPLICATION_JSON).content("""
                        {"aptSeq": "11680-9001", "apartmentId": 501}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("status"));

        verifyNoInteractions(linkReviewService);
    }

    @Test
    void 앱_Access_Token만_보내면_401이고_검수를_저장하지_않는다() throws Exception {
        mockMvc.perform(put(BASE + "/review")
                        .with(xsrfWithoutSession())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer app-access-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"aptSeq": "x", "apartmentId": 1, "status": "ON_HOLD"}
                                """))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(jwtTokenProvider, linkReviewService);
    }
}
