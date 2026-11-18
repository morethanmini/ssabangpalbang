package com.ssafy.ssabangpalbang.apartment.admin.transfer;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentWebMvcTestSupport;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkCounts;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkPreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.request.ApartmentTransferRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferPreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferPreviewResponse.AptSeqTransactionCount;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferPreviewResponse.RelinkStep;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.ApartmentTransferResponse.RelinkResult;
import com.ssafy.ssabangpalbang.apartment.admin.transfer.dto.response.TransferWarning;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 2026-10-26 결정 D1 수동 단지 삭제·이관 API 웹 계층: 요청 검증(400), 서비스 오류 → HTTP 상태, 완료·미완료 응답 코드, 관리자 계정 id
 * 전달. 경로는 {@code /api/v1/admin/apartment/apartments/**}로 BE-071 APARTMENT 권한 경로 묶음 안이다. 서비스는 mock이다.
 */
@WebMvcTest(AdminApartmentTransferController.class)
@Import({
        AuthSecurityConfiguration.class,
        GlobalExceptionHandler.class,
        AdminSecurityConfiguration.class
})
class AdminApartmentTransferControllerTest extends AdminApartmentWebMvcTestSupport {

    private static final String BASE = "/api/v1/admin/apartment/apartments";
    private static final String BODY = "{\"targetApartmentId\": 2107, \"reason\": \"K-apt 단지로 정리\"}";

    @MockitoBean
    private ApartmentTransferService transferService;

    @Test
    void 미리보기는_aptSeq별_거래_수_규칙_재연결_이전_수_경고를_돌려준다() throws Exception {
        when(transferService.preview(eq(3382L), any(ApartmentTransferRequest.class)))
                .thenReturn(new ApartmentTransferPreviewResponse(
                        3382L, 2107L, 12,
                        List.of(new AptSeqTransactionCount("11680-4220", 12)),
                        0,
                        List.of(new RelinkStep("11680-4220", "", "RULE_APPLY", null, 12,
                                List.of(new RelinkPreviewResponse.Change(3382L, 2107L, 12)), 0, 0, 1, 0)),
                        ordered("apartment_transaction", 0, "apartment_favorite", 2),
                        ordered("apartment_favorite", 1, "apartment_image", 0),
                        List.of(new TransferWarning(TransferWarning.REPORT_IN_PROGRESS, "진행 중 리포트")),
                        false
                ));

        performAsAdmin(post(BASE + "/3382/transfer/preview").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_APARTMENT_TRANSFER_PREVIEW_SUCCESS"))
                .andExpect(jsonPath("$.data.transactionCount").value(12))
                .andExpect(jsonPath("$.data.transactionsByAptSeq[0].aptSeq").value("11680-4220"))
                .andExpect(jsonPath("$.data.relinks[0].operation").value("RULE_APPLY"))
                .andExpect(jsonPath("$.data.relinks[0].ruleId").value(nullValue()))
                .andExpect(jsonPath("$.data.relinks[0].changes[0].toApartmentId").value(2107))
                .andExpect(jsonPath("$.data.moves.apartment_favorite").value(2))
                .andExpect(jsonPath("$.data.deletions.apartment_favorite").value(1))
                .andExpect(jsonPath("$.data.warnings[0].code").value("REPORT_IN_PROGRESS"));
    }

    @Test
    void 완료하면_ADMIN_APARTMENT_TRANSFER_SUCCESS이고_관리자_계정_id를_처리자로_넘긴다() throws Exception {
        when(transferService.transfer(eq(3382L), any(ApartmentTransferRequest.class), eq(ADMIN_ID)))
                .thenReturn(new ApartmentTransferResponse(
                        5L, ApartmentTransferResponse.SUCCEEDED, 3382L, 2107L,
                        List.of(new RelinkResult("11680-4220", "", "RULE_APPLY", 17L, 41L, "SUCCEEDED",
                                RelinkCounts.EMPTY)),
                        ordered("apartment_transaction", 0, "study", 1),
                        ordered("apartment_favorite", 0, "apartment_image", 0)
                ));

        performAsAdmin(post(BASE + "/3382/transfer").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_APARTMENT_TRANSFER_SUCCESS"))
                .andExpect(jsonPath("$.data.transferHistoryId").value(5))
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.relinks[0].relinkHistoryId").value(41))
                .andExpect(jsonPath("$.data.moves.study").value(1));

        verify(transferService).transfer(eq(3382L), eq(new ApartmentTransferRequest(2107L, "K-apt 단지로 정리")), eq(ADMIN_ID));
        verifyNoInteractions(jwtTokenProvider);
    }

    @Test
    void 재연결이_끝나지_않으면_200_ADMIN_APARTMENT_TRANSFER_INCOMPLETE다() throws Exception {
        when(transferService.transfer(eq(3382L), any(ApartmentTransferRequest.class), eq(ADMIN_ID)))
                .thenReturn(new ApartmentTransferResponse(
                        null, ApartmentTransferResponse.PARTIAL, 3382L, 2107L,
                        List.of(new RelinkResult("11680-4220", "", "RULE_APPLY", 17L, 41L, "PARTIAL",
                                RelinkCounts.EMPTY)),
                        Map.of(),
                        Map.of()
                ));

        performAsAdmin(post(BASE + "/3382/transfer")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_APARTMENT_TRANSFER_INCOMPLETE"))
                .andExpect(jsonPath("$.data.transferHistoryId").value(nullValue()))
                .andExpect(jsonPath("$.data.status").value("PARTIAL"));
    }

    @Test
    void 대상_ID나_사유가_없으면_400이고_서비스를_부르지_않는다() throws Exception {
        performAsAdmin(post(BASE + "/3382/transfer").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"정리\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.data.field").value("targetApartmentId"));
        performAsAdmin(post(BASE + "/3382/transfer/preview").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetApartmentId\": 2107, \"reason\": \"  \"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("reason"));
        performAsAdmin(post(BASE + "/0/transfer").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(transferService);
    }

    @Test
    void 서비스_오류는_각_HTTP_상태로_바뀐다() throws Exception {
        when(transferService.transfer(anyLong(), any(ApartmentTransferRequest.class), eq(ADMIN_ID)))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_TRANSFER_INVALID_TARGET))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_TRANSFER_DISTRICT_MISMATCH))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_NOT_FOUND,
                        Map.of("missingApartmentIds", List.of(2107L))))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_TRANSFER_NOT_MANUAL))
                .thenThrow(new BusinessException(ErrorCode.MATCH_RULE_CONFLICT))
                .thenThrow(new BusinessException(ErrorCode.ADMIN_APARTMENT_INGEST_RUNNING));

        expect(400, "APARTMENT_TRANSFER_INVALID_TARGET");
        expect(400, "APARTMENT_TRANSFER_DISTRICT_MISMATCH");
        expect(404, "APARTMENT_NOT_FOUND");
        expect(409, "APARTMENT_TRANSFER_NOT_MANUAL");
        expect(409, "MATCH_RULE_CONFLICT");
        expect(409, "ADMIN_APARTMENT_INGEST_RUNNING");
    }

    private void expect(int status, String code) throws Exception {
        performAsAdmin(post(BASE + "/3382/transfer").contentType(MediaType.APPLICATION_JSON).content(BODY))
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
