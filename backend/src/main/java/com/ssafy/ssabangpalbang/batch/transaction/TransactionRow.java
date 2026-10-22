package com.ssafy.ssabangpalbang.batch.transaction;

import com.ssafy.ssabangpalbang.batch.matching.MatchMethod;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * {@code apartment_transaction} UPSERT 값(키 {@code dedup_key}는 {@link TransactionSyncItem.Upsert}에 둔다).
 *
 * @param exclusiveArea 소수 2자리. 값이 없으면 null
 * @param floor         값이 없으면 null
 * @param canceledDate  해제가 아니거나 해제일을 해석하지 못하면 null
 * @param aptDong       없으면 빈 문자열
 */
public record TransactionRow(
        long apartmentId,
        LocalDate dealDate,
        BigDecimal exclusiveArea,
        long price,
        Integer floor,
        boolean canceled,
        LocalDate canceledDate,
        String aptSeq,
        String aptDong,
        MatchMethod matchMethod,
        String matcherVersion
) {

    public TransactionRow {
        Objects.requireNonNull(dealDate, "dealDate");
        Objects.requireNonNull(aptSeq, "aptSeq");
        Objects.requireNonNull(aptDong, "aptDong");
        Objects.requireNonNull(matchMethod, "matchMethod");
        Objects.requireNonNull(matcherVersion, "matcherVersion");
    }
}
