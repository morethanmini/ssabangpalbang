package com.ssafy.ssabangpalbang.inquiry.workflow;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
@Component @RequiredArgsConstructor
public class InquiryExpiryScheduler {
    private final InquiryWorkflowService service;
    private final InquiryPolicy policy;
    @Scheduled(fixedDelayString="${app.inquiry.expiry-delay-ms:600000}")
    public void expire(){if(policy.cleanupEnabled())service.expire();}
}
