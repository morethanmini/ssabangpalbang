package com.ssafy.ssabangpalbang.apartment.admin.relink;

import com.ssafy.ssabangpalbang.admin.config.AdminSecurityConfiguration;
import com.ssafy.ssabangpalbang.apartment.admin.AdminApartmentWebMvcTestSupport;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.request.RelinkRequest;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkCounts;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkItemResponse;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkPreviewResponse;
import com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response.RelinkResultResponse;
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
 * S15P31F104-226 재연결 API 웹 계층: 요청 검증(400), 미리보기 응답 형식, 실행 결과 상태별 응답 코드(SUCCEEDED·PARTIAL·FAILED는 모두
 * 200), 서비스 409·404 매핑, 관리자 계정 id 전달(BE-071 세션), 이력·항목 조회.
 */
@WebMvcTest(TransactionRelinkController.class)
@Import({
        AuthSecurityConfiguration.class,
        GlobalExceptionHandler.class,
        AdminSecurityConfiguration.class
})
class TransactionRelinkControllerTest extends AdminApartmentWebMvcTestSupport {

    private static final String BASE = "/api/v1/admin/apartment/relinks";
    private static final String BODY = """
            {"aptSeq": "11680-4220", "aptDong": "",
             "target": {"type": "RULE_APPLY", "apartmentId": 3382}, "reason": "개포자이르네 수동 연결"}
            """;
    private static final RelinkCounts COUNTS = new RelinkCounts(100, 100, 0, 0, 0, 0,
            new RelinkCounts.Recovery(3, 3, 0, 0, 0, 0), List.of(new RelinkCounts.RecoveredTo(3382L, 2)));

    @MockitoBean
    private TransactionRelinkEngine relinkEngine;

    @MockitoBean
    private TransactionRelinkHistoryService historyService;

