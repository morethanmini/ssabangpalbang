package com.ssafy.ssabangpalbang.fieldvisit.photodraft;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.global.error.GlobalExceptionHandler;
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

import java.time.OffsetDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PhotoDraftController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class PhotoDraftControllerTest {

    private static final String BASE = "/api/v1/studies/{studyId}/field-visit/photo-drafts";
    private static final String KEY = "2f1c8f8e-8a0e-4b8f-9a55-3a8f8f1d2c11";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PhotoDraftService photoDraftService;

    @MockitoBean
    private PhotoDraftApplyService photoDraftApplyService;

    @BeforeEach
    void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new AuthenticatedMember(1L), null)
        );
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void 새_초안은_201이고_같은_키_재전송은_200이다() throws Exception {
        when(photoDraftService.create(eq(7L), eq(1L), any()))
                .thenReturn(new PhotoDraftService.CreateResult(true, draft()))
                .thenReturn(new PhotoDraftService.CreateResult(false, draft()));
        String body = "{\"clientRequestId\":\"" + KEY + "\",\"photoFileId\":901}";

        mockMvc.perform(post(BASE, 7L).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("FIELD_PHOTO_DRAFT_CREATE_SUCCESS"))
                .andExpect(jsonPath("$.data.status").value("READY"))
                .andExpect(jsonPath("$.data.analysis.state").value("NOT_RUN"));
        mockMvc.perform(post(BASE, 7L).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("FIELD_PHOTO_DRAFT_ALREADY_CREATED"));
    }

    @Test
    void 적용은_201이고_재전송은_200이다() throws Exception {
        PhotoDraftApplyResponse applied = new PhotoDraftApplyResponse(31L, "APPLIED", List.of(
                new PhotoDraftApplyResponse.AppliedItem(501L, 11L, 12L, true)
        ));
        when(photoDraftApplyService.apply(eq(7L), eq(1L), eq(31L), any()))
                .thenReturn(new PhotoDraftApplyService.ApplyResult(false, applied))
                .thenReturn(new PhotoDraftApplyService.ApplyResult(true, applied));
        String body = "{\"applyRequestId\":\"" + KEY + "\",\"entries\":[{\"checklistItemId\":501,"
                + "\"observationText\":\"물이 고여 있음\",\"complete\":true}]}";

        mockMvc.perform(post(BASE + "/{draftId}/apply", 7L, 31L).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("FIELD_PHOTO_DRAFT_APPLY_SUCCESS"))
                .andExpect(jsonPath("$.data.records[0].photoRecordId").value(11))
                .andExpect(jsonPath("$.data.records[0].textRecordId").value(12));
        mockMvc.perform(post(BASE + "/{draftId}/apply", 7L, 31L).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("FIELD_PHOTO_DRAFT_APPLY_REPLAYED"));
    }

    @Test
    void 빈_선택이나_빈_관찰문은_400이다() throws Exception {
        mockMvc.perform(post(BASE + "/{draftId}/apply", 7L, 31L).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"applyRequestId\":\"" + KEY + "\",\"entries\":[]}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(BASE + "/{draftId}/apply", 7L, 31L).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"applyRequestId\":\"" + KEY + "\",\"entries\":[{\"checklistItemId\":501,"
                                + "\"observationText\":\" \",\"complete\":true}]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(photoDraftApplyService);
    }

    @Test
    void 이미_적용한_초안에_새_키로_적용하면_409다() throws Exception {
        when(photoDraftApplyService.apply(eq(7L), eq(1L), eq(31L), any()))
                .thenThrow(new BusinessException(ErrorCode.FIELD_PHOTO_DRAFT_ALREADY_APPLIED));

        mockMvc.perform(post(BASE + "/{draftId}/apply", 7L, 31L).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"applyRequestId\":\"" + KEY + "\",\"entries\":[{\"checklistItemId\":501,"
                                + "\"observationText\":\"관찰\",\"complete\":false}]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FIELD_PHOTO_DRAFT_ALREADY_APPLIED"));
    }

    private static PhotoDraftResponse draft() {
        return new PhotoDraftResponse(
                31L, "READY", 901L,
                new PhotoDraftResponse.Analysis("NOT_RUN", null),
                null, List.of(), List.of(),
                OffsetDateTime.parse("2026-10-29T10:00:00+09:00"), null
        );
    }
}
