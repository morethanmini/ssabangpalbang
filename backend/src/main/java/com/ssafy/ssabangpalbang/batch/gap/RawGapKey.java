package com.ssafy.ssabangpalbang.batch.gap;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

/**
 * 키를 계산할 수 없는 결손의 {@code gap_key}: {@code RAW:} + sha256(정규화 payload JSON), 68자(BATCH_INGEST 3.3).
 * payload는 호출자가 앞뒤 공백 제거·빈 값 제외를 마친 값이어야 한다.
 */
public final class RawGapKey {

    public static final String PREFIX = "RAW:";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private RawGapKey() {
    }

    public static String of(Map<String, String> payload) {
        try {
            String json = OBJECT_MAPPER.writeValueAsString(new TreeMap<>(payload));
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8));
            return PREFIX + HexFormat.of().formatHex(digest);
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException("RAW 결손 키를 만들지 못했습니다.", exception);
        }
    }
}
