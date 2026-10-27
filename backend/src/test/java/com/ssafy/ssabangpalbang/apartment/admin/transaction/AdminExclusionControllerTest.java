package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentWebMvcTestSupport;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.ExclusionCreateRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ExclusionCreateResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ExclusionDeleteResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.ReprocessSummary;
import com.ssafy.ssabangpalbang.auth.config.AuthSecurityConfiguration;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S15P31F104-207 결손 제외 규칙 API 웹 계층: 본문 검증(400), 생성 201·기존 200, 서비스 409·404, 해제 응답. 서비스는 mock이다.
 */
@WebMvcTest(AdminExclusionController.class)
@Import({
        AuthSecurityConfiguration.class,
        GlobalExceptionHandler.class,
        AdminSecurityConfiguration.class
})
class AdminExclusionControllerTest extends AdminApartmentWebMvcTestSupport {

    private static final String BASE = "/api/v1/admin/apartment/exclusions";
    private static final String COMPLEX = "{\"scope\": \"COMPLEX\", \"aptSeq\": \"11680-9999\", \"reason\": \"오피스텔\"}";

    @MockitoBean
    private AdminExclusionService exclusionService;

    @Test
    void 새로_만들면_201_이미_있으면_200이다() throws Exception {
        when(exclusionService.create(any(ExclusionCreateRequest.class), eq(ADMIN_ID)))
                .thenReturn(new ExclusionCreateResponse(3L, true, 12))
                .thenReturn(new ExclusionCreateResponse(3L, false, 0));

        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content(COMPLEX))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("ADMIN_EXCLUSION_CREATE_SUCCESS"))
                .andExpect(jsonPath("$.data.exclusionId").value(3))
                .andExpect(jsonPath("$.data.ignoredGaps").value(12));
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content(COMPLEX))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_EXCLUSION_ALREADY_EXISTS"))
                .andExpect(jsonPath("$.data.created").value(false));
    }

    @Test
    void 사유가_없거나_500자를_넘거나_범위가_없으면_400이다() throws Exception {
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\": \"COMPLEX\", \"aptSeq\": \"11680-9999\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("reason"));
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\": \"COMPLEX\", \"aptSeq\": \"11680-9999\", \"reason\": \"" + "가".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("reason"));
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"aptSeq\": \"11680-9999\", \"reason\": \"사유\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("scope"));
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\": \"TRANSACTION\", \"gapId\": 0, \"reason\": \"사유\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("gapId"));

        verifyNoInteractions(exclusionService);
    }

    @Test
    void 서비스의_400_404_409를_그대로_돌려준다() throws Exception {
        when(exclusionService.create(any(ExclusionCreateRequest.class), eq(ADMIN_ID)))
                .thenThrow(new BusinessException(ErrorCode.EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED,
                        Map.of("existingTransactions", 4)))
                .thenThrow(new BusinessException(ErrorCode.INGEST_GAP_NOT_FOUND, Map.of("gapId", 5012L)))
                .thenThrow(new BusinessException(ErrorCode.INVALID_INPUT_VALUE,
                        Map.of("field", "scope", "reason", "제외 범위는 TRANSACTION 또는 COMPLEX여야 합니다.")));

        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content(COMPLEX))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXCLUSION_EXISTING_TRANSACTIONS_AFFECTED"))
                .andExpect(jsonPath("$.data.existingTransactions").value(4));
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\": \"TRANSACTION\", \"gapId\": 5012, \"reason\": \"사유\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INGEST_GAP_NOT_FOUND"));
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\": \"ALL\", \"aptSeq\": \"x\", \"reason\": \"사유\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("scope"));
    }

    @Test
    void 목록과_해제_응답_형식() throws Exception {
        when(exclusionService.getExclusions(false)).thenReturn(List.of());
        when(exclusionService.delete(eq(3L), eq(ADMIN_ID))).thenReturn(new ExclusionDeleteResponse(
                3L, "DELETED", 12, 2, new ReprocessSummary(ReprocessSummary.Status.COMPLETED, 14, 0, 14, 0, 0, 0)
        ));

        performAsAdmin(get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_EXCLUSION_LIST_SUCCESS"));
        performAsAdmin(delete(BASE + "/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_EXCLUSION_DELETE_SUCCESS"))
                .andExpect(jsonPath("$.data.reopenedGaps").value(12))
                .andExpect(jsonPath("$.data.recreatedFromSource").value(2))
                .andExpect(jsonPath("$.data.reprocess.stillFailed").value(14));
        performAsAdmin(delete(BASE + "/0"))
                .andExpect(status().isBadRequest());
    }
}
