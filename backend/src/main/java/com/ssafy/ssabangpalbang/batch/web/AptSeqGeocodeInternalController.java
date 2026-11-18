package com.ssafy.ssabangpalbang.batch.web;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeBackfillService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeCalibrationService;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.GeocodeBackfillRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GeocodeBackfillResponse;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GeocodeCalibrationResponse;
import com.ssafy.ssabangpalbang.batch.web.dto.BatchResponseCode;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 미매칭 거리 추천의 aptSeq 대표 주소 지오코딩 백필·보정 측정 내부 API(spec-geo-candidate-recommend). 경로가 {@code /internal/v1/batch/**}라
 * {@code BatchInternalSecurityConfiguration}의 내부 Token 체인이 그대로 적용된다({@code Authorization: Bearer {BATCH_INTERNAL_TOKEN}}).
 *
 * <p>{@code apartment/admin} 패키지의 컨트롤러는 모두 관리자 경로({@code /api/v1/admin/apartment/**}) 안에 있어야 하므로
 * ({@code AdminApartmentPathsTest}) 내부 배치 API인 이 컨트롤러는 다른 내부 배치 API와 같은 {@code batch/web}에 둔다.
 */
@RestController
@RequestMapping("/internal/v1/batch/apt-seq-geocodes")
@RequiredArgsConstructor
@Tag(name = "내부 배치 적재", description = "아파트·실거래 적재 파이프라인 실행·재시작·수집 상태 조회. 내부 전용 API")
public class AptSeqGeocodeInternalController {

    private final AptSeqGeocodeBackfillService backfillService;
    private final AptSeqGeocodeCalibrationService calibrationService;

    @PostMapping("/backfill")
    @Operation(
            summary = "aptSeq 대표 주소 지오코딩 백필",
            description = "PENDING: 미매칭 결손 aptSeq 중 캐시 없음·낡음(원문 증가, 단지 생긴 SKIPPED)·(retryFailed면) FAILED를 결손 많은 순으로 limit개. "
                    + "LINKED: 저장 거래가 단지 1개에만 연결되고 PENDING 결손이 없는 aptSeq 중 캐시 없는 것을 md5(apt_seq) 순으로 limit개(보정 표본). "
                    + "요청 스레드에서 동기로 끝까지 처리합니다. 카카오 연속 실패 5건이면 남은 대상을 건너뜁니다(aborted). BATCH_INTERNAL_TOKEN만 허용합니다."
    )
    @SecurityRequirement(name = "batchInternalBearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "백필 완료(처리 수·상태별 수·카카오 호출 수·남은 수)", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "400", description = "target이 PENDING·LINKED가 아니거나 limit이 1~1000 밖(COMMON_INVALID_REQUEST)",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "내부 Token 누락·불일치 또는 Token 미설정",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "409", description = "백필 실행 중(BATCH_APT_SEQ_GEOCODE_ALREADY_RUNNING)",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class)))
    })
    public ResponseEntity<ApiResponse<GeocodeBackfillResponse>> backfill(@Valid @RequestBody GeocodeBackfillRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(BatchResponseCode.BATCH_APT_SEQ_GEOCODE_BACKFILL_DONE, backfillService.backfill(request)));
    }

    @GetMapping("/calibration")
    @Operation(
            summary = "거리 추천 보정 측정 집계",
            description = "캐시가 있고 저장 거래가 단지 1개에만 연결된 aptSeq로 정답 순위(현재 반경 기준)·정답 거리 분포·법정동 밖·동률 수를 집계합니다. "
                    + "주소·단지명은 반환하지 않습니다. 표본이 없으면 0/null입니다. BATCH_INTERNAL_TOKEN만 허용합니다."
    )
    @SecurityRequirement(name = "batchInternalBearerAuth")
    @ApiResponses({
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "200", description = "집계 성공", useReturnTypeSchema = true),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(
                    responseCode = "401", description = "내부 Token 누락·불일치 또는 Token 미설정",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ApiResponse.class)))
    })
    public ResponseEntity<ApiResponse<GeocodeCalibrationResponse>> calibration() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.success(BatchResponseCode.BATCH_APT_SEQ_GEOCODE_CALIBRATION_SUCCESS,
                        calibrationService.calibrate()));
    }
}
