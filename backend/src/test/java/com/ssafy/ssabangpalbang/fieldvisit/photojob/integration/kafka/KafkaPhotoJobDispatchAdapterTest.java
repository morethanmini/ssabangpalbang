package com.ssafy.ssabangpalbang.fieldvisit.photojob.integration.kafka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobDispatchCommand;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.domain.PhotoJobStage;
import com.ssafy.ssabangpalbang.fieldvisit.photojob.service.PhotoJobPropertiesFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;

import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KafkaPhotoJobDispatchAdapterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
    private KafkaPhotoJobDispatchAdapter adapter;

    @BeforeEach
    void setUp() {
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(null));
        adapter = new KafkaPhotoJobDispatchAdapter(kafkaTemplate, objectMapper, PhotoJobPropertiesFixture.enabled(3));
    }

    @Test
    void 품질_점검은_지금처럼_schemaVersion_1이다() throws Exception {
        JsonNode sent = dispatch(new PhotoJobDispatchCommand(
                "pjob-1", 1, PhotoJobStage.QUALITY_CHECK, 300L, "field-photo/a.jpg", "image/jpeg"
        ));

        assertThat(sent.get("schemaVersion").asInt()).isEqualTo(1);
        assertThat(sent.has("draftId")).isFalse();
    }

    @Test
    void 관찰_요청은_schemaVersion_2에_사진과_초안_정보를_싣는다() throws Exception {
        JsonNode sent = dispatch(new PhotoJobDispatchCommand(
                "pjob-1", 2, PhotoJobStage.OBSERVATION, 300L, "field-photo/a.jpg", "image/jpeg",
                "{\"draftId\":31,\"photoVersion\":\"etag-1\"}"
        ));

        assertThat(sent.get("schemaVersion").asInt()).isEqualTo(2);
        assertThat(sent.get("stage").asText()).isEqualTo("OBSERVATION");
        assertThat(sent.get("attemptNo").asInt()).isEqualTo(2);
        assertThat(sent.get("objectKey").asText()).isEqualTo("field-photo/a.jpg");
        assertThat(sent.get("draftId").asLong()).isEqualTo(31L);
        assertThat(sent.get("photoVersion").asText()).isEqualTo("etag-1");
    }

    @Test
    void 항목_추천_요청은_사진_정보_없이_관찰문과_후보만_보낸다() throws Exception {
        JsonNode sent = dispatch(new PhotoJobDispatchCommand(
                "pjob-1", 1, PhotoJobStage.ITEM_SUGGESTION, 300L, "field-photo/a.jpg", "image/jpeg",
                """
                {"draftId":31,"photoVersion":"etag-1",
                 "observations":[{"observationId":"obs-1","text":"물 고임"}],
                 "candidates":[{"checklistItemId":501,"category":"주차","question":"배수"}]}
                """
        ));

        assertThat(sent.get("schemaVersion").asInt()).isEqualTo(2);
        assertThat(sent.has("objectKey")).isFalse();
        assertThat(sent.has("photoFileId")).isFalse();
        assertThat(sent.get("observations").get(0).get("observationId").asText()).isEqualTo("obs-1");
        assertThat(sent.get("candidates").get(0).get("checklistItemId").asLong()).isEqualTo(501L);
    }

    @Test
    void 분석_단계인데_추가_정보가_없으면_보내지_않는다() {
        assertThatThrownBy(() -> adapter.dispatch(new PhotoJobDispatchCommand(
                "pjob-1", 1, PhotoJobStage.OBSERVATION, 300L, "field-photo/a.jpg", "image/jpeg"
        ))).isInstanceOf(IllegalArgumentException.class);
    }

    private JsonNode dispatch(PhotoJobDispatchCommand command) throws Exception {
        adapter.dispatch(command);
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(eq("field-visit.photo-job.request.v1"), eq("pjob-1"), payload.capture());
        return objectMapper.readTree(payload.getValue());
    }
}
