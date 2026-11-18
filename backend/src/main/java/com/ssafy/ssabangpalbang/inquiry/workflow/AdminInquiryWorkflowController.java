package com.ssafy.ssabangpalbang.inquiry.workflow;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;
@RestController @RequiredArgsConstructor @RequestMapping("/api/v1/admin/bm/inquiries")
public class AdminInquiryWorkflowController {
    private final InquiryWorkflowService service;
    @GetMapping public ResponseEntity<?> list(@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return InquiryWorkflowController.ok(service.adminList(page,size));}
    @GetMapping("/{id}") public ResponseEntity<?> get(@PathVariable UUID id){return InquiryWorkflowController.ok(service.adminGet(id));}
    @GetMapping("/{id}/contact") public ResponseEntity<?> contact(@PathVariable UUID id){return InquiryWorkflowController.ok(service.adminContact(id));}
    @PostMapping("/{id}/actions") public ResponseEntity<?> action(@PathVariable UUID id,@Valid @RequestBody InquiryAction request){return InquiryWorkflowController.ok(service.adminAction(id,request));}
}
