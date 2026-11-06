package com.ssafy.ssabangpalbang.locationledger.repository;

import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentEvent;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/** 동의 이력은 쌓기와 최신 행 조회만 연다. 회원 단위 삭제는 탈퇴 파기(MemberDataPurgeRepository)가 한다. */
public interface LocationConsentEventRepository extends Repository<LocationConsentEvent, Long> {

    LocationConsentEvent saveAndFlush(LocationConsentEvent event);

    Optional<LocationConsentEvent> findFirstByMemberIdOrderByIdDesc(Long memberId);

    /**
     * 같은 회원의 동의·철회 요청을 직렬화한다. 임장 시작이 같은 행에 거는 잠금과 같은 수준이고,
     * 원장 INSERT의 FK 검사(KEY SHARE)와는 충돌하지 않는다.
     */
    @Query(value = "SELECT id FROM member WHERE id = :memberId FOR NO KEY UPDATE", nativeQuery = true)
    Optional<Long> lockMember(@Param("memberId") Long memberId);
}
