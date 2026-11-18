package com.ssafy.ssabangpalbang.apartment.service;

import com.ssafy.ssabangpalbang.apartment.dto.response.TransactionDataState;
import com.ssafy.ssabangpalbang.apartment.dto.response.TransactionDataStatus;
import com.ssafy.ssabangpalbang.apartment.repository.TransactionDataStatusQueryRepository;
import com.ssafy.ssabangpalbang.apartment.repository.TransactionDataStatusQueryRepository.MonthOutcome;
import com.ssafy.ssabangpalbang.batch.status.IngestStatusQueryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 실거래 자료 기준 시점·수집 상태(BE-005, S15P31F104-22). 아파트 상세와 후속 챗봇이 같은 값을 쓴다.
 *
 * <ul>
 *   <li>수집 대상 기간은 163 수집 상태의 {@code coveredFromYm~coveredToYm}(전 지역 {@code DONE} 원장 범위)이다.</li>
 *   <li>성공 시각은 {@code DONE} 원장에서만 계산하므로 실패한 실행이 마지막 성공 시각을 덮지 않는다. 같은 기간을 다시
 *       실행해도 계약월별로 가장 최근 성공·실패만 본다.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TransactionDataStatusService {

    /** 정기 수집은 매일 돈다. 하루 거른 것까지는 허용하고 그보다 오래되면 {@code STALE}이다. */
    static final Duration STALE_AFTER = Duration.ofHours(48);

    private static final Pattern LAWD_CODE = Pattern.compile("\\d{5}");
    private static final DateTimeFormatter YEAR_MONTH = DateTimeFormatter.ofPattern("uuuuMM");

    private final TransactionDataStatusQueryRepository repository;
    private final IngestStatusQueryRepository ingestStatusQueryRepository;
    private final Clock clock;

    /**
     * @param lawdCode 시군구 코드 5자리(앞뒤 공백 무시). 형식이 맞지 않으면 null을 돌려준다
     * @return 상태. 조회 중 DB 오류가 나면 상세 화면 전체가 실패하지 않도록 경고 로그만 남기고 null
     */
    public TransactionDataStatus getStatus(String lawdCode) {
        String code = lawdCode == null ? "" : lawdCode.strip();
        if (!LAWD_CODE.matcher(code).matches()) {
            return null;
        }
        try {
            IngestStatusQueryRepository.CoveredRange range = ingestStatusQueryRepository.findCoveredRange();
            return summarize(
                    repository.findLatestDealDate(code).orElse(null),
                    range == null ? null : range.fromYm(),
                    range == null ? null : range.toYm(),
                    repository.findMonthOutcomes(code),
                    repository.countPendingGaps(code),
                    OffsetDateTime.now(clock)
            );
        } catch (DataAccessException e) {
            log.warn("[transaction-data-status] 실거래 자료 상태 조회 실패 · lawdCode={} · {}",
                    code, e.getClass().getSimpleName());
            return null;
        }
    }

    static TransactionDataStatus summarize(
            LocalDate latestDealDate,
            String targetFromYm,
            String targetToYm,
            List<MonthOutcome> outcomes,
            long pendingGapCount,
            OffsetDateTime now
    ) {
        OffsetDateTime lastSucceededAt = outcomes.stream()
                .map(MonthOutcome::lastSuccessAt)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);
        // 대상 기간보다 앞선 계약월의 실패(일회성 과거 재적재 등)는 정기 수집이 다시 다루지 않으므로 보지 않는다.
        // 뒤쪽은 막지 않는다. 이번 달이 모든 지역에서 실패하면 그 달은 아직 대상 기간에 들어오지 않기 때문이다.
        List<String> failedYms = outcomes.stream()
                .filter(MonthOutcome::failedLast)
                .filter(outcome -> targetFromYm == null || outcome.dealYm().compareTo(targetFromYm) >= 0)
                .map(MonthOutcome::dealYm)
                .toList();
        Set<String> succeededYms = outcomes.stream()
                .filter(outcome -> outcome.lastSuccessAt() != null)
                .map(MonthOutcome::dealYm)
                .collect(Collectors.toSet());
        List<String> missingYms = months(targetFromYm, targetToYm).stream()
                .filter(ym -> !succeededYms.contains(ym))
                .toList();

        TransactionDataState state;
        if (!failedYms.isEmpty()) {
            state = TransactionDataState.FAILED;
        } else if (lastSucceededAt == null) {
            state = TransactionDataState.NOT_COLLECTED;
        } else if (!missingYms.isEmpty()) {
            state = TransactionDataState.PARTIAL;
        } else if (lastSucceededAt.isBefore(now.minus(STALE_AFTER))) {
            state = TransactionDataState.STALE;
        } else {
            state = TransactionDataState.UP_TO_DATE;
        }
        return new TransactionDataStatus(
                state.name(),
                latestDealDate,
                targetFromYm,
                targetToYm,
                lastSucceededAt,
                failedYms,
                missingYms,
                pendingGapCount
        );
    }

    private static List<String> months(String fromYm, String toYm) {
        if (fromYm == null || toYm == null) {
            return List.of();
        }
        List<String> months = new ArrayList<>();
        YearMonth end = YearMonth.parse(toYm, YEAR_MONTH);
        for (YearMonth month = YearMonth.parse(fromYm, YEAR_MONTH); !month.isAfter(end); month = month.plusMonths(1)) {
            months.add(month.format(YEAR_MONTH));
        }
        return months;
    }
}
