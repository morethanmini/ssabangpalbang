package com.ssafy.ssabangpalbang.advertising.dto.request;

import com.fasterxml.jackson.annotation.*;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;
import jakarta.validation.constraints.*;
import java.util.UUID;

public record CampaignCreateRequest(@NotNull UUID clientRequestId,@NotNull @Positive Long businessId,
                                    @NotNull CampaignDetails details) {
    @JsonCreator public static CampaignCreateRequest fromJson(@JsonProperty("clientRequestId") String key,
            @JsonProperty("businessId") Long businessId,@JsonProperty("details") CampaignDetails details) {
        UUID id=null;
        if(key!=null) {
            id=UUID.fromString(key);
            if(!id.toString().equalsIgnoreCase(key)) throw new IllegalArgumentException("Canonical UUID required");
        }
        return new CampaignCreateRequest(id,businessId,details);
    }
}
