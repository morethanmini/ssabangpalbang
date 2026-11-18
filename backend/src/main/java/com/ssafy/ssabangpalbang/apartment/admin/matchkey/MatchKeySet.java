package com.ssafy.ssabangpalbang.apartment.admin.matchkey;

import java.util.Objects;

/**
 * 매처가 비교하는 세 기준 값(S15P31F104-227 후속). 관리자 화면은 원문 쪽과 아파트 쪽 {@code key} 문자열이 같은지만 보고 색을 정한다
 * (정제는 서버만 한다). 세 필드는 항상 있다.
 *
 * @param roadAddress 도로명 키 {@code {시군구5}|{도로명}|{본번}|{부번}}
 * @param legalDong   법정동코드 10자리
 * @param name        정규화 단지명
 */
public record MatchKeySet(
        MatchKeyValue roadAddress,
        MatchKeyValue legalDong,
        MatchKeyValue name
) {

    public MatchKeySet {
        Objects.requireNonNull(roadAddress, "roadAddress");
        Objects.requireNonNull(legalDong, "legalDong");
        Objects.requireNonNull(name, "name");
    }

    /**
     * @param key     비교용 정제 값. 계산할 수 없으면 null(그때 {@code display}도 null)
     * @param display 사람이 읽는 정제 값
     * @param raw     툴팁용 원래 값. 없으면 null
     */
    public record MatchKeyValue(String key, String display, String raw) {
    }
}
