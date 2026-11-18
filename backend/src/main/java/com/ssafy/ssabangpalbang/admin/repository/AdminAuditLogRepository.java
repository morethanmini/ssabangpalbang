package com.ssafy.ssabangpalbang.admin.repository;

import com.ssafy.ssabangpalbang.admin.domain.AdminAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AdminAuditLogRepository extends JpaRepository<AdminAuditLog, Long> {
}
