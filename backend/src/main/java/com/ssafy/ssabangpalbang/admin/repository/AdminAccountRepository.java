package com.ssafy.ssabangpalbang.admin.repository;

import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AdminAccountRepository extends JpaRepository<AdminAccount, Long> {

    Optional<AdminAccount> findByLoginId(String loginId);

    boolean existsByLoginId(String loginId);

    @Query(value = "SELECT id FROM admin_account WHERE id=:adminId AND status='ACTIVE' FOR UPDATE", nativeQuery = true)
    Optional<Long> findActiveIdForUpdate(@Param("adminId") Long adminId);

    @Query(value = "SELECT permission FROM admin_account_permission "
            + "WHERE admin_account_id=:adminId AND permission='BM' FOR UPDATE", nativeQuery = true)
    Optional<String> findBmPermissionForUpdate(@Param("adminId") Long adminId);
}
