package com.ssafy.ssabangpalbang.advertising.dto.request;
import jakarta.validation.constraints.*;
public record CampaignDeleteRequest(@NotNull @Min(0) Long version,@NotBlank @Size(max=500) String reason) {}
