package com.ssafy.ssabangpalbang.batch.gap;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;

import java.util.Map;

/**
 * 실거래 결손 payload(160 계약, docs/BATCH_INGEST.md 10.4) → {@link AptTradeItem}. 재처리는 공공데이터 API를 다시
 * 부르지 않고 이 값만으로 정규화·매칭한다.
 *
 * <ul>
 *   <li>필드: {@code sggCd, umdCd, umdNm, aptNm, aptSeq, aptDong, dealYear, dealMonth, dealDay, dealAmount,
 *       excluUseAr, floor, cdealType, cdealDay, roadNm, roadNmBonbun, roadNmBubun}과 207에서 더한 {@code jibun, buildYear}
 *       (정규화·매칭에는 쓰지 않는다). 없는 필드는 null이다.</li>
 *   <li>값은 앞뒤 공백을 제거하고 빈 값은 null로 둔다({@link AptTradeItem} 계약과 같다).</li>
 *   <li>최상위가 객체가 아니거나 값이 문자열·null이 아니면 160 계약과 다른 payload로 보고
 *       {@link IllegalArgumentException}을 던진다. 계약에 없는 필드는 무시한다.</li>
 * </ul>
 */
public final class TradePayloadReader {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private TradePayloadReader() {
    }

    public static AptTradeItem read(String payloadJson) {
        if (payloadJson == null || payloadJson.isBlank()) {
            throw new IllegalArgumentException("payload가 비어 있습니다.");
        }
        JsonNode root;
        try {
            root = OBJECT_MAPPER.readTree(payloadJson);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("payload가 JSON이 아닙니다.");
        }
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("payload가 JSON 객체가 아닙니다.");
        }
        for (Map.Entry<String, JsonNode> field : root.properties()) {
            JsonNode value = field.getValue();
            if (!value.isTextual() && !value.isNull()) {
                throw new IllegalArgumentException("payload 필드 값이 문자열이 아닙니다: " + field.getKey());
            }
        }
        return new AptTradeItem(
                text(root, "aptNm"),
                text(root, "aptSeq"),
                text(root, "dealYear"),
                text(root, "dealMonth"),
                text(root, "dealDay"),
                text(root, "dealAmount"),
                text(root, "excluUseAr"),
                text(root, "floor"),
                text(root, "cdealType"),
                text(root, "roadNm"),
                text(root, "roadNmBonbun"),
                text(root, "roadNmBubun"),
                text(root, "sggCd"),
                text(root, "umdCd"),
                text(root, "aptDong"),
                text(root, "cdealDay"),
                text(root, "umdNm"),
                text(root, "jibun"),
                text(root, "buildYear")
        );
    }

    private static String text(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String trimmed = value.asText().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
