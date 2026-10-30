package com.ssafy.ssabangpalbang.inquiry.service;

import com.ssafy.ssabangpalbang.inquiry.domain.ManualInquiryState;
import com.ssafy.ssabangpalbang.inquiry.dto.InquiryCapabilitiesResponse;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;
import com.ssafy.ssabangpalbang.inquiry.workflow.InquiryPolicy;

import java.util.List;

@Service
@RequiredArgsConstructor
public class InquiryCapabilitiesService {
    private final InquiryPolicy policy;
    public InquiryCapabilitiesResponse disabled() {
        boolean ready=policy.ready();
        return new InquiryCapabilitiesResponse(ready?"AVAILABLE":"DISABLED", ready, ready, false,
                "ADMIN_MANUAL", "ADMIN_REACHABILITY_CHECK", ManualInquiryState.UNPROCESSED_MAX_DAYS,
                ready?List.of():List.of("DATA_LIFECYCLE_CONTRACT_PENDING", "OPERATOR_RELEASE_REQUIRED"));
    }
}
