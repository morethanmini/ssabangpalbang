package com.ssafy.ssabangpalbang.business.repository;

import com.ssafy.ssabangpalbang.business.domain.BusinessAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BusinessAuditLogRepository extends JpaRepository<BusinessAuditLog, Long> {
    Page<BusinessAuditLog> findByBusinessId(Long businessId, Pageable pageable);
}
