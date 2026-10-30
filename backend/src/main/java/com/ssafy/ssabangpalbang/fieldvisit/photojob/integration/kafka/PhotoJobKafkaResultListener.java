package com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoQualityVerdict;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJob;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobResultHandler;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 사진 작업 결과를 받는다. 계약 위반 메시지는 IllegalArgumentException으로
 * 재시도 없이 결과 DLT로 보낸다({@link PhotoJobKafkaConfiguration}).
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "ssabangpalbang.fieldvisit.photo-job",
        name = "enabled",
        havingValue = "true"
)
public class PhotoJobKafkaResultListener {

    private static final Logger log =
            LoggerFactory.getLogger(PhotoJobKafkaResultListener.class);
    private static final int MAX_JOB_ID_LENGTH = 50;
    private static final int MAX_CRITERIA_VERSION_LENGTH = 50;
    private static final int MAX_ISSUES = 8;
    private static final Pattern ISSUE_CODE = Pattern.compile("[A-Z][A-Z_]{0,39}");
    private static final int MAX_OBSERVATIONS = 20;
    private static final int MAX_SUGGESTIONS = 50;
    private static final int MAX_OBSERVATION_ID_LENGTH = 50;
    private static final int MAX_OBSERVATION_LENGTH = 1000;
    private static final int MAX_SUGGESTION_TEXT_LENGTH = 2000;
    private static final int MAX_REASON_LENGTH = 500;
    private static final Set<String> UNCERTAINTIES = Set.of("LOW", "MEDIUM", "HIGH");

    private final ObjectMapper objectMapper;
    private final PhotoJobResultHandler resultHandler;

    @KafkaListener(
            topics = "${ssabangpalbang.fieldvisit.photo-job.result-topic}",
            groupId = "${ssabangpalbang.fieldvisit.photo-job.consumer-group}",
            containerFactory = PhotoJobKafkaConfiguration.LISTENER_CONTAINER_FACTORY
    )
    public void receive(
            @Payload String payload,
            @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Header(KafkaHeaders.RECEIVED_TOPIC) String topic,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset
    ) {
        PhotoJobResultMessage message = deserialize(payload);
        validateCommon(key, message);

        PhotoJobResultHandler.Outcome outcome = switch (message.status()) {
            case PROCESSING -> handleProcessing(message);
            case COMPLETED -> handleCompleted(message);
            case FAILED -> handleFailed(message);
        };

        log.info(
                "사진 작업 결과를 수신했습니다. jobId={}, attemptNo={}, status={}, "
                        + "outcome={}, topic={}, partition={}, offset={}",
                message.jobId(),
                message.attemptNo(),
                message.status(),
                outcome,
                topic,
                partition,
                offset
        );
    }

    private PhotoJobResultHandler.Outcome handleProcessing(
            PhotoJobResultMessage message
    ) {
        require(message.startedAt() != null, "startedAt");
        require(message.completedAt() == null, "completedAt");
        require(message.quality() == null, "quality");
        requireNoAnalysis(message);
        requireNoFailure(message);
        return resultHandler.markProcessing(
                message.jobId(),
                message.attemptNo(),
                message.stage(),
                message.startedAt()
        );
    }

    private PhotoJobResultHandler.Outcome handleCompleted(
            PhotoJobResultMessage message
    ) {
        require(message.startedAt() == null, "startedAt");
        require(message.completedAt() != null, "completedAt");
        requireNoFailure(message);
        return switch (message.stage()) {
            case QUALITY_CHECK -> handleQualityCompleted(message);
            case OBSERVATION -> handleObservationCompleted(message);
            case ITEM_SUGGESTION -> handleSuggestionCompleted(message);
        };
    }

    private PhotoJobResultHandler.Outcome handleObservationCompleted(PhotoJobResultMessage message) {
        require(message.quality() == null, "quality");
        require(message.suggestion() == null, "suggestion");
        PhotoJobResultMessage.Observation observation = message.observation();
        require(observation != null, "observation");
        require(observation.state() != null, "observation.state");
        requireMeta(observation.meta(), "observation.meta");
        require(observation.observations() != null
                && observation.observations().size() <= MAX_OBSERVATIONS, "observation.observations");
        for (PhotoJobResultMessage.ObservationItem item : observation.observations()) {
            require(item != null, "observation.observations");
            requireText(item.observationId(), "observation.observationId", MAX_OBSERVATION_ID_LENGTH);
            requireText(item.text(), "observation.text", MAX_OBSERVATION_LENGTH);
        }
        return resultHandler.handleObservationCompleted(
                message.jobId(), message.attemptNo(), observation, message.completedAt()
        );
    }

