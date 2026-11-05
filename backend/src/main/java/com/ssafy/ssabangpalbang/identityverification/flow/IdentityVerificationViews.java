package com.ssafy.ssabangpalbang.identityverification.flow;

import com.ssafy.ssabangpalbang.identityverification.flow.IdentityVerificationSettings.Mode;
import java.time.Instant;
import java.util.UUID;

public final class IdentityVerificationViews {
    private IdentityVerificationViews() {}
    public record StartView(UUID requestId,String identityVerificationId,String storeId,String channelKey,
                            Mode mode,String status,Instant expiresAt) {}
    public record StatusView(UUID requestId,String status,Mode mode,Instant expiresAt,Instant verifiedAt,boolean claimed) {}
    public record Claim(UUID requestId,UUID applicationId,Instant verifiedAt) {}
    public record VerifiedName(String name) {
        @Override public String toString(){return "VerifiedName{redacted}";}
    }
}
