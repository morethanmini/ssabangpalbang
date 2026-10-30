package com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobDispatchCommand;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.PhotoJobDispatchPort;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "ssabangpalbang.fieldvisit.photo-job",
        name = "enabled",
        havingValue = "true"
)
public class KafkaPhotoJobDispatchAdapter implements PhotoJobDispatchPort {

    private static final int MAX_JOB_ID_LENGTH = 50;

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final PhotoJobProperties properties;

    @Override
    public void dispatch(PhotoJobDispatchCommand command) {
        validate(command);
        String payload = command.stage().isDraftAnalysis()
                ? serializeDraftAnalysis(command)
                : serialize(PhotoJobRequestMessage.from(command));
        try {
            kafkaTemplate.send(
                            properties.requestTopic(),
                            command.jobId(),
                            payload
                    )
                    .get(
                            properties.publishTimeout().toMillis(),
                            TimeUnit.MILLISECONDS
                    );
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw publishFailure(command, exception);
        } catch (ExecutionException | TimeoutException exception) {
            throw publishFailure(command, exception);
        }
    }

    /**
     * BE-076 분석 단계 요청(schemaVersion 2). 공통 필드 뒤에 저장해 둔 추가 필드(draftId·photoVersion·관찰문·후보 항목)를 붙인다.
     * 항목 추천(ITEM_SUGGESTION)은 사진을 다시 해석하지 않으므로 사진 필드를 보내지 않는다.
     */
    private String serializeDraftAnalysis(PhotoJobDispatchCommand command) {
        try {
            ObjectNode message = objectMapper.createObjectNode();
            message.put("schemaVersion", PhotoJobRequestMessage.DRAFT_ANALYSIS_SCHEMA_VERSION);
            message.put("jobId", command.jobId());
            message.put("attemptNo", command.attemptNo());
            message.put("stage", command.stage().name());
            if (command.stage() == PhotoJobStage.OBSERVATION) {
                message.put("photoFileId", command.photoFileId());
                message.put("objectKey", command.objectKey());
                message.put("contentType", command.contentType());
            }
            message.setAll((ObjectNode) objectMapper.readTree(command.draftPayload()));
            return objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException | ClassCastException exception) {
            throw new IllegalStateException(
                    "사진 초안 분석 Kafka 요청 직렬화에 실패했습니다. jobId=" + command.jobId(),
                    exception
            );
        }
    }

    private String serialize(PhotoJobRequestMessage message) {
        try {
            return objectMapper.writeValueAsString(message);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException(
                    "사진 작업 Kafka 요청 직렬화에 실패했습니다. jobId="
                            + message.jobId(),
                    exception
            );
        }
    }

    private void validate(PhotoJobDispatchCommand command) {
        if (command == null
                || isBlank(command.jobId())
                || command.jobId().length() > MAX_JOB_ID_LENGTH
                || command.attemptNo() < 1
                || command.stage() == null
                || command.photoFileId() == null
                || command.photoFileId() < 1
                || isBlank(command.objectKey())
                || isBlank(command.contentType())
                || command.stage().isDraftAnalysis() == isBlank(command.draftPayload())) {
            throw new IllegalArgumentException(
                    "사진 작업 Kafka 요청 필드가 올바르지 않습니다."
            );
        }
    }

    private IllegalStateException publishFailure(
            PhotoJobDispatchCommand command,
            Exception cause
    ) {
        return new IllegalStateException(
                "사진 작업 Kafka 요청 발행에 실패했습니다. jobId="
                        + command.jobId()
                        + ", attemptNo="
                        + command.attemptNo(),
                cause
        );
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
