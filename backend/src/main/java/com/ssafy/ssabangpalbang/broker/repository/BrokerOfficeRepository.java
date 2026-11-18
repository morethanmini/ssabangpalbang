package com.ssafy.ssabangpalbang.broker.repository;

import com.ssafy.ssabangpalbang.broker.domain.BrokerOffice;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.util.*;

public interface BrokerOfficeRepository extends JpaRepository<BrokerOffice,Long> {
    @Query("select o.id from BrokerOffice o where o.createdByAdminId=:actor and o.clientRequestId=:request")
    Optional<Long> findRequest(@Param("actor") Long actor,@Param("request") UUID request);
    @Query("select o.businessId from BrokerOffice o where o.id=:id") Optional<Long> findBusinessId(@Param("id") Long id);
    @Lock(LockModeType.PESSIMISTIC_WRITE) @Query("select o from BrokerOffice o where o.id=:id")
    Optional<BrokerOffice> lock(@Param("id") Long id);
    boolean existsByBusinessId(Long businessId);
    @Query("select o from BrokerOffice o join fetch o.business where o.id=:id") Optional<BrokerOffice> findView(@Param("id") Long id);
    @EntityGraph(attributePaths="business") Page<BrokerOffice> findByDeletedAtIsNull(Pageable pageable);
}
