package com.ssafy.ssabangpalbang.loan.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.loan.domain.RepaymentCalculator;
import com.ssafy.ssabangpalbang.loan.domain.RepaymentInstallment;
import com.ssafy.ssabangpalbang.loan.domain.RepaymentSchedule;
import com.ssafy.ssabangpalbang.loan.dto.RepaymentEstimateRequest;
import com.ssafy.ssabangpalbang.loan.dto.RepaymentEstimateResponse;
import com.ssafy.ssabangpalbang.loan.dto.RepaymentEstimateResponse.Installment;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/**
 * 서버에서 결정적으로 월 상환액을 계산해 돌려준다(BE-007 2단계). 계산은 {@link RepaymentCalculator}가 하고,
 * 이 서비스는 입력 검증과 응답 변환만 한다. 저장·로그·외부 호출이 없다.
 */
@Service
public class RepaymentEstimateService {

    public RepaymentEstimateResponse estimate(RepaymentEstimateRequest request) {
        RepaymentSchedule schedule;
        try {
            schedule = RepaymentCalculator.calculate(
                    request.method(),
                    BigDecimal.valueOf(request.principalWon()),
                    request.annualRatePercent(),
                    request.months());
        } catch (IllegalArgumentException exception) {
            // 입력 값은 메시지에 싣지 않는다.
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        List<RepaymentInstallment> rows = schedule.rows();
        List<Installment> installments = request.wantsSchedule()
                ? rows.stream().map(RepaymentEstimateService::toInstallment).toList()
                : List.of();
        return new RepaymentEstimateResponse(
                schedule.method(),
                request.principalWon(),
                request.annualRatePercent(),
                schedule.months(),
                won(schedule.firstPayment()),
                won(rows.get(rows.size() - 1).payment()),
                won(schedule.totalPayment()),
                won(schedule.totalInterest()),
                installments,
                RepaymentEstimateResponse.Limit.unavailable(),
                RepaymentEstimateResponse.Notices.standard());
    }

    private static Installment toInstallment(RepaymentInstallment row) {
        return new Installment(row.number(), won(row.payment()), won(row.principal()),
                won(row.interest()), won(row.remainingBalance()));
    }

    private static long won(BigDecimal value) {
        return value.longValueExact();
    }
}
