package com.ssafy.ssabangpalbang.partner.repository;
import com.ssafy.ssabangpalbang.partner.domain.PartnerProfileAudit;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
public interface PartnerProfileAuditRepository extends JpaRepository<PartnerProfileAudit,Long> {
    Page<PartnerProfileAudit> findByPartnerId(Long partnerId,Pageable page);
}
