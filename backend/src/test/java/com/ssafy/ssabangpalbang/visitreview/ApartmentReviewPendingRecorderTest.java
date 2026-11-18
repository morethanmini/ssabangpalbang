package com.ssafy.ssabangpalbang.visitreview;

import com.ssafy.ssabangpalbang.aiexecution.AiExecutionSavepoint;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ApartmentReviewPendingRecorderTest {

    private final ApartmentReviewPendingService service = mock(ApartmentReviewPendingService.class);
    private final AiExecutionSavepoint savepoint = mock(AiExecutionSavepoint.class);
    private final ApartmentReviewPendingRecorder recorder =
            new ApartmentReviewPendingRecorder(service, savepoint);

    private void runInline() {
        doAnswer(invocation -> {
            ((Runnable) invocation.getArgument(0)).run();
            return null;
        }).when(savepoint).run(any());
    }

    @Test
    void 종료_기록은_서비스에_그대로_전달된다() {
        runInline();
        Instant endedAt = Instant.parse("2026-10-26T01:00:00Z");

        recorder.ended(15L, 8L, 41L, 7L, endedAt);

        verify(service).markPending(7L, 15L, 8L, 41L, endedAt);
    }

    @Test
    void 종료_취소는_무효_처리를_호출한다() {
        runInline();

        recorder.reopened(41L, 7L);

        verify(service).voidForReopen(41L, 7L);
    }

    @Test
    void 기록이_실패해도_예외를_밖으로_던지지_않는다() {
        doThrow(new IllegalStateException("db down")).when(savepoint).run(any());

        assertThatCode(() -> recorder.ended(15L, 8L, 41L, 7L, Instant.now())).doesNotThrowAnyException();
        assertThatCode(() -> recorder.reopened(41L, 7L)).doesNotThrowAnyException();
    }

    @Test
    void savepoint_안에서_실행되도록_Runnable을_넘긴다() {
        ArgumentCaptor<Runnable> captor = ArgumentCaptor.forClass(Runnable.class);

        recorder.ended(15L, 8L, 41L, 7L, Instant.now());

        verify(savepoint).run(captor.capture());
    }
}
