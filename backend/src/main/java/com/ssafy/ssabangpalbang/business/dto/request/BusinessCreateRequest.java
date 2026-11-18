package com.ssafy.ssabangpalbang.business.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.ssafy.ssabangpalbang.business.dto.BusinessDetails;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record BusinessCreateRequest(@NotNull UUID clientRequestId, @NotNull @Valid BusinessDetails details) {
    @JsonCreator
    public static BusinessCreateRequest fromJson(
            @JsonProperty("clientRequestId") String clientRequestId,
            @JsonProperty("details") BusinessDetails details
    ) {
        UUID id = null;
        if (clientRequestId != null) {
            id = UUID.fromString(clientRequestId);
            if (!id.toString().equalsIgnoreCase(clientRequestId)) {
                throw new IllegalArgumentException("clientRequestId must be a canonical UUID");
            }
        }
        return new BusinessCreateRequest(id, details);
    }
}
