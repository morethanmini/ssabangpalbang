package com.ssafy.ssabangpalbang.apartment.admin.merge;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentWebMvcTestSupport;
import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.request.ApartmentMergeRequest;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.AbsorbedApartmentSnapshot;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeCandidate;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeCandidate.LinkedApartment;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeHistoryItem;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergePreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.ApartmentMergeResponse;
import com.ssafy.ssabangpalbang.apartment.admin.merge.dto.response.MergeWarning;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S15P31F104-238 관리자 병합 API 웹 계층: 요청 검증(400), 서비스 오류 → HTTP 상태(400·404·409), 관리자 계정 id를 병합자로 전달,
 * 앱 토큰 거부(401), 응답 형식. 관리자 세션·XSRF는 {@link AdminApartmentWebMvcTestSupport}. 서비스는 mock이다.
 */
@WebMvcTest(AdminApartmentMergeController.class)
@Import({
        AuthSecurityConfiguration.class,
        GlobalExceptionHandler.class,
        AdminSecurityConfiguration.class
})
class AdminApartmentMergeControllerTest extends AdminApartmentWebMvcTestSupport {

    private static final String BASE = "/api/v1/admin/apartment/apartments";
    private static final String BODY = "{\"representativeId\": 2107, \"absorbedIds\": [2108]}";

    @MockitoBean
    private ApartmentMergeService mergeService;

