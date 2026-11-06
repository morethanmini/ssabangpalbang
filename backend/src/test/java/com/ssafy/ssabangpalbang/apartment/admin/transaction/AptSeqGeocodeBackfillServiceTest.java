package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeService.Outcome;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.GeocodeBackfillRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GeocodeBackfillResponse;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 백필: 상태별 집계, 연속 FAILED 5건 중단, 동시 실행 409, LINKED 대상. 저장소·지오코딩 서비스는 대역이다. */
class AptSeqGeocodeBackfillServiceTest {

    private AptSeqGeocodeRepository repository;
    private AptSeqGeocodeService geocodeService;
    private AptSeqGeocodeBackfillService service;

    @BeforeEach
    void setUp() {
        repository = mock(AptSeqGeocodeRepository.class);
        geocodeService = mock(AptSeqGeocodeService.class);
        service = new AptSeqGeocodeBackfillService(repository, geocodeService, new GapRecommendationProperties());
    }

    @Test
    void 상태별로_세고_남은_수를_다시_센다() {
        when(repository.findPendingTargets(false, true, 200)).thenReturn(List.of("a", "b", "c", "d", "e", "f"));
        when(geocodeService.refresh("a", false)).thenReturn(new Outcome(AptSeqGeocodeStatus.GEOCODED, 1, false, true));
        when(geocodeService.refresh("b", false)).thenReturn(new Outcome(AptSeqGeocodeStatus.NOT_FOUND, 2, false, true));
        when(geocodeService.refresh("c", false)).thenReturn(new Outcome(AptSeqGeocodeStatus.NO_ADDRESS, 0, false, true));
        when(geocodeService.refresh("d", false)).thenReturn(new Outcome(AptSeqGeocodeStatus.SKIPPED_NO_APARTMENT, 0, false, true));
        when(geocodeService.refresh("e", false)).thenReturn(new Outcome(AptSeqGeocodeStatus.FAILED, 1, false, true));
        when(geocodeService.refresh("f", false)).thenReturn(new Outcome(AptSeqGeocodeStatus.GEOCODED, 0, true, true));
        when(repository.countPendingTargets(false, true)).thenReturn(7);

        GeocodeBackfillResponse response = service.backfill(new GeocodeBackfillRequest("PENDING", null, null));

        assertThat(response).isEqualTo(new GeocodeBackfillResponse("PENDING", 6, 1, 1, 1, 1, 1, 1, 4, 7, false));
    }

    @Test
    void 연속_FAILED_5건이면_6번째를_부르지_않고_중단한다() {
        when(repository.findPendingTargets(true, true, 10)).thenReturn(List.of("1", "2", "3", "4", "5", "6", "7"));
        when(geocodeService.refresh(anyString(), eq(false)))
                .thenReturn(new Outcome(AptSeqGeocodeStatus.FAILED, 1, false, true));
        when(repository.countPendingTargets(true, true)).thenReturn(7);

        GeocodeBackfillResponse response = service.backfill(new GeocodeBackfillRequest("PENDING", 10, true));

        assertThat(response.processed()).isEqualTo(5);
        assertThat(response.failed()).isEqualTo(5);
        assertThat(response.aborted()).isTrue();
        verify(geocodeService, never()).refresh("6", false);
    }

    @Test
    void 성공이_끼면_연속_실패_수를_다시_센다() {
        when(repository.findPendingTargets(false, true, 200)).thenReturn(List.of("1", "2", "3", "4", "ok", "5", "6"));
        when(geocodeService.refresh(anyString(), eq(false)))
                .thenReturn(new Outcome(AptSeqGeocodeStatus.FAILED, 1, false, true));
        when(geocodeService.refresh("ok", false)).thenReturn(new Outcome(AptSeqGeocodeStatus.GEOCODED, 1, false, true));

        GeocodeBackfillResponse response = service.backfill(new GeocodeBackfillRequest("PENDING", null, false));

        assertThat(response.processed()).isEqualTo(7);
        assertThat(response.aborted()).isFalse();
    }

    @Test
    void LINKED는_보정_표본_대상을_쓴다() {
        when(repository.findLinkedTargets(false, 500)).thenReturn(List.of("x"));
        when(geocodeService.refresh("x", false)).thenReturn(new Outcome(AptSeqGeocodeStatus.GEOCODED, 1, false, true));
        when(repository.countLinkedTargets(false)).thenReturn(0);

        GeocodeBackfillResponse response = service.backfill(new GeocodeBackfillRequest("LINKED", 500, null));

        assertThat(response.target()).isEqualTo("LINKED");
        assertThat(response.geocoded()).isEqualTo(1);
        assertThat(response.remaining()).isZero();
        verify(repository, never()).findPendingTargets(org.mockito.ArgumentMatchers.anyBoolean(),
                org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void 실행_중_두_번째_요청은_409이고_끝나면_다시_받는다() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(repository.findPendingTargets(false, true, 200)).thenReturn(List.of("slow"));
        when(geocodeService.refresh("slow", false)).thenAnswer(invocation -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            return new Outcome(AptSeqGeocodeStatus.GEOCODED, 1, false, true);
        });
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<GeocodeBackfillResponse> first = executor.submit(
                    () -> service.backfill(new GeocodeBackfillRequest("PENDING", null, null))
            );
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

            BusinessException exception = catchThrowableOfType(BusinessException.class,
                    () -> service.backfill(new GeocodeBackfillRequest("PENDING", null, null)));
            assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.BATCH_APT_SEQ_GEOCODE_ALREADY_RUNNING);

            release.countDown();
            assertThat(first.get(5, TimeUnit.SECONDS).processed()).isEqualTo(1);
            assertThat(service.backfill(new GeocodeBackfillRequest("PENDING", null, null)).processed()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }
}
