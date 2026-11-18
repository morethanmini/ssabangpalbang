package com.ssafy.ssabangpalbang.loan.controller;

import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.response.ResponseCode;
import com.ssafy.ssabangpalbang.loan.dto.PolicyLoanCheckRequest;
import com.ssafy.ssabangpalbang.loan.dto.PolicyLoanCheckResponse;
import com.ssafy.ssabangpalbang.loan.service.PolicyLoanCheckService;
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
 * 정책대출 조건 확인 API(BE-008, <b>계약 DRAFT</b>). FE-002·003과 응답 모양을 합의하기 전에는 켜지 않는다:
 * {@code loan.policy-loan-api.enabled=true}일 때만 빈이 만들어지고, 기본값(꺼짐)에서는 경로 자체가 없다.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/loan/policy-loan-checks")
@ConditionalOnProperty(prefix = "loan.policy-loan-api", name = "enabled", havingValue = "true")
@Tag(name = "정책대출 조건 확인", description = "BE-008 초안. 공식 안내 기준 참고용이며 승인·대출 가능을 보장하지 않습니다. 입력은 저장하지 않습니다.")
public class PolicyLoanCheckController {

    private final PolicyLoanCheckService service;

    @PostMapping
    @SecurityRequirement(name = "bearerAuth")
    @Operation(summary = "정책대출 조건 확인",
            description = "보금자리론·디딤돌대출 공식 요건과 입력 조건을 비교해 조건별 결과, 규칙 기준일, 공식 출처를 돌려준다.")
    public ApiResponse<PolicyLoanCheckResponse> check(@Valid @RequestBody PolicyLoanCheckRequest request) {
        return ApiResponse.success(Code.CHECK_SUCCESS, service.check(request));
    }

    private enum Code implements ResponseCode {
        CHECK_SUCCESS("POLICY_LOAN_CHECK_SUCCESS", "정책대출 조건을 확인했습니다.");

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
