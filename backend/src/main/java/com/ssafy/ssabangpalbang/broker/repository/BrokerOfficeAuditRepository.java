package com.ssafy.ssabangpalbang.broker.repository;
import com.ssafy.ssabangpalbang.broker.domain.BrokerOfficeAudit;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.JpaRepository;
public interface BrokerOfficeAuditRepository extends JpaRepository<BrokerOfficeAudit,Long> {
    Page<BrokerOfficeAudit> findByOfficeId(Long officeId,Pageable pageable);
}
