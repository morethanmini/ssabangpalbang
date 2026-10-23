package com.ssafy.ssabangpalbang.admin.security;

/**
 * BE-071 integration port. Implement using the CURRENT request's verified admin-web session.
 * The implementation must reject app tokens, expired/revoked sessions and CSRF-invalid requests
 * as applicable. Never derive this identity from a client-supplied member ID or role header.
 * No production implementation is shipped by BE-039: absence means deny, not app-token fallback.
 */
public interface AdminSessionVerifier {
    Long requireVerifiedMemberId();
}
