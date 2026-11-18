package com.ssafy.ssabangpalbang.batch.source;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * 실거래 API 항목 1건의 원문 보관 값(S15P31F104-207, {@code transaction_source_record}).
 *
 * <p>{@code payloadJson}은 키 사전순·공백 없는 JSON이고 {@code contentHash}는 그 UTF-8 바이트의 sha256(소문자 16진수 64자)이다.
 * {@code RAW:} 결손 키(BATCH_INGEST 3.3)와 같은 정규화 규칙이지만 {@code jibun}·{@code buildYear}까지 포함한 전체 원문이 대상이다.
 *
 * @param dedupKey 원문으로 계산한 dedup_key. 키를 만들 수 없거나 숫자 해석에 실패했으면 null
 * @param gapKey   이 원문이 결손이면 쓰였을 {@code gap_key}(정상 원문은 dedup_key와 같다)
 */
public record TransactionSourceRecord(String contentHash, String dedupKey, String gapKey, String payloadJson) {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public TransactionSourceRecord {
        Objects.requireNonNull(contentHash, "contentHash");
        Objects.requireNonNull(gapKey, "gapKey");
        Objects.requireNonNull(payloadJson, "payloadJson");
    }

    /**
     * @param payload 값 trim·빈 값 제외를 마친 원문 필드(160 payload + jibun, buildYear). 서비스 키 등 요청 값을 넣지 않는다
     */
    public static TransactionSourceRecord of(Map<String, String> payload, String dedupKey, String gapKey) {
        Objects.requireNonNull(payload, "payload");
        try {
            String json = OBJECT_MAPPER.writeValueAsString(new TreeMap<>(payload));
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8));
            return new TransactionSourceRecord(HexFormat.of().formatHex(digest), dedupKey, gapKey, json);
        } catch (JsonProcessingException | NoSuchAlgorithmException exception) {
            throw new IllegalStateException("실거래 원문을 JSON으로 바꾸지 못했습니다.", exception);
        }
    }
}