    @Test
    void 미리보기는_테이블별_이전_삭제_수와_합계_경고를_돌려준다() throws Exception {
        when(mergeService.preview(any(ApartmentMergeRequest.class))).thenReturn(new ApartmentMergePreviewResponse(
                ordered("apartment_transaction", 34, "study", 1),
                ordered("apartment_favorite", 1, "apartment_image", 1),
                500,
                null,
                List.of(new MergeWarning(MergeWarning.REPORT_IN_PROGRESS, "진행 중 리포트"))
        ));

        performAsAdmin(post(BASE + "/merge/preview").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_APARTMENT_MERGE_PREVIEW_SUCCESS"))
                .andExpect(jsonPath("$.data.moves.apartment_transaction").value(34))
                .andExpect(jsonPath("$.data.deletions.apartment_favorite").value(1))
                .andExpect(jsonPath("$.data.mergedHouseholdCount").value(500))
                .andExpect(jsonPath("$.data.mergedParkingSpaceCount").value(nullValue()))
                .andExpect(jsonPath("$.data.warnings[0].code").value("REPORT_IN_PROGRESS"));
    }

    @Test
    void 관리자_세션으로_병합하면_200이고_관리자_계정_id를_병합자로_넘긴다() throws Exception {
        when(mergeService.merge(any(ApartmentMergeRequest.class), eq(ADMIN_ID))).thenReturn(new ApartmentMergeResponse(
                11L, 2107L, ordered("apartment_transaction", 34, "study", 1), ordered("apartment_favorite", 1, "apartment_image", 1)
        ));

        performAsAdmin(post(BASE + "/merge").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_APARTMENT_MERGE_SUCCESS"))
                .andExpect(jsonPath("$.data.mergeHistoryId").value(11))
                .andExpect(jsonPath("$.data.representativeId").value(2107))
                .andExpect(jsonPath("$.data.moves.apartment_transaction").value(34))
                .andExpect(jsonPath("$.data.deletions.apartment_image").value(1));

        verify(mergeService).merge(eq(new ApartmentMergeRequest(2107L, List.of(2108L))), eq(ADMIN_ID));
        verifyNoInteractions(jwtTokenProvider);
    }

    @Test
    void 앱_Access_Token만_보내면_401이고_병합하지_않는다() throws Exception {
        mockMvc.perform(post(BASE + "/merge")
                        .with(xsrfWithoutSession())
                        .header(HttpHeaders.AUTHORIZATION, "Bearer app-access-token")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(jwtTokenProvider, mergeService);
    }

    @Test
    void 흡수_대상이_없거나_6개면_400이고_서비스를_부르지_않는다() throws Exception {
        performAsAdmin(post(BASE + "/merge").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"representativeId\": 2107, \"absorbedIds\": []}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
        performAsAdmin(post(BASE + "/merge").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"representativeId\": 2107, \"absorbedIds\": [1, 2, 3, 4, 5, 6]}"))
                .andExpect(status().isBadRequest());
        performAsAdmin(post(BASE + "/merge/preview").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"absorbedIds\": [2108]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("representativeId"));

        verifyNoInteractions(mergeService);
    }

    @Test
    void 서비스_오류는_각_HTTP_상태로_바뀐다() throws Exception {
        when(mergeService.merge(any(ApartmentMergeRequest.class), eq(ADMIN_ID)))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_MERGE_DISTRICT_MISMATCH,
                        Map.of("mismatchedApartmentIds", List.of(2108L))))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_MERGE_RENTAL_NOT_ALLOWED,
                        Map.of("apartmentIds", List.of(2108L))))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_MERGE_KAPT_INTO_MANUAL))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_MERGE_MANUAL_NOT_ALLOWED,
                        Map.of("manualApartmentIds", List.of(2108L))))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_MERGE_INVALID_TARGET))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_NOT_FOUND,
                        Map.of("missingApartmentIds", List.of(2108L))))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_MERGE_INGEST_RUNNING));

        expect(400, "APARTMENT_MERGE_DISTRICT_MISMATCH");
        expect(400, "APARTMENT_MERGE_RENTAL_NOT_ALLOWED");
        expect(400, "APARTMENT_MERGE_KAPT_INTO_MANUAL");
        expect(400, "APARTMENT_MERGE_MANUAL_NOT_ALLOWED");
        expect(400, "APARTMENT_MERGE_INVALID_TARGET");
        expect(404, "APARTMENT_NOT_FOUND");
        expect(409, "APARTMENT_MERGE_INGEST_RUNNING");
    }

    @Test
    void 이력은_흡수_스냅샷과_건수를_돌려준다() throws Exception {
        when(mergeService.getHistory(2107L)).thenReturn(List.of(new ApartmentMergeHistoryItem(
                11L, 2107L, List.of(2108L),
                List.of(new AbsorbedApartmentSnapshot(2108L, "A13579246", ApartmentSource.KAPT, "등촌우성102동",
                        "서울특별시 강서구 화곡로68길 103", 37.55, 126.86, 200, null)),
                ordered("apartment_transaction", 34, "study", 1),
                ordered("apartment_favorite", 1, "apartment_image", 1),
                null,
                OffsetDateTime.parse("2026-10-23T10:00:00+09:00")
        )));

        performAsAdmin(get(BASE + "/2107/merge-history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_APARTMENT_MERGE_HISTORY_SUCCESS"))
                .andExpect(jsonPath("$.data[0].id").value(11))
                .andExpect(jsonPath("$.data[0].absorbedIds[0]").value(2108))
                .andExpect(jsonPath("$.data[0].absorbedSnapshot[0].complexCode").value("A13579246"))
                .andExpect(jsonPath("$.data[0].absorbedSnapshot[0].householdCount").value(200))
                .andExpect(jsonPath("$.data[0].moves.apartment_transaction").value(34))
                .andExpect(jsonPath("$.data[0].mergedAt").value("2026-10-23T10:00:00+09:00"));
    }

    @Test
    void 이력의_아파트_id가_0이면_400이다() throws Exception {
        performAsAdmin(get(BASE + "/0/merge-history"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(mergeService);
    }

    @Test
    void 후보_경로는_상세_경로보다_먼저_매칭되고_시군구_코드를_넘긴다() throws Exception {
        when(mergeService.findCandidates("11500")).thenReturn(List.of(new ApartmentMergeCandidate(
                "11500-49",
                List.of(new LinkedApartment(2107L, "등촌우성101동", 40), new LinkedApartment(2108L, "등촌우성102동", 34))
        )));

        performAsAdmin(get(BASE + "/merge-candidates").param("districtCode", "11500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_APARTMENT_MERGE_CANDIDATES_SUCCESS"))
                .andExpect(jsonPath("$.data[0].aptSeq").value("11500-49"))
                .andExpect(jsonPath("$.data[0].apartments[1].id").value(2108))
                .andExpect(jsonPath("$.data[0].apartments[1].transactionCount").value(34));
    }

    private void expect(int status, String code) throws Exception {
        performAsAdmin(post(BASE + "/merge").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value(code));
    }

    private static Map<String, Integer> ordered(String firstKey, int firstValue, String secondKey, int secondValue) {
        Map<String, Integer> map = new LinkedHashMap<>();
        map.put(firstKey, firstValue);
        map.put(secondKey, secondValue);
        return map;
    }
}
