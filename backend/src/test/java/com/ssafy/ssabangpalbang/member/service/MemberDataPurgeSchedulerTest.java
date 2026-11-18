package com.ssafy.ssabangpalbang.member.service;

import com.ssafy.ssabangpalbang.media.service.MediaService;
import com.ssafy.ssabangpalbang.member.repository.MemberDataPurgeRepository.FileToErase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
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

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void 파기와_파일_삭제가_실패해도_ID와_예외_클래스만_로그에_남긴다(CapturedOutput output) {
        MemberDataPurgeService purgeService = mock(MemberDataPurgeService.class);
        MediaService mediaService = mock(MediaService.class);
        // 가짜 값이다. 실제 개인정보가 아니다.
        String rowDetail = "Failing row contains (7, purge-row@example.test, 떠나는닉네임)";
        when(purgeService.findPurgeDueIds(anyInt())).thenReturn(List.of(5L));
        when(purgeService.purge(5L)).thenThrow(new DataIntegrityViolationException(
                "could not execute statement; " + rowDetail,
                new SQLException("Detail: " + rowDetail, "23514")
        ));
        when(purgeService.findFilesToErase(anyInt())).thenReturn(List.of(new FileToErase(10L, 1L)));
        when(mediaService.delete(1L, 10L))
                .thenThrow(new IllegalStateException("gateway down s3-key=uploads/secret-object"));

        new MemberDataPurgeScheduler(purgeService, mediaService).purgeDueMembers();

        assertThat(output.getOut() + output.getErr())
                .contains("withdrawalId=5")
                .contains("DataIntegrityViolationException")
                .contains("sqlState=23514")
                .contains("fileId=10")
                .contains("IllegalStateException")
                .doesNotContain("purge-row@example.test")
                .doesNotContain("떠나는닉네임")
                .doesNotContain("uploads/secret-object");
    }
}
