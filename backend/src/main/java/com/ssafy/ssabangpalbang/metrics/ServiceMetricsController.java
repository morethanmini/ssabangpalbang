package com.ssafy.ssabangpalbang.metrics;
import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController @RequiredArgsConstructor @RequestMapping("/api/v1/metrics")
public class ServiceMetricsController {
    private final ServiceMetricsService service;
    @PutMapping("/consent") public ResponseEntity<?> consent(@AuthenticationPrincipal AuthenticatedMember member,
            @Valid @RequestBody Consent request) {
        service.consent(member.memberId(),request.version());return ok(null);
    }
    @DeleteMapping("/consent") public ResponseEntity<?> revoke(@AuthenticationPrincipal AuthenticatedMember member) {
        service.revoke(member.memberId());return ok(null);
    }
    @PostMapping("/events") public ResponseEntity<?> event(@AuthenticationPrincipal AuthenticatedMember member,
            @Valid @RequestBody MetricRequest request) {
        return ok(Map.of("recorded",service.recordClient(member.memberId(),request)));
    }
    public record Consent(@NotBlank @Size(max=100) String version) {}
    static ResponseEntity<?> ok(Object body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(MetricResponseCode.METRICS_SUCCESS,body));
    }
}
