package com.ssafy.ssabangpalbang.advertising.controller;

import com.ssafy.ssabangpalbang.advertising.dto.request.CampaignFeedQuery;
import com.ssafy.ssabangpalbang.advertising.dto.response.CampaignFeedResponse;
import com.ssafy.ssabangpalbang.advertising.response.CampaignResponseCode;
import com.ssafy.ssabangpalbang.advertising.service.CampaignAppService;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import java.util.UUID;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/advertising/presale-campaigns")
@Tag(name="분양 광고 조회",description="앱 JWT 필수. 서버 게시 설정의 기본값은 비활성입니다.")
public class CampaignFeedController {
    private final CampaignAppService service;

    @GetMapping
    @Operation(summary="앱 분양 광고 조회",description="MAP/LIST 및 화면 bounds 필수. 서버 게시 설정이 꺼져 있으면 DISABLED/빈 items. 요청 파라미터로 활성화할 수 없습니다.")
    public ResponseEntity<ApiResponse<CampaignFeedResponse>> get(@Valid @ModelAttribute CampaignFeedQuery query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(CampaignResponseCode.CAMPAIGN_FEED_SUCCESS,service.feed(query)));
    }

    @GetMapping("/{campaignId}")
    @Operation(summary="앱 분양 광고 상세",description="기본 비활성 또는 미승인·변경·중지·만료 자료는 동일 404/no-store. Query parameter는 허용하지 않습니다.")
    public ResponseEntity<ApiResponse<Object>> detail(@PathVariable Long campaignId,
            @RequestParam MultiValueMap<String,String> parameters) {
        if(campaignId==null||campaignId<=0||!parameters.isEmpty())
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(CampaignResponseCode.CAMPAIGN_DETAIL_SUCCESS,service.detail(campaignId)));
    }

    @GetMapping("/{campaignId}/photos/{assetId}/content")
    @Operation(summary="현재 승인된 분양 광고 사진",description="현재 목록의 검증된 표시용 사본만 제공. 저장소 I/O 후 게시 조건을 다시 확인하며 원본·서명 URL은 제공하지 않습니다.")
    public ResponseEntity<byte[]> photo(@PathVariable long campaignId,@PathVariable UUID assetId,@RequestParam MultiValueMap<String,String> parameters){
        if(!parameters.isEmpty())throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        var result=service.photo(campaignId,assetId);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("X-Content-Type-Options","nosniff").header("Content-Disposition","inline")
                .contentType(MediaType.parseMediaType(result.contentType())).body(result.bytes());
    }
}
