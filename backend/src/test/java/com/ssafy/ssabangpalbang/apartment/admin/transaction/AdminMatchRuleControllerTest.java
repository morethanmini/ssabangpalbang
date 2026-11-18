package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentWebMvcTestSupport;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.MatchRuleRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleApplyResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleBlockReason;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleDeletePreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRuleDeleteResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.MatchRulePreviewResponse;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S15P31F104-207 수동 매칭 규칙 API 웹 계층: 요청 검증(400), 서비스 오류 → HTTP(404·409), 생성 201·기존 200, 관리자 계정
 * id 전달(BE-071 세션), 응답 형식. 서비스는 mock이다.
 */
@WebMvcTest(AdminMatchRuleController.class)
@Import({
        AuthSecurityConfiguration.class,
        GlobalExceptionHandler.class,
        AdminSecurityConfiguration.class
})
class AdminMatchRuleControllerTest extends AdminApartmentWebMvcTestSupport {

    private static final String BASE = "/api/v1/admin/apartment/match-rules";
    private static final String BODY = "{\"aptSeq\": \"11680-4220\", \"aptDong\": \"101\", \"apartmentId\": 3382}";

    @MockitoBean
    private AdminMatchRuleService matchRuleService;

    @Test
    void 미리보기는_적용_가능_여부와_분할_경고를_돌려준다() throws Exception {
        when(matchRuleService.preview(any(MatchRuleRequest.class))).thenReturn(new MatchRulePreviewResponse(
                7, 5, 0, true, null, true, List.of(3382L, 3383L), null, false
        ));

        performAsAdmin(post(BASE + "/preview").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_MATCH_RULE_PREVIEW_SUCCESS"))
                .andExpect(jsonPath("$.data.pendingGapsCovered").value(7))
                .andExpect(jsonPath("$.data.pendingGapsNotCovered").value(5))
                .andExpect(jsonPath("$.data.existingTransactionsAffected").value(0))
                .andExpect(jsonPath("$.data.representable").value(true))
                .andExpect(jsonPath("$.data.blockReason").doesNotExist())
                .andExpect(jsonPath("$.data.splitComplexWarning").value(true))
                .andExpect(jsonPath("$.data.candidateApartmentIds[1]").value(3383));
    }

    @Test
    void 적용_불가_미리보기는_blockReason을_담는다() throws Exception {
        when(matchRuleService.preview(any(MatchRuleRequest.class))).thenReturn(new MatchRulePreviewResponse(
                12, 0, 5, false, MatchRuleBlockReason.EXISTING_TRANSACTIONS_AFFECTED, false, List.of(9L), null, false
        ));

        performAsAdmin(post(BASE + "/preview").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.representable").value(false))
                .andExpect(jsonPath("$.data.blockReason").value("EXISTING_TRANSACTIONS_AFFECTED"));
    }

    @Test
    void 새_규칙이면_201이고_관리자_계정_id를_작성자로_넘긴다() throws Exception {
        when(matchRuleService.apply(any(MatchRuleRequest.class), eq(ADMIN_ID))).thenReturn(new MatchRuleApplyResponse(
                17L, true, new ReprocessSummary(ReprocessSummary.Status.COMPLETED, 7, 7, 0, 0, 0, 0)
        ));

        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("ADMIN_MATCH_RULE_CREATE_SUCCESS"))
                .andExpect(jsonPath("$.data.ruleId").value(17))
                .andExpect(jsonPath("$.data.created").value(true))
                .andExpect(jsonPath("$.data.reprocess.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.reprocess.resolved").value(7));

        verify(matchRuleService).apply(eq(new MatchRuleRequest("11680-4220", "101", 3382L)), eq(ADMIN_ID));
        verifyNoInteractions(jwtTokenProvider);
    }

    @Test
    void 같은_규칙이_이미_있으면_200이다() throws Exception {
        when(matchRuleService.apply(any(MatchRuleRequest.class), eq(ADMIN_ID))).thenReturn(new MatchRuleApplyResponse(
                17L, false, ReprocessSummary.notRun()
        ));

        performAsAdmin(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_MATCH_RULE_ALREADY_EXISTS"))
                .andExpect(jsonPath("$.data.created").value(false));
    }

    @Test
    void 서비스의_409_404를_그대로_돌려준다() throws Exception {
        when(matchRuleService.apply(any(MatchRuleRequest.class), eq(ADMIN_ID)))
                .thenThrow(new BusinessException(ErrorCode.MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED, Map.of(
                        "blockReason", "EXISTING_TRANSACTIONS_AFFECTED", "existingTransactionsAffected", 5
                )));
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MATCH_RULE_EXISTING_TRANSACTIONS_AFFECTED"))
                .andExpect(jsonPath("$.data.existingTransactionsAffected").value(5));

        when(matchRuleService.preview(any(MatchRuleRequest.class)))
                .thenThrow(new BusinessException(ErrorCode.APARTMENT_NOT_FOUND, Map.of("apartmentId", 3382L)));
        performAsAdmin(post(BASE + "/preview").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("APARTMENT_NOT_FOUND"));
    }

    @Test
    void 본문_형식이_틀리면_서비스를_부르지_않고_400이다() throws Exception {
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"aptDong\": \"101\", \"apartmentId\": 3382}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.data.field").value("aptSeq"));
        performAsAdmin(post(BASE + "/preview").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"aptSeq\": \"123456789012345678901\", \"apartmentId\": 3382}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("aptSeq"));
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"aptSeq\": \"11680-4220\", \"apartmentId\": 0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.field").value("apartmentId"));
        performAsAdmin(post(BASE + "/0/delete-preview"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(matchRuleService);
    }

    @Test
    void 목록_삭제_미리보기_삭제_응답_형식() throws Exception {
        when(matchRuleService.getRules("11680-4220", true)).thenReturn(List.of());
        when(matchRuleService.previewDelete(17L)).thenReturn(new MatchRuleDeletePreviewResponse(17L, false, 12));
        when(matchRuleService.delete(eq(17L), eq(ADMIN_ID))).thenReturn(new MatchRuleDeleteResponse(17L, "DELETED", 12));

        performAsAdmin(get(BASE).param("aptSeq", "11680-4220").param("includeDeleted", "true"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_MATCH_RULE_LIST_SUCCESS"))
                .andExpect(jsonPath("$.data").isArray());
        performAsAdmin(post(BASE + "/17/delete-preview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.attachedTransactions").value(12));
        performAsAdmin(delete(BASE + "/17"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_MATCH_RULE_DELETE_SUCCESS"))
                .andExpect(jsonPath("$.data.status").value("DELETED"))
                .andExpect(jsonPath("$.data.detachedTransactions").value(12));
    }

    @Test
    void 적재_실행_중이면_409다() throws Exception {
        when(matchRuleService.delete(eq(17L), eq(ADMIN_ID)))
                .thenThrow(new BusinessException(ErrorCode.ADMIN_TRANSACTION_INGEST_RUNNING));

        performAsAdmin(delete(BASE + "/17"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ADMIN_TRANSACTION_INGEST_RUNNING"));
    }
}
