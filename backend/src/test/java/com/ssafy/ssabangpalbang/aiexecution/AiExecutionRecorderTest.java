package com.ssafy.ssabangpalbang.aiexecution;

import com.ssafy.ssabangpalbang.fieldvisit.service.ChecklistFallbackReason;
import com.ssafy.ssabangpalbang.fieldvisit.service.GeneratedChecklistContent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiExecutionRecorderTest {

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void recordingFailureNeverChangesUserResultAndLogsOnlyCodes(CapturedOutput output) {
        AiExecutionWriter writer = mock(AiExecutionWriter.class);
        when(writer.beginChecklist(eq(1L), eq(2L), eq(3L), eq("attempt"), eq(true), eq(false),
                anyString())).thenThrow(new IllegalStateException("internal secret"));
        AiExecutionRecorder recorder = recorder(writer);
        assertThat(recorder.beginChecklist(1L, 2L, 3L, "attempt", true, false)).isNull();
        doThrow(new IllegalStateException("internal secret"))
                .when(writer).reportProgress(4L, 1, "NORMALIZATION");
        assertThatCode(() -> recorder.reportProgress(4L, 1, "NORMALIZATION"))
                .doesNotThrowAnyException();
        doThrow(new IllegalStateException("internal secret"))
                .when(writer).ensureReportRun(1L, 2L);
        assertThatCode(() -> recorder.reportRequested(1L, 2L)).doesNotThrowAnyException();
        assertThat(output.getOut() + output.getErr())
                .contains("code=CHECKLIST_BEGIN_FAILED type=IllegalStateException",
                        "code=REPORT_PROGRESS_FAILED type=IllegalStateException",
                        "code=REPORT_REQUEST_FAILED type=IllegalStateException")
                .doesNotContain("internal secret");
    }

    @Test
    void everyChecklistRequestGetsItsOwnDeliveryId() {
        AiExecutionWriter writer = mock(AiExecutionWriter.class);
        AiExecutionRecorder recorder = recorder(writer);
        recorder.beginChecklist(1L, 2L, 3L, "attempt", true, false);
        recorder.beginChecklist(1L, 2L, 3L, "attempt", true, false);
        ArgumentCaptor<String> deliveryIds = ArgumentCaptor.forClass(String.class);
        verify(writer, times(2)).beginChecklist(eq(1L), eq(2L), eq(3L), eq("attempt"),
                eq(true), eq(false), deliveryIds.capture());
        assertThat(deliveryIds.getAllValues()).doesNotHaveDuplicates()
                .allSatisfy(id -> assertThat(UUID.fromString(id)).isNotNull());
    }

    private static AiExecutionRecorder recorder(AiExecutionWriter writer) {
        // No transaction is active here, so report records run in their own (mocked) one.
        return new AiExecutionRecorder(writer, new AiExecutionSavepoint(
                mock(DataSource.class), mock(PlatformTransactionManager.class)));
    }

    @Test
    void fallbackTrailRetainsFirstAndFinalReasons() {
        GeneratedChecklistContent content = GeneratedChecklistContent.fallback(
                null, ChecklistFallbackReason.CATALOG_INSUFFICIENT_CANDIDATES,
                true, "HARDCODED", List.of(
                        new GeneratedChecklistContent.FallbackStep(
                                "CATALOG", ChecklistFallbackReason.AI_TIMEOUT),
                        new GeneratedChecklistContent.FallbackStep(
                                "HARDCODED",
                                ChecklistFallbackReason.CATALOG_INSUFFICIENT_CANDIDATES)));
        assertThat(content.aiCalled()).isTrue();
        assertThat(content.fallbackTrail()).extracting(step -> step.reason().name())
                .containsExactly("AI_TIMEOUT", "CATALOG_INSUFFICIENT_CANDIDATES");
        assertThat(content.fallbackReason())
                .isEqualTo(ChecklistFallbackReason.CATALOG_INSUFFICIENT_CANDIDATES);
    }
}
