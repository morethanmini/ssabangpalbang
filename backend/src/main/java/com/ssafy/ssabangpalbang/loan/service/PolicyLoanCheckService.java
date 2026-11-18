package com.ssafy.ssabangpalbang.loan.service;

import com.ssafy.ssabangpalbang.loan.domain.policy.PolicyLoanEvaluator;
import com.ssafy.ssabangpalbang.loan.domain.policy.PolicyLoanRuleCatalog;
import com.ssafy.ssabangpalbang.loan.dto.PolicyLoanCheckRequest;
import com.ssafy.ssabangpalbang.loan.dto.PolicyLoanCheckResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * 정책대출 조건 확인(BE-008). 규칙표({@link PolicyLoanRuleCatalog})와 입력을 비교만 한다.
 * 저장·로그·외부 호출·LLM 호출이 없다. 규칙 확인일이 {@code stale-after-days}보다 오래되면 결과를 "추가 확인 필요"로 낮춘다.
 */
@Service
public class PolicyLoanCheckService {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    private final Clock clock;
    private final int staleAfterDays;
    private final PolicyLoanEvaluator evaluator =
            new PolicyLoanEvaluator(PolicyLoanRuleCatalog.BOGEUMJARI, PolicyLoanRuleCatalog.DIDIMDOL);

    public PolicyLoanCheckService(
            Clock clock,
            @Value("${loan.policy-loan-api.stale-after-days:90}") int staleAfterDays
    ) {
        this.clock = clock;
        this.staleAfterDays = staleAfterDays;
    }

    public PolicyLoanCheckResponse check(PolicyLoanCheckRequest request) {
        LocalDate today = LocalDate.ofInstant(clock.instant(), SEOUL);
        return PolicyLoanCheckResponse.of(today, evaluator.evaluate(request.toApplicant(), today, staleAfterDays));
    }
}
