package com.ssafy.ssabangpalbang.broker.controller;

import com.ssafy.ssabangpalbang.broker.dto.*;
import com.ssafy.ssabangpalbang.broker.response.BrokerResponseCode;
import com.ssafy.ssabangpalbang.broker.service.BrokerOfficeService;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController @RequiredArgsConstructor @Validated
@RequestMapping("/api/v1/admin/bm/broker-offices")
@Tag(name="관리자 중개사무소",description="BE-071 관리자 BM 세션 전용. 내부 수동 확인 기록이며 외부 광고 공개나 법적 인증 API가 아닙니다.")
public class AdminBrokerOfficeController {
    private final BrokerOfficeService service;
    @PostMapping @Operation(summary="계약 중개 사업자의 사무소 초안 등록",description="최초 201, 동일 요청 UUID와 본문 재시도 200. 사업자당 한 사무소.")
    public ResponseEntity<ApiResponse<BrokerOfficeResponse>> create(@Valid @RequestBody BrokerRequests.Create r) {
        var result=service.create(r);
        return ResponseEntity.status(result.alreadyCreated()?HttpStatus.OK:HttpStatus.CREATED).body(ApiResponse.success(
                result.alreadyCreated()?BrokerResponseCode.BROKER_ALREADY_CREATED:BrokerResponseCode.BROKER_CREATED,result.response()));
    }
    @GetMapping @Operation(summary="중개사무소 관리 목록",description="논리 삭제 제외. 서울만 지원, 내부 적격성과 외부 노출은 구분합니다.")
    public ApiResponse<BrokerOfficeResponse.Page<BrokerOfficeResponse>> list(@RequestParam(defaultValue="0") @Min(0) int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(BrokerResponseCode.BROKER_LIST_SUCCESS,service.list(page,size));
    }
    @GetMapping("/{officeId}") @Operation(summary="중개사무소 관리 상세")
    public ApiResponse<BrokerOfficeResponse> get(@PathVariable @Positive Long officeId) {
        return ApiResponse.success(BrokerResponseCode.BROKER_GET_SUCCESS,service.get(officeId));
    }
    @PutMapping("/{officeId}") @Operation(summary="사무소 정보 전체 교체",description="현재 version과 사유 필요. 이전 확인을 해제하고 DRAFT로 돌아갑니다.")
    public ApiResponse<BrokerOfficeResponse> update(@PathVariable @Positive Long officeId,@Valid @RequestBody BrokerRequests.Update r) {
        return ApiResponse.success(BrokerResponseCode.BROKER_UPDATED,service.update(officeId,r));
    }
    @PatchMapping("/{officeId}/status") @Operation(summary="검토 제출·중지·만료",description="VERIFIED 직접 전환 불가. 확인은 reviews 경로만 허용합니다.")
    public ApiResponse<BrokerOfficeResponse> status(@PathVariable @Positive Long officeId,@Valid @RequestBody BrokerRequests.Status r) {
        return ApiResponse.success(BrokerResponseCode.BROKER_STATUS_CHANGED,service.changeStatus(officeId,r));
    }
    @PostMapping("/{officeId}/reviews") @Operation(summary="사무소 확인·보완·반려",description="사무소/사업자 version과 확인 근거·확인일 필요. 확인 시 네 checks가 모두 true여야 합니다.")
    public ApiResponse<BrokerOfficeResponse> review(@PathVariable @Positive Long officeId,@Valid @RequestBody BrokerRequests.Review r) {
        return ApiResponse.success(BrokerResponseCode.BROKER_REVIEWED,service.review(officeId,r));
    }
    @DeleteMapping("/{officeId}") @Operation(summary="사무소 논리 삭제",description="이력/근거를 보존하며 공개 노출에서 제외합니다. 복원하지 않습니다.")
    public ApiResponse<Void> delete(@PathVariable @Positive Long officeId,@Valid @RequestBody BrokerRequests.Delete r) {
        service.delete(officeId,r);return ApiResponse.success(BrokerResponseCode.BROKER_DELETED);
    }
    @GetMapping("/{officeId}/audits") @Operation(summary="비공개 사무소 변경 이력",description="삭제된 사무소도 관리자에게 이력을 제공합니다.")
    public ApiResponse<BrokerOfficeResponse.Page<BrokerOfficeResponse.Audit>> audits(@PathVariable @Positive Long officeId,
            @RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(BrokerResponseCode.BROKER_AUDIT_SUCCESS,service.audits(officeId,page,size));
    }
}
