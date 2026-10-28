package com.ssafy.ssabangpalbang.identityverification.service;

import com.ssafy.ssabangpalbang.identityverification.dto.IdentityVerificationCapabilitiesResponse;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class IdentityVerificationCapabilitiesService {
    /** No provider, environment flag, identity data or domain state is consulted. */
    public IdentityVerificationCapabilitiesResponse disabled() {
        return new IdentityVerificationCapabilitiesResponse("DISABLED", false, false,
                List.of("PROVIDER_NOT_CONFIGURED", "LIVE_VERIFICATION_NOT_IMPLEMENTED",
                        "RESIDENCY_VERIFICATION_NOT_RELEASED"));
    }
}
