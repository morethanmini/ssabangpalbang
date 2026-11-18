package com.ssafy.ssabangpalbang.identityverification.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Internal, non-persistent preparation model. Not a verified member, identity token or residency badge.
 * Serializes only this object's transitions; it does not provide database/distributed replay protection.
 * A future server adapter must supply trusted time and an explicitly agreed expiry, never client time.
 */
public final class IdentityVerificationAttempt {
    public enum Status { PENDING, VERIFIED, FAILED, CANCELLED, EXPIRED }

    private final UUID requestId;
    private final long memberId;
    private final String providerCode;
    private final String providerReference;
    private final Instant createdAt;
    private final Instant expiresAt;
    private Status status = Status.PENDING;
    private Instant verifiedAt;

    private IdentityVerificationAttempt(UUID requestId, long memberId, String providerCode,
                                        String providerReference, Instant createdAt, Instant expiresAt) {
        if (requestId == null || memberId <= 0 || providerCode == null || providerCode.isBlank()
                || providerReference == null || providerReference.isBlank() || createdAt == null
                || expiresAt == null || !expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("Invalid identity verification binding");
        }
        this.requestId = requestId;
        this.memberId = memberId;
        this.providerCode = providerCode;
        this.providerReference = providerReference;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
    }

    public static IdentityVerificationAttempt pending(UUID requestId, long memberId, String providerCode,
                                                       String providerReference, Instant createdAt, Instant expiresAt) {
        return new IdentityVerificationAttempt(requestId, memberId, providerCode, providerReference, createdAt, expiresAt);
    }

    /** Consumes server lookup metadata only; never wired to HTTP or actual membership in this phase. */
    public synchronized boolean verify(long authenticatedMemberId, IdentityVerificationProvider provider, Instant now) {
        if (now == null || now.isBefore(createdAt)) {
            throw new IllegalArgumentException("Invalid verification time");
        }
        if (status != Status.PENDING || authenticatedMemberId != memberId || provider == null) return false;
        try {
            if (!providerCode.equals(provider.code())) return false;
            if (!now.isBefore(expiresAt)) {
                status = Status.EXPIRED;
                return false;
            }
            var result = provider.lookup(providerReference);
            if (result == null || !providerCode.equals(result.providerCode())
                    || !providerReference.equals(result.providerReference()) || result.status() == null) {
                return failed();
            }
            switch (result.status()) {
                case PENDING -> { return false; }
                case FAILED -> { return failed(); }
                case CANCELLED -> { status = Status.CANCELLED; return false; }
                case SUCCEEDED -> {
                    Instant completedAt = result.completedAt();
                    if (completedAt == null || completedAt.isBefore(createdAt) || completedAt.isAfter(now)
                            || !completedAt.isBefore(expiresAt)) return failed();
                    verifiedAt = completedAt;
                    status = Status.VERIFIED;
                    return true;
                }
            }
        } catch (RuntimeException ignored) {
            // Provider exceptions may contain sensitive references; do not propagate or log them.
            return failed();
        }
        return false;
    }

    private boolean failed() {
        status = Status.FAILED;
        return false;
    }

    public synchronized boolean cancel() {
        if (status != Status.PENDING) return false;
        status = Status.CANCELLED;
        return true;
    }

    public synchronized Status status() { return status; }

    public synchronized Optional<Instant> verifiedAt() { return Optional.ofNullable(verifiedAt); }

    @Override
    public synchronized String toString() { return "IdentityVerificationAttempt{status=" + status + "}"; }
}
