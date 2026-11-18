package com.ssafy.ssabangpalbang.businessmetrics;
import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.metrics.MetricResponseCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
@RestController @RequiredArgsConstructor
public class BusinessPerformanceController {
    private final BusinessPerformanceService service;
    @PostMapping("/api/v1/metrics/ad-events")
    public ResponseEntity<?> event(@AuthenticationPrincipal AuthenticatedMember member,@Valid @RequestBody AdPerformanceRequest request){return ok(service.record(member.memberId(),request));}
    @GetMapping("/api/v1/business/performance")
    public ResponseEntity<?> report(@AuthenticationPrincipal AuthenticatedMember member,@RequestParam long businessId,@RequestParam LocalDate from,@RequestParam LocalDate to){return ok(service.reportForBusiness(member.memberId(),businessId,from,to));}
    static ResponseEntity<?> ok(Object value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(MetricResponseCode.METRICS_SUCCESS,value));}
}
