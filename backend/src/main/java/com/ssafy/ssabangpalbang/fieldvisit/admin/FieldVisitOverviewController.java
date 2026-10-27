package com.ssafy.ssabangpalbang.fieldvisit.admin;

import com.ssafy.ssabangpalbang.fieldvisit.admin.dto.FieldVisitOverviewResponse;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * 관리자 당일 임장 현황(MENTOR-11). {@code /api/v1/admin/apartment/**}는 {@code ADMIN_APARTMENT} 권한이 필요하다
 * (AdminSecurityConfiguration의 경로 규칙). 읽기 전용이며 회원 식별자·개인 GPS는 응답에 없다.
 *
 * <p>관리자 웹(FE-035)·지도 UI(255)와 계약을 합의하기 전이라 {@code admin.field-visit-overview.enabled=true}일 때만
 * 경로가 생긴다(기본 꺼짐).
 */
@RestController
@ConditionalOnProperty(prefix = "admin.field-visit-overview", name = "enabled", havingValue = "true")
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/apartment/field-visits")
@Tag(name = "관리자 임장 현황", description = "MENTOR-11. APARTMENT 관리자 세션 전용 읽기 API입니다.")
public class FieldVisitOverviewController {

    private final FieldVisitOverviewService service;

    @GetMapping("/overview")
    @Operation(summary = "당일 임장 현황",
            description = "KST 기준 하루의 예정·진행·종료·취소 건수, 스터디별 상태 목록, 단지 마커. "
                    + "date를 생략하면 오늘이며 오늘 기준 ±366일 밖은 400. 회원 식별자와 개인 위치는 제공하지 않는다.")
    public ApiResponse<FieldVisitOverviewResponse> overview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date
    ) {
        return ApiResponse.success(FieldVisitOverviewResponseCode.FIELD_VISIT_OVERVIEW_SUCCESS,
                service.overview(date));
    }
}
