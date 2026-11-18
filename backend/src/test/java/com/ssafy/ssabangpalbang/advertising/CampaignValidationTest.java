package com.ssafy.ssabangpalbang.advertising;

import com.ssafy.ssabangpalbang.advertising.domain.CampaignPlacement;
import com.ssafy.ssabangpalbang.advertising.domain.CampaignType;
import com.ssafy.ssabangpalbang.advertising.dto.CampaignDetails;
import com.ssafy.ssabangpalbang.advertising.service.CampaignFingerprint;
import com.ssafy.ssabangpalbang.advertising.service.CampaignValidation;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.*;
import static com.ssafy.ssabangpalbang.advertising.CampaignFixtures.*;

class CampaignValidationTest {
    @Test
    void draftAllowsIncompleteButSubmissionRequiresEvidence() {
        CampaignDetails incomplete = details(b -> {
            b.type=null; b.siteName=" "; b.address=null; b.latitude=null; b.longitude=null;
            b.regionCode=null; b.placements=null; b.title=null; b.description=null; b.landingUrl=null;
            b.publicContact=null; b.supply=null; b.price=null; b.material=null; b.contract=null;
            b.startsAt=null; b.endsAt=null;
        });
        assertThatCode(() -> CampaignValidation.validateDraft(incomplete)).doesNotThrowAnyException();
        assertThatThrownBy(() -> CampaignValidation.validateSubmission(incomplete,NOW)).isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @ValueSource(strings={"http://example.com", "https://user:password@example.com/", "https://example.com:8443/",
            "https://localhost/", "https://127.0.0.1/", "https://10.0.0.1/", "https://[::1]/", "https://169.254.169.254/",
            "https://192.168.1.1/", "https://172.16.0.1/", "https://2130706433/", "https://a.local/"})
    void draftRejectsUnsafeOrNonHttpsUrls(String url) {
        assertThatThrownBy(() -> CampaignValidation.validateDraft(details(b -> b.landingUrl=url)))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @ValueSource(doubles={Double.NaN, Double.POSITIVE_INFINITY, -91, 91})
    void draftRejectsInvalidLatitude(double value) {
        assertThatThrownBy(() -> CampaignValidation.validateDraft(details(b -> b.latitude=value)))
                .isInstanceOf(BusinessException.class);
    }

    @ParameterizedTest
    @ValueSource(strings={"11999","11000","41135","11abc"})
    void draftRejectsCodesThatOnlyLookLikeSeoul(String code) {
        assertThatThrownBy(() -> CampaignValidation.validateDraft(details(b -> b.regionCode=code)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void draftRejectsNegativeFractionalAndReversedAmounts() {
        for (BigDecimal amount : List.of(new BigDecimal("-1"),new BigDecimal("0.5"))) {
            assertThatThrownBy(() -> CampaignValidation.validateDraft(details(b -> b.budgetWon=amount)))
                    .isInstanceOf(BusinessException.class);
        }
        assertThatThrownBy(() -> CampaignValidation.validateDraft(details(b -> b.price=
                new CampaignDetails.Price(new BigDecimal("2"),BigDecimal.ONE,"basis",LocalDate.of(2026,10,20),"source"))))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void submissionRequiresSourceRightsAndContractDates() {
        assertThatCode(() -> CampaignValidation.validateSubmission(complete(),NOW)).doesNotThrowAnyException();
        assertThatThrownBy(() -> CampaignValidation.validateSubmission(details(b -> b.material=
                new CampaignDetails.Material("creative-1",null)),NOW)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CampaignValidation.validateSubmission(details(b -> b.contract=
                new CampaignDetails.Contract("contract-1","v1",START,END.minusSeconds(1))),NOW)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CampaignValidation.validateSubmission(details(b -> b.price=
                new CampaignDetails.Price(BigDecimal.ONE,BigDecimal.TEN,"basis",LocalDate.of(2026,10,24),"source")),NOW))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CampaignValidation.validateSubmission(details(b -> {
            b.type=CampaignType.UNSOLD; b.supply=new CampaignDetails.Supply(100,0,LocalDate.of(2026,10,20),"source");
        }),NOW)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> CampaignValidation.validateSubmission(details(b -> b.endsAt=START),NOW))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void fingerprintNormalizesWhitespaceAndSetOrderButIncludesBusiness() {
        CampaignDetails first=details(b -> b.placements=new LinkedHashSet<>(List.of(CampaignPlacement.MAP,CampaignPlacement.LIST)));
        CampaignDetails second=details(b -> {
            b.siteName="  서울 테스트 분양 현장  ";
            b.placements=new LinkedHashSet<>(List.of(CampaignPlacement.LIST,CampaignPlacement.MAP));
        });
        assertThat(CampaignFingerprint.of(10L,first)).isEqualTo(CampaignFingerprint.of(10L,second));
        assertThat(CampaignFingerprint.of(11L,first)).isNotEqualTo(CampaignFingerprint.of(10L,first));
        assertThat(CampaignFingerprint.of(10L,first)).isNotEqualTo(CampaignFingerprint.of(10L,details(b -> b.title="다른 광고")));
    }
}
