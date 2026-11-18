package com.ssafy.ssabangpalbang.identityverification.dto;

import java.util.List;

public record IdentityVerificationCapabilitiesResponse(
        String availability, boolean verificationEnabled, boolean residencyVerificationEnabled,
        List<String> blockedReasons) {
}
