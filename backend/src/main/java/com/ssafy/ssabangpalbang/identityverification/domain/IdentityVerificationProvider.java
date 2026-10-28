package com.ssafy.ssabangpalbang.identityverification.domain;

import java.time.Instant;

/**
 * Future server-to-provider lookup port, not a client callback payload.
 * No production adapter or Spring bean is registered in the preparation phase.
 * An eventual adapter must authenticate its server lookup and must not log references.
 */
public interface IdentityVerificationProvider {
    String code();

    LookupResult lookup(String providerReference);

    enum ProviderStatus { SUCCEEDED, PENDING, FAILED, CANCELLED }

    /** Metadata only. This preparation contract deliberately carries no name, CI/DI or proof. */
    record LookupResult(String providerCode, String providerReference,
                        ProviderStatus status, Instant completedAt) {
        @Override
        public String toString() {
            return "IdentityVerificationLookupResult{status=" + status + "}";
        }
    }
}
