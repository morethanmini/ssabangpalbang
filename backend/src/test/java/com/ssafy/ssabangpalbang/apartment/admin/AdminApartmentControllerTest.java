package com.ssafy.ssabangpalbang.apartment.admin;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.admin.domain.AdminPermission;
import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;
import com.ssafy.ssabangpalbang.apartment.admin.domain.DuplicateMatchedBy;
import com.ssafy.ssabangpalbang.apartment.admin.domain.DuplicateVerdict;
import com.ssafy.ssabangpalbang.apartment.admin.domain.KaptAliasRole;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.AdminApartmentCreateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.request.AdminApartmentUpdateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentDetailResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.AdminApartmentListItem;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentDuplicateCheckResponse;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.ApartmentDuplicateCheckResponse.Candidate;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.KaptAliasItem;
import com.ssafy.ssabangpalbang.apartment.admin.dto.response.MatchingImpactWarning;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySets;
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

import java.time.OffsetDateTime;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S15P31F104-223 관리자 아파트 API 웹 계층: BE-071 관리자 가드(세션 없음 401, 앱 토큰 401, APARTMENT 권한 없음 403,
 * XSRF 없음 403), 관리자 계정 id 전달, 요청 검증(400), 서비스 오류 → HTTP 상태. 서비스는 mock이다.
 */
@WebMvcTest(AdminApartmentController.class)
@Import({
        AuthSecurityConfiguration.class,
        GlobalExceptionHandler.class,
        AdminSecurityConfiguration.class
})
class AdminApartmentControllerTest extends AdminApartmentWebMvcTestSupport {

    private static final String BASE = "/api/v1/admin/apartment/apartments";
    private static final String VALID_BODY = """
            {
              "name": "개포주공6단지",
              "address": "서울특별시 강남구 개포로 311",
              "legalDongCode": "1168010300",
              "districtName": "강남구",
              "dongName": "개포동",
              "latitude": 37.4812,
              "longitude": 127.0654,
              "sourceNote": "강남구청 공동주택 현황 확인"
            }
            """;

    @MockitoBean
    private AdminApartmentService adminApartmentService;

    @Test
    void 관리자_세션으로_등록하면_201이고_관리자_계정_id를_등록자로_넘긴다() throws Exception {
        when(adminApartmentService.register(any(AdminApartmentCreateRequest.class), eq(ADMIN_ID)))
                .thenReturn(detail(3382L, ApartmentSource.MANUAL, ADMIN_ID));

        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.code").value("ADMIN_APARTMENT_CREATE_SUCCESS"))
                .andExpect(jsonPath("$.data.id").value(3382))
                .andExpect(jsonPath("$.data.source").value("MANUAL"))
                .andExpect(jsonPath("$.data.createdBy").value(ADMIN_ID))
                .andExpect(jsonPath("$.data.householdCount").value(nullValue()));

        verify(adminApartmentService).register(any(AdminApartmentCreateRequest.class), eq(ADMIN_ID));
        verifyNoInteractions(jwtTokenProvider);
    }

    @Test
    void 관리자_세션이_없으면_401이고_서비스를_부르지_않는다() throws Exception {
        mockMvc.perform(post(BASE).with(xsrfWithoutSession()).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTH_ACCESS_TOKEN_INVALID"));
        mockMvc.perform(get(BASE))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(adminApartmentService);
    }

    @Test
    void 앱_Access_Token으로는_401이고_토큰을_해석하지도_않는다() throws Exception {
        mockMvc.perform(get(BASE).header(HttpHeaders.AUTHORIZATION, "Bearer app-access-token"))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(jwtTokenProvider, adminApartmentService);
    }

    @Test
    void APARTMENT_권한이_없는_관리자는_403이다() throws Exception {
        signedIn(AdminPermission.BM, AdminPermission.COMMUNITY);

        performAsAdmin(get(BASE))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isForbidden());

        verifyNoInteractions(adminApartmentService);
    }

