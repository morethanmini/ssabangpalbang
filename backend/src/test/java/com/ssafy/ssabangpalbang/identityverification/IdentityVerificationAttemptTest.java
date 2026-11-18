package com.ssafy.ssabangpalbang.identityverification;

import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationAttempt;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationAttempt.Status;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider.LookupResult;
import com.ssafy.ssabangpalbang.identityverification.domain.IdentityVerificationProvider.ProviderStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.*;

class IdentityVerificationAttemptTest {
    private static final UUID REQUEST = UUID.fromString("00000000-0000-0000-0000-000000000123");
    private static final long MEMBER = 7;
    private static final String PROVIDER = "TEST_ONLY";
    private static final String REFERENCE = "synthetic-reference";
    private static final Instant CREATED = Instant.parse("2026-10-28T00:00:00Z");
    // Explicit fixture only; not a product TTL or reuse policy.
    private static final Instant EXPIRES = Instant.parse("2026-10-28T00:10:00Z");
    private static final Instant COMPLETED = Instant.parse("2026-10-28T00:01:00Z");
    private static final Instant NOW = Instant.parse("2026-10-28T00:02:00Z");

    @MethodSource("invalidAttempts")
    @ParameterizedTest
    void rejectsInvalidBindingWithoutExposingReference(Supplier<IdentityVerificationAttempt> factory) {
        assertThatIllegalArgumentException().isThrownBy(factory::get).withMessageNotContaining(REFERENCE);
    }

    static Stream<Supplier<IdentityVerificationAttempt>> invalidAttempts() {
        return Stream.of(
                () -> IdentityVerificationAttempt.pending(null, MEMBER, PROVIDER, REFERENCE, CREATED, EXPIRES),
                () -> IdentityVerificationAttempt.pending(REQUEST, 0, PROVIDER, REFERENCE, CREATED, EXPIRES),
                () -> IdentityVerificationAttempt.pending(REQUEST, -1, PROVIDER, REFERENCE, CREATED, EXPIRES),
                () -> IdentityVerificationAttempt.pending(REQUEST, MEMBER, PROVIDER, REFERENCE, null, EXPIRES),
                () -> IdentityVerificationAttempt.pending(REQUEST, MEMBER, PROVIDER, REFERENCE, CREATED, null),
                () -> IdentityVerificationAttempt.pending(REQUEST, MEMBER, PROVIDER, REFERENCE, CREATED, CREATED),
                () -> IdentityVerificationAttempt.pending(REQUEST, MEMBER, PROVIDER, REFERENCE, CREATED, CREATED.minusNanos(1)));
    }

    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n", "　"})
    @ParameterizedTest
    void rejectsMissingProviderOrReference(String value) {
        assertThatIllegalArgumentException().isThrownBy(
                () -> IdentityVerificationAttempt.pending(REQUEST, MEMBER, value, REFERENCE, CREATED, EXPIRES));
        assertThatIllegalArgumentException().isThrownBy(
                () -> IdentityVerificationAttempt.pending(REQUEST, MEMBER, PROVIDER, value, CREATED, EXPIRES));
    }

    @Test
    void acceptsServerLookupOnlyOnceAndPreservesCompletionTime() {
        var attempt = pending();
        var provider = successfulProvider(COMPLETED);
        assertThat(attempt.verifiedAt()).isEmpty();
        assertThat(attempt.verify(MEMBER, provider, NOW)).isTrue();
        assertThat(attempt.status()).isEqualTo(Status.VERIFIED);
        assertThat(attempt.verifiedAt()).contains(COMPLETED);
        assertThat(attempt.verify(MEMBER, provider, NOW)).isFalse();
        assertThat(provider.lookups).isEqualTo(1);
        assertThat(attempt.cancel()).isFalse();
        assertThat(attempt.status()).isEqualTo(Status.VERIFIED);
    }

    @ValueSource(longs = {0, -1, 8})
    @ParameterizedTest
    void rejectsOtherMemberBeforeLookupWithoutConsumingRequest(long caller) {
        var attempt = pending();
        var provider = successfulProvider(COMPLETED);
        assertThat(attempt.verify(caller, provider, NOW)).isFalse();
        assertThat(provider.lookups).isZero();
        assertThat(attempt.status()).isEqualTo(Status.PENDING);
        assertThat(attempt.verify(MEMBER, provider, NOW)).isTrue();
    }

