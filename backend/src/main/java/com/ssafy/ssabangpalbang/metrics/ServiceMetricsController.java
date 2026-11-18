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
import org.springframework.beans.factory.annotation.Value;
import com.ssafy.ssabangpalbang.businessmetrics.PerformancePolicy;
import com.ssafy.ssabangpalbang.global.error.*;

@RestController @RequiredArgsConstructor @RequestMapping("/api/v1/metrics")
public class ServiceMetricsController {
    private final ServiceMetricsService service;
    private final MetricsPolicy policy;
    private final PerformancePolicy advertising;
    @Value("${app.metrics.consent-notice:}") private String consentNotice;
    public record ConsentState(boolean available,boolean consented,boolean hasStoredConsent,String version,
            String notice,Integer retentionDays,boolean advertisingEnabled) {}
    private boolean available(){return policy.ready()&&consentNotice!=null&&!consentNotice.isBlank()&&consentNotice.length()<=5000;}
    @GetMapping("/consent") public ResponseEntity<?> status(@AuthenticationPrincipal AuthenticatedMember member) {
        String stored=service.storedConsentVersion(member.memberId());boolean ready=available();
        return ok(new ConsentState(ready,ready&&java.util.Objects.equals(stored,policy.consentVersion()),stored!=null,
            ready?policy.consentVersion():null,ready?consentNotice:null,ready?policy.retentionDays():null,ready&&advertising.ready()));
    }
    @PutMapping("/consent") public ResponseEntity<?> consent(@AuthenticationPrincipal AuthenticatedMember member,
            @Valid @RequestBody Consent request) {
        if(!available())throw new BusinessException(ErrorCode.METRICS_DISABLED);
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
