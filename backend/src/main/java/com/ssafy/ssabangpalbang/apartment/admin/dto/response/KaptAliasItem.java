package com.ssafy.ssabangpalbang.apartment.admin.dto.response;

import com.ssafy.ssabangpalbang.apartment.admin.domain.KaptAliasRole;

/**
 * 병합된 아파트의 K-apt 단지코드 별칭 1건(S15P31F104-238). 값은 그 단지코드의 마지막 K-apt 값이다.
 *
 * @param name    그 단지코드의 K-apt 단지명
 * @param address 그 단지코드의 도로명(없으면 지번) 주소. 없으면 null
 */
public record KaptAliasItem(
        String kaptCode,
        KaptAliasRole role,
        String name,
        String address
) {
}
