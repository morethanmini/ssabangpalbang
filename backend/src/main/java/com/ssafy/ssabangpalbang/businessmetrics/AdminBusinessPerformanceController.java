package com.ssafy.ssabangpalbang.businessmetrics;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
@RestController @RequiredArgsConstructor @RequestMapping("/api/v1/admin/bm")
public class AdminBusinessPerformanceController {
    private final BusinessPerformanceService service;
    @GetMapping("/performance")
    public ResponseEntity<?> report(@RequestParam(required=false) Long businessId,@RequestParam LocalDate from,@RequestParam LocalDate to){return BusinessPerformanceController.ok(service.reportForAdmin(businessId,from,to));}
    @PutMapping("/businesses/{businessId}/metric-viewers/{memberId}")
    public ResponseEntity<?> grant(@PathVariable long businessId,@PathVariable long memberId){service.grantViewer(businessId,memberId);return BusinessPerformanceController.ok(null);}
    @DeleteMapping("/businesses/{businessId}/metric-viewers/{memberId}")
    public ResponseEntity<?> revoke(@PathVariable long businessId,@PathVariable long memberId){service.revokeViewer(businessId,memberId);return BusinessPerformanceController.ok(null);}
}
