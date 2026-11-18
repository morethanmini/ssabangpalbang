package com.ssafy.ssabangpalbang.moderation.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportStatus;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.dto.request.ContentReportCreateRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.ContentReportResponse;
import com.ssafy.ssabangpalbang.moderation.service.ContentReportService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

import java.time.OffsetDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ContentReportController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class ContentReportControllerTest {

    private static final String URI = "/api/v1/content-reports";

    @Autowired MockMvc mockMvc;
    @MockitoBean ContentReportService contentReportService;

    @BeforeEach
    void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new AuthenticatedMember(7L), null)
        );
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 처음_신고는_201_재신고는_200으로_응답한다() throws Exception {
        when(contentReportService.create(eq(7L), any(ContentReportCreateRequest.class)))
                .thenReturn(response(false))
                .thenReturn(response(true));
        String body = "{\"targetType\":\"POST\",\"targetId\":5,\"reason\":\"SPAM\"}";

        mockMvc.perform(post(URI).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("CONTENT_REPORT_CREATE_SUCCESS"))
                .andExpect(jsonPath("$.data.reportId").value(100))
                .andExpect(jsonPath("$.data.status").value("RECEIVED"))
                .andExpect(jsonPath("$.data.duplicate").value(false))
                .andExpect(jsonPath("$.data.createdAt").value("2026-10-26T12:00:00+09:00"));
        mockMvc.perform(post(URI).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("CONTENT_REPORT_ALREADY_RECEIVED"))
                .andExpect(jsonPath("$.data.duplicate").value(true));
    }

    @Test
    void 사유가_없거나_설명이_500자를_넘거나_AI_리포트가_아닌데_문구_위치를_보내면_400이다() throws Exception {
        mockMvc.perform(post(URI).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetType\":\"POST\",\"targetId\":5}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(URI).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetType\":\"POST\",\"targetId\":5,\"reason\":\"SPAM\","
                                + "\"description\":\"" + "가".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(URI).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetType\":\"POST\",\"targetId\":5,\"reason\":\"SPAM\",\"targetPart\":\"SUMMARY\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(contentReportService);
    }

    @Test
    void 다른_회원의_신고_조회는_404다() throws Exception {
        when(contentReportService.get(7L, 100L))
                .thenThrow(new BusinessException(ErrorCode.CONTENT_REPORT_NOT_FOUND));

        mockMvc.perform(get(URI + "/100"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTENT_REPORT_NOT_FOUND"));
    }

    @Test
    void 스터디원_평가_신고_응답과_내_신고_조회에_피신고자와_스냅샷이_없다() throws Exception {
        ContentReportResponse memberReview = new ContentReportResponse(
                101L,
                ContentReportTargetType.MEMBER_REVIEW,
                120L,
                null,
                ContentReportReason.ABUSE,
                ContentReportStatus.RECEIVED,
                OffsetDateTime.parse("2026-11-02T12:00:00+09:00"),
                false
        );
        when(contentReportService.create(eq(7L), any(ContentReportCreateRequest.class)))
                .thenReturn(memberReview);
        when(contentReportService.get(7L, 101L)).thenReturn(memberReview);

        for (RequestBuilder request : new RequestBuilder[]{
                post(URI).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"targetType\":\"MEMBER_REVIEW\",\"targetId\":120,\"reason\":\"ABUSE\"}"),
                get(URI + "/101")
        }) {
            mockMvc.perform(request)
                    .andExpect(jsonPath("$.data.targetType").value("MEMBER_REVIEW"))
                    .andExpect(jsonPath("$.data.targetId").value(120))
                    .andExpect(jsonPath("$.data.targetOwnerId").doesNotExist())
                    .andExpect(jsonPath("$.data.ownerId").doesNotExist())
                    .andExpect(jsonPath("$.data.owner").doesNotExist())
                    .andExpect(jsonPath("$.data.snapshot").doesNotExist())
                    .andExpect(jsonPath("$.data.reviewerId").doesNotExist());
        }
    }

    private ContentReportResponse response(boolean duplicate) {
        return new ContentReportResponse(
                100L,
                ContentReportTargetType.POST,
                5L,
                null,
                ContentReportReason.SPAM,
                ContentReportStatus.RECEIVED,
                OffsetDateTime.parse("2026-10-26T12:00:00+09:00"),
                duplicate
        );
    }
}
