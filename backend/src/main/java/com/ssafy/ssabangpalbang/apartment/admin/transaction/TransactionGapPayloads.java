package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.ssafy.ssabangpalbang.apartment.dataload.dto.AptTradeItem;
import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;
import com.ssafy.ssabangpalbang.batch.gap.TradePayloadReader;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * 결손 payload·{@code reason_detail} 해석 도우미(S15P31F104-207, 상태 없음). payload는 160 계약(API 원문 필드명)이다.
 */
final class TransactionGapPayloads {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String TRIED_KEYS_PREFIX = "keys=[";

    private TransactionGapPayloads() {
    }

    /** payload → 거래 원문. 160 계약과 다른 payload면 빈 값(재처리도 건너뛰는 행). */
    static Optional<AptTradeItem> item(String payloadJson) {
        try {
            return Optional.of(TradePayloadReader.read(payloadJson));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    /** payload JSON → 응답용 JSON 노드. 읽지 못하면 빈 객체. */
    static JsonNode json(String payloadJson) {
        if (payloadJson == null) {
            return JsonNodeFactory.instance.objectNode();
        }
        try {
            JsonNode node = OBJECT_MAPPER.readTree(payloadJson);
            return node == null ? JsonNodeFactory.instance.objectNode() : node;
        } catch (JsonProcessingException exception) {
            return JsonNodeFactory.instance.objectNode();
        }
    }

    /** 매처가 확정하지 못한 후보 id({@code candidateApartmentIds=1,2}, 223과 같은 표기). 없으면 빈 목록. */
    static List<Long> candidateApartmentIds(String reasonDetail) {
        return ApartmentGapReason.candidateApartmentIds(reasonDetail);
    }

    /** 매처 detail의 {@code keys=[rule=.., road=..]} → 키 목록. 없으면 빈 목록. */
    static List<String> triedKeys(String reasonDetail) {
        if (reasonDetail == null) {
            return List.of();
        }
        int start = reasonDetail.lastIndexOf(TRIED_KEYS_PREFIX);
        if (start < 0) {
            return List.of();
        }
        int end = reasonDetail.indexOf(']', start);
        String keys = reasonDetail.substring(start + TRIED_KEYS_PREFIX.length(), end < 0 ? reasonDetail.length() : end);
        if (keys.isBlank()) {
            return List.of();
        }
        return Arrays.stream(keys.split(", ")).map(String::trim).filter(key -> !key.isEmpty()).toList();
    }

    /** 계약월 yyyyMM. 계약 연·월이 숫자가 아니면 null. */
    static String dealYearMonth(AptTradeItem item) {
        try {
            int year = Integer.parseInt(item.dealYear());
            int month = Integer.parseInt(item.dealMonth());
            if (month < 1 || month > 12) {
                return null;
            }
            return "%04d%02d".formatted(year, month);
        } catch (NumberFormatException | NullPointerException exception) {
            return null;
        }
    }

    /** 도로명 + 본번[-부번](선행 0 제거, 부번 0이면 생략). 도로명이 없으면 null. */
    static String roadAddress(AptTradeItem item) {
        String road = trim(item.roadName());
        if (road.isEmpty()) {
            return null;
        }
        String main = number(item.roadMainNumber());
        String sub = number(item.roadSubNumber());
        StringBuilder address = new StringBuilder(road);
        if (main != null) {
            address.append(' ').append(main);
            if (sub != null && !"0".equals(sub)) {
                address.append('-').append(sub);
            }
        }
        return address.toString();
    }

    /** 법정동코드 10자리(sggCd + umdCd). 둘 중 하나라도 없으면 null. */
    static String legalDongCode(AptTradeItem item) {
        String sgg = trim(item.sigunguCode());
        String umd = trim(item.legalDongCode());
        return sgg.isEmpty() || umd.isEmpty() ? null : sgg + umd;
    }

    static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private static String number(String value) {
        String trimmed = trim(value);
        if (trimmed.isEmpty()) {
            return null;
        }
        try {
            return Integer.toString(Integer.parseInt(trimmed));
        } catch (NumberFormatException exception) {
            return trimmed;
        }
    }
}
