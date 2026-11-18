package com.ssafy.ssabangpalbang.inquiry;

import com.ssafy.ssabangpalbang.inquiry.domain.InquiryAgreement;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import com.ssafy.ssabangpalbang.inquiry.domain.ManualInquiryState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.function.BiFunction;
import java.util.stream.Stream;

import static com.ssafy.ssabangpalbang.inquiry.domain.ManualInquiryState.*;
import static org.assertj.core.api.Assertions.*;

class ManualInquiryStateTest {
    private static final Instant NOW = Instant.parse("2026-10-28T00:00:00Z");
    private static final Instant EXPIRY = Instant.parse("2026-11-27T00:00:00Z");

    private ManualInquiryState received() {
        return ManualInquiryState.received(new InquiryAgreement(101, InquiryKind.PRESALE, "test-v1", NOW), NOW);
    }

    private ManualInquiryState delivered() {
        return received().contactChecked(true, NOW.plusSeconds(1)).deliveredTo(101, NOW.plusSeconds(2));
    }

    @Test
    void startsUnverifiedAndUndeliveredWithThirtyDayUnprocessedLimit() {
        var state = received();
        assertThat(state.lifecycle()).isEqualTo(Lifecycle.ACTIVE);
        assertThat(state.contactStatus()).isEqualTo(ContactStatus.UNVERIFIED);
        assertThat(state.deliveryStatus()).isEqualTo(DeliveryStatus.NOT_DELIVERED);
        assertThat(state.deliveredAt()).isNull();
        assertThat(state.receivedAt()).isEqualTo(NOW);
        assertThat(state.lastChangedAt()).isEqualTo(NOW);
        assertThat(state.unprocessedExpiresAt()).isEqualTo(EXPIRY);
        assertThat(state.requiresRecipientDeletionFollowUp()).isFalse();
    }

    @Test
    void rejectsMissingAgreementOrReceiptTimeAndFutureConsent() {
        assertThatIllegalArgumentException().isThrownBy(() -> ManualInquiryState.received(null, NOW));
        assertThatIllegalArgumentException().isThrownBy(() -> ManualInquiryState.received(received().agreement(), null));
        assertThatIllegalArgumentException().isThrownBy(() -> ManualInquiryState.received(
                new InquiryAgreement(101, InquiryKind.INTERIOR, "test-v1", NOW.plusNanos(1)), NOW));
    }

    @Test
    void refusesUnverifiedOrUnreachableDeliveryButAllowsARecheck() {
        var original = received();
        assertThatIllegalStateException().isThrownBy(() -> original.deliveredTo(101, NOW));
        var failed = original.contactChecked(false, NOW.plusSeconds(1));
        assertThat(failed.contactStatus()).isEqualTo(ContactStatus.UNREACHABLE);
        assertThatIllegalStateException().isThrownBy(() -> failed.deliveredTo(101, NOW.plusSeconds(2)));
        var checked = failed.contactChecked(true, NOW.plusSeconds(3));
        assertThat(checked.contactStatus()).isEqualTo(ContactStatus.REACHABLE);
        assertThat(checked.deliveryStatus()).isEqualTo(DeliveryStatus.NOT_DELIVERED);
        assertThat(original.contactStatus()).isEqualTo(ContactStatus.UNVERIFIED);
        assertThat(failed.contactStatus()).isEqualTo(ContactStatus.UNREACHABLE);
    }

