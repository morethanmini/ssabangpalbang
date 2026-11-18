package com.ssafy.ssabangpalbang.locationledger.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentEvent;
import com.ssafy.ssabangpalbang.locationledger.dto.response.LocationConsentResponse;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationConsentEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Objects;

/**
 * 위치정보 이용 동의·철회(BE-032, Q4=A). 동의 화면은 125(FE) 범위이고 이 서비스는 이력만 쌓는다.
 * 동의가 없거나 철회돼도 위치 기능을 막지 않는다(Q5=A). 원장 행에 그 시점 상태만 남는다.
 */
@Service
@RequiredArgsConstructor
public class LocationConsentService {

    private final LocationConsentEventRepository repository;
    private final Clock clock;

    @Transactional(readOnly = true)
    public LocationConsentResponse get(Long memberId) {
        return LocationConsentResponse.from(latest(memberId));
    }

    /** 최신이 같은 버전의 동의면 새 행을 만들지 않는다. */
    @Transactional
    public LocationConsentResponse agree(Long memberId, String noticeVersion) {
        lockMember(memberId);
        LocationConsentEvent latest = latest(memberId);
        if (latest != null && latest.isAgreed() && Objects.equals(latest.getNoticeVersion(), noticeVersion)) {
            return LocationConsentResponse.from(latest);
        }
        LocationConsentEvent saved = repository.saveAndFlush(
                LocationConsentEvent.agreed(memberId, noticeVersion, clock.instant())
        );
        return LocationConsentResponse.from(saved);
    }

    /** 최신이 동의일 때만 철회 행을 남긴다. 버전은 그 동의의 버전이다. */
    @Transactional
    public LocationConsentResponse withdraw(Long memberId) {
        lockMember(memberId);
        LocationConsentEvent latest = latest(memberId);
        if (latest == null || !latest.isAgreed()) {
            return LocationConsentResponse.from(latest);
        }
        LocationConsentEvent saved = repository.saveAndFlush(
                LocationConsentEvent.withdrawn(memberId, latest.getNoticeVersion(), clock.instant())
        );
        return LocationConsentResponse.from(saved);
    }

    private LocationConsentEvent latest(Long memberId) {
        return repository.findFirstByMemberIdOrderByIdDesc(memberId).orElse(null);
    }

    private void lockMember(Long memberId) {
        repository.lockMember(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
    }
}
