package com.ssafy.ssabangpalbang.apartment.admin.dto.response;

import com.ssafy.ssabangpalbang.apartment.admin.domain.KaptAliasRole;
import com.ssafy.ssabangpalbang.apartment.admin.matchkey.MatchKeySet;

/**
 * 병합된 아파트의 K-apt 단지코드 별칭 1건(S15P31F104-238). 값은 그 단지코드의 마지막 K-apt 값이다.
 *
 * @param name    그 단지코드의 K-apt 단지명
 * @param address   그 단지코드의 도로명(없으면 지번) 주소. 없으면 null
 * @param matchKeys 매처가 비교하는 그 단지코드의 기준 값(시군구는 대표 아파트 값, S15P31F104-227 후속). {@code ABSORBED}만 값이 있고
 *                  {@code PRIMARY}는 null(대표 아파트 행 값이 매칭에 쓰인다)
 */
public record KaptAliasItem(
        String kaptCode,
        KaptAliasRole role,
        String name,
        String address,
        MatchKeySet matchKeys
) {
}
