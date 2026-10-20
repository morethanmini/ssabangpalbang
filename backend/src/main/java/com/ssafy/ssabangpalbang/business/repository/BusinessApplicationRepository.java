package com.ssafy.ssabangpalbang.business.repository;

import com.ssafy.ssabangpalbang.business.domain.BusinessApplication;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface BusinessApplicationRepository extends JpaRepository<BusinessApplication, Long> {
    Optional<BusinessApplication> findByBusinessIdAndVersion(Long businessId, int version);
}
