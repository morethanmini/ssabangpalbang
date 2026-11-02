package com.ssafy.ssabangpalbang.billing;

import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;
import java.util.UUID;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/admin/bm/businesses/{businessId}/billing")
public class AdminBillingController {
    private final BillingService service;
    @GetMapping("/capability")
    public ResponseEntity<?> capability(@PathVariable long businessId) {return ok(service.capability());}
    @PostMapping("/contracts")
    public ResponseEntity<?> create(@PathVariable long businessId,@RequestBody BillingRequests.Contract r) {return created(service.createContract(businessId,r));}
    @GetMapping("/contracts")
    public ResponseEntity<?> contracts(@PathVariable long businessId) {return ok(service.contracts(businessId));}
    @GetMapping("/contracts/{id}")
    public ResponseEntity<?> contract(@PathVariable long businessId,@PathVariable UUID id) {return ok(service.contract(businessId,id));}
    @GetMapping("/contracts/{id}/history")
    public ResponseEntity<?> contractHistory(@PathVariable long businessId,@PathVariable UUID id,@RequestParam(defaultValue="0") long after,@RequestParam(defaultValue="50") int size) {return ok(service.contractHistory(businessId,id,after,size));}
    @PostMapping("/contracts/{id}/sign")
    public ResponseEntity<?> sign(@PathVariable long businessId,@PathVariable UUID id,@RequestBody BillingRequests.Sign r) {return ok(service.signContract(businessId,id,r));}
    @GetMapping("/contracts/{id}/estimate")
    public ResponseEntity<?> estimate(@PathVariable long businessId,@PathVariable UUID id,@RequestParam LocalDate from,@RequestParam LocalDate to) {return ok(service.estimate(businessId,id,from,to));}
    @PostMapping("/invoices")
    public ResponseEntity<?> createInvoice(@PathVariable long businessId,@RequestBody BillingRequests.Invoice r) {return created(service.createInvoice(businessId,r));}
    @GetMapping("/invoices")
    public ResponseEntity<?> invoices(@PathVariable long businessId,@RequestParam LocalDate from,@RequestParam LocalDate to) {return ok(service.invoices(businessId,from,to));}
    @GetMapping("/invoices/{id}")
    public ResponseEntity<?> invoice(@PathVariable long businessId,@PathVariable UUID id) {return ok(service.invoice(businessId,id));}
    @GetMapping("/invoices/{id}/history")
    public ResponseEntity<?> invoiceHistory(@PathVariable long businessId,@PathVariable UUID id,@RequestParam(defaultValue="0") long after,@RequestParam(defaultValue="50") int size) {return ok(service.invoiceHistory(businessId,id,after,size));}
    @PostMapping("/invoices/{id}/actions")
    public ResponseEntity<?> action(@PathVariable long businessId,@PathVariable UUID id,@RequestBody BillingRequests.Action r) {return ok(service.act(businessId,id,r));}
    @PostMapping("/invoices/{id}/adjustments")
    public ResponseEntity<?> adjustment(@PathVariable long businessId,@PathVariable UUID id,@RequestBody BillingRequests.Adjustment r) {return ok(service.adjust(businessId,id,r));}
    @PostMapping("/invoices/{id}/payments")
    public ResponseEntity<?> payment(@PathVariable long businessId,@PathVariable UUID id,@RequestBody BillingRequests.Payment r) {return ok(service.payment(businessId,id,r));}
    @GetMapping(value="/invoices.csv",produces="text/csv;charset=UTF-8")
    public ResponseEntity<String> csv(@PathVariable long businessId,@RequestParam LocalDate from,@RequestParam LocalDate to) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"billing-test-only.csv\"")
            .body("\ufeff"+service.csv(businessId,from,to));
    }
    private static ResponseEntity<?> ok(Object data) {return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(BillingResponseCode.BILLING_SUCCESS,data));}
    private static ResponseEntity<?> created(Object data) {return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(ApiResponse.success(BillingResponseCode.BILLING_SUCCESS,data));}
}
