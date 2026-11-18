package com.ssafy.ssabangpalbang.metrics;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;

@RestController @RequiredArgsConstructor @RequestMapping("/api/v1/admin/bm/metrics/financial")
public class AdminFinancialMetricsController {
    private final FinancialMetricsService service;
    @GetMapping public ResponseEntity<?> summary(@RequestParam LocalDate from,@RequestParam LocalDate to,
            @RequestParam(required=false) Long businessId,@RequestParam(defaultValue="PRODUCTION") FinancialMetricMode mode) {
        return ServiceMetricsController.ok(service.summary(from,to,businessId,mode));
    }
}
