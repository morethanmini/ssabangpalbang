package com.ssafy.ssabangpalbang.listing.service;

import com.ssafy.ssabangpalbang.listing.domain.ListingStatus;
import com.ssafy.ssabangpalbang.listing.dto.ListingLifecycle;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import static org.assertj.core.api.Assertions.*;

class ListingLifecyclePolicyTest {
    static final Instant NOW=Instant.parse("2026-11-04T03:00:00Z");
    ListingLifecycle lifecycle(ListingLifecycle.State state,Instant due,Instant end) {
        return new ListingLifecycle(state,due,end,null,null,null,false);
    }
    @Test void legacyMissingFactsDoNotInventAnExpiryOrHideAnApprovedListing() {
        assertThat(ListingLifecyclePolicy.blockers(null,NOW)).isEmpty();
        assertThat(ListingLifecyclePolicy.blockers(ListingLifecycle.empty(),NOW)).isEmpty();
        assertThat(ListingLifecyclePolicy.effectiveState(ListingStatus.ACTIVE,null,null,NOW)).isEqualTo("ACTIVE");
        assertThat(ListingLifecyclePolicy.validUntil(null,null)).isNull();
    }
    @Test void expiryIsExclusiveAtTheExactServerInstant() {
        var l=lifecycle(ListingLifecycle.State.AVAILABLE,null,NOW);
        assertThat(ListingLifecyclePolicy.blockers(l,NOW.minusNanos(1))).isEmpty();
        assertThat(ListingLifecyclePolicy.blockers(l,NOW)).containsExactly("LISTING_EXPIRED");
        assertThat(ListingLifecyclePolicy.effectiveState(ListingStatus.ACTIVE,null,l,NOW)).isEqualTo("EXPIRED");
    }
    @Test void explicitRequestHidesImmediatelyAndMissingReconfirmationAtDeadlineAlsoHides() {
        assertThat(ListingLifecyclePolicy.blockers(lifecycle(ListingLifecycle.State.NEEDS_CONFIRMATION,NOW.plusSeconds(60),null),NOW))
            .containsExactly("LISTING_CONFIRMATION_REQUIRED");
        var available=lifecycle(ListingLifecycle.State.AVAILABLE,NOW,null);
        assertThat(ListingLifecyclePolicy.blockers(available,NOW.minusNanos(1))).isEmpty();
        assertThat(ListingLifecyclePolicy.blockers(available,NOW)).containsExactly("LISTING_CONFIRMATION_REQUIRED");
        assertThat(ListingLifecyclePolicy.effectiveState(ListingStatus.ACTIVE,null,available,NOW)).isEqualTo("NEEDS_CONFIRMATION");
    }
    @Test void terminalCompletionCannotLookActiveEvenWhenApprovalWasOnceValid() {
        var l=lifecycle(ListingLifecycle.State.COMPLETED,null,null);
        assertThat(ListingLifecyclePolicy.blockers(l,NOW)).containsExactly("LISTING_COMPLETED");
        assertThat(ListingLifecyclePolicy.effectiveState(ListingStatus.SUSPENDED,null,l,NOW)).isEqualTo("COMPLETED");
    }
    @Test void explicitExpiryDoesNotWaitForAFutureDeadline() {
        assertThat(ListingLifecyclePolicy.blockers(lifecycle(ListingLifecycle.State.EXPIRED,null,NOW.plusSeconds(60)),NOW))
            .containsExactly("LISTING_EXPIRED");
    }
    @Test void publicValidityIsCappedByEveryApplicableDeadline() {
        var l=lifecycle(ListingLifecycle.State.AVAILABLE,NOW.plusSeconds(3),NOW.plusSeconds(8));
        assertThat(ListingLifecyclePolicy.validUntil(NOW.plusSeconds(10),l)).isEqualTo(Instant.parse("2026-11-04T03:00:03Z"));
        assertThat(ListingLifecyclePolicy.validUntil(NOW.plusSeconds(1),l)).isEqualTo(Instant.parse("2026-11-04T03:00:01Z"));
        assertThat(ListingLifecyclePolicy.validUntil(null,l)).isEqualTo(Instant.parse("2026-11-04T03:00:03Z"));
    }
    @Test void deletedAndUnreviewedStatesAreNeverReportedAsActive() {
        assertThat(ListingLifecyclePolicy.effectiveState(ListingStatus.ACTIVE,NOW,ListingLifecycle.empty(),NOW)).isEqualTo("DELETED");
        assertThat(ListingLifecyclePolicy.effectiveState(ListingStatus.DRAFT,null,ListingLifecycle.empty(),NOW)).isEqualTo("DRAFT");
        assertThat(ListingLifecyclePolicy.effectiveState(ListingStatus.SUSPENDED,null,ListingLifecycle.empty(),NOW)).isEqualTo("SUSPENDED");
    }
}
