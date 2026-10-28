package com.ssafy.ssabangpalbang.listing.controller;

import com.ssafy.ssabangpalbang.listing.dto.*;
import com.ssafy.ssabangpalbang.listing.service.ListingFeedService;
import com.ssafy.ssabangpalbang.listing.response.ListingResponseCode;
import com.ssafy.ssabangpalbang.global.error.*;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import java.util.Set;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/advertising/listings")
public class ListingFeedController {
    private final ListingFeedService service;
    private static final Set<String> KEYS=Set.of("placement","apartmentId","west","south","east","north","tradeType",
            "minSaleWon","maxSaleWon","minDepositWon","maxDepositWon","minMonthlyRentWon","maxMonthlyRentWon",
            "minAreaM2","maxAreaM2","beforeId","size");

    @GetMapping
    @Operation(summary="앱 매물 조회 계약",description="앱 JWT 필수. 현재 DISABLED/빈 목록만 제공하며 개인화·GPS·활성화 입력을 받지 않습니다.")
    public ResponseEntity<ApiResponse<ListingFeedResponse>> get(@ModelAttribute ListingFeedQuery query,
            @RequestParam MultiValueMap<String,String> parameters) {
        validateKeys(parameters,KEYS);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(ListingResponseCode.LISTING_FEED_SUCCESS,service.disabled(query)));
    }
    @GetMapping("/{listingId}")
    @Operation(summary="미공개 앱 매물 상세",description="공개 승인 전에는 모든 양의 ID에 동일한 404를 제공합니다. 관리자 API를 우회하지 않습니다.")
    public ResponseEntity<Void> detail(@PathVariable Long listingId,@RequestParam MultiValueMap<String,String> parameters) {
        validateKeys(parameters,Set.of());
        if(listingId==null||listingId<=0)throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        throw new BusinessException(ErrorCode.LISTING_NOT_FOUND);
    }
    private static void validateKeys(MultiValueMap<String,String> parameters,Set<String> allowed) {
        if(parameters.entrySet().stream().anyMatch(e->!allowed.contains(e.getKey())||e.getValue().size()!=1))
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
    }
}
