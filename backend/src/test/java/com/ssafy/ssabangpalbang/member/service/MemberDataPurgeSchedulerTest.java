package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.media.service.MediaService;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository.FileToErase;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MemberDataPurgeSchedulerTest {

    @Test
    void 파일_하나의_삭제가_실패해도_나머지_파일을_지운다() {
        MemberDataPurgeService purgeService = mock(MemberDataPurgeService.class);
        MediaService mediaService = mock(MediaService.class);
        when(purgeService.findPurgeDueIds(anyInt())).thenReturn(List.of());
        when(purgeService.findFilesToErase(anyInt())).thenReturn(List.of(
                new FileToErase(10L, 1L),
                new FileToErase(11L, 1L)
        ));
        when(mediaService.delete(1L, 10L)).thenThrow(new IllegalStateException("gateway down"));

        new MemberDataPurgeScheduler(purgeService, mediaService).purgeDueMembers();

        verify(mediaService).delete(1L, 10L);
        verify(mediaService).delete(1L, 11L);
    }
}
