package com.ssafy.ssabangpalbang.media.deidentification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * S15P31F104-289 가리기 취소. {@code file_derivative.detections}(jsonb)에 들어 있는 상자 목록과
 * 가리기 취소 요청·결과를 읽고 쓴다. DB 구조를 바꾸지 않으려고 같은 jsonb 안에 키를 나눠 둔다.
 *
 * <ul>
 *   <li>{@code faces}, {@code plates}: 그 사본에서 실제로 가린 상자(GPU complete 그대로)</li>
 *   <li>{@code release}: 이 사본을 만들 때 풀어 달라고 한 상자와 요청자·시각(감사 기록)</li>
 *   <li>{@code releaseResults}: GPU가 돌려준 상자별 결과(풀림/거절)</li>
 *   <li>{@code releaseFailed}: 가리기 취소 작업이 실패해 일반 가리기로 다시 만든 사본 표시</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class DeidReleaseCodec {

    public static final String FACE = "FACE";
    public static final String PLATE = "PLATE";
    private static final String RELEASE = "release";
    private static final String RESULTS = "releaseResults";
    private static final String FAILED = "releaseFailed";

    private final ObjectMapper objectMapper;

    /** 자동으로 가린 상자. index는 같은 kind 안에서의 순서이며 사용자가 상자를 고를 때 쓴다. */
    public record DetectedBox(String kind, int index, List<Integer> box, Double score, String detector,
                              boolean releasable, String releaseCheck) {
    }

    /** 풀어 달라고 GPU에 보낼 상자. carried=true는 이전 사본에서 이미 풀렸던 상자다. */
    public record ReleaseBox(String kind, List<Integer> box, Double score, String detector, String releaseCheck,
                             boolean carried) {
    }

    public record ReleaseResult(String kind, List<Integer> box, boolean released, String reason) {
    }

    public List<DetectedBox> detectedBoxes(String detections) {
        JsonNode root = read(detections);
        List<DetectedBox> boxes = new ArrayList<>();
        addBoxes(boxes, FACE, root.path("faces"));
        addBoxes(boxes, PLATE, root.path("plates"));
        return boxes;
    }

    public boolean hasRelease(String detections) {
        return read(detections).has(RELEASE);
    }

    public boolean releaseFailed(String detections) {
        return read(detections).path(FAILED).asBoolean(false);
    }

    /** 가리기 취소를 요청할 때 작성자가 보고 있던 사본 ID. 요청이 아니면 null. */
    public Long releaseBaseDerivativeId(String detections) {
        JsonNode base = read(detections).path(RELEASE).path("baseDerivativeId");
        return base.canConvertToLong() ? base.asLong() : null;
    }

    public List<ReleaseBox> releaseBoxes(String detections) {
        List<ReleaseBox> boxes = new ArrayList<>();
        for (JsonNode node : read(detections).path(RELEASE).path("boxes")) {
            boxes.add(new ReleaseBox(
                    node.path("kind").asText(),
                    ints(node.path("box")),
                    node.hasNonNull("score") ? node.get("score").asDouble() : null,
                    text(node, "detector"),
                    text(node, "releaseCheck"),
                    node.path("carried").asBoolean(false)
            ));
        }
        return boxes;
    }

    public List<ReleaseResult> releaseResults(String detections) {
        List<ReleaseResult> results = new ArrayList<>();
        for (JsonNode node : read(detections).path(RESULTS)) {
            results.add(new ReleaseResult(
                    node.path("kind").asText(),
                    ints(node.path("box")),
                    node.path("released").asBoolean(false),
                    text(node, "reason")
            ));
        }
        return results;
    }

    /** 가리기 취소 작업에 기록할 요청(누가·언제·어느 상자). */
    public String releaseRequest(Long requestedBy, String requestedAt, Long baseDerivativeId,
                                 List<ReleaseBox> boxes) {
        return write(Map.of(RELEASE, Map.of(
                "requestedBy", requestedBy,
                "requestedAt", requestedAt,
                "baseDerivativeId", baseDerivativeId,
                "boxes", boxes
        )));
    }

    public String releaseFailedMarker() {
        return write(Map.of(FAILED, true));
    }

    /** GPU 결과를 저장하면서, 작업을 만들 때 넣어 둔 요청·실패 표시는 남긴다. */
    public String mergeResult(String existing, Map<String, Object> result) {
        ObjectNode merged = objectMapper.valueToTree(result);
        JsonNode previous = read(existing);
        for (String key : List.of(RELEASE, FAILED)) {
            if (previous.has(key)) {
                merged.set(key, previous.get(key));
            }
        }
        return write(merged);
    }

    private void addBoxes(List<DetectedBox> target, String kind, JsonNode array) {
        int index = 0;
        for (JsonNode node : array) {
            target.add(new DetectedBox(
                    kind,
                    index++,
                    ints(node.path("box")),
                    node.hasNonNull("score") ? node.get("score").asDouble() : null,
                    text(node, "detector"),
                    node.path("releasable").asBoolean(false),
                    text(node, "releaseCheck")
            ));
        }
    }

    private JsonNode read(String json) {
        if (json == null || json.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("detections could not be parsed", exception);
        }
    }

    private String write(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("detections could not be serialized", exception);
        }
    }

    private static List<Integer> ints(JsonNode array) {
        List<Integer> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asInt()));
        return values;
    }

    private static String text(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.get(field).asText() : null;
    }
}
