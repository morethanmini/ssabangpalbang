package com.ssafy.ssabangpalbang.advertising.dto.request;
import com.ssafy.ssabangpalbang.advertising.domain.CampaignStatus;
import jakarta.validation.constraints.*;
public record CampaignStatusRequest(@NotNull @Min(0) Long version,@NotNull CampaignStatus status,
                                    @NotBlank @Size(max=500) String reason) {}
