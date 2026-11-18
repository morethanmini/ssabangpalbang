package com.ssafy.ssabangpalbang.moderation.controller;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
import com.ssafy.ssabangpalbang.moderation.dto.response.BlockedMemberListResponse;
import com.ssafy.ssabangpalbang.moderation.dto.response.BlockedMemberListResponse.BlockedMember;
import com.ssafy.ssabangpalbang.moderation.service.MemberBlockService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(MemberBlockController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class MemberBlockControllerTest {

    @Autowired MockMvc mockMvc;
    @MockitoBean MemberBlockService memberBlockService;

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
    void 처음_차단과_다시_차단은_응답_코드만_다르다() throws Exception {
        when(memberBlockService.block(7L, 12L)).thenReturn(true).thenReturn(false);

        mockMvc.perform(put("/api/v1/members/12/block"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("MEMBER_BLOCKED"))
                .andExpect(jsonPath("$.data.memberId").value(12))
                .andExpect(jsonPath("$.data.isBlocked").value(true));
        mockMvc.perform(put("/api/v1/members/12/block"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("MEMBER_ALREADY_BLOCKED"))
                .andExpect(jsonPath("$.data.isBlocked").value(true));
    }

    @Test
    void 본인_차단은_400_없는_회원은_404다() throws Exception {
        when(memberBlockService.block(7L, 7L))
                .thenThrow(new BusinessException(ErrorCode.MEMBER_SELF_BLOCK_NOT_ALLOWED));
        when(memberBlockService.block(7L, 99L))
                .thenThrow(new BusinessException(ErrorCode.MEMBER_NOT_FOUND));

        mockMvc.perform(put("/api/v1/members/7/block"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MEMBER_SELF_BLOCK_NOT_ALLOWED"));
        mockMvc.perform(put("/api/v1/members/99/block"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("MEMBER_NOT_FOUND"));
    }

    @Test
    void 해제와_다시_해제는_응답_코드만_다르다() throws Exception {
        when(memberBlockService.unblock(7L, 12L)).thenReturn(true).thenReturn(false);

        mockMvc.perform(delete("/api/v1/members/12/block"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("MEMBER_UNBLOCKED"))
                .andExpect(jsonPath("$.data.isBlocked").value(false));
        mockMvc.perform(delete("/api/v1/members/12/block"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("MEMBER_ALREADY_UNBLOCKED"));
    }

    @Test
    void 내_차단_목록을_조회한다() throws Exception {
        when(memberBlockService.getBlocks(7L, 30L, 20)).thenReturn(new BlockedMemberListResponse(
                List.of(new BlockedMember(
                        12L, "옥수탐방러", null, "PALBANG_RABBIT",
                        OffsetDateTime.parse("2026-10-26T12:00:00+09:00")
                )),
                25L,
                true
        ));

        mockMvc.perform(get("/api/v1/members/me/blocks").param("cursor", "30"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("MEMBER_BLOCK_LIST_SUCCESS"))
                .andExpect(jsonPath("$.data.content[0].memberId").value(12))
                .andExpect(jsonPath("$.data.content[0].nickname").value("옥수탐방러"))
                .andExpect(jsonPath("$.data.content[0].blockedAt").value("2026-10-26T12:00:00+09:00"))
                .andExpect(jsonPath("$.data.nextCursor").value(25))
                .andExpect(jsonPath("$.data.hasNext").value(true));
    }

    @Test
    void 회원_ID_커서_개수가_올바르지_않으면_400이다() throws Exception {
        mockMvc.perform(put("/api/v1/members/0/block")).andExpect(status().isBadRequest());
        mockMvc.perform(put("/api/v1/members/abc/block")).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/members/me/blocks").param("cursor", "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/members/me/blocks").param("size", "0"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/members/me/blocks").param("size", "101"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(memberBlockService);
    }
}
