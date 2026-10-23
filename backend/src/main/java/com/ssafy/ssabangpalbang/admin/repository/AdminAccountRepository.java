package com.ssafy.ssabangpalbang.admin.repository;

import com.ssafy.ssabangpalbang.admin.domain.AdminAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AdminAccountRepository extends JpaRepository<AdminAccount, Long> {

    Optional<AdminAccount> findByLoginId(String loginId);

    boolean existsByLoginId(String loginId);
}