    private PhotoJobResultHandler.Outcome handleSuggestionCompleted(PhotoJobResultMessage message) {
        require(message.quality() == null, "quality");
        require(message.observation() == null, "observation");
        PhotoJobResultMessage.Suggestion suggestion = message.suggestion();
        require(suggestion != null, "suggestion");
        require(suggestion.state() != null, "suggestion.state");
        requireMeta(suggestion.meta(), "suggestion.meta");
        require(suggestion.suggestions() != null
                && suggestion.suggestions().size() <= MAX_SUGGESTIONS, "suggestion.suggestions");
        for (PhotoJobResultMessage.SuggestionItem item : suggestion.suggestions()) {
            require(item != null, "suggestion.suggestions");
            requireText(item.observationId(), "suggestion.observationId", MAX_OBSERVATION_ID_LENGTH);
            require(item.checklistItemId() != null && item.checklistItemId() >= 1, "suggestion.checklistItemId");
            requireText(item.observationText(), "suggestion.observationText", MAX_SUGGESTION_TEXT_LENGTH);
            require(item.reason() == null || item.reason().length() <= MAX_REASON_LENGTH, "suggestion.reason");
            require(UNCERTAINTIES.contains(item.uncertainty()), "suggestion.uncertainty");
        }
        return resultHandler.handleSuggestionCompleted(
                message.jobId(), message.attemptNo(), suggestion, message.completedAt()
        );
    }

    private PhotoJobResultHandler.Outcome handleQualityCompleted(PhotoJobResultMessage message) {
        requireNoAnalysis(message);
        PhotoJobResultMessage.Quality quality = message.quality();
        require(quality != null, "quality");
        require(quality.verdict() != null, "quality.verdict");
        require(quality.captionPolicy() != null, "quality.captionPolicy");
        requireText(
                quality.criteriaVersion(),
                "quality.criteriaVersion",
                MAX_CRITERIA_VERSION_LENGTH
        );
        List<String> issues = quality.issues() == null ? List.of() : quality.issues();
        require(issues.size() <= MAX_ISSUES, "quality.issues");
        require(
                issues.stream().allMatch(
                        issue -> issue != null && ISSUE_CODE.matcher(issue).matches()
                ),
                "quality.issues"
        );
        require(
                (quality.verdict() == PhotoQualityVerdict.OK) == issues.isEmpty(),
                "quality.verdict"
        );
        require(
                String.join(",", issues).length() <= PhotoJob.MAX_QUALITY_ISSUES_LENGTH,
                "quality.issues"
        );
        return resultHandler.handleQualityCompleted(
                message.jobId(),
                message.attemptNo(),
                quality.verdict(),
                issues,
                quality.captionPolicy(),
                quality.criteriaVersion(),
                message.completedAt()
        );
    }

    private PhotoJobResultHandler.Outcome handleFailed(
            PhotoJobResultMessage message
    ) {
        require(message.startedAt() == null, "startedAt");
        require(message.completedAt() == null, "completedAt");
        require(message.quality() == null, "quality");
        requireNoAnalysis(message);
        requireText(message.failCode(), "failCode", PhotoJob.MAX_FAIL_CODE_LENGTH);
        requireText(
                message.failReason(),
                "failReason",
                PhotoJob.MAX_FAIL_REASON_LENGTH
        );
        require(message.retryable() != null, "retryable");
        require(message.failedAt() != null, "failedAt");
        return resultHandler.handleFailure(
                message.jobId(),
                message.attemptNo(),
                message.stage(),
                message.failCode(),
                message.failReason(),
                message.retryable(),
                message.failedAt()
        );
    }

    private PhotoJobResultMessage deserialize(String payload) {
        try {
            return objectMapper.readerFor(PhotoJobResultMessage.class)
                    .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                    .without(DeserializationFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE)
                    .readValue(payload);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException(
                    "사진 작업 Kafka 결과 JSON 형식이 올바르지 않습니다."
            );
        }
    }

    private void validateCommon(String key, PhotoJobResultMessage message) {
        require(message != null, "message");
        requireText(message.jobId(), "jobId", MAX_JOB_ID_LENGTH);
        require(message.attemptNo() != null && message.attemptNo() >= 1, "attemptNo");
        require(message.stage() != null, "stage");
        // 품질 점검은 schemaVersion 1, BE-076 분석 단계는 2다.
        int expectedVersion = message.stage().isDraftAnalysis()
                ? PhotoJobRequestMessage.DRAFT_ANALYSIS_SCHEMA_VERSION
                : PhotoJobRequestMessage.CURRENT_SCHEMA_VERSION;
        require(Integer.valueOf(expectedVersion).equals(message.schemaVersion()), "schemaVersion");
        require(message.status() != null, "status");
        require(message.jobId().equals(key), "Kafka key");
    }

    private void requireNoAnalysis(PhotoJobResultMessage message) {
        require(message.observation() == null, "observation");
        require(message.suggestion() == null, "suggestion");
    }

    private void requireMeta(PhotoJobResultMessage.Meta meta, String field) {
        require(meta != null, field);
        requireText(meta.model(), field + ".model", PhotoJob.MAX_META_LENGTH);
        requireText(meta.promptVersion(), field + ".promptVersion", PhotoJob.MAX_META_LENGTH);
    }

    private void requireNoFailure(PhotoJobResultMessage message) {
        require(message.failCode() == null, "failCode");
        require(message.failReason() == null, "failReason");
        require(message.retryable() == null, "retryable");
        require(message.failedAt() == null, "failedAt");
    }

    private void requireText(String value, String field, int maxLength) {
        require(
                value != null && !value.isBlank() && value.length() <= maxLength,
                field
        );
    }

    private void require(boolean condition, String field) {
        if (!condition) {
            throw new IllegalArgumentException(
                    "사진 작업 Kafka 결과 필드가 올바르지 않습니다. field=" + field
            );
        }
    }
}
