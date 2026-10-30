package com.ssafy.ssabangpalbang.moderation.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.moderation.repository.UgcRulesAgreementRepository;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static com.ssafy.ssabangpalbang.moderation.service.UgcRulesAgreementService.CURRENT_VERSION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class UgcRulesAgreementServiceTest {

    private final UgcRulesAgreementRepository repository = mock(UgcRulesAgreementRepository.class);
    private final UgcRulesAgreementService service = new UgcRulesAgreementService(repository);

    @Test
    void 현재_버전에_동의하지_않았으면_작성을_막고_앱이_띄울_버전을_준다() {
        when(repository.exists(7L, CURRENT_VERSION)).thenReturn(false);

        assertThatThrownBy(() -> service.requireAgreed(7L))
                .isInstanceOf(BusinessException.class)
                .satisfies(exception -> {
                    BusinessException business = (BusinessException) exception;
                    assertThat(business.getErrorCode()).isEqualTo(ErrorCode.UGC_RULES_AGREEMENT_REQUIRED);
                    assertThat(business.getData()).isEqualTo(Map.of("currentVersion", CURRENT_VERSION));
                });
    }

    @Test
    void 현재_버전에_동의했으면_통과한다() {
        when(repository.exists(7L, CURRENT_VERSION)).thenReturn(true);

        service.requireAgreed(7L);

        assertThat(service.getStatus(7L).agreed()).isTrue();
    }

    @Test
    void 현재_버전으로_동의하면_저장하고_다른_버전이면_저장하지_않고_409다() {
        assertThat(service.agree(7L, CURRENT_VERSION).agreed()).isTrue();
        verify(repository).insertIfAbsent(7L, CURRENT_VERSION);

        UgcRulesAgreementRepository untouched = mock(UgcRulesAgreementRepository.class);
        assertThatThrownBy(() -> new UgcRulesAgreementService(untouched).agree(7L, CURRENT_VERSION + 1))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.UGC_RULES_VERSION_MISMATCH);
        verifyNoInteractions(untouched);
    }
}
