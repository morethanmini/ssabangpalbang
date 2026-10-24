package com.ssafy.ssabangpalbang.advertising.dto.request;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;
import jakarta.validation.constraints.*;
public record CampaignUpdateRequest(@NotNull @Min(0) Long version,@NotNull CampaignDetails details,
                                    @NotBlank @Size(max=500) String reason) {}
