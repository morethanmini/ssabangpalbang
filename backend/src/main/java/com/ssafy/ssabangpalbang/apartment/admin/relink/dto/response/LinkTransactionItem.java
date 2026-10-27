package com.ssafy.ssabangpalbang.apartment.admin.relink.dto.response;

import com.fasterxml.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 연결의 저장 거래 1건과 원문(S15P31F104-226).
 *
 * @param sourceAvailable 원문이 있으면 true(207 배포 전 저장분은 false)
 * @param sourceId        가장 최근 관측 원문 id(없으면 null)
 * @param source          원문 payload(없으면 null)
 */
public record LinkTransactionItem(
        long id,
        String dedupKey,
        long apartmentId,
        LocalDate dealDate,
        BigDecimal exclusiveArea,
        Long price,
        Integer floor,
        String aptDong,
        boolean canceled,
        LocalDate canceledDate,
        String matchMethod,
        String matcherVersion,
        boolean sourceAvailable,
        Long sourceId,
        JsonNode source
) {
}
