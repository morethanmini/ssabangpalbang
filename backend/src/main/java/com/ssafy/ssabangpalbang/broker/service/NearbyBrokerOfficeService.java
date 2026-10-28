package com.ssafy.ssabangpalbang.broker.service;

import com.ssafy.ssabangpalbang.broker.domain.BrokerOffice;
import com.ssafy.ssabangpalbang.broker.dto.BrokerDetails;
import com.ssafy.ssabangpalbang.broker.dto.NearbyBrokerOffice;
import com.ssafy.ssabangpalbang.broker.dto.NearbyBrokerOffice.RegionMatch;
import com.ssafy.ssabangpalbang.broker.repository.BrokerOfficeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 단지의 시군구 코드로 공개 가능한 중개사무소를 찾는 읽기 전용 내부 서비스다. 공개 API·전화·거리는 정책 합의 전이라
 * 노출하지 않으며, 컨트롤러에 연결되어 있지 않다.
 */
@Service
@RequiredArgsConstructor
public class NearbyBrokerOfficeService {

    /** 서울 전체를 서비스 지역으로 등록한 시 코드(BrokerValidation의 SEOUL 집합과 같은 체계). */
    static final String CITY_CODE = "11";
    private static final int PAGE_SIZE = 200;

    private final BrokerOfficeRepository offices;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<NearbyBrokerOffice> findByDistrictCode(String districtCode) {
        if (districtCode == null || !districtCode.matches("\\d{5}")) {
            return List.of();
        }
        Instant now = clock.instant();
        List<NearbyBrokerOffice> result = new ArrayList<>();
        Pageable pageable = PageRequest.of(0, PAGE_SIZE);
        Page<BrokerOffice> page;
        do {
            page = offices.findByDeletedAtIsNull(pageable);
            for (BrokerOffice office : page.getContent()) {
                if (!BrokerReadinessService.evaluate(office, office.getBusiness(), now).listingReady()) {
                    continue;
                }
                RegionMatch match = match(office.getDetails(), districtCode);
                if (match != null) {
                    result.add(new NearbyBrokerOffice(office.getId(), office.getDetails().officeName(), match));
                }
            }
            pageable = page.nextPageable();
        } while (page.hasNext());
        result.sort(Comparator.comparing(NearbyBrokerOffice::regionMatch)
                .thenComparing(NearbyBrokerOffice::officeName, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(NearbyBrokerOffice::officeId));
        return List.copyOf(result);
    }

    static RegionMatch match(BrokerDetails details, String districtCode) {
        if (details == null || details.serviceRegionCodes() == null) {
            return null;
        }
        if (details.serviceRegionCodes().contains(districtCode)) {
            return RegionMatch.DISTRICT;
        }
        return details.serviceRegionCodes().contains(CITY_CODE) ? RegionMatch.CITY : null;
    }
}
