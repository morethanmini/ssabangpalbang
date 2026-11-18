package com.ssafy.ssabangpalbang.billing;

import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.ConcurrencyFailureException;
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
    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<?> concurrentChange() {
        // A REPEATABLE_READ locking read can be invalidated by a just-committed adjustment.
        // Never fall back to mixed snapshots or silently retry a financial operation.
        return ResponseEntity.status(HttpStatus.CONFLICT).cacheControl(CacheControl.noStore())
            .body(ApiResponse.failure(ErrorCode.BILLING_CONFLICT));
    }
}
