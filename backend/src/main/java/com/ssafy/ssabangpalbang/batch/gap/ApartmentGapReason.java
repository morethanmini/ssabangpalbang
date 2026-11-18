package com.ssafy.ssabangpalbang.batch.gap;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/**
 * {@code ingest_gap.reason_code}(data_type = APARTMENT). DB CHECK 없이 이 enum으로 관리한다.
 */
public enum ApartmentGapReason {

    INVALID_FIELD("단지목록 항목에 필수 값(kaptCode, 신규 단지의 kaptName)이 없습니다."),
    BASIC_INFO_NOT_FOUND("기본정보 API 응답에 단지가 없습니다."),
    GEOCODING_FAILED("도로명·지번 주소 모두로 좌표를 찾지 못했습니다."),
    /**
     * 처음 보는 kaptCode가 같은 시군구의 수동 등록 단지와 도로명 키 또는 법정동+단지명 키가 같아 저장을 보류했다
     * (S15P31F104-223). 관리자가 전환(CONVERTED) 또는 별개 확정(DISTINCT)으로 푼다. 후보 apartment id는
     * {@code reason_detail}의 {@link #CANDIDATE_IDS_PREFIX} 뒤에 쉼표로 둔다.
     */
    MANUAL_DUPLICATE_SUSPECTED("같은 시군구의 수동 등록 단지와 같은 단지로 보여 관리자 결정(전환·별개 확정)까지 저장을 보류했습니다.");

    /** {@link #MANUAL_DUPLICATE_SUSPECTED} 결손 {@code reason_detail}의 후보 id 표기. 관리자 API가 이 형식을 읽는다. */
    public static final String CANDIDATE_IDS_PREFIX = "candidateApartmentIds=";

    // reason_detail(1000자)을 넘지 않도록 후보 id는 이 수까지만 남긴다.
    private static final int MAX_CANDIDATE_IDS = 50;

    private final String detail;

    ApartmentGapReason(String detail) {
        this.detail = detail;
    }

    public String detail() {
        return detail;
    }

    /** {@link #MANUAL_DUPLICATE_SUSPECTED}의 {@code reason_detail}: 기본 설명 + 후보 apartment id 목록. */
    public static String manualDuplicateDetail(Collection<Long> candidateApartmentIds) {
        String ids = candidateApartmentIds.stream()
                .limit(MAX_CANDIDATE_IDS)
                .map(String::valueOf)
                .collect(Collectors.joining(","));
        return MANUAL_DUPLICATE_SUSPECTED.detail + " " + CANDIDATE_IDS_PREFIX + ids;
    }

    /** {@link #manualDuplicateDetail(Collection)} 형식에서 후보 id를 읽는다. 형식이 다르면 빈 목록이다. */
    public static List<Long> candidateApartmentIds(String reasonDetail) {
        if (reasonDetail == null) {
            return List.of();
        }
        int start = reasonDetail.indexOf(CANDIDATE_IDS_PREFIX);
        if (start < 0) {
            return List.of();
        }
        String rest = reasonDetail.substring(start + CANDIDATE_IDS_PREFIX.length()).trim();
        int end = rest.indexOf(' ');
        String ids = end < 0 ? rest : rest.substring(0, end);
        List<Long> result = new ArrayList<>();
        for (String id : ids.split(",")) {
            try {
                if (!id.isBlank()) {
                    result.add(Long.parseLong(id.trim()));
                }
            } catch (NumberFormatException exception) {
                return List.of();
            }
        }
        return List.copyOf(result);
    }
}
