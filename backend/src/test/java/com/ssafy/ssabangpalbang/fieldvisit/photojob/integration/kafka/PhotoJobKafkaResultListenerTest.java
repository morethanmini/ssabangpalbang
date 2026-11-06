package com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoCaptionPolicy;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityVerdict;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobResultHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.OffsetDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class PhotoJobKafkaResultListenerTest {

    private PhotoJobResultHandler handler;
    private PhotoJobKafkaResultListener listener;

    @BeforeEach
    void setUp() {
        handler = mock(PhotoJobResultHandler.class);
        listener = new PhotoJobKafkaResultListener(
                new ObjectMapper().registerModule(new JavaTimeModule()),
                handler
        );
    }

    @Test
    void 완료_결과를_품질_정보와_함께_넘긴다() {
        receive("""
                {"schemaVersion":1,"jobId":"pjob-1","attemptNo":2,"stage":"QUALITY_CHECK",
                 "status":"COMPLETED","completedAt":"2026-10-22T20:00:02+09:00",
                 "quality":{"verdict":"RETAKE_RECOMMENDED","issues":["BLURRY","TOO_DARK"],
                            "captionPolicy":"UNCERTAIN_ONLY","criteriaVersion":"photo-quality-v1"}}
                """);

        verify(handler).handleQualityCompleted(
                eq("pjob-1"),
                eq(2),
                eq(PhotoQualityVerdict.RETAKE_RECOMMENDED),
                eq(List.of("BLURRY", "TOO_DARK")),
                eq(PhotoCaptionPolicy.UNCERTAIN_ONLY),
                eq("photo-quality-v1"),
                any(OffsetDateTime.class)
        );
    }

    @Test
    void 실패_결과를_넘긴다() {
        receive("""
                {"schemaVersion":1,"jobId":"pjob-1","attemptNo":1,"stage":"QUALITY_CHECK",
                 "status":"FAILED","failCode":"INVALID_IMAGE","failReason":"decode",
                 "retryable":false,"failedAt":"2026-10-22T20:00:02+09:00"}
                """);

        verify(handler).handleFailure(
                eq("pjob-1"), eq(1), eq(PhotoJobStage.QUALITY_CHECK),
                eq("INVALID_IMAGE"), eq("decode"), eq(false), any(OffsetDateTime.class)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // 알 수 없는 필드
            """
            {"schemaVersion":1,"jobId":"pjob-1","attemptNo":1,"stage":"QUALITY_CHECK",
             "status":"PROCESSING","startedAt":"2026-10-22T20:00:00+09:00","extra":1}
            """,
            // 지원하지 않는 schemaVersion
            """
            {"schemaVersion":2,"jobId":"pjob-1","attemptNo":1,"stage":"QUALITY_CHECK",
             "status":"PROCESSING","startedAt":"2026-10-22T20:00:00+09:00"}
            """,
            // PROCESSING에 결과가 섞임
            """
            {"schemaVersion":1,"jobId":"pjob-1","attemptNo":1,"stage":"QUALITY_CHECK",
             "status":"PROCESSING","startedAt":"2026-10-22T20:00:00+09:00",
             "failCode":"X"}
            """,
            // OK인데 issues가 있음
            """
            {"schemaVersion":1,"jobId":"pjob-1","attemptNo":1,"stage":"QUALITY_CHECK",
             "status":"COMPLETED","completedAt":"2026-10-22T20:00:02+09:00",
             "quality":{"verdict":"OK","issues":["BLURRY"],"captionPolicy":"NORMAL",
                        "criteriaVersion":"v1"}}
            """,
            // 재촬영 권장인데 issues가 없음
            """
            {"schemaVersion":1,"jobId":"pjob-1","attemptNo":1,"stage":"QUALITY_CHECK",
             "status":"COMPLETED","completedAt":"2026-10-22T20:00:02+09:00",
             "quality":{"verdict":"RETAKE_RECOMMENDED","issues":[],
                        "captionPolicy":"UNCERTAIN_ONLY","criteriaVersion":"v1"}}
            """,
            // issue 코드 형식 위반
            """
            {"schemaVersion":1,"jobId":"pjob-1","attemptNo":1,"stage":"QUALITY_CHECK",
             "status":"COMPLETED","completedAt":"2026-10-22T20:00:02+09:00",
             "quality":{"verdict":"RETAKE_RECOMMENDED","issues":["blurry; drop table"],
                        "captionPolicy":"UNCERTAIN_ONLY","criteriaVersion":"v1"}}
            """,
            // FAILED에 retryable 없음
            """
            {"schemaVersion":1,"jobId":"pjob-1","attemptNo":1,"stage":"QUALITY_CHECK",
             "status":"FAILED","failCode":"X","failReason":"y",
             "failedAt":"2026-10-22T20:00:02+09:00"}
            """,
            "not json"
    })
    void 계약을_어긴_결과는_처리하지_않고_거부한다(String payload) {
        assertThatThrownBy(() -> receive(payload))
                .isInstanceOf(IllegalArgumentException.class);
        verify(handler, never()).markProcessing(anyString(), anyInt(), any(), any());
        verify(handler, never()).handleQualityCompleted(
                anyString(), anyInt(), any(), any(), any(), anyString(), any()
        );
        verify(handler, never()).handleFailure(
                anyString(), anyInt(), any(), anyString(), anyString(), anyBoolean(), any()
        );
    }

    @Test
    void 저장_한도를_넘는_issues는_DLT로_보내도록_거부한다() {
        String issue = "A".repeat(40);
        String issues = String.join(",", java.util.Collections.nCopies(8, "\"" + issue + "\""));

        assertThatThrownBy(() -> receive("""
                {"schemaVersion":1,"jobId":"pjob-1","attemptNo":1,"stage":"QUALITY_CHECK",
                 "status":"COMPLETED","completedAt":"2026-10-22T20:00:02+09:00",
                 "quality":{"verdict":"RETAKE_RECOMMENDED","issues":[%s],
                            "captionPolicy":"UNCERTAIN_ONLY","criteriaVersion":"v1"}}
                """.formatted(issues)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void Kafka_key와_jobId가_다르면_거부한다() {
        assertThatThrownBy(() -> listener.receive(
                """
                {"schemaVersion":1,"jobId":"pjob-1","attemptNo":1,"stage":"QUALITY_CHECK",
                 "status":"PROCESSING","startedAt":"2026-10-22T20:00:00+09:00"}
                """,
                "pjob-other",
                "topic",
                0,
                0L
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void 항목_추천_결과는_빈_목록도_받는다() {
        receive("""
                {"schemaVersion":2,"jobId":"pjob-1","attemptNo":1,"stage":"ITEM_SUGGESTION",
                 "status":"COMPLETED","completedAt":"2026-10-30T20:00:02+09:00",
                 "suggestion":{"state":"SUCCEEDED","suggestions":[],
                               "meta":{"model":"m","promptVersion":"sug-v1"}}}
                """);

        verify(handler).handleSuggestionCompleted(
                eq("pjob-1"), eq(1), any(PhotoJobResultMessage.Suggestion.class), any(OffsetDateTime.class)
        );
    }

    @Test
    void 항목_추천_v3는_목록_항목_코드를_받고_빠진_필드는_null이다() {
        receive("""
                {"schemaVersion":3,"jobId":"pjob-1","attemptNo":1,"stage":"ITEM_SUGGESTION",
                 "status":"COMPLETED","completedAt":"2026-10-30T20:00:02+09:00",
                 "suggestion":{"state":"SUCCEEDED","suggestions":[
                   {"observationId":"obs-1","inChecklist":true,"checklistItemId":501,
                    "observationText":"t","reason":"r","uncertainty":"LOW"},
                   {"observationId":"obs-2","inChecklist":false,"itemCode":"TRN_001",
                    "observationText":"t","reason":"r","uncertainty":"MEDIUM"}],
                   "meta":{"model":"m","promptVersion":"photo-item-suggestion-v3+photo-catalog-suggestion-v1"}}}
                """);

        org.mockito.ArgumentCaptor<PhotoJobResultMessage.Suggestion> captor =
                org.mockito.ArgumentCaptor.forClass(PhotoJobResultMessage.Suggestion.class);
        verify(handler).handleSuggestionCompleted(eq("pjob-1"), eq(1), captor.capture(), any(OffsetDateTime.class));
        org.assertj.core.api.Assertions.assertThat(captor.getValue().suggestions().get(0).itemCode()).isNull();
        org.assertj.core.api.Assertions.assertThat(captor.getValue().suggestions().get(1).checklistItemId()).isNull();
        org.assertj.core.api.Assertions.assertThat(captor.getValue().suggestions().get(1).itemCode())
                .isEqualTo("TRN_001");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // 품질 점검은 v3를 받지 않는다
            """
            {"schemaVersion":3,"jobId":"pjob-1","attemptNo":1,"stage":"QUALITY_CHECK",
             "status":"PROCESSING","startedAt":"2026-10-30T20:00:00+09:00"}
            """,
            // 관찰은 Kafka로 받지 않는다(GPU 워커 내부 API)
            """
            {"schemaVersion":2,"jobId":"pjob-1","attemptNo":1,"stage":"OBSERVATION",
             "status":"COMPLETED","completedAt":"2026-10-30T20:00:02+09:00",
             "observation":{"state":"SUCCEEDED","observations":[],"meta":{"model":"m","promptVersion":"p"}}}
            """,
            // 분석 단계인데 schemaVersion 1
            """
            {"schemaVersion":1,"jobId":"pjob-1","attemptNo":1,"stage":"OBSERVATION",
             "status":"PROCESSING","startedAt":"2026-10-30T20:00:00+09:00"}
            """,
            // 품질 점검인데 schemaVersion 2
            """
            {"schemaVersion":2,"jobId":"pjob-1","attemptNo":1,"stage":"QUALITY_CHECK",
             "status":"PROCESSING","startedAt":"2026-10-30T20:00:00+09:00"}
            """,
            // 관찰 결과 없이 완료
            """
            {"schemaVersion":2,"jobId":"pjob-1","attemptNo":1,"stage":"OBSERVATION",
             "status":"COMPLETED","completedAt":"2026-10-30T20:00:02+09:00"}
            """,
            // 메타데이터 없음
            """
            {"schemaVersion":2,"jobId":"pjob-1","attemptNo":1,"stage":"OBSERVATION",
             "status":"COMPLETED","completedAt":"2026-10-30T20:00:02+09:00",
             "observation":{"state":"SUCCEEDED","observations":[]}}
            """,
            // 숫자 신뢰도 등 정해진 값 밖의 uncertainty
            """
            {"schemaVersion":2,"jobId":"pjob-1","attemptNo":1,"stage":"ITEM_SUGGESTION",
             "status":"COMPLETED","completedAt":"2026-10-30T20:00:02+09:00",
             "suggestion":{"state":"SUCCEEDED","meta":{"model":"m","promptVersion":"p"},
                           "suggestions":[{"observationId":"obs-1","checklistItemId":501,
                                           "observationText":"t","reason":"r","uncertainty":"0.9"}]}}
            """,
            // 다른 단계의 결과 필드
            """
            {"schemaVersion":2,"jobId":"pjob-1","attemptNo":1,"stage":"ITEM_SUGGESTION",
             "status":"COMPLETED","completedAt":"2026-10-30T20:00:02+09:00",
             "observation":{"state":"SUCCEEDED","observations":[],"meta":{"model":"m","promptVersion":"p"}},
             "suggestion":{"state":"SUCCEEDED","suggestions":[],"meta":{"model":"m","promptVersion":"p"}}}
            """,
            // 실패 결과에 분석 내용
            """
            {"schemaVersion":2,"jobId":"pjob-1","attemptNo":1,"stage":"OBSERVATION",
             "status":"FAILED","failCode":"VLM_TIMEOUT","failReason":"t","retryable":true,
             "failedAt":"2026-10-30T20:00:02+09:00",
             "observation":{"state":"SUCCEEDED","observations":[],"meta":{"model":"m","promptVersion":"p"}}}
            """
    })
    void 분석_단계_계약을_어긴_결과는_거부한다(String payload) {
        assertThatThrownBy(() -> receive(payload)).isInstanceOf(IllegalArgumentException.class);
        verify(handler, never()).handleObservationCompleted(anyString(), anyInt(), any(), any());
        verify(handler, never()).handleSuggestionCompleted(anyString(), anyInt(), any(), any());
        verify(handler, never()).markProcessing(anyString(), anyInt(), any(), any());
        verify(handler, never()).handleFailure(anyString(), anyInt(), any(), anyString(), anyString(), anyBoolean(), any());
    }

    private void receive(String payload) {
        listener.receive(payload, "pjob-1", "topic", 0, 0L);
    }
}
