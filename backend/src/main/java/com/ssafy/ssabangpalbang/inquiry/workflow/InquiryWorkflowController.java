package com.ssafy.ssabangpalbang.inquiry.workflow;
import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import com.ssafy.ssabangpalbang.global.response.ApiResponse;
import com.ssafy.ssabangpalbang.inquiry.response.InquiryResponseCode;
import com.ssafy.ssabangpalbang.inquiry.domain.InquiryKind;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController @RequiredArgsConstructor @RequestMapping("/api/v1/advertising/inquiries")
public class InquiryWorkflowController {
    private final InquiryWorkflowService service;
    @GetMapping("/partner/{profileId}/terms") public ResponseEntity<?> partnerTerms(@PathVariable long profileId) {
        return ok(service.partnerTerms(profileId));
    }
    @GetMapping("/presale/{campaignId}/terms") public ResponseEntity<?> presaleTerms(@PathVariable long campaignId) {
        return ok(service.presaleTerms(campaignId));
    }
    @GetMapping("/listing/{listingId}/terms") public ResponseEntity<?> listingTerms(@PathVariable long listingId) {
        return ok(service.listingTerms(listingId));
    }
    @GetMapping("/terms") public ResponseEntity<?> terms(@RequestParam InquiryKind kind,@RequestParam long resourceId,@RequestParam long recipientBusinessId) {
        return ok(service.terms(kind,resourceId,recipientBusinessId));
    }
    @PostMapping public ResponseEntity<?> create(@AuthenticationPrincipal AuthenticatedMember m,@Valid @RequestBody InquiryCreateRequest r){return ok(service.create(m.memberId(),r));}
    @GetMapping public ResponseEntity<?> list(@AuthenticationPrincipal AuthenticatedMember m,@RequestParam(defaultValue="0") int page,
            @RequestParam(defaultValue="20") int size,@RequestParam(defaultValue="false") boolean partnerOnly){return ok(service.list(m.memberId(),page,size,partnerOnly));}
    @GetMapping("/{id}") public ResponseEntity<?> get(@AuthenticationPrincipal AuthenticatedMember m,@PathVariable UUID id){return ok(service.get(m.memberId(),id));}
    @PostMapping("/{id}/end") public ResponseEntity<?> end(@AuthenticationPrincipal AuthenticatedMember m,@PathVariable UUID id,@Valid @RequestBody InquiryAction r){return ok(service.end(m.memberId(),id,r));}
    static ResponseEntity<?> ok(Object value){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ApiResponse.success(InquiryResponseCode.INQUIRY_SUCCESS,value));}
}
