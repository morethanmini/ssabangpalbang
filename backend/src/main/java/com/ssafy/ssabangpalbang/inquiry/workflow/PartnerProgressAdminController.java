package com.ssafy.ssabangpalbang.inquiry.workflow;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController @RequiredArgsConstructor
@RequestMapping("/api/v1/admin/bm/inquiries/{id}/partner-progress")
public class PartnerProgressAdminController {
    private final PartnerProgressService service;
    @GetMapping public ResponseEntity<?> get(@PathVariable UUID id,@RequestParam(required=false) Long beforeActionId) {
        return InquiryWorkflowController.ok(service.adminGet(id,beforeActionId));
    }
    @PostMapping("/actions") public ResponseEntity<?> action(@PathVariable UUID id,@Valid @RequestBody PartnerProgressAction request) {
        return InquiryWorkflowController.ok(service.adminAction(id,request));
    }
}
