package com.ssafy.ssabangpalbang.inquiry;

import com.ssafy.ssabangpalbang.inquiry.domain.InquiryAgreement;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.*;

class InquiryAgreementTest {
    private static final Instant NOW = Instant.parse("2026-10-28T00:00:00Z");

    @EnumSource(InquiryKind.class)
    @ParameterizedTest
    void preservesChosenRecipientAndConsentContext(InquiryKind kind) {
        var agreement = new InquiryAgreement(101, kind, "test-v1", NOW);
        assertThat(agreement.recipientBusinessId()).isEqualTo(101);
        assertThat(agreement.kind()).isEqualTo(kind);
        assertThat(agreement.consentVersion()).isEqualTo("test-v1");
        assertThat(agreement.consentedAt()).isEqualTo(NOW);
    }

    @ValueSource(longs = {0, -1, Long.MIN_VALUE})
    @ParameterizedTest
    void rejectsInvalidRecipient(long id) {
        assertThatIllegalArgumentException().isThrownBy(
                () -> new InquiryAgreement(id, InquiryKind.PRESALE, "test-v1", NOW));
    }

    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\n", "　"})
    @ParameterizedTest
    void rejectsMissingVersionWithoutEchoingInput(String version) {
        assertThatIllegalArgumentException().isThrownBy(
                () -> new InquiryAgreement(101, InquiryKind.PRESALE, version, NOW));
    }

    @Test
    void rejectsOversizedVersionWithoutEchoingInput() {
        String version = "synthetic-untrusted-value-".repeat(5);
        assertThatIllegalArgumentException().isThrownBy(
                () -> new InquiryAgreement(101, InquiryKind.PRESALE, version, NOW))
                .withMessageNotContaining(version);
    }

    @Test
    void acceptsMaximumVersionLength() {
        assertThat(new InquiryAgreement(101, InquiryKind.PRESALE, "v".repeat(100), NOW)
                .consentVersion()).hasSize(100);
    }

    @Test
    void rejectsMissingKindAndTime() {
        assertThatIllegalArgumentException().isThrownBy(
                () -> new InquiryAgreement(101, null, "test-v1", NOW));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new InquiryAgreement(101, InquiryKind.MOVING, "test-v1", null));
    }
}
