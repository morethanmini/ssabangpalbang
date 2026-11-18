package com.ssafy.ssabangpalbang.loan.controller;

import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import com.ssafy.ssabangpalbang.loan.dto.RepaymentEstimateRequest;
import com.ssafy.ssabangpalbang.loan.dto.RepaymentEstimateResponse;
import com.ssafy.ssabangpalbang.loan.service.RepaymentEstimateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 월 상환액 계산 API(BE-007 2단계, <b>계약 DRAFT</b>). FE-002·003과 계약이 합의되기 전에는 켜지 않는다:
 * {@code loan.repayment-api.enabled=true}일 때만 빈이 만들어지고, 기본값(꺼짐)에서는 경로 자체가 없다.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/loan/repayment-estimates")
@ConditionalOnProperty(prefix = "loan.repayment-api", name = "enabled", havingValue = "true")
@Tag(name = "월 상환액 계산", description = "BE-007 2단계 초안. 승인·한도를 보장하지 않으며 입력은 저장하지 않습니다.")
public class RepaymentEstimateController {

    private final RepaymentEstimateService service;

    @PostMapping
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "월 상환액 계산",
            description = "원리금균등·원금균등 상환액을 서버에서 계산한다. 한도(LTV·DSR)는 검증된 규칙이 없어 제공하지 않는다.")
    public ApiResponse<RepaymentEstimateResponse> estimate(@Valid @RequestBody RepaymentEstimateRequest request) {
        return ApiResponse.success(Code.ESTIMATE_SUCCESS, service.estimate(request));
    }

    private enum Code implements ResponseCode {
        ESTIMATE_SUCCESS("REPAYMENT_ESTIMATE_SUCCESS", "월 상환액을 계산했습니다.");

        private final String code;
        private final String message;

        Code(String code, String message) {
            this.code = code;
            this.message = message;
        }

        @Override
        public String getCode() {
            return code;
        }

        @Override
        public String getMessage() {
            return message;
        }
    }
}
