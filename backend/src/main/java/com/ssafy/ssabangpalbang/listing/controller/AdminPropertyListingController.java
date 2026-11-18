package com.ssafy.ssabangpalbang.listing.controller;

import com.ssafy.ssabangpalbang.listing.domain.ListingStatus;
import com.ssafy.ssabangpalbang.listing.dto.*;
import com.ssafy.ssabangpalbang.listing.response.ListingResponseCode;
import com.ssafy.ssabangpalbang.listing.service.PropertyListingService;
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
@RequestMapping("/api/v1/admin/bm/listings")
@Tag(name="관리자 아파트 매물",description="BE-071 BM 관리자 세션 전용. 제공받은 호가 자료의 내부 검수이며 공개 노출/실거래/문의 API가 아닙니다.")
public class AdminPropertyListingController {
    private final PropertyListingService service;
    @PostMapping @Operation(summary="계약 중개사무소 매물 초안 등록",description="officeId와 원본 sourceReference는 불변. 최초201/같은 관리자·UUID·본문 재시도200. 원본번호 중복409.")
    public ResponseEntity<ApiResponse<ListingResponse>> create(@Valid @RequestBody ListingRequests.Create r) {
        var result=service.create(r);
        return ResponseEntity.status(result.alreadyCreated()?HttpStatus.OK:HttpStatus.CREATED).body(ApiResponse.success(
                result.alreadyCreated()?ListingResponseCode.LISTING_ALREADY_CREATED:ListingResponseCode.LISTING_CREATED,result.response()));
    }
    @GetMapping("/apartments") @Operation(summary="매물 연결용 서울 단지 검색",description="BM 권한으로 단지명·주소를 검색합니다. 최대 20건, 고르는 데 필요한 값만 반환합니다.")
    public ApiResponse<java.util.List<com.ssafy.ssabangpalbang.listing.repository.PropertyListingRepository.ApartmentOption>> searchApartments(
            @RequestParam(required=false) @jakarta.validation.constraints.Size(max=100) String keyword) {
        return ApiResponse.success(ListingResponseCode.LISTING_APARTMENT_SEARCH_SUCCESS,service.searchApartments(keyword));
    }
    @GetMapping @Operation(summary="관리 매물 목록",description="기본 논리 삭제 제외, BM 관리자 includeDeleted=true에서만 삭제 포함. 사무소·아파트·거래유형·검수 상태 필터. id DESC, 제한된 페이지.")
    public ApiResponse<ListingResponse.Page<ListingResponse>> list(@RequestParam(required=false) @Positive Long officeId,
            @RequestParam(required=false) @Positive Long apartmentId,@RequestParam(required=false) ListingContent.TradeType tradeType,
            @RequestParam(required=false) ListingStatus status,@RequestParam(defaultValue="false") boolean includeDeleted,@RequestParam(defaultValue="0") @Min(0) int page,
            @RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(ListingResponseCode.LISTING_LIST_SUCCESS,service.list(officeId,apartmentId,tradeType,status,includeDeleted,page,size));
    }
    @GetMapping("/{listingId}") @Operation(summary="관리 매물 상세",description="현재 단지 식별정보와 내부 준비 상태. 호가는 ASKING, 외부 노출/문의는 false 고정.")
    public ApiResponse<ListingResponse> get(@PathVariable @Positive Long listingId) {
        return ApiResponse.success(ListingResponseCode.LISTING_GET_SUCCESS,service.get(listingId));
    }
    @PutMapping("/{listingId}") @Operation(summary="매물 상세·단지 연결 전체 교체",description="현재 version/사유 필수. 동일 내용도 detailsRevision 증가, 승인 해제 후 DRAFT. 이전 자료 보존.")
    public ApiResponse<ListingResponse> update(@PathVariable @Positive Long listingId,@Valid @RequestBody ListingRequests.Update r) {
        return ApiResponse.success(ListingResponseCode.LISTING_UPDATED,service.update(listingId,r));
    }
    @PatchMapping("/{listingId}/status") @Operation(summary="매물 검토 제출·중지",description="PENDING_REVIEW 또는 SUSPENDED. ACTIVE 직접 전환 금지. 재개는 재검수.")
    public ApiResponse<ListingResponse> status(@PathVariable @Positive Long listingId,@Valid @RequestBody ListingRequests.Status r) {
        return ApiResponse.success(ListingResponseCode.LISTING_STATUS_CHANGED,service.changeStatus(listingId,r));
    }
    @PostMapping("/{listingId}/reviews") @Operation(summary="매물 승인·보완·반려",description="매물/사업자/사무소 version과 단지 fingerprint 필요. 승인 시 모든 checks와 현재 적격성·완전한 자료 필요. 법적 인증 아님.")
    public ApiResponse<ListingResponse> review(@PathVariable @Positive Long listingId,@Valid @RequestBody ListingRequests.Review r) {
        return ApiResponse.success(ListingResponseCode.LISTING_REVIEWED,service.review(listingId,r));
    }
    @DeleteMapping("/{listingId}") @Operation(summary="매물 논리 삭제",description="현재 version/사유 필수. 원본번호 재사용 불가, 감사·상세 버전 보존. lifecycle RESTORE로 같은 매물을 비노출 초안으로만 복구 가능.")
    public ApiResponse<Void> delete(@PathVariable @Positive Long listingId,@Valid @RequestBody ListingRequests.Delete r) {
        service.delete(listingId,r);return ApiResponse.success(ListingResponseCode.LISTING_DELETED);
    }
    @PostMapping("/{listingId}/lifecycle") @Operation(summary="매물 운영 기한·재확인·거래완료·만료·중지·복구",description="현재 version/사유 필수. 복구는 DRAFT/승인 해제이며 재검수 전 비노출. 주기나 기한 자동 연장 없음.")
    public ApiResponse<ListingResponse> lifecycle(@PathVariable @Positive Long listingId,@Valid @RequestBody ListingRequests.Lifecycle r) {
        return ApiResponse.success(ListingResponseCode.LISTING_STATUS_CHANGED,service.lifecycle(listingId,r));
    }
    @GetMapping("/{listingId}/audits") @Operation(summary="매물 변경·검수 이력",description="삭제 후에도 BM 관리자에게 사유·행위자·상세/승인 스냅샷 제공.")
    public ApiResponse<ListingResponse.Page<ListingResponse.Audit>> audits(@PathVariable @Positive Long listingId,
            @RequestParam(defaultValue="0") @Min(0) int page,@RequestParam(defaultValue="20") @Min(1) @Max(100) int size) {
        return ApiResponse.success(ListingResponseCode.LISTING_AUDIT_SUCCESS,service.audits(listingId,page,size));
    }
    @GetMapping("/{listingId}/revisions/{detailsRevision}") @Operation(summary="과거 매물 상세 버전",description="CREATE/UPDATE 시점의 불변 스냅샷. 현재 아파트 마스터가 바뀌어도 과거 이름/주소/근거 유지.")
    public ApiResponse<ListingResponse.Revision> revision(@PathVariable @Positive Long listingId,@PathVariable @Positive Long detailsRevision) {
        return ApiResponse.success(ListingResponseCode.LISTING_REVISION_SUCCESS,service.revision(listingId,detailsRevision));
    }
}
