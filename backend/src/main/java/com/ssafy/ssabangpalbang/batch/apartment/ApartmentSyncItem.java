package com.ssafy.ssabangpalbang.batch.apartment;

import com.ssafy.ssabangpalbang.batch.gap.ApartmentGapReason;

import java.util.Map;
import java.util.Objects;

/**
 * Processor 결과. 단지 1건은 저장 대상({@link Upsert}), 병합으로 흡수된 단지코드의 별칭 갱신({@link AliasUpdate}),
 * 결손({@link Gap}) 중 하나다.
 */
public sealed interface ApartmentSyncItem
        permits ApartmentSyncItem.Upsert, ApartmentSyncItem.AliasUpdate, ApartmentSyncItem.Gap {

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
     * 병합으로 흡수된 단지코드({@code apartment_kapt_alias.role = ABSORBED}, S15P31F104-238)의 K-apt 값. {@code apartment}에
     * INSERT하지 않고 별칭 행만 갱신한다. {@code name} 외의 null은 기존 값을 유지한다. 좌표는 별칭에 없어 조회하지 않는다.
     */
    record AliasUpdate(
            String kaptCode,
            String name,
            String address,
            String legalDongCode,
            String dongName,
            Integer householdCount,
            Integer parkingSpaceCount
    ) implements ApartmentSyncItem {

        public AliasUpdate {
            Objects.requireNonNull(kaptCode, "kaptCode");
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * @param gapKey  {@code ingest_gap.gap_key}. 단지코드, 단지코드가 없으면 {@code RAW:} 키
     * @param payload {@code kaptCode, kaptName, bjdCode, as2, as3, doroJuso, kaptAddr} 중 값이 있는 필드
     * @param detail  {@code ingest_gap.reason_detail}. 사유 기본 설명 또는 사유별 상세(수동 단지 중복 의심이면 후보 id)
     */
    record Gap(
            String gapKey,
            ApartmentGapReason reason,
            Map<String, String> payload,
            String detail
    ) implements ApartmentSyncItem {

        public Gap {
            Objects.requireNonNull(gapKey, "gapKey");
            Objects.requireNonNull(reason, "reason");
            payload = Map.copyOf(payload);
            detail = detail == null ? reason.detail() : detail;
        }

        /** 사유 기본 설명을 {@code reason_detail}로 쓰는 결손. */
        public Gap(String gapKey, ApartmentGapReason reason, Map<String, String> payload) {
            this(gapKey, reason, payload, null);
        }
    }
}