    @Test
    void onlyChosenRecipientCanBeDeliveredToAndRecordIsImmutable() {
        var checked = received().contactChecked(true, NOW);
        assertThatIllegalArgumentException().isThrownBy(() -> checked.deliveredTo(102, NOW));
        assertThatIllegalArgumentException().isThrownBy(() -> checked.deliveredTo(0, NOW));
        var result = checked.deliveredTo(101, NOW.plusSeconds(1));
        assertThat(result.deliveryStatus()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(result.deliveredAt()).isEqualTo(NOW.plusSeconds(1));
        assertThat(result.agreement()).isEqualTo(checked.agreement());
        assertThat(checked.deliveredAt()).isNull();
        assertThat(checked.deliveryStatus()).isEqualTo(DeliveryStatus.NOT_DELIVERED);
        assertThat(result.requiresRecipientDeletionFollowUp()).isFalse();
    }

    @Test
    void rejectsRepeatDeliveryAndContactEditsAfterDelivery() {
        var state = delivered();
        assertThatIllegalStateException().isThrownBy(() -> state.deliveredTo(101, NOW.plusSeconds(3)));
        assertThatIllegalStateException().isThrownBy(() -> state.contactChecked(false, NOW.plusSeconds(3)));
        assertThatIllegalStateException().isThrownBy(() -> state.contactChecked(true, NOW.plusSeconds(3)));
    }

    @ValueSource(booleans = {false, true})
    @ParameterizedTest
    void cancellationOrWithdrawalDoesNotEraseDeliveryFacts(boolean withdraw) {
        var before = withdraw ? received().withdrawn(NOW) : received().cancelled(NOW);
        assertThat(before.requiresRecipientDeletionFollowUp()).isFalse();
        assertThat(before.deliveredAt()).isNull();
        var after = withdraw ? delivered().withdrawn(NOW.plusSeconds(3)) : delivered().cancelled(NOW.plusSeconds(3));
        assertThat(after.lifecycle()).isEqualTo(withdraw ? Lifecycle.WITHDRAWN : Lifecycle.CANCELLED);
        assertThat(after.deliveryStatus()).isEqualTo(DeliveryStatus.DELIVERED);
        assertThat(after.deliveredAt()).isEqualTo(NOW.plusSeconds(2));
        assertThat(after.agreement().recipientBusinessId()).isEqualTo(101);
        assertThat(after.requiresRecipientDeletionFollowUp()).isTrue();
    }

    @ValueSource(strings = {"CANCELLED", "WITHDRAWN", "EXPIRED"})
    @ParameterizedTest
    void terminalStatesRejectWorkAndOtherEndingsButAllowSameEnding(String terminal) {
        var state = switch (terminal) {
            case "CANCELLED" -> received().cancelled(NOW);
            case "WITHDRAWN" -> received().withdrawn(NOW);
            default -> received().expired(EXPIRY);
        };
        assertThatIllegalStateException().isThrownBy(() -> state.contactChecked(true, EXPIRY));
        assertThatIllegalStateException().isThrownBy(() -> state.deliveredTo(101, EXPIRY));
        var repeat = switch (terminal) {
            case "CANCELLED" -> state.cancelled(EXPIRY);
            case "WITHDRAWN" -> state.withdrawn(EXPIRY);
            default -> state.expired(EXPIRY);
        };
        assertThat(repeat).isSameAs(state);
        if (!terminal.equals("CANCELLED")) assertThatIllegalStateException().isThrownBy(() -> state.cancelled(EXPIRY));
        if (!terminal.equals("WITHDRAWN")) assertThatIllegalStateException().isThrownBy(() -> state.withdrawn(EXPIRY));
        if (!terminal.equals("EXPIRED")) assertThatIllegalStateException().isThrownBy(() -> state.expired(EXPIRY));
    }

    static Stream<BiFunction<ManualInquiryState, Instant, ManualInquiryState>> actions() {
        return Stream.of((s, t) -> s.contactChecked(true, t), (s, t) -> s.deliveredTo(101, t),
                ManualInquiryState::cancelled, ManualInquiryState::withdrawn, ManualInquiryState::expired);
    }

    @MethodSource("actions")
    @ParameterizedTest
    void rejectsMissingOrBackwardsTransitionTime(BiFunction<ManualInquiryState, Instant, ManualInquiryState> action) {
        var checked = received().contactChecked(true, NOW.plusSeconds(1));
        assertThatIllegalArgumentException().isThrownBy(() -> action.apply(checked, null));
        assertThatIllegalArgumentException().isThrownBy(() -> action.apply(checked, NOW));
    }

    @Test
    void allowsWorkJustBeforeThirtyDaysButRefusesAtExactBoundaryWithoutExpiryJob() {
        var state = received();
        assertThat(state.contactChecked(true, EXPIRY.minusNanos(1)).deliveredTo(101, EXPIRY.minusNanos(1))
                .deliveryStatus()).isEqualTo(DeliveryStatus.DELIVERED);
        var checked = state.contactChecked(true, NOW);
        for (Instant at : new Instant[]{EXPIRY, EXPIRY.plusNanos(1)}) {
            assertThatIllegalStateException().isThrownBy(() -> state.contactChecked(true, at));
            assertThatIllegalStateException().isThrownBy(() -> checked.deliveredTo(101, at));
        }
    }

    @Test
    void expiryIsForUndeliveredRequestsOnlyAndBeginsAtThirtyDays() {
        assertThatIllegalStateException().isThrownBy(() -> received().expired(EXPIRY.minusNanos(1)));
        var expired = received().expired(EXPIRY);
        assertThat(expired.lifecycle()).isEqualTo(Lifecycle.EXPIRED);
        assertThat(expired.lastChangedAt()).isEqualTo(EXPIRY);
        assertThat(expired.deliveryStatus()).isEqualTo(DeliveryStatus.NOT_DELIVERED);
        assertThat(expired.requiresRecipientDeletionFollowUp()).isFalse();
        assertThatIllegalStateException().isThrownBy(() -> delivered().expired(EXPIRY));
        assertThat(delivered().withdrawn(EXPIRY).requiresRecipientDeletionFollowUp()).isTrue();
    }
}
