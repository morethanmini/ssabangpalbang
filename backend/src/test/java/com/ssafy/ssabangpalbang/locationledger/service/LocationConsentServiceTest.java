package com.ssafy.ssabangpalbang.locationledger.service;

import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentEvent;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentEventType;
import com.ssafy.ssabangpalbang.locationledger.domain.LocationConsentState;
import com.ssafy.ssabangpalbang.locationledger.dto.response.LocationConsentResponse;
import com.ssafy.ssabangpalbang.locationledger.repository.LocationConsentEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LocationConsentServiceTest {

    private static final Instant NOW = Instant.parse("2026-11-04T01:00:00Z");

    private final LocationConsentEventRepository repository = mock(LocationConsentEventRepository.class);
    private final LocationConsentService service = new LocationConsentService(
            repository,
            Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @BeforeEach
    void setUp() {
        when(repository.lockMember(7L)).thenReturn(Optional.of(7L));
        when(repository.saveAndFlush(any())).thenAnswer(invocation -> {
            LocationConsentEvent event = invocation.getArgument(0);
            ReflectionTestUtils.setField(event, "id", 100L);
            return event;
        });
    }

    @Test
    void 이력이_없으면_NONE이다() {
        when(repository.findFirstByMemberIdOrderByIdDesc(7L)).thenReturn(Optional.empty());

        LocationConsentResponse response = service.get(7L);

        assertThat(response.state()).isEqualTo(LocationConsentState.NONE);
        assertThat(response.noticeVersion()).isNull();
        assertThat(response.decidedAt()).isNull();
    }

    @Test
    void 동의는_회원_행을_잠근_뒤_AGREED_행을_추가한다() {
        when(repository.findFirstByMemberIdOrderByIdDesc(7L)).thenReturn(Optional.empty());

        LocationConsentResponse response = service.agree(7L, "gps-location-v1");

        var order = inOrder(repository);
        order.verify(repository).lockMember(7L);
        order.verify(repository).findFirstByMemberIdOrderByIdDesc(7L);
        LocationConsentEvent saved = saved();
        assertThat(saved.getEventType()).isEqualTo(LocationConsentEventType.AGREED);
        assertThat(saved.getNoticeVersion()).isEqualTo("gps-location-v1");
        assertThat(response.state()).isEqualTo(LocationConsentState.AGREED);
        assertThat(response.decidedAt()).isEqualTo(OffsetDateTime.parse("2026-11-04T10:00:00+09:00"));
    }

    @Test
    void 같은_버전으로_이미_동의했으면_새_행을_만들지_않는다() {
        LocationConsentEvent agreed = event(LocationConsentEvent.agreed(7L, "gps-location-v1", NOW), 5L);
        when(repository.findFirstByMemberIdOrderByIdDesc(7L)).thenReturn(Optional.of(agreed));

        LocationConsentResponse response = service.agree(7L, "gps-location-v1");

        verify(repository, never()).saveAndFlush(any());
        assertThat(response.state()).isEqualTo(LocationConsentState.AGREED);
    }

    @Test
    void 다른_버전이나_철회_뒤_동의는_새_행을_만든다() {
        LocationConsentEvent withdrawn = event(LocationConsentEvent.withdrawn(7L, "gps-location-v1", NOW), 6L);
        when(repository.findFirstByMemberIdOrderByIdDesc(7L)).thenReturn(Optional.of(withdrawn));

        service.agree(7L, "gps-location-v1");

        assertThat(saved().getEventType()).isEqualTo(LocationConsentEventType.AGREED);
    }

    @Test
    void 철회는_최신이_동의일_때만_그_버전으로_WITHDRAWN을_추가한다() {
        LocationConsentEvent agreed = event(LocationConsentEvent.agreed(7L, "gps-location-v1", NOW), 5L);
        when(repository.findFirstByMemberIdOrderByIdDesc(7L)).thenReturn(Optional.of(agreed));

        LocationConsentResponse response = service.withdraw(7L);

        LocationConsentEvent saved = saved();
        assertThat(saved.getEventType()).isEqualTo(LocationConsentEventType.WITHDRAWN);
        assertThat(saved.getNoticeVersion()).isEqualTo("gps-location-v1");
        assertThat(response.state()).isEqualTo(LocationConsentState.WITHDRAWN);
        assertThat(response.noticeVersion()).isEqualTo("gps-location-v1");
    }

    @Test
    void 동의가_없거나_이미_철회면_철회해도_그대로다() {
        when(repository.findFirstByMemberIdOrderByIdDesc(7L)).thenReturn(Optional.empty());
        assertThat(service.withdraw(7L).state()).isEqualTo(LocationConsentState.NONE);

        LocationConsentEvent withdrawn = event(LocationConsentEvent.withdrawn(7L, "gps-location-v1", NOW), 6L);
        when(repository.findFirstByMemberIdOrderByIdDesc(7L)).thenReturn(Optional.of(withdrawn));
        assertThat(service.withdraw(7L).state()).isEqualTo(LocationConsentState.WITHDRAWN);

        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void 회원_행이_없으면_404다() {
        when(repository.lockMember(9L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.agree(9L, "gps-location-v1"))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
    }

    private LocationConsentEvent saved() {
        ArgumentCaptor<LocationConsentEvent> captor = ArgumentCaptor.forClass(LocationConsentEvent.class);
        verify(repository).saveAndFlush(captor.capture());
        return captor.getValue();
    }

    private static LocationConsentEvent event(LocationConsentEvent event, long id) {
        ReflectionTestUtils.setField(event, "id", id);
        return event;
    }
}