    @Test
    void 미리보기는_변경_전후_건수와_결손_복구_원문_없음_수를_돌려준다() throws Exception {
        when(relinkEngine.preview(any(RelinkRequest.class))).thenReturn(new RelinkPreviewResponse(
                "RULE_APPLY", "11680-4220", "", null, null, 105,
                List.of(new RelinkPreviewResponse.Change(11L, 3382L, 100)),
                0, 2, Map.of("REVIEW_REQUIRED", 2), 3, 3, 0, null, false
        ));

        performAsAdmin(post(BASE + "/preview").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_RELINK_PREVIEW_SUCCESS"))
                .andExpect(jsonPath("$.data.changes[0].fromApartmentId").value(11))
                .andExpect(jsonPath("$.data.changes[0].toApartmentId").value(3382))
                .andExpect(jsonPath("$.data.changes[0].count").value(100))
                .andExpect(jsonPath("$.data.detachCount").value(2))
                .andExpect(jsonPath("$.data.detachReasons.REVIEW_REQUIRED").value(2))
                .andExpect(jsonPath("$.data.pendingRecoverable").value(3))
                .andExpect(jsonPath("$.data.skippedNoSource").value(3))
                .andExpect(jsonPath("$.data.ruleDetachCount").value(0));
    }

    @Test
    void 실행_성공은_200_ADMIN_RELINK_SUCCESS이고_관리자_계정_id를_요청자로_넘긴다() throws Exception {
        when(relinkEngine.execute(any(RelinkRequest.class), eq(ADMIN_ID)))
                .thenReturn(new RelinkResultResponse(12L, "RULE_APPLY", "SUCCEEDED", COUNTS, 17L));

        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_RELINK_SUCCESS"))
                .andExpect(jsonPath("$.data.historyId").value(12))
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.counts.relinked").value(100))
                .andExpect(jsonPath("$.data.counts.recovery.resolved").value(3))
                .andExpect(jsonPath("$.data.counts.recoveredTo[0].apartmentId").value(3382))
                .andExpect(jsonPath("$.data.counts.recoveredTo[0].count").value(2))
                .andExpect(jsonPath("$.data.ruleId").value(17));

        verify(relinkEngine).execute(eq(new RelinkRequest(
                "11680-4220", "", null, null, new RelinkRequest.Target("RULE_APPLY", 3382L, null),
                "개포자이르네 수동 연결"
        )), eq(ADMIN_ID));
        verifyNoInteractions(jwtTokenProvider);
    }

    @Test
    void 부분_실패와_실패는_200이지만_응답_코드로_성공이_아님을_알린다() throws Exception {
        when(relinkEngine.execute(any(RelinkRequest.class), eq(ADMIN_ID)))
                .thenReturn(new RelinkResultResponse(12L, "RULE_APPLY", "PARTIAL", COUNTS, 17L));
        when(relinkEngine.retry(12L, ADMIN_ID))
                .thenReturn(new RelinkResultResponse(12L, "RULE_APPLY", "FAILED", RelinkCounts.EMPTY, null));

        performAsAdmin(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_RELINK_PARTIAL"))
                .andExpect(jsonPath("$.data.status").value("PARTIAL"));
        performAsAdmin(post(BASE + "/12/retry"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_RELINK_FAILED"))
                .andExpect(jsonPath("$.data.status").value("FAILED"));
    }

    @Test
    void 서비스의_409_404를_그대로_돌려준다() throws Exception {
        when(relinkEngine.execute(any(RelinkRequest.class), eq(ADMIN_ID)))
                .thenThrow(new BusinessException(ErrorCode.RELINK_INGEST_RUNNING));
        when(relinkEngine.retry(13L, ADMIN_ID))
                .thenThrow(new BusinessException(ErrorCode.RELINK_HISTORY_NOT_RETRYABLE, Map.of("historyId", 13L)));
        when(relinkEngine.retry(14L, ADMIN_ID))
                .thenThrow(new BusinessException(ErrorCode.RELINK_HISTORY_NOT_FOUND, Map.of("historyId", 14L)));
        when(relinkEngine.retry(15L, ADMIN_ID))
                .thenThrow(new BusinessException(ErrorCode.RELINK_TARGET_INVALID, Map.of(
                        "historyId", 15L, "cause", "RULE_DELETED", "reason", "이 재연결이 만든 수동 규칙이 지워졌습니다."
                )));
        when(relinkEngine.preview(any(RelinkRequest.class)))
                .thenThrow(new BusinessException(ErrorCode.RELINK_SCOPE_INVALID, Map.of(
                        "field", "target.ruleId", "reason", "규칙의 aptSeq·동이 범위와 다릅니다."
                )));

        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RELINK_INGEST_RUNNING"));
        performAsAdmin(post(BASE + "/13/retry"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RELINK_HISTORY_NOT_RETRYABLE"));
        performAsAdmin(post(BASE + "/14/retry"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RELINK_HISTORY_NOT_FOUND"));
        performAsAdmin(post(BASE + "/15/retry"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RELINK_TARGET_INVALID"))
                .andExpect(jsonPath("$.data.cause").value("RULE_DELETED"));
        performAsAdmin(post(BASE + "/preview").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("RELINK_SCOPE_INVALID"))
                .andExpect(jsonPath("$.data.field").value("target.ruleId"));
    }

    @Test
    void 본문_형식이_틀리면_엔진을_부르지_않고_400이다() throws Exception {
        // aptSeq 없음
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content("""
                        {"target": {"type": "REMATCH"}, "reason": "재판정"}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
        // 사유 없음
        performAsAdmin(post(BASE + "/preview").contentType(MediaType.APPLICATION_JSON).content("""
                        {"aptSeq": "11680-4220", "target": {"type": "REMATCH"}}
                        """))
                .andExpect(status().isBadRequest());
        // 목표 없음
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content("""
                        {"aptSeq": "11680-4220", "reason": "재판정"}
                        """))
                .andExpect(status().isBadRequest());
        // 기간 형식
        performAsAdmin(post(BASE).contentType(MediaType.APPLICATION_JSON).content("""
                        {"aptSeq": "11680-4220", "fromYm": "2024-01", "target": {"type": "REMATCH"}, "reason": "재판정"}
                        """))
                .andExpect(status().isBadRequest());
        // 전환 사유 없음, 이력 id 0
        performAsAdmin(post(BASE + "/name-partial-conversion").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        performAsAdmin(post(BASE + "/0/retry"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(relinkEngine);
    }

    @Test
    void 부분일치_전환_미리보기와_실행() throws Exception {
        when(relinkEngine.previewNamePartialConversion()).thenReturn(new RelinkPreviewResponse(
                "NAME_PARTIAL_CONVERSION", null, null, null, null, 20, List.of(), 0, 20,
                Map.of("REVIEW_REQUIRED", 20), 0, 0, 0, null, false
        ));
        when(relinkEngine.executeNamePartialConversion("match-v2 배포 전환", ADMIN_ID)).thenReturn(new RelinkResultResponse(
                31L, "NAME_PARTIAL_CONVERSION", "SUCCEEDED", new RelinkCounts(20, 0, 0, 20, 0, 0, null, null), null
        ));

        performAsAdmin(post(BASE + "/name-partial-conversion/preview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.operation").value("NAME_PARTIAL_CONVERSION"))
                .andExpect(jsonPath("$.data.detachCount").value(20));
        performAsAdmin(post(BASE + "/name-partial-conversion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"match-v2 배포 전환\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_RELINK_SUCCESS"))
                .andExpect(jsonPath("$.data.counts.detached").value(20));
    }

    @Test
    void 이력과_항목을_조회한다() throws Exception {
        when(historyService.getHistories("11680-4220", "PARTIAL", null, null))
                .thenReturn(new PageResponse<>(List.of(), 0, 0, 20, 0));
        when(historyService.getItems(12L, 1, 50)).thenReturn(new PageResponse<>(List.of(new RelinkItemResponse(
                5L, 901L, "11680-4220|2024-03-02|84.96|7|", 11L, 3382L, "NAME_PARTIAL", "MANUAL_RULE", "RELINKED", null,
                null
        )), 51, 1, 50, 2));

        performAsAdmin(get(BASE).param("aptSeq", "11680-4220").param("status", "PARTIAL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_RELINK_HISTORIES_SUCCESS"))
                .andExpect(jsonPath("$.data.totalElements").value(0));
        performAsAdmin(get(BASE + "/12/items").param("page", "1").param("size", "50"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("ADMIN_RELINK_ITEMS_SUCCESS"))
                .andExpect(jsonPath("$.data.content[0].result").value("RELINKED"))
                .andExpect(jsonPath("$.data.content[0].beforeApartmentId").value(11))
                .andExpect(jsonPath("$.data.content[0].afterApartmentId").value(3382));
    }
}
