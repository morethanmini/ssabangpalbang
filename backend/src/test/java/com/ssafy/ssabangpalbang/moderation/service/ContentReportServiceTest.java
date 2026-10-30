package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportReason;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportStatus;
import com.ssafy.ssabangpalbang.moderation.domain.ContentReportTargetType;
import com.ssafy.ssabangpalbang.moderation.dto.request.ContentReportCreateRequest;
import com.ssafy.ssabangpalbang.moderation.dto.response.ContentReportResponse;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportRepository;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportRepository.NewReport;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportRepository.Row;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportTargetReader;
import com.ssafy.ssabangpalbang.moderation.repository.ContentReportTargetReader.Target;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ContentReportServiceTest {

    private static final Long REPORTER = 7L;
    private static final ContentReportCreateRequest REQUEST = new ContentReportCreateRequest(
            ContentReportTargetType.COMMENT, 30L, null, ContentReportReason.ABUSE, "   "
    );

    @Mock ContentReportRepository repository;
    @Mock ContentReportTargetReader targetReader;
    @Mock ContentReportRateLimiter rateLimiter;
    @InjectMocks ContentReportService service;

    @Test
    void 처음_신고하면_피신고자와_스냅샷을_저장하고_빈_설명은_null로_둔다() {
        when(rateLimiter.tryAcquire(REPORTER)).thenReturn(true);
        when(targetReader.read(ContentReportTargetType.COMMENT, 30L, "", REPORTER))
                .thenReturn(Optional.of(new Target(9L, "댓글 내용")));
        when(repository.insertIfAbsent(any())).thenReturn(Optional.of(100L));
        when(repository.findById(100L)).thenReturn(Optional.of(row()));

        ContentReportResponse response = service.create(REPORTER, REQUEST);

        ArgumentCaptor<NewReport> saved = ArgumentCaptor.forClass(NewReport.class);
        verify(repository).insertIfAbsent(saved.capture());
        assertThat(saved.getValue().ownerId()).isEqualTo(9L);
        assertThat(saved.getValue().snapshot()).isEqualTo("댓글 내용");
        assertThat(saved.getValue().description()).isNull();
        assertThat(response.duplicate()).isFalse();
        assertThat(response.reportId()).isEqualTo(100L);
    }

    @Test
    void 이미_신고한_대상이면_기존_신고를_갱신해_중복으로_돌려준다() {
        when(rateLimiter.tryAcquire(REPORTER)).thenReturn(true);
        when(targetReader.read(ContentReportTargetType.COMMENT, 30L, "", REPORTER))
                .thenReturn(Optional.of(new Target(9L, "댓글 내용")));
        when(repository.insertIfAbsent(any())).thenReturn(Optional.empty());
        when(repository.refreshIfReceived(REPORTER, ContentReportTargetType.COMMENT, 30L, "",
                ContentReportReason.ABUSE, null)).thenReturn(row());

        assertThat(service.create(REPORTER, REQUEST).duplicate()).isTrue();
    }

    @Test
    void 횟수를_넘기면_대상을_읽지_않고_429로_막는다() {
        when(rateLimiter.tryAcquire(REPORTER)).thenReturn(false);

        assertThatThrownBy(() -> service.create(REPORTER, REQUEST))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOO_MANY_REQUESTS);
        verify(targetReader, never()).read(any(), any(), any(), any());
    }

    @Test
    void 볼_수_없는_대상과_본인_콘텐츠는_저장하지_않는다() {
        when(rateLimiter.tryAcquire(REPORTER)).thenReturn(true);
        when(targetReader.read(ContentReportTargetType.COMMENT, 30L, "", REPORTER))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new Target(REPORTER, "내 댓글")));

        assertThatThrownBy(() -> service.create(REPORTER, REQUEST))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONTENT_REPORT_TARGET_NOT_FOUND);
        assertThatThrownBy(() -> service.create(REPORTER, REQUEST))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.CONTENT_REPORT_SELF_TARGET);
        verify(repository, never()).insertIfAbsent(any());
    }

    private Row row() {
        return new Row(100L, ContentReportTargetType.COMMENT, 30L, null, ContentReportReason.ABUSE,
                ContentReportStatus.RECEIVED, Instant.parse("2026-10-26T03:00:00Z"));
    }
}
