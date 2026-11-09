package com.ssafy.ssabangpalbang.inquiry.workflow;

import com.ssafy.ssabangpalbang.auth.security.AuthenticatedMember;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/advertising/inquiries/{id}/partner-progress")
public class PartnerProgressController {
    private final PartnerProgressService service;
    @GetMapping public ResponseEntity<?> get(@AuthenticationPrincipal AuthenticatedMember member,@PathVariable UUID id,
            @RequestParam(required=false) Long beforeActionId) {
        return InquiryWorkflowController.ok(service.ownGet(member.memberId(),id,beforeActionId));
    }
    @PostMapping("/actions") public ResponseEntity<?> action(@AuthenticationPrincipal AuthenticatedMember member,
            @PathVariable UUID id,@Valid @RequestBody PartnerProgressAction request) {
        return InquiryWorkflowController.ok(service.ownAction(member.memberId(),id,request));
    }
}
