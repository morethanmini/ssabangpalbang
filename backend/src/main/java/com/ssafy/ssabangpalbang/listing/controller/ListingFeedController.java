package com.ssafy.ssabangpalbang.listing.controller;

import com.ssafy.ssabangpalbang.listing.dto.*;
import com.ssafy.ssabangpalbang.listing.service.ListingAppService;
import com.ssafy.ssabangpalbang.listing.response.ListingResponseCode;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import java.util.Set;
import java.util.UUID;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/advertising/listings")
public class ListingFeedController {
    private final ListingAppService service;
    private static final Set<String> KEYS=Set.of("placement","apartmentId","west","south","east","north","tradeType",
            "minSaleWon","maxSaleWon","minDepositWon","maxDepositWon","minMonthlyRentWon","maxMonthlyRentWon",
            "minAreaM2","maxAreaM2","beforeId","size");

    @GetMapping
    @Operation(summary="앱 단지 상세 매물 조회",description="앱 JWT 필수. 서버 gate 기본false, DETAIL 외는 비노출. 개인화·GPS·활성화 입력을 받지 않습니다.")
    public ResponseEntity<ApiResponse<ListingFeedResponse>> get(@ModelAttribute ListingFeedQuery query,
            @RequestParam MultiValueMap<String,String> parameters) {
        validateKeys(parameters,KEYS);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(ListingResponseCode.LISTING_FEED_SUCCESS,service.feed(query)));
    }
    @GetMapping("/{listingId}")
    @Operation(summary="앱 공개 매물 상세",description="서버 gate 기본false. 미승인·변경·중지·만료 자료는 동일404. 관리자 API를 우회하지 않습니다.")
    public ResponseEntity<ApiResponse<PublicListingDetail>> detail(@PathVariable Long listingId,@RequestParam MultiValueMap<String,String> parameters) {
        validateKeys(parameters,Set.of());
        if(listingId==null||listingId<=0)throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(ListingResponseCode.LISTING_DETAIL_SUCCESS,service.detail(listingId)));
    }
    @GetMapping("/{listingId}/photos/{assetId}/content")
    @Operation(summary="현재 검수된 앱 매물 사진",description="검수 표시용 사본만 반환. 스토리지 읽기 전후 현재 자격/사진 버전을 확인하고 원본·서명 URL은 노출하지 않습니다.")
    public ResponseEntity<byte[]> photo(@PathVariable long listingId,@PathVariable UUID assetId,@RequestParam MultiValueMap<String,String> parameters){
        validateKeys(parameters,Set.of());var result=service.photo(listingId,assetId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff")
                .header("Content-Disposition","inline").contentType(MediaType.parseMediaType(result.contentType())).body(result.bytes());
    }
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Object>> publicFailure(BusinessException e){
        return ResponseEntity.status(e.getErrorCode().getStatus()).cacheControl(CacheControl.noStore())
                .body(ApiResponse.failure(e.getErrorCode(),null));
    }
    private static void validateKeys(MultiValueMap<String,String> parameters,Set<String> allowed) {
        if(parameters.entrySet().stream().anyMatch(e->!allowed.contains(e.getKey())||e.getValue().size()!=1))
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
    }
}
