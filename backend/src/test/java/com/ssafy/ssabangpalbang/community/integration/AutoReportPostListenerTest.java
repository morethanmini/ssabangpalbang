package com.ssafy.ssabangpalbang.community.integration;

import com.ssafy.ssabangpalbang.community.domain.BoardType;
import com.ssafy.ssabangpalbang.community.domain.Post;
import com.ssafy.ssabangpalbang.community.repository.AutoReportPostRepository;
import com.ssafy.ssabangpalbang.community.repository.PostRepository;
import com.ssafy.ssabangpalbang.report.integration.ReportCompletedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AutoReportPostListenerTest {

    private static final long REPORT_ID = 48L;

    @Mock
    private PostRepository postRepository;
    @Mock
    private AutoReportPostRepository autoReportPostRepository;

    @Test
    void 완료_리포트로_시스템_정보글을_작성한다() {
        AutoReportPostListener listener = listener();
        when(autoReportPostRepository.findCompletedReportSource(REPORT_ID))
                .thenReturn(Optional.of(source()));

        listener.createBeforeCommit(new ReportCompletedEvent(REPORT_ID, 7L, false));

        ArgumentCaptor<Post> postCaptor = ArgumentCaptor.forClass(Post.class);
        verify(postRepository).flush();
        verify(autoReportPostRepository).insertIfAbsent(postCaptor.capture());
        Post post = postCaptor.getValue();
        assertThat(post.getBoardType()).isEqualTo(BoardType.INFORMATION);
        assertThat(post.isAutoReport()).isTrue();
        assertThat(post.getAuthorId()).isNull();
        assertThat(post.getReportId()).isEqualTo(REPORT_ID);
        assertThat(post.getApartmentId()).isEqualTo(15L);
        assertThat(post.getTitle()).isEqualTo("옥수 임장 리포트");
        assertThat(post.getContent()).isEqualTo("""
                아파트: 래미안 옥수 리버젠
                임장일: 2026-08-02
                요약: 교통 접근성이 좋고 보행 환경을 함께 확인했습니다.

                리포트 상세: /api/v1/reports/48""");
    }

    @Test
    void AI_없이_만든_리포트는_고정_요약을_게시글에_넣지_않는다() {
        AutoReportPostListener listener = listener();
        when(autoReportPostRepository.findCompletedReportSource(REPORT_ID))
                .thenReturn(Optional.of(source(
                        "현장 기록에서 분석 가능한 의견이 부족하여 스터디원 의견을 충분히 분석하지 못했습니다. "
                                + "체크리스트 통계만 반영했으며, 구체적인 의견이 포함된 추가 TEXT·STT 기록이 필요합니다.",
                        "STATIC")));

        listener.createBeforeCommit(new ReportCompletedEvent(REPORT_ID, 7L, false));

        ArgumentCaptor<Post> postCaptor = ArgumentCaptor.forClass(Post.class);
        verify(autoReportPostRepository).insertIfAbsent(postCaptor.capture());
        assertThat(postCaptor.getValue().getContent()).isEqualTo("""
                아파트: 래미안 옥수 리버젠
                임장일: 2026-08-02

                리포트 상세: /api/v1/reports/48""");
    }

    @Test
    void 공개_텍스트가_보류된_리포트는_자동_게시물을_만들지_않는다() {
        AutoReportPostListener listener = listener();

        listener.createBeforeCommit(
                new ReportCompletedEvent(REPORT_ID, 7L, true)
        );

        verifyNoInteractions(postRepository, autoReportPostRepository);
    }

    @Test
    void 원본을_구성할_수_없으면_예외를_전파해_완료_트랜잭션을_롤백한다() {
        AutoReportPostListener listener = listener();
        when(autoReportPostRepository.findCompletedReportSource(REPORT_ID))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> listener.createBeforeCommit(
                new ReportCompletedEvent(REPORT_ID, 7L, false)
        )).isInstanceOf(IllegalStateException.class);

        verify(postRepository).flush();
    }

    private AutoReportPostListener listener() {
        return new AutoReportPostListener(
                postRepository,
                autoReportPostRepository
        );
    }

    private AutoReportPostRepository.CompletedReportSource source() {
        return source("교통 접근성이 좋고 보행 환경을 함께 확인했습니다.", "LLM");
    }

    private AutoReportPostRepository.CompletedReportSource source(String summary, String generationMode) {
        return new AutoReportPostRepository.CompletedReportSource(
                REPORT_ID,
                15L,
                "래미안 옥수 리버젠",
                Instant.parse("2026-08-02T03:30:00Z"),
                "옥수 임장 리포트",
                summary,
                generationMode
        );
    }
}