    @Test
    void rejectsMissingOrWrongProviderWithoutConsumingRequest() {
        var attempt = pending();
        var wrong = new TestProvider("OTHER", success(COMPLETED));
        assertThat(attempt.verify(MEMBER, null, NOW)).isFalse();
        assertThat(attempt.verify(MEMBER, wrong, NOW)).isFalse();
        assertThat(wrong.lookups).isZero();
        assertThat(attempt.status()).isEqualTo(Status.PENDING);
        assertThat(attempt.verify(MEMBER, successfulProvider(COMPLETED), NOW)).isTrue();
    }

    @Test
    void rejectsInvalidServerTimeWithoutCallingProvider() {
        var attempt = pending();
        var provider = successfulProvider(COMPLETED);
        assertThatIllegalArgumentException().isThrownBy(() -> attempt.verify(MEMBER, provider, null))
                .withMessageNotContaining(REFERENCE);
        assertThatIllegalArgumentException().isThrownBy(() -> attempt.verify(MEMBER, provider, CREATED.minusNanos(1)))
                .withMessageNotContaining(REFERENCE);
        assertThat(provider.lookups).isZero();
        assertThat(attempt.status()).isEqualTo(Status.PENDING);
    }

    @ValueSource(longs = {0, 1})
    @ParameterizedTest
    void expiresAtDeadlineBeforeLookup(long nanosAfterDeadline) {
        var attempt = pending();
        var provider = successfulProvider(COMPLETED);
        assertThat(attempt.verify(MEMBER, provider, EXPIRES.plusNanos(nanosAfterDeadline))).isFalse();
        assertThat(attempt.status()).isEqualTo(Status.EXPIRED);
        assertThat(attempt.verifiedAt()).isEmpty();
        assertThat(attempt.verify(MEMBER, provider, NOW)).isFalse();
        assertThat(attempt.cancel()).isFalse();
        assertThat(provider.lookups).isZero();
    }

    @Test
    void acceptsJustBeforeExpiryAndCompletionAtCreation() {
        assertThat(pending().verify(MEMBER, successfulProvider(EXPIRES.minusNanos(1)), EXPIRES.minusNanos(1))).isTrue();
        assertThat(pending().verify(MEMBER, successfulProvider(CREATED), CREATED)).isTrue();
    }

    @MethodSource("invalidResults")
    @ParameterizedTest
    void failsClosedOnMalformedOrMismatchedLookup(LookupResult result) {
        var attempt = pending();
        var provider = new TestProvider(PROVIDER, result);
        assertThat(attempt.verify(MEMBER, provider, NOW)).isFalse();
        assertThat(attempt.status()).isEqualTo(Status.FAILED);
        assertThat(attempt.verifiedAt()).isEmpty();
        assertThat(attempt.verify(MEMBER, provider, NOW)).isFalse();
        assertThat(attempt.cancel()).isFalse();
        assertThat(provider.lookups).isEqualTo(1);
    }

    static Stream<Arguments> invalidResults() {
        return Stream.of(
                Arguments.of((Object) null),
                Arguments.of(new LookupResult("OTHER", REFERENCE, ProviderStatus.SUCCEEDED, COMPLETED)),
                Arguments.of(new LookupResult(null, REFERENCE, ProviderStatus.SUCCEEDED, COMPLETED)),
                Arguments.of(new LookupResult(PROVIDER, "other-synthetic-reference", ProviderStatus.SUCCEEDED, COMPLETED)),
                Arguments.of(new LookupResult(PROVIDER, null, ProviderStatus.SUCCEEDED, COMPLETED)),
                Arguments.of(new LookupResult(PROVIDER, REFERENCE, null, COMPLETED)),
                Arguments.of(new LookupResult(PROVIDER, REFERENCE, ProviderStatus.SUCCEEDED, null)),
                Arguments.of(success(CREATED.minusNanos(1))),
                Arguments.of(success(NOW.plusNanos(1))),
                Arguments.of(success(EXPIRES)));
    }

