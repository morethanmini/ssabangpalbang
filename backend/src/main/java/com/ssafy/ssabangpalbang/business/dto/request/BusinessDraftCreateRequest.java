package com.ssafy.ssabangpalbang.business.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record BusinessDraftCreateRequest(
        @NotNull BusinessType businessType,
        @NotNull @Schema(type = "string", format = "uuid",
                description = "동일한 생성 요청의 재시도에 사용하는 UUID")
        UUID clientRequestId
) {
    @JsonCreator
    public static BusinessDraftCreateRequest fromJson(
            @JsonProperty("businessType") BusinessType businessType,
            @JsonProperty("clientRequestId") String clientRequestId
    ) {
        UUID requestId = null;
        if (clientRequestId != null) {
            requestId = UUID.fromString(clientRequestId);
            // UUID.fromString also accepts shortened forms; the HTTP contract requires canonical UUIDs.
            if (!requestId.toString().equalsIgnoreCase(clientRequestId)) {
                throw new IllegalArgumentException("clientRequestId must be a canonical UUID");
            }
        }
        return new BusinessDraftCreateRequest(businessType, requestId);
    }
}
