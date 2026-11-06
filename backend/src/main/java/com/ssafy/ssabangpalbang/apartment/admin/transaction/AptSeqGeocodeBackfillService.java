package com.ssafy.ssabangpalbang.apartment.admin.transaction;

import com.ssafy.ssabangpalbang.apartment.admin.transaction.AptSeqGeocodeService.Outcome;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.request.GeocodeBackfillRequest;
import com.ssafy.ssabangpalbang.apartment.admin.transaction.dto.response.GeocodeBackfillResponse;
import com.ssafy.ssabangpalbang.global.error.BusinessException;
import com.ssafy.ssabangpalbang.global.error.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * aptSeq 대표 주소 지오코딩 백필(내부 배치 API, 운영 1회·보정 표본). 요청 스레드에서 동기로 끝까지 처리한다.
 *
 * <p>동시 실행은 프로세스 안 {@link AtomicBoolean}으로 막는다(인스턴스 1개 전제, BATCH_INGEST 12.1). 카카오가 연속 {@value #MAX_CONSECUTIVE_FAILURES}건
 * 실패하면(키·한도 문제로 보고) 남은 대상을 부르지 않고 {@code aborted=true}로 끝낸다.
 */
@Service
@RequiredArgsConstructor
public class AptSeqGeocodeBackfillService {

    static final int MAX_CONSECUTIVE_FAILURES = 5;
    static final String TARGET_PENDING = "PENDING";
    static final String TARGET_LINKED = "LINKED";

    private static final Logger log = LoggerFactory.getLogger(AptSeqGeocodeBackfillService.class);

    private final AptSeqGeocodeRepository repository;
    private final AptSeqGeocodeService geocodeService;
    private final GapRecommendationProperties properties;
    private final AtomicBoolean running = new AtomicBoolean(false);

    /** @throws BusinessException 409 {@code BATCH_APT_SEQ_GEOCODE_ALREADY_RUNNING} */
    public GeocodeBackfillResponse backfill(GeocodeBackfillRequest request) {
        if (!running.compareAndSet(false, true)) {
            throw new BusinessException(ErrorCode.BATCH_APT_SEQ_GEOCODE_ALREADY_RUNNING);
        }
        try {
            return run(request.target(), request.limitOrDefault(), request.retryFailedOrDefault());
        } finally {
            running.set(false);
        }
    }

    private GeocodeBackfillResponse run(String target, int limit, boolean retryFailed) {
        boolean linked = TARGET_LINKED.equals(target);
        boolean includeManual = properties.isIncludeManual();
        List<String> targets = linked
                ? repository.findLinkedTargets(retryFailed, limit)
                : repository.findPendingTargets(retryFailed, includeManual, limit);
        Tally tally = new Tally();
        int consecutiveFailures = 0;
        boolean aborted = false;
        for (String aptSeq : targets) {
            if (consecutiveFailures >= MAX_CONSECUTIVE_FAILURES) {
                aborted = true;
                break;
            }
            Outcome outcome = geocodeService.refresh(aptSeq, false);
            tally.add(outcome);
            consecutiveFailures = outcome.status() == AptSeqGeocodeStatus.FAILED ? consecutiveFailures + 1 : 0;
        }
        int remaining = linked
                ? repository.countLinkedTargets(retryFailed)
                : repository.countPendingTargets(retryFailed, includeManual);
        log.info("[gap-geocode] backfill target={} processed={} failed={} kakaoCalls={} remaining={} aborted={}",
                target, tally.processed, tally.failed, tally.kakaoCalls, remaining, aborted);
        return new GeocodeBackfillResponse(
                linked ? TARGET_LINKED : TARGET_PENDING,
                tally.processed,
                tally.geocoded,
                tally.notFound,
                tally.noAddress,
                tally.skippedNoApartment,
                tally.failed,
                tally.unchangedRefreshed,
                tally.kakaoCalls,
                remaining,
                aborted
        );
    }

    private static final class Tally {

        private int processed;
        private int geocoded;
        private int notFound;
        private int noAddress;
        private int skippedNoApartment;
        private int failed;
        private int unchangedRefreshed;
        private int kakaoCalls;

        void add(Outcome outcome) {
            processed++;
            kakaoCalls += outcome.kakaoCalls();
            if (outcome.unchanged()) {
                unchangedRefreshed++;
                return;
            }
            switch (outcome.status()) {
                case GEOCODED -> geocoded++;
                case NOT_FOUND -> notFound++;
                case NO_ADDRESS -> noAddress++;
                case SKIPPED_NO_APARTMENT -> skippedNoApartment++;
                case FAILED -> failed++;
            }
        }
    }
}