    @CsvSource({"PENDING,PENDING", "FAILED,FAILED", "CANCELLED,CANCELLED"})
    @ParameterizedTest
    void neverPromotesNonSuccessResults(ProviderStatus resultStatus, Status expected) {
        var attempt = pending();
        var provider = new TestProvider(PROVIDER, new LookupResult(PROVIDER, REFERENCE, resultStatus, null));
        assertThat(attempt.verify(MEMBER, provider, NOW)).isFalse();
        assertThat(attempt.status()).isEqualTo(expected);
        assertThat(attempt.verifiedAt()).isEmpty();
        provider.result = success(COMPLETED);
        assertThat(attempt.verify(MEMBER, provider, NOW)).isEqualTo(resultStatus == ProviderStatus.PENDING);
        assertThat(provider.lookups).isEqualTo(resultStatus == ProviderStatus.PENDING ? 2 : 1);
    }

    @Test
    void providerExceptionCannotEscapeOrCreateVerification() {
        var attempt = pending();
        var provider = successfulProvider(COMPLETED);
        provider.failure = new IllegalStateException(REFERENCE);
        assertThat(attempt.verify(MEMBER, provider, NOW)).isFalse();
        assertThat(attempt.status()).isEqualTo(Status.FAILED);
        assertThat(attempt.verifiedAt()).isEmpty();
        assertThat(attempt.verify(MEMBER, provider, NOW)).isFalse();
        assertThat(provider.lookups).isEqualTo(1);
    }

    @Test
    void cancellationPreventsEveryLaterLookup() {
        var attempt = pending();
        var provider = successfulProvider(COMPLETED);
        assertThat(attempt.cancel()).isTrue();
        assertThat(attempt.cancel()).isFalse();
        assertThat(attempt.verify(MEMBER, provider, NOW)).isFalse();
        assertThat(attempt.status()).isEqualTo(Status.CANCELLED);
        assertThat(attempt.verifiedAt()).isEmpty();
        assertThat(provider.lookups).isZero();
    }

    @Test
    void diagnosticStringsDoNotExposeRequestBindings() {
        assertThat(pending().toString()).doesNotContain(REFERENCE, REQUEST.toString());
        assertThat(success(COMPLETED).toString()).doesNotContain(REFERENCE);
    }

    @Test
    void concurrentVerificationOfSameInstanceCannotSucceedTwice() throws Exception {
        var attempt = pending();
        var provider = successfulProvider(COMPLETED);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> { start.await(); return attempt.verify(MEMBER, provider, NOW); });
            var second = pool.submit(() -> { start.await(); return attempt.verify(MEMBER, provider, NOW); });
            start.countDown();
            assertThat(Stream.of(first.get(5, TimeUnit.SECONDS), second.get(5, TimeUnit.SECONDS))
                    .filter(Boolean::booleanValue).count()).isEqualTo(1);
            assertThat(attempt.status()).isEqualTo(Status.VERIFIED);
            assertThat(provider.lookups).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    private static IdentityVerificationAttempt pending() {
        return IdentityVerificationAttempt.pending(REQUEST, MEMBER, PROVIDER, REFERENCE, CREATED, EXPIRES);
    }

    private static LookupResult success(Instant completedAt) {
        return new LookupResult(PROVIDER, REFERENCE, ProviderStatus.SUCCEEDED, completedAt);
    }

    private static TestProvider successfulProvider(Instant completedAt) {
        return new TestProvider(PROVIDER, success(completedAt));
    }

    /** No Spring registration and no real identity or provider data. */
    private static final class TestProvider implements IdentityVerificationProvider {
        private final String code;
        private LookupResult result;
        private RuntimeException failure;
        private int lookups;

        private TestProvider(String code, LookupResult result) { this.code = code; this.result = result; }
        @Override public String code() { return code; }
        @Override public LookupResult lookup(String reference) {
            assertThat(reference).isEqualTo(REFERENCE);
            lookups++;
            if (failure != null) throw failure;
            return result;
        }
    }
}
