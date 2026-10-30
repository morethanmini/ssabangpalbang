package com.ssafy.ssabangpalbang.metrics;
import com.ssafy.ssabangpalbang.admin.service.AdminBmAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDate;

@RestController @RequiredArgsConstructor @RequestMapping("/api/v1/admin/bm/metrics")
public class AdminServiceMetricsController {
    private final ServiceMetricsService service;
    private final AdminBmAccessService access;
    @GetMapping @Transactional public ResponseEntity<?> summary(@RequestParam LocalDate from,@RequestParam LocalDate to) {
        access.requireActiveBmAdmin();return ServiceMetricsController.ok(service.summary(from,to));
    }
}
