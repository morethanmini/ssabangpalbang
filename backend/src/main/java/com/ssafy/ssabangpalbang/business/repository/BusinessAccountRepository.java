package com.ssafy.ssabangpalbang.business.repository;

import com.ssafy.ssabangpalbang.business.domain.BusinessAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface BusinessAccountRepository extends JpaRepository<BusinessAccount, Long> {
    Optional<BusinessAccount> findByOwnerMemberIdAndClientRequestId(Long ownerMemberId, UUID clientRequestId);
}