    @Test
    void 변경_요청에_XSRF_토큰이_없으면_403이다() throws Exception {
        mockMvc.perform(post(BASE).with(sessionWithoutXsrf())
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isForbidden());

        verifyNoInteractions(adminApartmentService);
    }

    @Test
    void 세대수_0은_400이고_서비스를_부르지_않는다() throws Exception {
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("\"sourceNote\"", "\"householdCount\": 0, \"sourceNote\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.data.field").value("householdCount"));

        verifyNoInteractions(adminApartmentService);
    }

    @Test
    void 등록_근거가_없으면_400이다() throws Exception {
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("\"sourceNote\": \"강남구청 공동주택 현황 확인\"", "\"sourceNote\": \" \"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.data.field").value("sourceNote"));

        verifyNoInteractions(adminApartmentService);
    }

    @Test
    void 법정동코드가_9자리면_400이다() throws Exception {
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("1168010300", "116801030")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("legalDongCode"));

        verifyNoInteractions(adminApartmentService);
    }

    @Test
    void 준공_연월_형식이_틀리면_400이다() throws Exception {
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("\"sourceNote\"", "\"completionYearMonth\": \"1983-13\", \"sourceNote\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("completionYearMonth"));

        verifyNoInteractions(adminApartmentService);
    }

    @Test
    void 좌표_범위_오류는_서비스의_APARTMENT_COORDINATE_INVALID_400이다() throws Exception {
        when(adminApartmentService.register(any(AdminApartmentCreateRequest.class), eq(ADMIN_ID)))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_COORDINATE_INVALID,
                        Map.of("field", "latitude", "reason", "범위 밖")));

        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY.replace("37.4812", "40.1")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("APARTMENT_COORDINATE_INVALID"))
                .andExpect(jsonPath("$.data.field").value("latitude"));
    }

    @Test
    void 중복_의심이면_409와_후보를_돌려준다() throws Exception {
        ApartmentDuplicateCheckResponse duplicates = ApartmentDuplicateCheckResponse.of(
                List.of(new Candidate(7L, "개포주공7단지", "서울특별시 강남구 개포로 311", ApartmentSource.KAPT,
                        DuplicateMatchedBy.ROAD_ADDRESS)),
                List.of()
        );
        when(adminApartmentService.register(any(AdminApartmentCreateRequest.class), eq(ADMIN_ID)))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_DUPLICATE_SUSPECTED, duplicates.toErrorData()));

        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("APARTMENT_DUPLICATE_SUSPECTED"))
                .andExpect(jsonPath("$.data.verdict").value(DuplicateVerdict.DUPLICATE_SUSPECTED.name()))
                .andExpect(jsonPath("$.data.candidates[0].apartmentId").value(7))
                .andExpect(jsonPath("$.data.candidates[0].matchedBy").value("ROAD_ADDRESS"))
                .andExpect(jsonPath("$.data.kaptLoadFailures").isEmpty());
    }

    @Test
    void K_apt_단지_수정은_409다() throws Exception {
        when(adminApartmentService.update(eq(12L), any(AdminApartmentUpdateRequest.class), eq(ADMIN_ID)))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_SOURCE_READ_ONLY));

        performAsAdmin(patch(BASE + "/12").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("APARTMENT_SOURCE_READ_ONLY"));
    }

    @Test
    void 수정_응답은_매칭_영향_경고를_함께_돌려준다() throws Exception {
        when(adminApartmentService.update(eq(12L), any(AdminApartmentUpdateRequest.class), eq(ADMIN_ID)))
                .thenReturn(detail(12L, ApartmentSource.MANUAL, null).withMatchingWarning(new MatchingImpactWarning(
                        MatchingImpactWarning.MATCHING_MAY_CHANGE, 3, 2, 1, 2, "다음 수집에서 매칭이 바뀔 수 있습니다."
                )));

        performAsAdmin(patch(BASE + "/12").contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.matchingWarning.code").value("MATCHING_MAY_CHANGE"))
                .andExpect(jsonPath("$.data.matchingWarning.affectedTransactions").value(3))
                .andExpect(jsonPath("$.data.matchingWarning.fromThisApartment").value(2))
                .andExpect(jsonPath("$.data.matchingWarning.fromOtherApartments").value(1));
    }

    @Test
    void 실행_중이거나_같은_kaptCode_행이_있으면_전환_별개_확정은_409다() throws Exception {
        when(adminApartmentService.confirmDistinct(eq("A10027136"), isNull(), eq(ADMIN_ID)))
                .thenThrow(new BusinessException(ErrorCode.ADMIN_APARTMENT_INGEST_RUNNING))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_KAPT_CODE_CONFLICT));

        performAsAdmin(post(BASE + "/kapt-duplicates/A10027136/distinct"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_APARTMENT_INGEST_RUNNING"));
        performAsAdmin(post(BASE + "/kapt-duplicates/A10027136/distinct"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("APARTMENT_KAPT_CODE_CONFLICT"));
    }

    @Test
    void 전환_요청의_kaptCode가_MANUAL_접두사면_400이다() throws Exception {
        performAsAdmin(post(BASE + "/12/convert").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kaptCode\":\"MANUAL-abc\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("kaptCode"));

        verifyNoInteractions(adminApartmentService);
    }

    @Test
    void 별개_확정은_본문_없이도_호출할_수_있다() throws Exception {
        when(adminApartmentService.confirmDistinct(eq("A10027136"), isNull(), eq(ADMIN_ID)))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_KAPT_DUPLICATE_NOT_FOUND));

        performAsAdmin(post(BASE + "/kapt-duplicates/A10027136/distinct"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("APARTMENT_KAPT_DUPLICATE_NOT_FOUND"));

        verify(adminApartmentService).confirmDistinct(eq("A10027136"), isNull(), eq(ADMIN_ID));
    }

    @Test
    void 목록_조회의_출처_값이_틀리면_400이다() throws Exception {
        performAsAdmin(get(BASE).param("source", "SEOUL"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("source"));

        verifyNoInteractions(adminApartmentService);
    }

    @Test
    void 보류_목록_경로는_상세_경로보다_먼저_매칭된다() throws Exception {
        when(adminApartmentService.getKaptDuplicates()).thenReturn(List.of());

        performAsAdmin(get(BASE + "/kapt-duplicates"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_APARTMENT_KAPT_DUPLICATE_LIST_SUCCESS"))
                .andExpect(jsonPath("$.data").isArray());

        verify(adminApartmentService).getKaptDuplicates();
    }

    @Test
    void 상세는_병합된_단지의_K_apt_단지코드_별칭을_돌려준다() throws Exception {
        when(adminApartmentService.getDetail(2107L)).thenReturn(detail(2107L, ApartmentSource.KAPT, null).withKaptAliases(
                List.of(
                        new KaptAliasItem("A13581101", KaptAliasRole.PRIMARY, "등촌우성101동", "서울특별시 강서구 화곡로68길 115",
                                null),
                        new KaptAliasItem("A13581102", KaptAliasRole.ABSORBED, "등촌우성102동", null,
                                MatchKeySets.ofApartment("등촌우성102동", null, "화곡동", "1150010300", "11500"))
                )
        ));

        performAsAdmin(get(BASE + "/2107"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kaptAliases.length()").value(2))
                .andExpect(jsonPath("$.data.kaptAliases[0].kaptCode").value("A13581101"))
                .andExpect(jsonPath("$.data.kaptAliases[0].role").value("PRIMARY"))
                .andExpect(jsonPath("$.data.kaptAliases[1].role").value("ABSORBED"))
                .andExpect(jsonPath("$.data.kaptAliases[1].name").value("등촌우성102동"))
                .andExpect(jsonPath("$.data.kaptAliases[1].address").doesNotExist())
                .andExpect(jsonPath("$.data.kaptAliases[0].matchKeys").value(nullValue()))
                .andExpect(jsonPath("$.data.kaptAliases[1].matchKeys.roadAddress.key").value(nullValue()))
                .andExpect(jsonPath("$.data.kaptAliases[1].matchKeys.legalDong.key").value("1150010300"))
                .andExpect(jsonPath("$.data.kaptAliases[1].matchKeys.name.raw").value("등촌우성102동"));
    }

    @Test
    void 상세는_매처와_같은_정제_기준_값을_matchKeys로_돌려준다() throws Exception {
        when(adminApartmentService.getDetail(7L)).thenReturn(detail(7L, ApartmentSource.KAPT, null));

        performAsAdmin(get(BASE + "/7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.matchKeys.roadAddress.key").value("11680|개포로|311|0"))
                .andExpect(jsonPath("$.data.matchKeys.roadAddress.display").value("강남구 개포로 311"))
                .andExpect(jsonPath("$.data.matchKeys.roadAddress.raw").value("서울특별시 강남구 개포로 311"))
                .andExpect(jsonPath("$.data.matchKeys.legalDong.key").value("1168010300"))
                .andExpect(jsonPath("$.data.matchKeys.legalDong.display").value("개포동"))
                .andExpect(jsonPath("$.data.matchKeys.legalDong.raw").value("개포동 (1168010300)"))
                .andExpect(jsonPath("$.data.matchKeys.name.key").value("주공6"))
                .andExpect(jsonPath("$.data.matchKeys.name.display").value("주공6"))
                .andExpect(jsonPath("$.data.matchKeys.name.raw").value("개포주공6단지"));
    }

    @Test
    void 목록은_연결_실거래_수_aptSeq_수_aptSeq_목록을_돌려준다() throws Exception {
        OffsetDateTime now = OffsetDateTime.parse("2026-10-22T10:00:00+09:00");
        when(adminApartmentService.search(any())).thenReturn(new PageResponse<>(List.of(
                new AdminApartmentListItem(159L, "A10027875", "압구정한양3단지", "서울특별시 강남구 압구정로 401", "강남구",
                        "압구정동", ApartmentSource.KAPT, 312, now, 5L, 2, List.of("11680-380", "11680-211")),
                new AdminApartmentListItem(160L, "A10027876", "빈단지", "서울특별시 강남구 압구정로 1", "강남구",
                        "압구정동", ApartmentSource.KAPT, null, now, 0L, 0, List.of())
        ), 2, 0, 20, 1));

        performAsAdmin(get(BASE).param("keyword", "압구정"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].linkedTransactionCount").value(5))
                .andExpect(jsonPath("$.data.content[0].linkedAptSeqCount").value(2))
                .andExpect(jsonPath("$.data.content[0].linkedAptSeqs[0]").value("11680-380"))
                .andExpect(jsonPath("$.data.content[0].linkedAptSeqs[1]").value("11680-211"))
                .andExpect(jsonPath("$.data.content[1].linkedTransactionCount").value(0))
                .andExpect(jsonPath("$.data.content[1].linkedAptSeqCount").value(0))
                .andExpect(jsonPath("$.data.content[1].linkedAptSeqs").isEmpty());
    }

    @Test
    void 병합되지_않은_단지의_별칭은_빈_배열이다() throws Exception {
        when(adminApartmentService.getDetail(7L)).thenReturn(detail(7L, ApartmentSource.MANUAL, 5L));

        performAsAdmin(get(BASE + "/7"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kaptAliases").isArray())
                .andExpect(jsonPath("$.data.kaptAliases").isEmpty());
    }

    private static AdminApartmentDetailResponse detail(long id, ApartmentSource source, Long createdBy) {
        OffsetDateTime now = OffsetDateTime.parse("2026-10-22T10:00:00+09:00");
        return new AdminApartmentDetailResponse(
                id, "MANUAL-0f8fad5b-d9cb-469f-a165-70867728950e", "개포주공6단지", "서울특별시 강남구 개포로 311",
                "11680", "강남구", "개포동", "1168010300", 37.4812, 127.0654, null, null, null,
                source, "강남구청 공동주택 현황 확인", createdBy, createdBy, now, now, null, List.of(), null
        );
    }
}
