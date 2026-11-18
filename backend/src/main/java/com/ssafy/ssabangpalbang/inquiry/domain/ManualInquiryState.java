package com.ssafy.ssabangpalbang.inquiry.domain;

import java.time.Duration;
import java.time.Instant;

/**
 * Pure transition contract, not a persisted inquiry or a delivery integration.
 * A future service must separately enforce ownership, live eligibility, admin permissions,
 * consent evidence, retention and transactional concurrency before disclosing any data.
 */
public final class ManualInquiryState {
    public static final int UNPROCESSED_MAX_DAYS = 30;
    private static final Duration UNPROCESSED_LIMIT = Duration.ofDays(UNPROCESSED_MAX_DAYS);

    public enum Lifecycle { ACTIVE, CANCELLED, WITHDRAWN, EXPIRED }
    public enum ContactStatus { UNVERIFIED, REACHABLE, UNREACHABLE }
    public enum DeliveryStatus { NOT_DELIVERED, DELIVERED }

    private final InquiryAgreement agreement;
    private final Lifecycle lifecycle;
    private final ContactStatus contactStatus;
    private final DeliveryStatus deliveryStatus;
    private final Instant receivedAt;
    private final Instant lastChangedAt;
    private final Instant deliveredAt;

    private ManualInquiryState(InquiryAgreement agreement, Lifecycle lifecycle, ContactStatus contactStatus,
            DeliveryStatus deliveryStatus, Instant receivedAt, Instant lastChangedAt, Instant deliveredAt) {
        this.agreement = agreement;
        this.lifecycle = lifecycle;
        this.contactStatus = contactStatus;
        this.deliveryStatus = deliveryStatus;
        this.receivedAt = receivedAt;
        this.lastChangedAt = lastChangedAt;
        this.deliveredAt = deliveredAt;
    }

    public static ManualInquiryState received(InquiryAgreement agreement, Instant at) {
        if (agreement == null || at == null || agreement.consentedAt().isAfter(at)) {
            throw new IllegalArgumentException("Invalid inquiry receipt context");
        }
        return new ManualInquiryState(agreement, Lifecycle.ACTIVE, ContactStatus.UNVERIFIED,
                DeliveryStatus.NOT_DELIVERED, at, at, null);
    }

    public ManualInquiryState contactChecked(boolean reachable, Instant at) {
        requirePendingAt(at);
        return copy(lifecycle, reachable ? ContactStatus.REACHABLE : ContactStatus.UNREACHABLE,
                deliveryStatus, at, deliveredAt);
    }

    public ManualInquiryState deliveredTo(long recipientBusinessId, Instant at) {
        requirePendingAt(at);
        if (recipientBusinessId <= 0 || recipientBusinessId != agreement.recipientBusinessId()) {
            throw new IllegalArgumentException("Recipient does not match inquiry agreement");
        }
        if (contactStatus != ContactStatus.REACHABLE) {
            throw new IllegalStateException("Contact reachability has not been confirmed");
        }
        return copy(lifecycle, contactStatus, DeliveryStatus.DELIVERED, at, at);
    }

    public ManualInquiryState cancelled(Instant at) {
        return end(Lifecycle.CANCELLED, at);
    }

    public ManualInquiryState withdrawn(Instant at) {
        return end(Lifecycle.WITHDRAWN, at);
    }

    public ManualInquiryState expired(Instant at) {
        requireTime(at);
        if (lifecycle == Lifecycle.EXPIRED) return this;
        requireActive();
        if (deliveryStatus != DeliveryStatus.NOT_DELIVERED || at.isBefore(unprocessedExpiresAt())) {
            throw new IllegalStateException("Inquiry is not eligible for unprocessed expiry");
        }
        return copy(Lifecycle.EXPIRED, contactStatus, deliveryStatus, at, deliveredAt);
    }

    private ManualInquiryState end(Lifecycle target, Instant at) {
        requireTime(at);
        if (lifecycle == target) return this;
        requireActive();
        return copy(target, contactStatus, deliveryStatus, at, deliveredAt);
    }

    private void requirePendingAt(Instant at) {
        requireTime(at);
        requireActive();
        if (deliveryStatus != DeliveryStatus.NOT_DELIVERED || !at.isBefore(unprocessedExpiresAt())) {
            throw new IllegalStateException("Inquiry is no longer pending delivery");
        }
    }

    private void requireTime(Instant at) {
        if (at == null || at.isBefore(lastChangedAt)) {
            throw new IllegalArgumentException("Invalid inquiry transition time");
        }
    }

    private void requireActive() {
        if (lifecycle != Lifecycle.ACTIVE) throw new IllegalStateException("Inquiry has ended");
    }

    private ManualInquiryState copy(Lifecycle nextLifecycle, ContactStatus nextContact,
            DeliveryStatus nextDelivery, Instant at, Instant deliveryTime) {
        return new ManualInquiryState(agreement, nextLifecycle, nextContact, nextDelivery, receivedAt, at, deliveryTime);
    }

    /** Delivery is an immutable historical fact, not proof of recipient-side deletion. */
    public boolean requiresRecipientDeletionFollowUp() {
        return deliveryStatus == DeliveryStatus.DELIVERED
                && (lifecycle == Lifecycle.CANCELLED || lifecycle == Lifecycle.WITHDRAWN);
    }

    public InquiryAgreement agreement() { return agreement; }
    public Lifecycle lifecycle() { return lifecycle; }
    public ContactStatus contactStatus() { return contactStatus; }
    public DeliveryStatus deliveryStatus() { return deliveryStatus; }
    public Instant receivedAt() { return receivedAt; }
    public Instant lastChangedAt() { return lastChangedAt; }
    public Instant deliveredAt() { return deliveredAt; }
    public Instant unprocessedExpiresAt() { return receivedAt.plus(UNPROCESSED_LIMIT); }
}
