package com.ssafy.ssabangpalbang.batch.apartment;

import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;

import java.util.Map;
import java.util.Objects;

/**
 * Processor 결과. 단지 1건은 저장 대상({@link Upsert}) 또는 결손({@link Gap}) 중 하나다.
 */
public sealed interface ApartmentSyncItem permits ApartmentSyncItem.Upsert, ApartmentSyncItem.Gap {

    /**
     * {@code apartment} UPSERT 값. {@code name} 외의 null은 "값 없음"이라 기존 값을 유지한다.
     * 단, 좌표·{@code name}은 NOT NULL 컬럼이라 PostgreSQL이 ON CONFLICT 판정 전에 제안 행을 검사하므로
     * Processor가 항상 채운다(재조회하지 않은 기존 단지는 기존 좌표).
     */
    record Upsert(
            String complexCode,
            String name,
            String address,
            String districtCode,
            String districtName,
            String dongName,
            String legalDongCode,
            Double longitude,
            Double latitude,
            Integer householdCount,
            String completionYearMonth,
            Integer parkingSpaceCount
    ) implements ApartmentSyncItem {

        public Upsert {
            Objects.requireNonNull(complexCode, "complexCode");
        }
    }

    /**
     * @param gapKey  {@code ingest_gap.gap_key}. 단지코드, 단지코드가 없으면 {@code RAW:} 키
     * @param payload {@code kaptCode, kaptName, bjdCode, as2, as3, doroJuso, kaptAddr} 중 값이 있는 필드
     */
    record Gap(
            String gapKey,
            ApartmentGapReason reason,
            Map<String, String> payload
    ) implements ApartmentSyncItem {

        public Gap {
            Objects.requireNonNull(gapKey, "gapKey");
            Objects.requireNonNull(reason, "reason");
            payload = Map.copyOf(payload);
        }
    }
}
