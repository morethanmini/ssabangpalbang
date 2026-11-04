package com.ssafy.ssabangpalbang.billing;

import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/admin/bm/businesses/{businessId}/billing/invoices/{id}/presale-reconciliation")
public class AdminPresaleReconciliationController {
    private final PresaleReconciliationService service;
    @GetMapping
    public ResponseEntity<?> report(@PathVariable long businessId,@PathVariable UUID id,@RequestParam(defaultValue="0") long after) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
            .body(ApiResponse.success(BillingResponseCode.BILLING_SUCCESS,service.report(businessId,id,after)));
    }
}
