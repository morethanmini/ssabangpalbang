package com.ssafy.ssabangpalbang.identityverification.service;

import com.ssafy.ssabangpalbang.identityverification.dto.IdentityVerificationCapabilitiesResponse;
import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationSettings;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class IdentityVerificationCapabilitiesService {
    private final ObjectProvider<IdentityVerificationSettings> settings;

    /** Only approved server settings affect readiness; never request query fields or client success. */
    public IdentityVerificationCapabilitiesResponse capabilities() {
        var p = settings.getIfAvailable();
        if (p == null || !p.apiEnabled()) return disabled();
        boolean test = p.mode() == IdentityVerificationSettings.Mode.TEST;
        return new IdentityVerificationCapabilitiesResponse(test ? "TEST_ONLY" : "AVAILABLE", true, false,
                test ? List.of("TEST_CHANNEL_NOT_RESIDENCY_PROOF", "RESIDENCY_VERIFICATION_NOT_RELEASED")
                        : List.of("RESIDENCY_VERIFICATION_NOT_RELEASED"));
    }

    public IdentityVerificationCapabilitiesResponse disabled() {
        return new IdentityVerificationCapabilitiesResponse("DISABLED", false, false,
                List.of("PROVIDER_NOT_CONFIGURED", "LIVE_VERIFICATION_NOT_IMPLEMENTED",
                        "RESIDENCY_VERIFICATION_NOT_RELEASED"));
    }
}
