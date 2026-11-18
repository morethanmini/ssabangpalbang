package com.ssafy.ssabangpalbang.admin.repository;

import com.ssafy.ssabangpalbang.admin.domain.AdminMember;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface AdminMemberRepository extends JpaRepository<AdminMember, Long> {
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT a FROM AdminMember a WHERE a.memberId = :memberId")
    Optional<AdminMember> findForShare(@Param("memberId") Long memberId);
}
