package com.ssafy.ssabangpalbang.apartment.admin.dto.response;

import com.ssafy.ssabangpalbang.apartment.admin.domain.ApartmentSource;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 관리자 단지 상세.
 *
 * @param householdCount   세대수. 병합된 단지(별칭이 있는 단지)는 별칭 세대수 합계(S15P31F104-238)
 * @param createdBy        수동 등록한 관리자 계정(admin_account) id. K-apt 단지는 null
 * @param updatedBy        마지막으로 수정·전환한 관리자 계정 id. 없으면 null
 * @param kaptLinkDecision 이 단지와 관련된 K-apt 연결 결정(전환된 단지, 별개 확정 뒤 저장된 K-apt 단지). 없으면 null
 * @param kaptAliases      병합된 단지의 K-apt 단지코드 별칭(PRIMARY 먼저, 그다음 단지코드 오름차순). 병합되지 않았으면 빈 목록
 */
public record AdminApartmentDetailResponse(
        Long id,
        String complexCode,
        String name,
        String address,
        String districtCode,
        String districtName,
        String dongName,
        String legalDongCode,
        Double latitude,
        Double longitude,
        Integer householdCount,
        String completionYearMonth,
        Integer parkingSpaceCount,
        ApartmentSource source,
        String sourceNote,
        Long createdBy,
        Long updatedBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        KaptLinkDecisionResponse kaptLinkDecision,
        List<KaptAliasItem> kaptAliases
) {

    public AdminApartmentDetailResponse {
        kaptAliases = kaptAliases == null ? List.of() : List.copyOf(kaptAliases);
    }

    public AdminApartmentDetailResponse withKaptLinkDecision(KaptLinkDecisionResponse decision) {
        return new AdminApartmentDetailResponse(
                id, complexCode, name, address, districtCode, districtName, dongName, legalDongCode,
                latitude, longitude, householdCount, completionYearMonth, parkingSpaceCount,
                source, sourceNote, createdBy, updatedBy, createdAt, updatedAt, decision, kaptAliases
        );
    }

    public AdminApartmentDetailResponse withKaptAliases(List<KaptAliasItem> aliases) {
        return new AdminApartmentDetailResponse(
                id, complexCode, name, address, districtCode, districtName, dongName, legalDongCode,
                latitude, longitude, householdCount, completionYearMonth, parkingSpaceCount,
                source, sourceNote, createdBy, updatedBy, createdAt, updatedAt, kaptLinkDecision, aliases
        );
    }
}
