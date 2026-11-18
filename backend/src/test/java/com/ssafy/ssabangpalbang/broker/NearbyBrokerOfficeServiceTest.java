package com.ssafy.ssabangpalbang.broker;

import com.ssafy.ssabangpalbang.broker.domain.BrokerOffice;
import com.ssafy.ssabangpalbang.broker.domain.BrokerStatus;
import com.ssafy.ssabangpalbang.broker.dto.BrokerDetails;
import com.ssafy.ssabangpalbang.broker.dto.BrokerRequests;
import com.ssafy.ssabangpalbang.broker.dto.NearbyBrokerOffice;
import com.ssafy.ssabangpalbang.broker.dto.NearbyBrokerOffice.RegionMatch;
import com.ssafy.ssabangpalbang.broker.repository.BrokerOfficeRepository;
import com.ssafy.ssabangpalbang.broker.service.NearbyBrokerOfficeService;
import com.ssafy.ssabangpalbang.business.domain.BusinessPartner;
import com.ssafy.ssabangpalbang.business.domain.BusinessType;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NearbyBrokerOfficeServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-28T03:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String SEONGDONG = "11200";

    private final BrokerOfficeRepository repository = mock(BrokerOfficeRepository.class);
    private final NearbyBrokerOfficeService service = new NearbyBrokerOfficeService(repository, CLOCK);

    private static BusinessPartner business(boolean eligible) {
        BusinessPartner business = mock(BusinessPartner.class, Mockito.RETURNS_DEEP_STUBS);
        when(business.getVersion()).thenReturn(3L);
        when(business.getDeletedAt()).thenReturn(null);
        when(business.getProfile().getBusinessName()).thenReturn("상호");
        when(business.getProfile().getBusinessType()).thenReturn(BusinessType.REAL_ESTATE_BROKER);
        when(business.isDisplayEligible()).thenReturn(eligible);
        return business;
    }

    private static BrokerOffice office(long id, String name, Set<String> regions, BrokerStatus status,
                                       Instant validUntil, boolean eligibleBusiness) {
        BusinessPartner business = business(eligibleBusiness);
        BrokerOffice office = mock(BrokerOffice.class);
        when(office.getId()).thenReturn(id);
        when(office.getDeletedAt()).thenReturn(null);
        when(office.getStatus()).thenReturn(status);
        when(office.getVerification()).thenReturn(new BrokerRequests.Review(
                1L, 3L, BrokerRequests.Decision.CONFIRM, "REGISTRY", List.of(), NOW.minusSeconds(3600),
                validUntil, null, "확인"));
        when(office.getConfirmedBusinessVersion()).thenReturn(3L);
        when(office.getBusiness()).thenReturn(business);
        when(office.getDetails()).thenReturn(new BrokerDetails(name, "서울 성동구 비공개주소", "123-45-67890",
                "대표", "담당", "02-123-4567", regions));
        return office;
    }

    private void givenOffices(BrokerOffice... offices) {
        when(repository.findByDeletedAtIsNull(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(offices)));
    }

    private static final Instant FUTURE = NOW.plusSeconds(86_400);

    @Test
    void 구_코드가_일치하면_DISTRICT_서울_전체_등록이면_CITY로_구_일치를_먼저_정렬한다() {
        givenOffices(
                office(1, "가나 사무소", Set.of("11"), BrokerStatus.VERIFIED, FUTURE, true),
                office(2, "다라 사무소", Set.of(SEONGDONG, "11140"), BrokerStatus.VERIFIED, FUTURE, true),
                office(3, "마바 사무소", Set.of("11110"), BrokerStatus.VERIFIED, FUTURE, true));

        List<NearbyBrokerOffice> result = service.findByDistrictCode(SEONGDONG);

        assertThat(result).extracting(NearbyBrokerOffice::officeId).containsExactly(2L, 1L);
        assertThat(result).extracting(NearbyBrokerOffice::regionMatch)
                .containsExactly(RegionMatch.DISTRICT, RegionMatch.CITY);
    }

    @Test
    void 검증되지_않았거나_만료됐거나_사업자가_부적격인_사무소는_제외한다() {
        givenOffices(
                office(1, "미검증", Set.of(SEONGDONG), BrokerStatus.PENDING_REVIEW, FUTURE, true),
                office(2, "검증만료", Set.of(SEONGDONG), BrokerStatus.VERIFIED, NOW.minusSeconds(1), true),
                office(3, "사업자부적격", Set.of(SEONGDONG), BrokerStatus.VERIFIED, FUTURE, false),
                office(4, "정상", Set.of(SEONGDONG), BrokerStatus.VERIFIED, FUTURE, true));

        assertThat(service.findByDistrictCode(SEONGDONG))
                .extracting(NearbyBrokerOffice::officeId).containsExactly(4L);
    }

    @Test
    void 잘못된_구_코드는_조회하지_않고_빈_목록을_반환한다() {
        assertThat(service.findByDistrictCode(null)).isEmpty();
        assertThat(service.findByDistrictCode("1120")).isEmpty();
        assertThat(service.findByDistrictCode("abcde")).isEmpty();
        Mockito.verifyNoInteractions(repository);
    }

    @Test
    void 응답_DTO는_연락처_주소_대표자_사업자번호를_담지_않는다() {
        assertThat(NearbyBrokerOffice.class.getRecordComponents())
                .extracting(java.lang.reflect.RecordComponent::getName)
                .containsExactly("officeId", "officeName", "regionMatch");
    }
}
