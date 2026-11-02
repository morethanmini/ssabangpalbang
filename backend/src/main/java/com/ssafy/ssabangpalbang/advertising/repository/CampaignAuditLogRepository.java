package com.ssafy.ssabangpalbang.advertising.repository;
import com.ssafy.ssabangpalbang.advertising.domain.CampaignAuditLog;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
public interface CampaignAuditLogRepository extends JpaRepository<CampaignAuditLog,Long> {
    Page<CampaignAuditLog> findByCampaignId(Long campaignId,Pageable pageable);
}
