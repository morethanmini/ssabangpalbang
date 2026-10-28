package com.ssafy.ssabangpalbang.inquiry.service;

import com.ssafy.ssabangpalbang.inquiry.domain.ManualInquiryState;
import com.ssafy.ssabangpalbang.inquiry.dto.InquiryCapabilitiesResponse;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class InquiryCapabilitiesService {
    public InquiryCapabilitiesResponse disabled() {
        return new InquiryCapabilitiesResponse("DISABLED", false, false, false,
                "ADMIN_MANUAL", "ADMIN_REACHABILITY_CHECK", ManualInquiryState.UNPROCESSED_MAX_DAYS,
                List.of("DATA_LIFECYCLE_CONTRACT_PENDING", "INTAKE_NOT_IMPLEMENTED"));
    }
}
