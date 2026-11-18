package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.apartment.admin.merge.AdminApartmentMergeController;
import com.ssafy.ssabangpalbang.apartment.admin.merge.ApartmentMergeService;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionLinkController;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionLinkReviewService;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkController;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkEngine;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionRelinkHistoryService;
import com.ssafy.ssabangpalbang.apartment.admin.relink.TransactionReviewQueryService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminExclusionController;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminExclusionService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminMatchRuleController;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminMatchRuleService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapController;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionGapQueryService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AdminTransactionRecollectService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.GapRecommendationQueryService;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.AdminApartmentTransferController;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.ApartmentTransferService;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 관리자 아파트·실거래 API 전체(223·238·207·226·이관)에 BE-071 관리자 가드가 걸리는지 컨트롤러마다 대표 경로로 확인한다.
 * 세션 없음 401, 앱 Access Token 401, APARTMENT 권한 없음 403, 변경 요청 XSRF 없음 403, 옛 경로(접두 {@code /apartment} 없음)
 * 403, APARTMENT 관리자는 통과. 거부된 요청은 서비스를 부르지 않는다.
 */
@WebMvcTest({
        AdminApartmentController.class,
        AdminApartmentMergeController.class,
        AdminApartmentTransferController.class,
        AdminTransactionGapController.class,
        AdminMatchRuleController.class,
        AdminExclusionController.class,
        TransactionLinkController.class,
        TransactionRelinkController.class
})
@Import({
        AuthSecurityConfiguration.class,
        AdminSecurityConfiguration.class,
        GlobalExceptionHandler.class
})
class AdminApartmentAccessGuardTest extends AdminApartmentWebMvcTestSupport {

    private static final String BASE = "/api/v1/admin/apartment";

    /** 컨트롤러마다 대표 조회 경로 하나. */
    private static final List<String> READ_PATHS = List.of(
            BASE + "/apartments",
            BASE + "/apartments/merge-candidates",
            BASE + "/transaction-gaps/groups",
            BASE + "/transaction-gaps/groups/11350-120/recommendations",
            BASE + "/match-rules",
            BASE + "/exclusions",
            BASE + "/transaction-links",
            BASE + "/relinks/1"
    );

    /** 변경 경로 대표(이관 컨트롤러는 변경 API만 있다). 본문 검증보다 보안 체인이 먼저다. */
    private static final List<String> WRITE_PATHS = List.of(
            BASE + "/apartments/merge",
            BASE + "/apartments/3382/transfer",
            BASE + "/transactions/recollect",
            BASE + "/transaction-gaps/groups/11350-120/recommendations/geocode",
            BASE + "/match-rules",
            BASE + "/exclusions",
            BASE + "/relinks"
    );

    @MockitoBean
    private AdminApartmentService adminApartmentService;

    @MockitoBean
    private ApartmentMergeService mergeService;

    @MockitoBean
    private ApartmentTransferService transferService;

    @MockitoBean
    private AdminTransactionGapQueryService gapQueryService;

    @MockitoBean
    private AdminTransactionRecollectService recollectService;

    @MockitoBean
    private GapRecommendationQueryService recommendationQueryService;

    @MockitoBean
    private AptSeqGeocodeService geocodeService;

    @MockitoBean
    private AdminMatchRuleService matchRuleService;

    @MockitoBean
    private AdminExclusionService exclusionService;

    @MockitoBean
    private TransactionReviewQueryService reviewQueryService;

    @MockitoBean
    private TransactionLinkReviewService linkReviewService;

    @MockitoBean
    private TransactionRelinkEngine relinkEngine;

    @MockitoBean
    private TransactionRelinkHistoryService relinkHistoryService;

    @Test
    void 관리자_세션이_없으면_조회_변경_모두_401이다() throws Exception {
        for (String path : READ_PATHS) {
            mockMvc.perform(get(path))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("AUTH_ACCESS_TOKEN_INVALID"));
        }
        for (String path : WRITE_PATHS) {
            // XSRF는 맞게 보내도 세션이 없으면 401이다.
            mockMvc.perform(post(path).with(xsrfWithoutSession()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
        }

        verifyNoServiceCalled();
    }

    @Test
    void 앱_Access_Token으로는_401이고_토큰을_해석하지_않는다() throws Exception {
        for (String path : READ_PATHS) {
            mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer app-access-token"))
                    .andExpect(status().isUnauthorized());
        }

        verifyNoInteractions(jwtTokenProvider);
        verifyNoServiceCalled();
    }

    @Test
    void APARTMENT_권한이_없는_관리자는_403이다() throws Exception {
        signedIn(AdminPermission.BM, AdminPermission.COMMUNITY, AdminPermission.REVIEW, AdminPermission.AI_OPS);

        for (String path : READ_PATHS) {
            performAsAdmin(get(path))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        }
        for (String path : WRITE_PATHS) {
            performAsAdmin(post(path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
        }

        verifyNoServiceCalled();
    }

    @Test
    void 변경_요청에_XSRF_토큰이_없으면_APARTMENT_관리자여도_403이다() throws Exception {
        for (String path : WRITE_PATHS) {
            mockMvc.perform(post(path).with(sessionWithoutXsrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
        }

        verifyNoServiceCalled();
    }

    @Test
    void 접두_apartment가_없는_옛_경로는_APARTMENT_관리자여도_403이다() throws Exception {
        for (String path : List.of(
                "/api/v1/admin/apartments",
                "/api/v1/admin/transaction-gaps/groups",
                "/api/v1/admin/match-rules",
                "/api/v1/admin/exclusions",
                "/api/v1/admin/transaction-links",
                "/api/v1/admin/relinks/1"
        )) {
            performAsAdmin(get(path)).andExpect(status().isForbidden());
        }

        verifyNoServiceCalled();
    }

    @Test
    void APARTMENT_관리자는_보안_체인을_통과한다() throws Exception {
        for (String path : READ_PATHS) {
            performAsAdmin(get(path))
                    .andExpect(result -> assertThat(result.getResponse().getStatus())
                            .as(path)
                            .isNotIn(401, 403));
        }
    }

    private void verifyNoServiceCalled() {
        verifyNoInteractions(
                adminApartmentService, mergeService, transferService, gapQueryService, recollectService,
                matchRuleService, exclusionService, reviewQueryService, linkReviewService, relinkEngine,
                relinkHistoryService, recommendationQueryService, geocodeService
        );
    }
}
