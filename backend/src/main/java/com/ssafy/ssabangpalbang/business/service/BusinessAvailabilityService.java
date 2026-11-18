package com.ssafy.ssabangpalbang.business.service;

import com.ssafy.ssabangpalbang.business.domain.BusinessStatus;
import com.ssafy.ssabangpalbang.business.repository.BusinessPartnerRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Public-content consumers must ALSO check their own approval, dates and policy conditions. */
@Service
@RequiredArgsConstructor
public class BusinessAvailabilityService {
    private final BusinessPartnerRepository businesses;

    @Transactional(readOnly = true)
    public boolean isDisplayEligible(Long businessId) {
        return businessId != null && businessId > 0
                && businesses.existsByIdAndProfileBusinessNameIsNotNullAndStatusAndDeletedAtIsNull(
                        businessId, BusinessStatus.ACTIVE);
    }
}
