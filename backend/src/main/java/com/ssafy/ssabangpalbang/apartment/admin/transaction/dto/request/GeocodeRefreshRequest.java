package com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Optional;

/**
 * 거리 추천 지오코딩 요청 본문 {@code {"force": Boolean?}}. 본문이 없거나 {@code force}가 없거나 null이면 false다.
 *
 * @param force true면 대표 주소가 캐시와 같아도 다시 계산하고 카카오를 다시 부른다
 */
public record GeocodeRefreshRequest(boolean force) {

    /**
     * 본문 JSON → 요청. 객체가 아니거나 {@code force}가 불리언·null이 아니면 빈 값(호출자가 400 {@code field=force}).
     */
    public static Optional<GeocodeRefreshRequest> from(JsonNode body) {
        if (body == null || body.isNull() || body.isMissingNode()) {
            return Optional.of(new GeocodeRefreshRequest(false));
        }
        if (!body.isObject()) {
            return Optional.empty();
        }
        JsonNode force = body.get("force");
        if (force == null || force.isNull()) {
            return Optional.of(new GeocodeRefreshRequest(false));
        }
        if (!force.isBoolean()) {
            return Optional.empty();
        }
        return Optional.of(new GeocodeRefreshRequest(force.booleanValue()));
    }
}
