package com.ssafy.ssabangpalbang.identityverification.flow;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider;

/** Server-only minimal identity; never a client callback or general profile DTO. */
public interface VerifiedIdentityProvider extends IdentityVerificationProvider {
    IdentityResult lookupIdentity(String reference);
    @Override default LookupResult lookup(String reference) { return lookupIdentity(reference).metadata(); }
    static boolean validName(String value) {
        return value != null && !value.isBlank() && value.length() <= 100
            && value.codePoints().noneMatch(c -> Character.isISOControl(c) || Character.getType(c) == Character.FORMAT);
    }
    record IdentityResult(LookupResult metadata,String verifiedName) {
        @Override public String toString() { return "VerifiedIdentityResult{status="+(metadata==null?"unknown":metadata.status())+"}"; }
    }
    /** Lookup unavailable is not proof that the customer's verification failed. No raw cause. */
    final class LookupUnavailableException extends RuntimeException {
        public LookupUnavailableException(){super("Identity provider temporarily unavailable");}
    }
}
